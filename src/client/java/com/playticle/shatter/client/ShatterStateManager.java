package com.playticle.shatter.client;

import com.playticle.shatter.client.anim.ShatterAnimManager;
import com.playticle.shatter.client.anim.ShatterSimulation;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Bridges {@link ShatterAnimManager} state to entity renderer mixins and HUD/tracker queries.
 */
public final class ShatterStateManager {
	public enum Phase {
		DISINTEGRATE,
		LINGER,
		GATHER,
		REFORM
	}

	public record Evaluation(
			Phase phase,
			boolean hidden,
			boolean fatal,
			float shadowScale
	) {}

	private ShatterStateManager() {}

	public static @Nullable Evaluation evaluate(Player player, float partialTick) {
		ShatterAnimManager.ActiveInstance inst = ShatterAnimManager.get(player.getUUID());
		if (inst == null || player.getId() != inst.entityId || inst.sim.isFinished()) {
			return null;
		}
		Phase phase = mapPhase(inst.sim.currentMacroPhase());
		if (phase == null) {
			return null;
		}
		return new Evaluation(phase, true, inst.sim.isFatal(), inst.sim.shadowScale());
	}

	public static boolean hasActiveShatter(UUID uuid) {
		return ShatterAnimManager.hasActive(uuid);
	}

	public static @Nullable Phase currentPhase(UUID uuid, long nowGameTime) {
		ShatterAnimManager.ActiveInstance inst = ShatterAnimManager.get(uuid);
		if (inst == null) {
			return null;
		}
		return mapPhase(inst.sim.currentMacroPhase());
	}

	private static @Nullable Phase mapPhase(ShatterSimulation.MacroPhase macro) {
		return switch (macro) {
			case FALL_ERODE -> Phase.DISINTEGRATE;
			case IMPACT, SETTLE -> Phase.LINGER;
			case CRAWL -> Phase.GATHER;
			case BUILD, LOCK -> Phase.REFORM;
		};
	}

	public static void removePlayer(UUID uuid) {
		ShatterAnimManager.removePlayer(uuid);
	}

	public static void clear() {
		ShatterAnimManager.clear();
	}
}
