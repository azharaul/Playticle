package com.playticle.morph;

import com.playticle.config.PlayticleConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages block-disguise stealth ({@code BLOCK_MIMIC} / {@code BLOCK_SKIN}),
 * progressive mob suspicion ({@code ?} curious -> {@code !} spotted),
 * and camouflage grid-snap alignment.
 */
public final class BlockStealthManager {
	public static final float SUSPICION_INVESTIGATE = 0.35f;
	public static final float SUSPICION_SPOTTED = 0.85f;
	private static final double MOVE_EPSILON_SQ = 0.0004;
	private static final double SUSPICION_RANGE = 20.0;
	private static final float SUSPICION_GAIN_MOVING = 0.14f;
	private static final float SUSPICION_DECAY_STILL = 0.055f;
	private static final int ATTACK_REVEAL_TICKS = 100;

	private static final Map<UUID, PlayerStealthData> PLAYER_DATA = new ConcurrentHashMap<>();

	private static final class PlayerStealthData {
		Vec3 lastPos = Vec3.ZERO;
		boolean movingThisTick = false;
		int stillTicks = 0;
		boolean autoSnapped = false;
		boolean manualSnapRequested = false;
		final Map<UUID, Float> mobSuspicion = new ConcurrentHashMap<>();
		int topSuspiciousMobId = -1;
		float topSuspicion = 0.0f;
	}

	private BlockStealthManager() {}

