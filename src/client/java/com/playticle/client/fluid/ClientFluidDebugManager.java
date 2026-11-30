package com.playticle.client.fluid;

import com.mojang.authlib.GameProfile;
import com.playticle.PlayticleMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.net.DebugFluidPayload;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/**
 * Live Fluid Morph tuning preview triggered by {@code /playticle debug fluid [from] [to]}.
 * Loops the fluid transition simultaneously on the local player and a stationary client-side dummy,
 * hot-reloads {@code config/playticle.json} on change, and draws a live HUD telemetry overlay.
 */
public final class ClientFluidDebugManager {
	private static final UUID DUMMY_UUID = UUID.nameUUIDFromBytes("playticle:fluid_debug_dummy".getBytes());
	private static final int DUMMY_ENTITY_ID = -910001;
	private static final int HOLD_TICKS = 10;

	private static boolean active = false;
	private static @Nullable Identifier formA = null; // null = human
	private static @Nullable Identifier formB = MorphFormRegistry.SKIN_BLOCK_ID;
	private static boolean forwardDirection = true;
	private static long cycleStartTick = -1L;
	private static long lastConfigPollMs = 0L;
	private static long lastConfigModifiedMs = -1L;
	private static @Nullable DebugDummyPlayer dummyEntity = null;

	private static FluidSpringSolver.FluidFrame lastFrame = FluidSpringSolver.FluidFrame.REST;
	private static float lastElapsed = 0.0f;

	private ClientFluidDebugManager() {}

	public static void handlePayload(DebugFluidPayload payload, Minecraft mc) {
		if (payload.stop()) {
			stop(mc);
			return;
		}
		if (active && payload.fromForm().isEmpty() && payload.toForm().isEmpty()) {
			stop(mc);
			return;
		}
		formA = payload.fromForm().orElse(null);
		formB = payload.toForm().orElse(MorphFormRegistry.SKIN_BLOCK_ID);
		if (java.util.Objects.equals(formA, formB)) {
			formA = null;
		}
		start(mc);
	}

	private static void start(Minecraft mc) {
		active = true;
		forwardDirection = true;
		cycleStartTick = -1L;
		if (mc.options.getCameraType() == CameraType.FIRST_PERSON) {
			mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
		}
		spawnDummy(mc);
		if (mc.player != null) {
			mc.player.sendSystemMessage(Component.literal("Playticle fluid debug ON (edit config/playticle.json live; run '/playticle debug fluid stop' to exit)"));
		}
	}

	public static void stop(Minecraft mc) {
		if (!active && dummyEntity == null) {
			return;
		}
		active = false;
		despawnDummy(mc.level);
		if (mc.player != null) {
			ClientMorphTracker.setClientState(mc.player.getUUID(), MorphState.HUMAN, -1L);
			mc.player.refreshDimensions();
			mc.player.sendSystemMessage(Component.literal("Playticle fluid debug OFF"));
		}
		ClientMorphTracker.removePlayer(DUMMY_UUID);
		lastFrame = FluidSpringSolver.FluidFrame.REST;
	}

	public static boolean isActive() {
		return active;
	}

	public static void tick(Minecraft mc) {
		if (!active) {
			return;
		}
		ClientLevel level = mc.level;
		LocalPlayer player = mc.player;
		if (level == null || player == null) {
			active = false;
			dummyEntity = null;
			return;
		}

		pollHotReloadConfig();

		if (dummyEntity == null || dummyEntity.isRemoved() || dummyEntity.level() != level) {
			spawnDummy(mc);
		} else {
			dummyEntity.tickCount++;
		}

		PlayticleConfig cfg = PlayticleConfig.get();
		int dur = Math.max(4, cfg.transitionTicks);
		int cyclePeriod = dur + HOLD_TICKS;
		long now = level.getGameTime();

		if (cycleStartTick < 0L || now - cycleStartTick >= cyclePeriod) {
			if (cycleStartTick >= 0L) {
				forwardDirection = !forwardDirection;
			}
			cycleStartTick = now;

			Optional<Identifier> from = Optional.ofNullable(forwardDirection ? formA : formB);
			Optional<Identifier> to = Optional.ofNullable(forwardDirection ? formB : formA);
			MorphState previewState = new MorphState(
					to, from, Optional.empty(), Optional.empty(),
					now, dur, cfg.swapFraction, true
			);
			ClientMorphTracker.setClientState(player.getUUID(), previewState, now);
			ClientMorphTracker.setClientState(DUMMY_UUID, previewState, now);
		}
	}

