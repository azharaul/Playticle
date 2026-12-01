package com.playticle.shatter;

import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.config.ShatterConfig;
import com.playticle.shatter.net.ShatterNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HayBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Authoritative server-side fall impact detector for Stage 2 Break events.
 * Captures fallDistance before reset, enforces exemptions/cooldowns, determines fatal outcome
 * directly from player health/death state after vanilla damage, and broadcasts compact event packets.
 */
public final class ShatterServerTracker {
	public record PendingFall(UUID playerUuid, double fallDistance, long triggerCheckTick) {}

	private static final Map<UUID, Long> COOLDOWN_UNTIL_TICK = new ConcurrentHashMap<>();
	private static final ThreadLocal<PendingFall> PENDING_FALL = new ThreadLocal<>();
	private static boolean loggedVisualOnlyWarning = false;

	private ShatterServerTracker() {}

	public static void registerEvents() {
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
				COOLDOWN_UNTIL_TICK.remove(handler.player.getUUID()));
	}

	public static void suppressNextLandingBreak(UUID uuid, long untilTick) {
		COOLDOWN_UNTIL_TICK.put(uuid, untilTick);
		PENDING_FALL.remove();
	}

	public static void onPreCauseFallDamage(
			ServerPlayer sp,
			double fallDistance,
			float damageModifier,
			DamageSource damageSource
	) {
		PENDING_FALL.remove();
		ShatterConfig sc = PlayticleConfig.get().shatter;
		if (!sc.enabled) {
			return;
		}
		if (!sc.visualOnly && !loggedVisualOnlyWarning) {
			loggedVisualOnlyWarning = true;
			PlayticleMod.LOGGER.warn("Playticle shatter.visualOnly=false is set, leaving extra gameplay hooks unimplemented (damage remains vanilla).");
		}
		if (fallDistance < sc.breakFallDistance) {
			return;
		}
		if (!isEligiblePlayer(sp, sc)) {
			return;
		}
		if (!sc.breakOnCushions && isCushionOrReducedImpact(sp, damageModifier)) {
			return;
		}
		long now = sp.level().getGameTime();
		long until = COOLDOWN_UNTIL_TICK.getOrDefault(sp.getUUID(), 0L);
		if (now < until) {
			return;
		}
		PENDING_FALL.set(new PendingFall(sp.getUUID(), fallDistance, now));
	}

	public static void onPostCauseFallDamage(ServerPlayer sp) {
		PendingFall pending = PENDING_FALL.get();
		PENDING_FALL.remove();
		if (pending == null || !pending.playerUuid().equals(sp.getUUID())) {
			return;
		}
		ShatterConfig sc = PlayticleConfig.get().shatter;
		if (!sc.enabled) {
			return;
		}
		boolean fatal = sp.isDeadOrDying() || sp.getHealth() <= 0.0F;
		if (fatal && sc.onFallDeath == ShatterConfig.OnFallDeath.VANILLA) {
			return;
		}
		long now = sp.level().getGameTime();
		COOLDOWN_UNTIL_TICK.put(sp.getUUID(), now + sc.cooldownTicks);
		long seed = sp.getRandom().nextLong() ^ (now * 0x9E3779B97F4A7C15L);
		ShatterNetworking.broadcastShatter(sp, pending.fallDistance(), seed, fatal);
	}

	/**
	 * Handles cushion landings like PowderSnowBlock that do not invoke Player.causeFallDamage,
	 * when {@code breakOnCushions = true}.
	 */
	public static void onPowderSnowCheckFall(ServerPlayer sp, double fallDistance) {
		ShatterConfig sc = PlayticleConfig.get().shatter;
		if (!sc.enabled || !sc.breakOnCushions || fallDistance < sc.breakFallDistance) {
			return;
		}
		if (!isEligiblePlayer(sp, sc)) {
			return;
		}
		long now = sp.level().getGameTime();
		long until = COOLDOWN_UNTIL_TICK.getOrDefault(sp.getUUID(), 0L);
		if (now < until) {
			return;
		}
		COOLDOWN_UNTIL_TICK.put(sp.getUUID(), now + sc.cooldownTicks);
		long seed = sp.getRandom().nextLong() ^ (now * 0x9E3779B97F4A7C15L);
		ShatterNetworking.broadcastShatter(sp, fallDistance, seed, false);
	}

	private static boolean isEligiblePlayer(ServerPlayer sp, ShatterConfig sc) {
		if (sp.isCreative() || sp.isSpectator() || sp.getAbilities().mayfly) {
			return false;
		}
		if (sp.isInWater() || sp.isInLava() || sp.onClimbable()) {
			return false;
		}
		BlockPos feetPos = sp.blockPosition();
		Level level = sp.level();
		BlockState atFeet = level.getBlockState(feetPos);
		BlockState below = level.getBlockState(feetPos.below());
		if (atFeet.is(Blocks.COBWEB) || atFeet.is(BlockTags.CLIMBABLE) || atFeet.is(Blocks.WATER)
				|| below.is(Blocks.COBWEB) || below.is(BlockTags.CLIMBABLE)) {
			return false;
		}
		return true;
	}

	private static boolean isCushionOrReducedImpact(ServerPlayer sp, float damageModifier) {
		if (damageModifier <= 0.25F) {
			return true;
		}
		Level level = sp.level();
		BlockPos feet = sp.blockPosition();
		return isCushionBlock(level.getBlockState(feet))
				|| isCushionBlock(level.getBlockState(feet.below()))
				|| isCushionBlock(level.getBlockState(sp.getOnPos()));
	}

	private static boolean isCushionBlock(BlockState state) {
		var block = state.getBlock();
		return block instanceof SlimeBlock
				|| block instanceof HayBlock
				|| block instanceof PowderSnowBlock
				|| block instanceof HoneyBlock
				|| block instanceof BedBlock;
	}
}
