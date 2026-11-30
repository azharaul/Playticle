package com.playticle.client.morph;

import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.net.MorphUpdatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side synchronized morph state store for local and remote players.
 * Maps server transition start ticks onto the local client tick clock so transitions
 * run identically across all clients regardless of clock skew.
 */
public final class ClientMorphTracker {
	public static final class Entry {
		private MorphState state;
		private long clientStartTick;
		private boolean hitboxRefreshed;

		// Reusable per-player quad capture buffers (zero per-frame allocation)
		private final CapturedQuadBuffer oldQuadBuffer = new CapturedQuadBuffer();
		private final CapturedQuadBuffer newQuadBuffer = new CapturedQuadBuffer();

		// Solidify / mimic state (M5)
		private double lastX;
		private double lastY;
		private double lastZ;
		private int stillTicks;
		private boolean solidified;
		private float solidifiedYaw;

		// Landing squash tracking (M6)
		private boolean prevOnGround = true;
		private double prevVy = 0.0;
		private long landingSquashStartTick = -1L;
		private float landingImpactSpeed = 0.0f;

		public Entry(MorphState state, long clientStartTick) {
			this.state = state;
			this.clientStartTick = clientStartTick;
			this.hitboxRefreshed = state.hasReachedSwap(clientStartTick + Math.max(0L, state.swapTickOffset()));
		}

		public MorphState state() {
			return state;
		}

		public long clientStartTick() {
			return clientStartTick;
		}

		public CapturedQuadBuffer oldQuadBuffer() {
			return oldQuadBuffer;
		}

		public CapturedQuadBuffer newQuadBuffer() {
			return newQuadBuffer;
		}

		public boolean isSolidified() {
			return solidified;
		}

		public float solidifiedYaw() {
			return solidifiedYaw;
		}

		public long landingSquashStartTick() {
			return landingSquashStartTick;
		}

		public float landingImpactSpeed() {
			return landingImpactSpeed;
		}

		public void triggerLandingSquash(long tick, float impactSpeed) {
			this.landingSquashStartTick = tick;
			this.landingImpactSpeed = impactSpeed;
		}
	}

	private static final Map<UUID, Entry> ENTRIES = new ConcurrentHashMap<>();
	private static int deformedPlayersThisFrame = 0;

	private ClientMorphTracker() {}

	public static void init() {
		MorphState.setClientHitboxResolver(ClientMorphTracker::resolveHitboxFormId);
	}

	public static void beginRenderFrame() {
		deformedPlayersThisFrame = 0;
	}

	public static boolean tryAcquireDeformedSlot(int maxDeformedPlayers) {
		if (deformedPlayersThisFrame >= maxDeformedPlayers) {
			return false;
		}
		deformedPlayersThisFrame++;
		return true;
	}

	public static void onMorphUpdate(MorphUpdatePayload payload, Minecraft mc) {
		ClientLevel level = mc.level;
		long clientNow = level != null ? level.getGameTime() : 0L;
		MorphState state = payload.state();

		long clientStartTick;
		if (state.transitionStartTick() < 0L || !state.fluidTransition() || state.transitionDurationTicks() <= 0) {
			clientStartTick = -1L;
		} else {
			long elapsedOnServer = Math.max(0L, payload.serverCurrentTick() - state.transitionStartTick());
			clientStartTick = clientNow - elapsedOnServer;
		}

		setClientState(payload.playerUuid(), state, clientStartTick);

		if (level != null) {
			Entity entity = level.getEntity(payload.entityId());
			if (!(entity instanceof Player)) {
				entity = level.getPlayerByUUID(payload.playerUuid());
			}
			Entry entry = ENTRIES.get(payload.playerUuid());
			if (entity instanceof Player player && entry != null && (clientStartTick < 0L || clientNow >= clientStartTick + state.swapTickOffset())) {
				entry.hitboxRefreshed = true;
				player.refreshDimensions();
			}
		}
	}

	public static void setClientState(UUID playerUuid, MorphState state, long clientStartTick) {
		Entry entry = ENTRIES.get(playerUuid);
		if (entry == null) {
			entry = new Entry(state, clientStartTick);
			ENTRIES.put(playerUuid, entry);
		} else {
			entry.state = state;
			entry.clientStartTick = clientStartTick;
			entry.hitboxRefreshed = false;
			entry.solidified = false;
			entry.stillTicks = 0;
		}
	}

	public static void tick(ClientLevel level) {
		long now = level.getGameTime();
		for (Player player : level.players()) {
			Entry entry = ENTRIES.get(player.getUUID());
			if (entry == null) {
				continue;
			}
			if (!entry.hitboxRefreshed && entry.clientStartTick >= 0L) {
				if (now >= entry.clientStartTick + entry.state.swapTickOffset()) {
					entry.hitboxRefreshed = true;
					player.refreshDimensions();
				}
			}
		}
	}

	public static @Nullable Entry get(UUID uuid) {
		return ENTRIES.get(uuid);
	}

	public static @Nullable Identifier resolveHitboxFormId(Player player) {
		Entry entry = ENTRIES.get(player.getUUID());
		if (entry == null) {
			return null;
		}
		MorphState state = entry.state;
		if (entry.clientStartTick < 0L || !state.fluidTransition() || state.transitionDurationTicks() <= 0) {
			return state.formId().orElse(null);
		}
		long now = player.level().getGameTime();
		if (now >= entry.clientStartTick + state.swapTickOffset()) {
			return state.formId().orElse(null);
		}
		return state.previousFormId().orElse(null);
	}

	public static void removePlayer(UUID uuid) {
		ENTRIES.remove(uuid);
	}

	public static void clear() {
		ENTRIES.clear();
		MorphFormRegistry.clearSyncedForms();
	}
}
