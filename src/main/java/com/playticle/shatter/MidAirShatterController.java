package com.playticle.shatter;

import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphAttachments;
import com.playticle.morph.MorphState;
import com.playticle.shatter.config.ShatterConfig;
import com.playticle.shatter.net.MidAirDispersePayload;
import com.playticle.shatter.net.ShatterNetworking;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Triggers full mid-air voxel dispersion when a player falls for an extended period,
 * followed by a radial explosion on impact and eventual reformation.
 */
public final class MidAirShatterController {
	private static final Map<UUID, FallState> STATES = new ConcurrentHashMap<>();

	private static final class FallState {
		int fallingTicks = 0;
		boolean dispersedInAir = false;
		int reformCountdown = -1;
		double peakFallDistance = 0.0;
	}

	private MidAirShatterController() {}

	public static void tickPlayer(ServerPlayer player) {
		ShatterConfig sc = PlayticleConfig.get().shatter;
		if (sc == null || !sc.enabled || !sc.midAirDisperse) {
			STATES.remove(player.getUUID());
			return;
		}
		if (player.isSpectator()
				|| player.getAbilities().mayfly
				|| player.getAbilities().flying
				|| player.isFallFlying()
				|| player.isInWater()
				|| player.isInLava()
				|| player.onClimbable()
				|| player.isPassenger()) {
			FallState prev = STATES.remove(player.getUUID());
			if (prev != null && prev.dispersedInAir) {
				broadcast(player, MidAirDispersePayload.Phase.REFORM_COMPLETE, (float) prev.peakFallDistance);
			}
			return;
		}

		FallState st = STATES.computeIfAbsent(player.getUUID(), id -> new FallState());

		if (st.reformCountdown > 0) {
			st.reformCountdown--;
			if (st.reformCountdown == 0) {
				broadcast(player, MidAirDispersePayload.Phase.REFORM_COMPLETE, (float) st.peakFallDistance);
				st.dispersedInAir = false;
				st.fallingTicks = 0;
				st.peakFallDistance = 0.0;
				st.reformCountdown = -1;
			}
			return;
		}

		Vec3 vel = player.getDeltaMovement();
		boolean isFalling = !player.onGround() && vel.y < -0.35;

		if (isFalling) {
			st.fallingTicks++;
			st.peakFallDistance = Math.max(st.peakFallDistance, player.fallDistance);

			double airThresholdDist = Math.max(9.0, sc.crumbleStartFallDistance);
			int triggerTicks = Math.max(18, sc.midAirDisperseTicks);
			if (!st.dispersedInAir && vel.y < -0.55
					&& (player.fallDistance >= airThresholdDist || (st.fallingTicks >= triggerTicks && player.fallDistance >= 7.5))) {
				st.dispersedInAir = true;
				broadcast(player, MidAirDispersePayload.Phase.DISPERSE_AIR, (float) st.peakFallDistance);
				if (sc.sounds) {
					player.level().playSound(null, player.blockPosition(),
							SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS, 0.70f, 1.30f);
					player.level().playSound(null, player.blockPosition(),
							SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.45f, 1.45f);
				}
			}
		} else if (player.onGround()) {
			if (st.dispersedInAir) {
				long now = player.level().getGameTime();
				ShatterServerTracker.suppressNextLandingBreak(player.getUUID(), now + Math.max(10, sc.cooldownTicks));
				broadcast(player, MidAirDispersePayload.Phase.IMPACT_BURST, (float) Math.max(st.peakFallDistance, sc.breakFallDistance));
				if (sc.sounds) {
					player.level().playSound(null, player.blockPosition(),
							SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.45f, 1.35f);
				}
				st.reformCountdown = Math.max(8, sc.lingerTicks + sc.effectiveGatherTicks() + sc.reformTicks);
			} else {
				st.fallingTicks = 0;
				st.peakFallDistance = 0.0;
			}
		}
	}

	private static void broadcast(ServerPlayer player, MidAirDispersePayload.Phase phase, float fallDist) {
		Vec3 pos = player.position();
		Vec3 vel = player.getDeltaMovement();
		MorphState ms = MorphAttachments.get(player);
		long now = player.level().getGameTime();
		long seed = player.getRandom().nextLong() ^ (now * 0x9E3779B97F4A7C15L);

		MidAirDispersePayload payload = new MidAirDispersePayload(
				player.getUUID(),
				player.getId(),
				phase,
				pos.x, pos.y, pos.z,
				vel.x, vel.y, vel.z,
				player.yBodyRot,
				fallDist,
				seed,
				ms.formId(),
				ms.variantParam()
		);
		if (ServerPlayNetworking.canSend(player, MidAirDispersePayload.TYPE)) {
			ServerPlayNetworking.send(player, payload);
		}
		for (ServerPlayer tracker : PlayerLookup.tracking(player)) {
			if (!tracker.getUUID().equals(player.getUUID()) && ServerPlayNetworking.canSend(tracker, MidAirDispersePayload.TYPE)) {
				ServerPlayNetworking.send(tracker, payload);
			}
		}
	}

	public static boolean isDispersed(UUID uuid) {
		FallState st = STATES.get(uuid);
		return st != null && st.dispersedInAir;
	}

	public static void clearPlayer(UUID uuid) {
		STATES.remove(uuid);
	}
}
