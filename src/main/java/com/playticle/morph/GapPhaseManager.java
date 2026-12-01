package com.playticle.morph;

import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChainBlock;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Allows players to squeeze through gap-bearing blocks (doors, trapdoors, fences, iron bars,
 * glass panes, chains, slabs, scaffolding, and {@code playticle:phaseable_gaps}) while sneaking,
 * with grace-exit safety to avoid getting stuck inside blocks and optional slipstream dash.
 */
public final class GapPhaseManager {
	public static final TagKey<Block> PHASEABLE_GAPS =
			TagKey.create(Registries.BLOCK, PlayticleMod.id("phaseable_gaps"));

	private static final float MIN_ENTER_ENERGY = 0.05f;
	private static final float DASH_ENERGY_COST = 0.24f;
	private static final Map<UUID, PhaseState> STATES = new ConcurrentHashMap<>();

	// Client-mirrored status so LocalPlayer prediction agrees with ServerPlayer without rubber-banding
	private static volatile boolean clientPhasing = false;
	private static volatile float clientEnergy = 1.0f;

	private static final class PhaseState {
		boolean active = false;
		float energy = 1.0f;
		int soundCooldown = 0;
		int dashCooldown = 0;
	}

	private GapPhaseManager() {}

	public static boolean isGapBlock(BlockState state) {
		if (state == null || state.isAir()) {
			return false;
		}
		if (state.is(PHASEABLE_GAPS)) {
			return true;
		}
		Block b = state.getBlock();
		return b instanceof DoorBlock
				|| b instanceof TrapDoorBlock
				|| b instanceof CrossCollisionBlock
				|| b instanceof FenceGateBlock
				|| b instanceof SlabBlock
				|| b instanceof ChainBlock
				|| b instanceof ScaffoldingBlock;
	}

	public static boolean canPhaseThrough(Player player, BlockState state, BlockPos pos) {
		PlayticleConfig cfg = PlayticleConfig.get();
		if (player == null || !cfg.gapPhaseEnabled || !isGapBlock(state)) {
			return false;
		}

		// Do not phase through the floor directly beneath feet unless looking sharply downward
		if (pos.getY() + 1.0 <= player.getY() + 0.05 && !(player.isShiftKeyDown() && player.getXRot() >= 60.0f)) {
			return false;
		}

		// Grace-exit: if the player is already intersecting this gap block, always allow exiting cleanly
		if (isPlayerIntersectingBlock(player, pos)) {
			return true;
		}

		if (!player.isShiftKeyDown()) {
			return false;
		}

		if (cfg.gapPhaseUnlimited) {
			return true;
		}
		return getEnergyForSide(player) > MIN_ENTER_ENERGY;
	}

	private static boolean isPlayerIntersectingBlock(Player player, BlockPos pos) {
		AABB box = player.getBoundingBox().deflate(0.02);
		return box.intersects(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0);
	}

	private static float getEnergyForSide(Player player) {
		if (player.level().isClientSide()) {
			return clientEnergy;
		}
		PhaseState st = STATES.get(player.getUUID());
		return st == null ? 1.0f : st.energy;
	}

	public static void tickPlayer(ServerPlayer player) {
		PlayticleConfig cfg = PlayticleConfig.get();
		PhaseState st = STATES.computeIfAbsent(player.getUUID(), id -> new PhaseState());
		if (st.soundCooldown > 0) st.soundCooldown--;
		if (st.dashCooldown > 0) st.dashCooldown--;

		if (!cfg.gapPhaseEnabled) {
			st.active = false;
			st.energy = 1.0f;
			return;
		}

		boolean insideGap = isInsideAnyGapBlock(player);
		boolean nearGap = insideGap || (player.isShiftKeyDown() && isNearGapBlock(player));
		boolean hasEnergy = cfg.gapPhaseUnlimited || st.energy > MIN_ENTER_ENERGY;

		if ((insideGap || (nearGap && hasEnergy && player.isShiftKeyDown()))) {
			st.active = true;
			if (!cfg.gapPhaseUnlimited) {
				st.energy = Math.max(0.0f, st.energy - cfg.gapPhaseDrainPerTick);
			} else {
				st.energy = 1.0f;
			}
			if (player.level() instanceof ServerLevel level) {
				if ((player.tickCount & 1) == 0) {
					level.sendParticles(ParticleTypes.CLOUD,
							player.getX(), player.getY() + player.getBbHeight() * 0.45, player.getZ(),
							2, 0.16, 0.25, 0.16, 0.01);
				}
				if (st.soundCooldown <= 0 && insideGap) {
					level.playSound(null, player.blockPosition(),
							SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.2f, 1.85f);
					st.soundCooldown = 14;
				}
			}
			// Slipstream dash automatically triggers when sprinting into a gap while sneaking
			if (player.isSprinting() && st.dashCooldown <= 0 && (cfg.gapPhaseUnlimited || st.energy >= DASH_ENERGY_COST)) {
				performSlipstreamDash(player, st, cfg);
			}
		} else {
			st.active = false;
			st.energy = Math.min(1.0f, st.energy + cfg.gapPhaseRegenPerTick);
		}
	}

