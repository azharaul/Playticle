package com.playticle.client.morph;

import com.playticle.morph.GapPhaseManager;
import com.playticle.net.GameplayStatusPayload;

/**
 * Client-side snapshot of server gameplay telemetry (block stealth, mob suspicion,
 * grid-snap alignment, gap phasing energy, active ability cooldown, and air dispersion).
 */
public final class ClientGameplayState {
	private static GameplayStatusPayload current = new GameplayStatusPayload(
			false, 0.0f, false, -1, false, false, 1.0f, 0.0f, false
	);
	private static long lastSuspicionTickMs = 0L;

	private ClientGameplayState() {}

	public static void update(GameplayStatusPayload payload) {
		current = payload;
		if (payload.suspiciousMobId() >= 0 && payload.maxSuspicion() >= 0.35f) {
			lastSuspicionTickMs = System.currentTimeMillis();
		}
		GapPhaseManager.updateClientMirror(payload.gapPhasing(), payload.gapEnergy());
	}

	public static GameplayStatusPayload get() {
		return current;
	}

	public static float getMobSuspicion(int entityId) {
		if (!current.blockStealthActive() || current.suspiciousMobId() != entityId) {
			return 0.0f;
		}
		if (System.currentTimeMillis() - lastSuspicionTickMs > 1200L) {
			return 0.0f;
		}
		return current.maxSuspicion();
	}

	public static boolean isGridSnapped() {
		return current.blockStealthActive() && current.gridSnapped();
	}

	public static void clear() {
		current = new GameplayStatusPayload(false, 0.0f, false, -1, false, false, 1.0f, 0.0f, false);
		lastSuspicionTickMs = 0L;
		GapPhaseManager.updateClientMirror(false, 1.0f);
	}
}
