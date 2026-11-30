package com.playticle.client.morph;

import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.client.fluid.FluidSpringSolver;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.net.MorphUpdatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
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
		private boolean posInitialized;
		private double lastX;
		private double lastY;
		private double lastZ;
		private int stillTicks;
		private boolean solidified;
		private float solidifiedYaw;

		// Landing squash tracking (M6)
		private boolean prevOnGround = true;
		private double airDownSpeed = 0.0;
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
		PlayticleConfig cfg = PlayticleConfig.get();
		for (Player player : level.players()) {
			Entry entry = ENTRIES.get(player.getUUID());
			if (entry == null) {
				if (!cfg.landingSquash) {
					continue;
				}
				entry = new Entry(MorphState.HUMAN, -1L);
				ENTRIES.put(player.getUUID(), entry);
			}
			if (!entry.hitboxRefreshed && entry.clientStartTick >= 0L) {
				if (now >= entry.clientStartTick + entry.state.swapTickOffset()) {
					entry.hitboxRefreshed = true;
					player.refreshDimensions();
				}
			}

			tickPlayerMotion(level, player, entry, now, cfg);
		}

		if (now % 40L == 0L && !ENTRIES.isEmpty()) {
			ENTRIES.entrySet().removeIf(e -> {
				Entry val = e.getValue();
				boolean activeSquash = val.landingSquashStartTick >= 0L
						&& (now - val.landingSquashStartTick) < (FluidSpringSolver.LANDING_DURATION_TICKS + 4L);
				return !val.state.isMorphed() && !activeSquash && level.getPlayerByUUID(e.getKey()) == null;
			});
		}
	}

	private static void tickPlayerMotion(ClientLevel level, Player player, Entry entry, long now, PlayticleConfig cfg) {
		double px = player.getX();
		double py = player.getY();
		double pz = player.getZ();
		if (!entry.posInitialized) {
			entry.posInitialized = true;
			entry.lastX = px;
			entry.lastY = py;
			entry.lastZ = pz;
			entry.prevOnGround = player.onGround();
			return;
		}

		double dx = px - entry.lastX;
		double dy = py - entry.lastY;
		double dz = pz - entry.lastZ;
		entry.lastX = px;
		entry.lastY = py;
		entry.lastZ = pz;

		tickLandingSquash(level, player, entry, now, dy, cfg);
		tickSolidify(level, player, entry, now, dx, dy, dz, cfg);
	}

	private static void tickLandingSquash(ClientLevel level, Player player, Entry entry, long now, double dy, PlayticleConfig cfg) {
		boolean grounded = player.onGround();
		boolean exempt = player.isInWater()
				|| player.isInLava()
				|| player.getAbilities().flying
				|| player.isFallFlying()
				|| player.isPassenger()
				|| player.onClimbable();

		if (!grounded) {
			if (exempt) {
				entry.airDownSpeed = 0.0;
			} else {
				double downSpeed = Math.max(-dy, -player.getDeltaMovement().y);
				if (downSpeed > 0.04) {
					entry.airDownSpeed = Math.max(downSpeed, entry.airDownSpeed * 0.88);
				} else if (dy > 0.04) {
					entry.airDownSpeed *= 0.5;
				}
			}
		} else {
			if (!entry.prevOnGround && cfg.landingSquash && !exempt) {
				double rawImpact = Math.max(entry.airDownSpeed, -dy);
				if (rawImpact > cfg.landingVelocityThreshold) {
					float normalized = FluidSpringSolver.normalizeLandingImpact(rawImpact, cfg.landingVelocityThreshold);
					entry.triggerLandingSquash(now, normalized);
					level.playLocalSound(
							player,
							SoundEvents.SLIME_SQUISH,
							SoundSource.PLAYERS,
							0.40f + 0.35f * normalized,
							0.78f - 0.14f * normalized
					);
				}
			}
			entry.airDownSpeed = 0.0;
		}
		entry.prevOnGround = grounded;
	}

	private static void tickSolidify(ClientLevel level, Player player, Entry entry, long now,
			double dx, double dy, double dz, PlayticleConfig cfg) {
		double movedSq = dx * dx + dy * dy + dz * dz;
		boolean moved = movedSq > 1.0E-4 || player.getDeltaMovement().horizontalDistanceSqr() > 2.5E-5 || player.isSwimming();

		Identifier activeFormId = entry.state.formId().orElse(null);
		MorphForm form = activeFormId != null ? MorphFormRegistry.get(activeFormId) : null;
		boolean isBlockMorph = form != null
				&& (form.type() == MorphForm.FormType.BLOCK_SKIN || form.type() == MorphForm.FormType.BLOCK_MIMIC);
		boolean settled = !entry.state.isTransitioning(now) && entry.clientStartTick < 0L
				|| (entry.clientStartTick >= 0L && now >= entry.clientStartTick + entry.state.transitionDurationTicks());

		if (!cfg.solidifyEnabled || !isBlockMorph || !settled || moved) {
			entry.stillTicks = 0;
			entry.solidified = false;
			return;
		}

		if (!entry.solidified) {
			entry.stillTicks++;
			if (entry.stillTicks >= Math.max(1, cfg.solidifyAfterTicks)) {
				entry.solidified = true;
				entry.solidifiedYaw = MimicBlockHelper.snapYawToGrid(player.yBodyRot);
				SoundEvent placeSound = SoundEvents.STONE_PLACE;
				if (form.type() == MorphForm.FormType.BLOCK_MIMIC) {
					BlockState blockState = MimicBlockHelper.parseBlockState(
							entry.state.variantParam().orElse(null), MimicBlockHelper.defaultBlockState());
					placeSound = blockState.getSoundType().getPlaceSound();
				}
				level.playLocalSound(player, placeSound, SoundSource.PLAYERS, 0.25f, 1.1f);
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

	public static void onPlayerUnload(UUID uuid) {
		Entry entry = ENTRIES.get(uuid);
		if (entry != null && !entry.state.isMorphed()) {
			ENTRIES.remove(uuid);
		}
	}

	public static void clear() {
		ENTRIES.clear();
		MorphFormRegistry.clearSyncedForms();
	}
}
