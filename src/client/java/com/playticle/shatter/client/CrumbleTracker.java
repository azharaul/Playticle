package com.playticle.shatter.client;

import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.client.particle.ShatterParticleManager;
import com.playticle.shatter.config.ShatterConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Purely client-side Stage 1 Crumble tracker.
 * Uses actual {@code fallDistance} for the local player when available and {@code peakY - currentY}
 * since last non-falling state for all rendered players.
 */
public final class CrumbleTracker {
	private static final class TrackEntry {
		boolean initialized;
		double peakY;
		double lastX;
		double lastY;
		double lastZ;
	}

	private static final Map<UUID, TrackEntry> TRACKED = new ConcurrentHashMap<>();
	private static long debugPreviewUntilTick = -1L;

	private CrumbleTracker() {}

	public static void startPreview(ClientLevel level, int durationTicks) {
		debugPreviewUntilTick = level.getGameTime() + Math.max(1, durationTicks);
	}

	public static boolean isPreviewActive(ClientLevel level) {
		return debugPreviewUntilTick >= 0L && level.getGameTime() < debugPreviewUntilTick;
	}

	public static void tick(Minecraft mc, ClientLevel level) {
		ShatterConfig sc = PlayticleConfig.get().shatter;
		boolean reduced = sc.reducedMotion || PlayticleConfig.get().reducedMotion;
		if (!sc.enabled || reduced) {
			return;
		}
		boolean crumbleEnabled = (sc.mode == ShatterConfig.Mode.CRUMBLE_AND_BREAK);
		long now = level.getGameTime();
		boolean previewLocal = debugPreviewUntilTick >= 0L && now < debugPreviewUntilTick;
		if (!previewLocal) {
			debugPreviewUntilTick = -1L;
		}

		for (Player player : level.players()) {
			if (!crumbleEnabled && !(previewLocal && player == mc.player)) {
				TRACKED.remove(player.getUUID());
				continue;
			}
			TrackEntry entry = TRACKED.computeIfAbsent(player.getUUID(), k -> new TrackEntry());
			double px = player.getX();
			double py = player.getY();
			double pz = player.getZ();

			if (!entry.initialized) {
				entry.initialized = true;
				entry.peakY = py;
				entry.lastX = px;
				entry.lastY = py;
				entry.lastZ = pz;
				continue;
			}

			double vx = px - entry.lastX;
			double vy = py - entry.lastY;
			double vz = pz - entry.lastZ;
			entry.lastX = px;
			entry.lastY = py;
			entry.lastZ = pz;

			if (previewLocal && player == mc.player) {
				long seed = now * 0x9E3779B97F4A7C15L ^ player.getUUID().getLeastSignificantBits();
				ShatterParticleManager.spawnCrumbleTick(
						mc, player, sc.crumbleStartFallDistance + 6.0f,
						vx, vy - 0.15, vz, seed
				);
				continue;
			}
			if (sc.midAirDisperse) {
				continue;
			}

			boolean exempt = player.isSpectator()
					|| player.onGround()
					|| player.isInWater()
					|| player.isInLava()
					|| player.onClimbable()
					|| player.isFallFlying()
					|| player.isPassenger()
					|| player.getAbilities().flying
					|| player.getInBlockState().is(Blocks.COBWEB)
					|| ShatterStateManager.hasActiveShatter(player.getUUID());

			if (exempt) {
				entry.peakY = py;
				continue;
			}

			if (py > entry.peakY || vy > 0.08) {
				entry.peakY = py;
			}

			float estFall = (float) Math.max(0.0, entry.peakY - py);
			if (player == mc.player && player.fallDistance > 0.05) {
				estFall = (float) player.fallDistance;
			}

			// Actively descending beyond crumbleStartFallDistance
			if (estFall > sc.crumbleStartFallDistance && vy < -0.04) {
				long seed = now * 0x9E3779B97F4A7C15L ^ player.getUUID().getLeastSignificantBits();
				ShatterParticleManager.spawnCrumbleTick(mc, player, estFall, vx, vy, vz, seed);
			}
		}

		if (now % 40L == 0L && !TRACKED.isEmpty()) {
			TRACKED.keySet().removeIf(uuid -> level.getPlayerByUUID(uuid) == null);
		}
	}

	public static void removePlayer(UUID uuid) {
		TRACKED.remove(uuid);
	}

	public static void clear() {
		TRACKED.clear();
		debugPreviewUntilTick = -1L;
	}
}
