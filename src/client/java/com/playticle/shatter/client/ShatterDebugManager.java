package com.playticle.shatter.client;

import com.playticle.PlayticleMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphState;
import com.playticle.shatter.client.anim.ShatterAnimManager;
import com.playticle.shatter.client.anim.ShatterRenderer;
import com.playticle.shatter.client.anim.ShatterSimulation;
import com.playticle.shatter.client.particle.ShatterParticleManager;
import com.playticle.shatter.config.ShatterConfig;
import com.playticle.shatter.net.ShatterDebugPayload;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Alat debug {@code /playticle debug shatter loop} &amp; HUD overlay:
 * menampilkan fase aktif (FALL_ERODE..LOCK), progres {@code p}, tinggi maksimum partikel,
 * jumlah draw call overlay, dan asersi runtime real-time tanpa alokasi per frame.
 */
public final class ShatterDebugManager {
	private static final int LOOP_INTERVAL_TICKS = 110; // ~5.5 detik cukup untuk 1 siklus impact+crawl+build
	private static final int CRUMBLE_PREVIEW_TICKS = 100;

	private static boolean loopActive = false;
	private static long nextTriggerTick = -1L;
	private static long lastPollMs = 0L;
	private static long lastConfigModifiedMs = -1L;

	// Pelacak asersi runtime real-time (tanpa alokasi per frame)
	private static int assertionViolations = 0;
	private static String lastAssertionMsg = "OK (0 pelanggaran)";
	private static double[] checkPrevX;
	private static double[] checkPrevY;
	private static double[] checkPrevZ;
	private static ShatterSimulation lastCheckedSim;

	private ShatterDebugManager() {}

	public static void handlePayload(ShatterDebugPayload payload, Minecraft mc) {
		switch (payload.action()) {
			case TOGGLE_LOOP -> {
				if (loopActive) {
					stopLoop(mc);
				} else {
					startLoop(mc);
				}
			}
			case STOP_LOOP -> stopLoop(mc);
			case PREVIEW_CRUMBLE -> {
				if (mc.level != null && mc.player != null) {
					CrumbleTracker.startPreview(mc.level, CRUMBLE_PREVIEW_TICKS);
					if (mc.options.getCameraType() == CameraType.FIRST_PERSON) {
						mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
					}
					mc.player.sendSystemMessage(Component.literal("Playticle crumble preview active for 5 seconds"));
				}
			}
		}
	}

	private static void startLoop(Minecraft mc) {
		loopActive = true;
		nextTriggerTick = -1L;
		assertionViolations = 0;
		lastAssertionMsg = "OK (0 pelanggaran)";
		if (mc.options.getCameraType() == CameraType.FIRST_PERSON) {
			mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
		}
		if (mc.player != null) {
			mc.player.sendSystemMessage(Component.literal(
					"Playticle shatter loop ON (run '/playticle debug shatter loop stop' to exit)"));
		}
	}

	public static void stopLoop(Minecraft mc) {
		if (!loopActive) {
			return;
		}
		loopActive = false;
		nextTriggerTick = -1L;
		if (mc.player != null) {
			mc.player.sendSystemMessage(Component.literal("Playticle shatter loop OFF"));
		}
	}

	public static void tick(Minecraft mc, ClientLevel level) {
		pollConfigHotReload();
		if (!loopActive || mc.player == null) {
			return;
		}
		if (ShatterAnimManager.hasActive(mc.player.getUUID())) {
			return;
		}
		long now = level.getGameTime();
		if (nextTriggerTick < 0L || now >= nextTriggerTick) {
			nextTriggerTick = now + LOOP_INTERVAL_TICKS;
			LocalPlayer p = mc.player;
			ClientMorphTracker.Entry entry = ClientMorphTracker.get(p.getUUID());
			MorphState ms = entry != null ? entry.state() : MorphState.HUMAN;
			long seed = now * 0x517CC1B727220A95L ^ p.getUUID().getLeastSignificantBits();

			if (entry != null) {
				entry.triggerLandingSquash(-1000L, 0.0f);
			}
			ShatterAnimManager.startGroundBreak(
					mc, p.getUUID(), p.getId(),
					p.getX(), p.getY(), p.getZ(),
					p.yBodyRot, 24.0f, seed, false,
					ms.formId(), ms.variantParam()
			);
		}
	}