	public static boolean triggerSlipstreamDash(ServerPlayer player) {
		PlayticleConfig cfg = PlayticleConfig.get();
		if (!cfg.gapPhaseEnabled || !isNearGapBlock(player)) {
			return false;
		}
		PhaseState st = STATES.computeIfAbsent(player.getUUID(), id -> new PhaseState());
		if (st.dashCooldown > 0 || (!cfg.gapPhaseUnlimited && st.energy < DASH_ENERGY_COST)) {
			return false;
		}
		performSlipstreamDash(player, st, cfg);
		return true;
	}

	private static void performSlipstreamDash(ServerPlayer player, PhaseState st, PlayticleConfig cfg) {
		Vec3 look = player.getLookAngle();
		Vec3 horiz = new Vec3(look.x, 0.0, look.z);
		if (horiz.lengthSqr() < 1.0E-4) {
			return;
		}
		horiz = horiz.normalize().scale(0.68);
		Vec3 cur = player.getDeltaMovement();
		player.setDeltaMovement(horiz.x, Math.max(cur.y, 0.04), horiz.z);
		player.connection.send(new ClientboundSetEntityMotionPacket(player));
		st.dashCooldown = 18;
		if (!cfg.gapPhaseUnlimited) {
			st.energy = Math.max(0.0f, st.energy - DASH_ENERGY_COST);
		}
		if (player.level() instanceof ServerLevel level) {
			level.playSound(null, player.blockPosition(),
					SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.45f, 1.6f);
			level.sendParticles(ParticleTypes.CLOUD,
					player.getX(), player.getY() + 0.5, player.getZ(),
					8, 0.25, 0.25, 0.25, 0.04);
		}
	}

	public static boolean isInsideAnyGapBlock(Player player) {
		AABB box = player.getBoundingBox().deflate(0.03);
		int minX = (int) Math.floor(box.minX);
		int minY = (int) Math.floor(box.minY);
		int minZ = (int) Math.floor(box.minZ);
		int maxX = (int) Math.floor(box.maxX);
		int maxY = (int) Math.floor(box.maxY);
		int maxZ = (int) Math.floor(box.maxZ);
		for (int x = minX; x <= maxX; x++) {
			for (int y = minY; y <= maxY; y++) {
				for (int z = minZ; z <= maxZ; z++) {
					BlockPos pos = new BlockPos(x, y, z);
					if (isGapBlock(player.level().getBlockState(pos))) {
						return true;
					}
				}
			}
		}
		return false;
	}

	public static boolean isNearGapBlock(Player player) {
		BlockPos center = player.blockPosition();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = 0; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (isGapBlock(player.level().getBlockState(center.offset(dx, dy, dz)))) {
						return true;
					}
				}
			}
		}
		return false;
	}

	public static void updateClientMirror(boolean phasing, float energy) {
		clientPhasing = phasing;
		clientEnergy = energy;
	}

	public static boolean isClientPhasing() {
		return clientPhasing;
	}

	public static boolean isPhasing(UUID uuid) {
		PhaseState st = STATES.get(uuid);
		return st != null && st.active;
	}

	public static float getEnergy(UUID uuid) {
		PhaseState st = STATES.get(uuid);
		return st == null ? 1.0f : st.energy;
	}

	public static void clearPlayer(UUID uuid) {
		STATES.remove(uuid);
	}
}
