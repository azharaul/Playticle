package com.playticle.shatter.client;

import com.playticle.PlayticleMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphState;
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
 * Handles {@code /playticle debug shatter loop} (repeating Break every 4s at player's feet + live HUD overlay)
 * and {@code /playticle debug crumble} (5-second Stage 1 preview), including hot-reload config polling.
 */
public final class ShatterDebugManager {
	private static final int LOOP_INTERVAL_TICKS = 80; // 4 seconds
	private static final int CRUMBLE_PREVIEW_TICKS = 100; // 5 seconds

	private static boolean loopActive = false;
	private static long nextTriggerTick = -1L;
	private static long lastPollMs = 0L;
	private static long lastConfigModifiedMs = -1L;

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
		if (mc.options.getCameraType() == CameraType.FIRST_PERSON) {
			mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
		}
		if (mc.player != null) {
			mc.player.sendSystemMessage(Component.literal(
					"Playticle shatter loop ON (triggers every 4s; run '/playticle debug shatter loop stop' to exit)"));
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
			ShatterStateManager.startBreak(
					mc, p.getUUID(), p.getId(), now,
					p.getX(), p.getY(), p.getZ(),
					24.0f, false, p.getBbHeight()
			);
			ShatterParticleManager.spawnBreakBurst(
					mc, p.getUUID(), p.getId(),
					p.getX(), p.getY(), p.getZ(),
					p.yBodyRot, 24.0f, seed, false,
					ms.formId(), ms.variantParam()
			);
		}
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
		int active = ShatterParticleManager.activeFragmentCount();
		int budget = sc.maxActiveFragments;
		ShatterStateManager.Phase phase = ShatterStateManager.currentPhase(mc.player.getUUID(), mc.level.getGameTime());
		String phaseLabel = phase != null ? phase.name() : (crumblePreview ? "CRUMBLE_PREVIEW" : "IDLE");
		int fps = mc.getFps();

		int x = 10;
		int y = 108;
		int w = 235;
		int h = 64;
		graphics.fill(x, y, x + w, y + h, 0xA010141C);
		graphics.outline(x, y, w, h, 0xFFE86A58);

		graphics.text(mc.font, "Playticle Shatter Debug", x + 6, y + 6, 0xFFFFAE96);
		graphics.text(mc.font, String.format("Fragments: %d / %d", active, budget), x + 6, y + 20, 0xFFFFFFFF);
		graphics.text(mc.font, String.format("Phase: %s   FPS: %d", phaseLabel, fps), x + 6, y + 34, 0xFF9BF0A8);
		graphics.text(mc.font, String.format("Mode: %s  3D=%s", sc.mode.name(), sc.cube3D), x + 6, y + 48, 0xFFCBD5E1);
	}

	public static void clear() {
		loopActive = false;
		nextTriggerTick = -1L;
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