	public static void recordRuntimeFrameChecks(ShatterSimulation sim) {
		if (sim == null || sim.isFinished()) {
			return;
		}
		if (lastCheckedSim != sim || checkPrevX == null || checkPrevX.length < sim.count) {
			lastCheckedSim = sim;
			checkPrevX = new double[sim.count];
			checkPrevY = new double[sim.count];
			checkPrevZ = new double[sim.count];
			System.arraycopy(sim.x, 0, checkPrevX, 0, sim.count);
			System.arraycopy(sim.y, 0, checkPrevY, 0, sim.count);
			System.arraycopy(sim.z, 0, checkPrevZ, 0, sim.count);
			return;
		}

		ShatterSimulation.MacroPhase phase = sim.currentMacroPhase();
		// Asersi 1: Selama CRAWL tidak ada partikel > 0.05 blok di atas tanah (di luar tinggi slot pile)
		if (phase == ShatterSimulation.MacroPhase.CRAWL) {
			float excess = sim.maxCrawlExcessAboveGround();
			if (excess > 0.055f) {
				assertionViolations++;
				lastAssertionMsg = String.format("FAIL CRAWL maxEx=%.3fb", excess);
			}
		}

		// Asersi 2: Selama CRAWL dan BUILD jumlah draw overlay (aura/ring/trail) = 0
		if ((phase == ShatterSimulation.MacroPhase.CRAWL || phase == ShatterSimulation.MacroPhase.BUILD)
				&& (ShatterRenderer.lastOverlayDraws() > 0 || sim.hasActiveAura() || sim.hasActiveTrail())) {
			assertionViolations++;
			lastAssertionMsg = "FAIL OVERLAY_NONZERO in " + phase.name();
		}

		// Asersi 3: Kontinuitas posisi (tidak ada lompatan/teleport per frame)
		double maxStepDisp = 0.0;
		for (int i = 0; i < sim.count; i++) {
			double dx = sim.x[i] - checkPrevX[i];
			double dy = sim.y[i] - checkPrevY[i];
			double dz = sim.z[i] - checkPrevZ[i];
			double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (d > maxStepDisp) {
				maxStepDisp = d;
			}
			checkPrevX[i] = sim.x[i];
			checkPrevY[i] = sim.y[i];
			checkPrevZ[i] = sim.z[i];
		}
		if (maxStepDisp > 1.8 * sim.grid.scaleK) {
			assertionViolations++;
			lastAssertionMsg = String.format("FAIL CONT disp=%.3fb", maxStepDisp);
		}
	}

	public static int assertionViolations() {
		return assertionViolations;
	}

	public static void extractHudOverlay(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			return;
		}
		boolean crumblePreview = CrumbleTracker.isPreviewActive(mc.level);
		if (!loopActive && !crumblePreview) {
			return;
		}

		ShatterConfig sc = PlayticleConfig.get().shatter;
		int active = ShatterAnimManager.activeVoxelCount() + ShatterParticleManager.activeFragmentCount();
		ShatterAnimManager.ActiveInstance inst = ShatterAnimManager.get(mc.player.getUUID());
		String phaseLabel = inst != null ? inst.sim.currentMacroPhase().name() : (crumblePreview ? "CRUMBLE" : "IDLE");
		float buildP = inst != null ? inst.sim.renderBuildProgress() : 0.0f;
		float maxH = inst != null ? inst.sim.maxParticleHeightAboveGround() : 0.0f;
		int overlayDraws = ShatterRenderer.lastOverlayDraws();
		int fps = mc.getFps();

		int x = 10;
		int y = 108;
		int w = 250;
		int h = 88;
		graphics.fill(x, y, x + w, y + h, 0xA810141C);
		graphics.outline(x, y, w, h, assertionViolations == 0 ? 0xFF38BDF8 : 0xFFEF4444);

		graphics.text(mc.font, "Playticle Shatter Debug", x + 6, y + 6, 0xFFBAE6FD);
		graphics.text(mc.font, String.format("Fase: %s   FPS: %d", phaseLabel, fps), x + 6, y + 20, 0xFF9BF0A8);
		graphics.text(mc.font, String.format("Progres p: %.2f   MaxH: %.2fb", buildP, maxH), x + 6, y + 34, 0xFFFFFFFF);
		graphics.text(mc.font, String.format("Overlay Draw: %d   Voxels: %d", overlayDraws, active), x + 6, y + 48, 0xFFCBD5E1);
		int statusColor = assertionViolations == 0 ? 0xFF86EFAC : 0xFFFCA5A5;
		graphics.text(mc.font, "Asersi: " + lastAssertionMsg, x + 6, y + 62, statusColor);
		graphics.text(mc.font, String.format("Mode: %s  3D=%s", sc.mode.name(), sc.cube3D), x + 6, y + 74, 0xFF94A3B8);
	}

	public static void clear() {
		loopActive = false;
		nextTriggerTick = -1L;
		lastCheckedSim = null;
		assertionViolations = 0;
		lastAssertionMsg = "OK (0 pelanggaran)";
	}

	private static void pollConfigHotReload() {
		long nowMs = System.currentTimeMillis();
		if (nowMs - lastPollMs < 400L) {
			return;
		}
		lastPollMs = nowMs;
		try {
			Path p = PlayticleConfig.configPath();
			if (Files.isRegularFile(p)) {
				long mtime = Files.getLastModifiedTime(p).toMillis();
				if (lastConfigModifiedMs > 0L && mtime != lastConfigModifiedMs) {
					PlayticleConfig.load();
					PlayticleMod.LOGGER.debug("Hot-reloaded Playticle config");
				}
				lastConfigModifiedMs = mtime;
			}
		} catch (Exception ignored) {
		}
	}
}