	public static boolean isMorphedAsBlock(Player player) {
		if (player == null) {
			return false;
		}
		MorphState state = MorphAttachments.get(player);
		if (state == null || !state.isMorphed()) {
			return false;
		}
		Identifier formId = state.formId().orElse(null);
		if (formId == null) {
			return false;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		return form != null && (form.type() == MorphForm.FormType.BLOCK_MIMIC
				|| form.type() == MorphForm.FormType.BLOCK_SKIN);
	}

	public static boolean isHiddenFromMob(Mob mob, Player player) {
		if (!PlayticleConfig.get().blockStealthEnabled || !isMorphedAsBlock(player)) {
			return false;
		}
		if (wasRecentlyAttackedBy(mob, player)) {
			return false;
		}
		PlayerStealthData data = PLAYER_DATA.get(player.getUUID());
		if (data == null) {
			return true;
		}
		float suspicion = data.mobSuspicion.getOrDefault(mob.getUUID(), 0.0f);
		return suspicion < SUSPICION_SPOTTED;
	}

	private static boolean wasRecentlyAttackedBy(Mob mob, Player player) {
		return mob.getLastHurtByMob() == player
				&& (mob.tickCount - mob.getLastHurtByMobTimestamp()) < ATTACK_REVEAL_TICKS;
	}

	public static void tickPlayer(ServerPlayer player) {
		PlayticleConfig cfg = PlayticleConfig.get();
		PlayerStealthData data = PLAYER_DATA.computeIfAbsent(player.getUUID(), id -> {
			PlayerStealthData d = new PlayerStealthData();
			d.lastPos = player.position();
			return d;
		});

		boolean isBlock = cfg.blockStealthEnabled && isMorphedAsBlock(player);
		Vec3 now = player.position();
		double movedSq = now.distanceToSqr(data.lastPos);
		data.lastPos = now;

		if (!isBlock) {
			data.movingThisTick = false;
			data.stillTicks = 0;
			data.autoSnapped = false;
			data.manualSnapRequested = false;
			data.mobSuspicion.clear();
			data.topSuspiciousMobId = -1;
			data.topSuspicion = 0.0f;
			return;
		}

		data.movingThisTick = movedSq > MOVE_EPSILON_SQ || player.isSprinting();
		if (data.movingThisTick) {
			data.stillTicks = 0;
			data.autoSnapped = false;
		} else {
			data.stillTicks = Math.min(data.stillTicks + 1, 600);
			boolean shouldAutoSnap = cfg.blockGridSnapEnabled && !data.autoSnapped
					&& data.stillTicks >= Math.max(4, cfg.solidifyAfterTicks);
			if (shouldAutoSnap || data.manualSnapRequested) {
				data.manualSnapRequested = false;
				if (snapPlayerToBlockCenter(player)) {
					data.autoSnapped = true;
					data.lastPos = player.position();
				}
			}
		}

		if (player.level() instanceof ServerLevel level) {
			refreshTopSuspiciousMob(level, data);
		}
	}

	public static void toggleGridSnap(ServerPlayer player) {
		if (!isMorphedAsBlock(player)) {
			player.sendOverlayMessage(Component.literal("Grid-Snap works while morphed as a Block"));
			return;
		}
		PlayerStealthData data = PLAYER_DATA.get(player.getUUID());
		if (snapPlayerToBlockCenter(player)) {
			if (data != null) {
				data.autoSnapped = true;
				data.lastPos = player.position();
			}
			player.level().playSound(null, player.blockPosition(),
					SoundEvents.STONE_PLACE, SoundSource.PLAYERS, 0.35f, 1.25f);
			player.sendOverlayMessage(Component.literal("Camouflage aligned to block grid"));
		} else {
			player.sendOverlayMessage(Component.literal("Not enough space to snap to block center"));
		}
	}

	public static boolean snapPlayerToBlockCenter(ServerPlayer player) {
		if (player.isPassenger()) {
			return false;
		}
		Vec3 pos = player.position();
		double targetX = Math.floor(pos.x) + 0.5;
		double targetZ = Math.floor(pos.z) + 0.5;
		double dx = targetX - pos.x;
		double dz = targetZ - pos.z;
		if (dx * dx + dz * dz < 1.0E-4) {
			return true;
		}
		Vec3 target = new Vec3(targetX, pos.y, targetZ);
		AABB box = player.getDimensions(player.getPose()).makeBoundingBox(target).deflate(1.0E-4);
		if (!player.level().noBlockCollision(player, box)) {
			return false;
		}
		player.teleportTo(targetX, pos.y, targetZ);
		return true;
	}

	public static void tickMobSuspicion(Mob mob) {
		if (!(mob.level() instanceof ServerLevel level)) {
			return;
		}
		if ((mob.tickCount & 3) != 0 || mob.isNoAi()) {
			return;
		}
		PlayticleConfig cfg = PlayticleConfig.get();
		if (!cfg.blockStealthEnabled) {
			return;
		}

		for (ServerPlayer player : level.players()) {
			if (player.isSpectator() || !player.isAlive() || !isMorphedAsBlock(player)) {
				continue;
			}
			PlayerStealthData data = PLAYER_DATA.get(player.getUUID());
			if (data == null) {
				continue;
			}

			double distSq = mob.distanceToSqr(player);
			if (distSq > SUSPICION_RANGE * SUSPICION_RANGE) {
				decaySuspicion(data, mob.getUUID(), SUSPICION_DECAY_STILL * 1.5f);
				if (mob.getTarget() == player && data.mobSuspicion.getOrDefault(mob.getUUID(), 0.0f) < SUSPICION_INVESTIGATE) {
					mob.setTarget(null);
				}
				continue;
			}

			if (wasRecentlyAttackedBy(mob, player) || (distSq < 1.15 && data.movingThisTick)) {
				float prev = data.mobSuspicion.getOrDefault(mob.getUUID(), 0.0f);
				data.mobSuspicion.put(mob.getUUID(), 1.0f);
				if (prev < SUSPICION_SPOTTED) {
					playAlertCue(level, mob);
				}
				mob.setTarget(player);
				continue;
			}

			boolean canSee = mob.hasLineOfSight(player) && isWithinMobFov(mob, player);
			float current = data.mobSuspicion.getOrDefault(mob.getUUID(), 0.0f);

			if (canSee && data.movingThisTick) {
				float distFactor = (float) Math.max(0.45, 1.0 - Math.sqrt(distSq) / (SUSPICION_RANGE * 1.25));
				float next = Math.min(1.0f, current + SUSPICION_GAIN_MOVING * distFactor);
				data.mobSuspicion.put(mob.getUUID(), next);

				if (next >= SUSPICION_INVESTIGATE && next < SUSPICION_SPOTTED) {
					mob.getLookControl().setLookAt(player.getX(), player.getEyeY(), player.getZ(), 32.0f, 32.0f);
					mob.getNavigation().moveTo(player.getX(), player.getY(), player.getZ(), 0.85);
					if (current < SUSPICION_INVESTIGATE) {
						level.sendParticles(ParticleTypes.NOTE,
								mob.getX(), mob.getEyeY() + 0.55, mob.getZ(),
								1, 0.0, 0.0, 0.0, 0.2);
						level.playSound(null, mob.blockPosition(),
								SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.HOSTILE, 0.28f, 0.55f);
					}
				} else if (next >= SUSPICION_SPOTTED) {
					if (current < SUSPICION_SPOTTED) {
						playAlertCue(level, mob);
					}
					mob.setTarget(player);
				}
			} else {
				float decay = (data.stillTicks > 30) ? SUSPICION_DECAY_STILL * 1.4f : SUSPICION_DECAY_STILL;
				decaySuspicion(data, mob.getUUID(), decay);
				float after = data.mobSuspicion.getOrDefault(mob.getUUID(), 0.0f);
				if (mob.getTarget() == player && after < SUSPICION_INVESTIGATE) {
					mob.setTarget(null);
				}
			}
		}
	}

	private static void playAlertCue(ServerLevel level, Mob mob) {
		level.sendParticles(ParticleTypes.ANGRY_VILLAGER,
				mob.getX(), mob.getEyeY() + 0.55, mob.getZ(),
				2, 0.1, 0.1, 0.1, 0.0);
		level.playSound(null, mob.blockPosition(),
				SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.HOSTILE, 0.45f, 1.45f);
	}

	private static boolean isWithinMobFov(Mob mob, Player player) {
		Vec3 toPlayer = player.position().subtract(mob.position());
		if (toPlayer.lengthSqr() < 1.0E-5) {
			return true;
		}
		Vec3 look = mob.getLookAngle().normalize();
		return look.dot(toPlayer.normalize()) > 0.15;
	}

	private static void decaySuspicion(PlayerStealthData data, UUID mobId, float amount) {
		Float cur = data.mobSuspicion.get(mobId);
		if (cur == null) {
			return;
		}
		float next = cur - amount;
		if (next <= 0.0f) {
			data.mobSuspicion.remove(mobId);
		} else {
			data.mobSuspicion.put(mobId, next);
		}
	}

	private static void refreshTopSuspiciousMob(ServerLevel level, PlayerStealthData data) {
		float max = 0.0f;
		int mobEntityId = -1;
		Iterator<Map.Entry<UUID, Float>> it = data.mobSuspicion.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Float> e = it.next();
			if (e.getValue() <= 0.0f) {
				it.remove();
				continue;
			}
			if (e.getValue() > max) {
				var entity = level.getEntity(e.getKey());
				if (entity instanceof Mob m && m.isAlive()) {
					max = e.getValue();
					mobEntityId = m.getId();
				} else {
					it.remove();
				}
			}
		}
		data.topSuspicion = max;
		data.topSuspiciousMobId = mobEntityId;
	}

	public static float getMaxSuspicion(UUID uuid) {
		PlayerStealthData data = PLAYER_DATA.get(uuid);
		return data == null ? 0.0f : data.topSuspicion;
	}

	public static int getTopSuspiciousMobId(UUID uuid) {
		PlayerStealthData data = PLAYER_DATA.get(uuid);
		return data == null ? -1 : data.topSuspiciousMobId;
	}

	public static boolean isGridSnapped(UUID uuid) {
		PlayerStealthData data = PLAYER_DATA.get(uuid);
		return data != null && data.autoSnapped;
	}

	public static void clearPlayer(UUID uuid) {
		PLAYER_DATA.remove(uuid);
	}
}
