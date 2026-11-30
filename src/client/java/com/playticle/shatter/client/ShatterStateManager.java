package com.playticle.shatter.client;

import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.config.ShatterConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks active Shatter Break timelines per player UUID and evaluates Disintegrate / Linger / Gather / Reform transforms.
 */
public final class ShatterStateManager {
	public enum Phase {
		DISINTEGRATE,
		LINGER,
		GATHER,
		REFORM
	}

	public static final class Entry {
		final UUID playerUuid;
		final int entityId;
		final long clientStartTick;
		final boolean fatal;
		final int disintegrateTicks;
		final int lingerTicks;
		final int gatherTicks;
		final int reformTicks;
		final float centerY;
		boolean reformSoundPlayed = false;

		Entry(UUID playerUuid, int entityId, long clientStartTick, boolean fatal,
				int disintegrateTicks, int lingerTicks, int gatherTicks, int reformTicks, float centerY) {
			this.playerUuid = playerUuid;
			this.entityId = entityId;
			this.clientStartTick = clientStartTick;
			this.fatal = fatal;
			this.disintegrateTicks = disintegrateTicks;
			this.lingerTicks = lingerTicks;
			this.gatherTicks = gatherTicks;
			this.reformTicks = reformTicks;
			this.centerY = centerY;
		}

		public int totalDurationTicks() {
			if (fatal) {
				return disintegrateTicks + Math.max(lingerTicks, 36);
			}
			return disintegrateTicks + lingerTicks + gatherTicks + reformTicks;
		}
	}

	public record Evaluation(
			Phase phase,
			boolean hidden,
			boolean fatal,
			float scaleX,
			float scaleY,
			float scaleZ,
			float centerY
	) {}

	private static final int DISINTEGRATE_TICKS = 4;
	private static final Map<UUID, Entry> ENTRIES = new ConcurrentHashMap<>();

	private ShatterStateManager() {}

	public static void startBreak(
			Minecraft mc,
			UUID playerUuid,
			int entityId,
			long serverGameTime,
			double x,
			double y,
			double z,
			float fallDistance,
			boolean fatal,
			float entityHeight
	) {
		ClientLevel level = mc.level;
		if (level == null) {
			return;
		}
		ShatterConfig sc = PlayticleConfig.get().shatter;
		long now = level.getGameTime();
		// Map server event tick onto local tick clock safely (clamping network jitter)
		long clientStartTick = now;

		int gatherTicks = fatal ? 0 : sc.effectiveGatherTicks();
		int reformTicks = fatal ? 0 : sc.reformTicks;
		float centerY = Math.max(0.35f, entityHeight * 0.5f);

		Entry entry = new Entry(
				playerUuid, entityId, clientStartTick, fatal,
				DISINTEGRATE_TICKS, sc.lingerTicks, gatherTicks, reformTicks, centerY
		);
		ENTRIES.put(playerUuid, entry);

		if (sc.sounds) {
			float intensity = com.playticle.shatter.gen.FragmentGenerator.computeIntensity(fallDistance, sc.breakFallDistance);
			float pitch = Math.max(0.65f, 1.15f - 0.14f * (intensity - 1.0f));
			level.playLocalSound(x, y + 0.5, z, SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS, 0.90f, pitch, false);
			level.playLocalSound(x, y + 0.5, z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.45f, pitch * 1.15f, false);
			level.playLocalSound(x, y + 0.2, z, SoundEvents.PLAYER_BIG_FALL, SoundSource.PLAYERS, 0.70f, 0.92f, false);
		}
	}

	public static void tick(ClientLevel level, ShatterConfig sc) {
		if (ENTRIES.isEmpty()) {
			return;
		}
		long now = level.getGameTime();
		Iterator<Map.Entry<UUID, Entry>> it = ENTRIES.entrySet().iterator();
		while (it.hasNext()) {
			Entry e = it.next().getValue();
			long elapsed = now - e.clientStartTick;
			Entity target = level.getPlayerByUUID(e.playerUuid);
			if (target instanceof Player p && p.getId() != e.entityId) {
				// Player entity replaced (e.g., respawn) -> clear immediately
				it.remove();
				continue;
			}
			if (e.fatal && target instanceof Player p && !p.isDeadOrDying() && elapsed > 4L) {
				// Respawned alive -> never stay invisible
				it.remove();
				continue;
			}
			if (!e.fatal && !e.reformSoundPlayed && sc.sounds) {
				int reformStart = e.disintegrateTicks + e.lingerTicks + e.gatherTicks;
				if (elapsed >= reformStart) {
					e.reformSoundPlayed = true;
					if (target != null) {
						level.playLocalSound(
								target.getX(), target.getY() + 0.8, target.getZ(),
								SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS,
								0.50f, 1.18f, false
						);
					}
				}
			}
			if (elapsed > e.totalDurationTicks() + 1L) {
				it.remove();
			}
		}
	}