	public static void extractHudOverlay(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!active) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			return;
		}
		PlayticleConfig cfg = PlayticleConfig.get();
		float partial = deltaTracker.getGameTimeDeltaPartialTick(true);
		float elapsed = cycleStartTick >= 0L ? (mc.level.getGameTime() - cycleStartTick) + partial : 0.0f;
		FluidSpringSolver.FluidFrame frame = FluidSpringSolver.evaluateTransition(elapsed, FluidSpringSolver.FluidParams.fromConfig(cfg));
		lastFrame = frame;
		lastElapsed = elapsed;

		int x = 10;
		int y = 10;
		int w = 235;
		int h = 92;
		graphics.fill(x, y, x + w, y + h, 0xA010141C);
		graphics.outline(x, y, w, h, 0xFF4BA3FF);

		graphics.text(mc.font, "Fluid Morph Debug [" + (forwardDirection ? "A -> B" : "B -> A") + "]", x + 6, y + 5, 0xFF7AD7FF);
		graphics.text(mc.font, String.format("Phase: %s (t=%.1f/%d)", frame.phaseName(), Math.min(elapsed, (float) cfg.transitionTicks), cfg.transitionTicks), x + 6, y + 18, 0xFFFFFFFF);
		graphics.text(mc.font, String.format("s=%.3f  blob=%.3f  A=%.3f", frame.scaleY(), frame.blob(), frame.wobbleAmp()), x + 6, y + 31, 0xFF9BF0A8);
		graphics.text(mc.font, String.format("alphaOld=%.2f  alphaNew=%.2f  tint=%.2f", frame.oldAlpha(), frame.newAlpha(), frame.tintFactor()), x + 6, y + 44, 0xFFFFDF8E);
		graphics.text(mc.font, String.format("freq=%.2fHz  damp=%.2f  overshoot=%.2f", cfg.springFrequencyHz, cfg.dampingRatio, cfg.overshoot), x + 6, y + 58, 0xFFCBD5E1);
		graphics.text(mc.font, String.format("tess=%dx%d  squash=%.2f  wob=%.2f", cfg.tessellation, cfg.tessellation, cfg.squashiness, cfg.wobbleAmplitude), x + 6, y + 71, 0xFFCBD5E1);
	}

	private static void pollHotReloadConfig() {
		long nowMs = System.currentTimeMillis();
		if (nowMs - lastConfigPollMs < 400L) {
			return;
		}
		lastConfigPollMs = nowMs;
		try {
			Path cfgPath = PlayticleConfig.configPath();
			if (Files.isRegularFile(cfgPath)) {
				long modified = Files.getLastModifiedTime(cfgPath).toMillis();
				if (lastConfigModifiedMs >= 0L && modified != lastConfigModifiedMs) {
					PlayticleConfig.load();
					PlayticleMod.LOGGER.info("Hot-reloaded playticle.json for fluid debug");
				}
				lastConfigModifiedMs = modified;
			}
		} catch (Exception ignored) {
		}
	}

	private static void spawnDummy(Minecraft mc) {
		ClientLevel level = mc.level;
		LocalPlayer player = mc.player;
		if (level == null || player == null) {
			return;
		}
		despawnDummy(level);
		GameProfile dummyProfile = new GameProfile(DUMMY_UUID, "FluidDummy");
		DebugDummyPlayer dummy = new DebugDummyPlayer(level, dummyProfile, player);
		dummy.setId(DUMMY_ENTITY_ID);

		Vec3 look = player.getLookAngle();
		Vec3 horiz = new Vec3(look.x, 0.0, look.z);
		if (horiz.lengthSqr() < 0.01) {
			horiz = new Vec3(0.0, 0.0, 1.0);
		} else {
			horiz = horiz.normalize();
		}
		Vec3 spawnPos = player.position().add(horiz.scale(2.6));
		float facePlayerYaw = (float) (Math.toDegrees(Math.atan2(-horiz.x, horiz.z)) + 180.0);
		dummy.setPos(spawnPos.x, player.getY(), spawnPos.z);
		dummy.setYRot(facePlayerYaw);
		dummy.yBodyRot = facePlayerYaw;
		dummy.yBodyRotO = facePlayerYaw;
		dummy.yHeadRot = facePlayerYaw;
		dummy.yHeadRotO = facePlayerYaw;
		dummy.xo = spawnPos.x;
		dummy.yo = player.getY();
		dummy.zo = spawnPos.z;

		level.addEntity(dummy);
		dummyEntity = dummy;
	}

	private static void despawnDummy(@Nullable ClientLevel level) {
		if (level != null && dummyEntity != null) {
			level.removeEntity(DUMMY_ENTITY_ID, Entity.RemovalReason.DISCARDED);
		}
		dummyEntity = null;
	}

	private static final class DebugDummyPlayer extends RemotePlayer {
		private final LocalPlayer source;

		DebugDummyPlayer(ClientLevel level, GameProfile profile, LocalPlayer source) {
			super(level, profile);
			this.source = source;
		}

		@Override
		public PlayerSkin getSkin() {
			return source.getSkin();
		}

		@Override
		public boolean isModelPartShown(PlayerModelPart part) {
			return source.isModelPartShown(part);
		}
	}
}