	public static @Nullable Evaluation evaluate(Player player, float partialTick) {
		Entry entry = ENTRIES.get(player.getUUID());
		if (entry == null) {
			return null;
		}
		if (player.getId() != entry.entityId || (entry.fatal && !player.isDeadOrDying() && (player.level().getGameTime() - entry.clientStartTick) > 4L)) {
			ENTRIES.remove(player.getUUID());
			return null;
		}
		float elapsed = (player.level().getGameTime() - entry.clientStartTick) + partialTick;
		if (elapsed < 0.0f) {
			return null;
		}

		// Disintegrate: T+0 to T+4 ticks -> scale eases down to 0 around center
		if (elapsed < entry.disintegrateTicks) {
			float u = elapsed / Math.max(1.0f, (float) entry.disintegrateTicks);
			float s = Math.max(0.0f, 1.0f - u * u);
			return new Evaluation(Phase.DISINTEGRATE, false, entry.fatal, s, s, s, entry.centerY);
		}

		if (entry.fatal) {
			if (elapsed < entry.totalDurationTicks()) {
				return new Evaluation(Phase.LINGER, true, true, 0.0f, 0.0f, 0.0f, entry.centerY);
			}
			return null;
		}

		int lingerEnd = entry.disintegrateTicks + entry.lingerTicks;
		if (elapsed < lingerEnd) {
			return new Evaluation(Phase.LINGER, true, false, 0.0f, 0.0f, 0.0f, entry.centerY);
		}

		int gatherEnd = lingerEnd + entry.gatherTicks;
		if (elapsed < gatherEnd) {
			return new Evaluation(Phase.GATHER, true, false, 0.0f, 0.0f, 0.0f, entry.centerY);
		}

		int reformEnd = gatherEnd + entry.reformTicks;
		if (elapsed < reformEnd) {
			float u = (elapsed - gatherEnd) / Math.max(1.0f, (float) entry.reformTicks);
			float c1 = 1.70158f;
			float c3 = c1 + 1.0f;
			float um1 = u - 1.0f;
			float back = Math.max(0.0f, 1.0f + c3 * um1 * um1 * um1 + c1 * um1 * um1);
			// Gentle Playticle squash-stretch feel during Reform when not in reduced motion
			float sy = back;
			float sxz = PlayticleConfig.get().shatter.reducedMotion
					? back
					: Math.max(0.0f, back * (1.0f + 0.14f * (float) Math.sin(u * Math.PI * 2.0)));
			return new Evaluation(Phase.REFORM, false, false, sxz, sy, sxz, entry.centerY);
		}

		return null;
	}

	public static boolean hasActiveShatter(UUID uuid) {
		return ENTRIES.containsKey(uuid);
	}

	public static @Nullable Phase currentPhase(UUID uuid, long nowGameTime) {
		Entry entry = ENTRIES.get(uuid);
		if (entry == null) {
			return null;
		}
		long elapsed = nowGameTime - entry.clientStartTick;
		if (elapsed < entry.disintegrateTicks) return Phase.DISINTEGRATE;
		if (elapsed < entry.disintegrateTicks + entry.lingerTicks) return Phase.LINGER;
		if (!entry.fatal && elapsed < entry.disintegrateTicks + entry.lingerTicks + entry.gatherTicks) return Phase.GATHER;
		if (!entry.fatal && elapsed < entry.totalDurationTicks()) return Phase.REFORM;
		return entry.fatal ? Phase.LINGER : null;
	}

	public static void removePlayer(UUID uuid) {
		ENTRIES.remove(uuid);
	}

	public static void clear() {
		ENTRIES.clear();
	}
}
