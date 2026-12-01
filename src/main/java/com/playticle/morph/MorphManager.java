package com.playticle.morph;

import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import com.playticle.net.GameplayStatusPayload;
import com.playticle.net.PlayticleNetworking;
import com.playticle.shatter.MidAirShatterController;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-authoritative morph lifecycle manager: validates permissions/fit/cooldowns,
 * schedules hitbox swaps at the fluid transition midpoint, plays squish audio,
 * and syncs state across tracking players, respawn, dimension changes, and relog.
 */
public final class MorphManager {
	private static final long MIN_REQUEST_INTERVAL_MS = 100L;
	private static final Map<UUID, Long> LAST_REQUEST_MS = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> COOLDOWN_UNTIL_TICK = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> PENDING_SWAP_TICK = new ConcurrentHashMap<>();

	private MorphManager() {}

	public static void registerEvents() {
		ServerTickEvents.END_SERVER_TICK.register(MorphManager::onServerTick);

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.player;
			PlayticleNetworking.sendSyncForms(player, MorphFormRegistry.allRegisteredForms());

			MorphState state = MorphAttachments.get(player);
			if (!PlayticleConfig.get().persistOnRelog) {
				state = MorphState.HUMAN;
			} else {
				state = state.settledCopy();
			}
			MorphAttachments.set(player, state);
			player.refreshDimensions();
			PlayticleNetworking.sendMorphUpdate(player, player, state);
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			UUID id = handler.player.getUUID();
			LAST_REQUEST_MS.remove(id);
			COOLDOWN_UNTIL_TICK.remove(id);
			PENDING_SWAP_TICK.remove(id);
			BlockStealthManager.clearPlayer(id);
			GapPhaseManager.clearPlayer(id);
			MorphAbilityHandler.clearPlayer(id);
			MidAirShatterController.clearPlayer(id);
		});

		EntityTrackingEvents.START_TRACKING.register((trackedEntity, player) -> {
			if (trackedEntity instanceof ServerPlayer target) {
				MorphState state = MorphAttachments.get(target);
				PlayticleNetworking.sendMorphUpdate(player, target, state);
			}
		});

		ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
			MorphState oldState = MorphAttachments.get(oldPlayer);
			if (!alive && PlayticleConfig.get().resetOnDeath) {
				MorphAttachments.set(newPlayer, MorphState.HUMAN);
			} else {
				MorphAttachments.set(newPlayer, oldState.settledCopy());
			}
		});

		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			newPlayer.refreshDimensions();
			broadcastMorphState(newPlayer, MorphAttachments.get(newPlayer));
		});

		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
			player.refreshDimensions();
			broadcastMorphState(player, MorphAttachments.get(player));
		});
	}

	private static void onServerTick(MinecraftServer server) {
		long tick = server.getTickCount();
		boolean syncStatusNow = (tick & 3L) == 0L;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			BlockStealthManager.tickPlayer(player);
			GapPhaseManager.tickPlayer(player);
			MorphAbilityHandler.tickPlayer(player);
			MidAirShatterController.tickPlayer(player);

			if (syncStatusNow) {
				UUID uuid = player.getUUID();
				boolean isBlock = PlayticleConfig.get().blockStealthEnabled && BlockStealthManager.isMorphedAsBlock(player);
				float maxSusp = isBlock ? BlockStealthManager.getMaxSuspicion(uuid) : 0.0f;
				int suspMobId = isBlock ? BlockStealthManager.getTopSuspiciousMobId(uuid) : -1;
				PlayticleNetworking.sendGameplayStatus(player, new GameplayStatusPayload(
						isBlock,
						maxSusp,
						maxSusp >= BlockStealthManager.SUSPICION_SPOTTED,
						suspMobId,
						isBlock && BlockStealthManager.isGridSnapped(uuid),
						GapPhaseManager.isPhasing(uuid),
						GapPhaseManager.getEnergy(uuid),
						MorphAbilityHandler.getCooldownFraction(uuid, player.level().getGameTime()),
						MidAirShatterController.isDispersed(uuid)
				));
			}

			if (PlayticleConfig.get().ambientSounds
					&& (tick + player.getId() * 37L) % 180L == 0L
					&& player.getRandom().nextFloat() < 0.35f) {
				MorphState state = MorphAttachments.get(player);
				if (state.isMorphed()) {
					MorphForm form = MorphFormRegistry.get(state.formId().get());
					if (form != null && form.type() == MorphForm.FormType.ENTITY) {
						Identifier ambId = Identifier.fromNamespaceAndPath(
								form.target().getNamespace(), "entity." + form.target().getPath() + ".ambient");
						BuiltInRegistries.SOUND_EVENT.getOptional(ambId).ifPresent(sound ->
								player.level().playSound(null, player, sound, SoundSource.PLAYERS, 0.4f,
										0.9f + player.getRandom().nextFloat() * 0.2f));
					}
				}
			}
		}

		if (PENDING_SWAP_TICK.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, Long>> it = PENDING_SWAP_TICK.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Long> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null) {
				it.remove();
				continue;
			}
			long nowTick = player.level().getGameTime();
			if (nowTick >= entry.getValue()) {
				it.remove();
				applySwapHitbox(player);
			}
		}
	}

	public static boolean handleClientRequestMorph(ServerPlayer player, Identifier formId, @Nullable String variantParam) {
		long nowMs = System.currentTimeMillis();
		Long prevMs = LAST_REQUEST_MS.put(player.getUUID(), nowMs);
		if (prevMs != null && nowMs - prevMs < MIN_REQUEST_INTERVAL_MS) {
			return false;
		}
		if (!player.checkPermission(PlayticleMod.id("morph"), PermissionLevel.ALL)) {
			player.sendOverlayMessage(Component.literal("You do not have permission to morph."));
			return false;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		if (form == null || form.type() == MorphForm.FormType.ENTITY) {
			player.sendOverlayMessage(Component.literal("Aim your crosshair at a creature to morph into it."));
			return false;
		}
		return morphPlayer(player, formId, variantParam, true, true);
	}

	public static boolean handleClientRequestMorphTargetEntity(ServerPlayer player, int targetEntityId) {
		long nowMs = System.currentTimeMillis();
		Long prevMs = LAST_REQUEST_MS.put(player.getUUID(), nowMs);
		if (prevMs != null && nowMs - prevMs < MIN_REQUEST_INTERVAL_MS) {
			return false;
		}
		if (!player.checkPermission(PlayticleMod.id("morph"), PermissionLevel.ALL)) {
			player.sendOverlayMessage(Component.literal("You do not have permission to morph."));
			return false;
		}
		Entity target = player.level().getEntity(targetEntityId);
		if (!(target instanceof LivingEntity living) || target instanceof Player || !living.isAlive()) {
			return false;
		}
		if (living.distanceToSqr(player) > 24.0 * 24.0) {
			player.sendOverlayMessage(Component.literal("Target creature is too far away."));
			return false;
		}
		Identifier entityTypeId = BuiltInRegistries.ENTITY_TYPE.getKey(living.getType());
		Identifier resolvedFormId = MorphFormRegistry.findFormIdForEntityType(entityTypeId);
		if (resolvedFormId == null) {
			player.sendOverlayMessage(Component.literal("Cannot morph into " + living.getType().getDescription().getString()));
			return false;
		}
		return morphPlayer(player, resolvedFormId, null, true, true);
	}

	public static boolean handleClientRequestUnmorph(ServerPlayer player) {
		long nowMs = System.currentTimeMillis();
		Long prevMs = LAST_REQUEST_MS.put(player.getUUID(), nowMs);
		if (prevMs != null && nowMs - prevMs < MIN_REQUEST_INTERVAL_MS) {
			return false;
		}
		return unmorphPlayer(player, true, true);
	}

	public static boolean morphPlayer(
			ServerPlayer player,
			Identifier formId,
			@Nullable String variantParam,
			boolean enforceCooldownAndRules,
			boolean notifyFailure
	) {
		if (!MorphFormRegistry.isAllowed(formId)) {
			if (notifyFailure) {
				player.sendOverlayMessage(Component.literal("Morph form not available: " + formId));
			}
			return false;
		}
		MorphForm targetForm = MorphFormRegistry.get(formId);
		if (targetForm == null) {
			return false;
		}

		PlayticleConfig cfg = PlayticleConfig.get();
		long nowTick = player.level().getGameTime();
		if (enforceCooldownAndRules && cfg.morphCooldownTicks > 0) {
			long readyTick = COOLDOWN_UNTIL_TICK.getOrDefault(player.getUUID(), 0L);
			if (nowTick < readyTick) {
				long remSec = Math.max(1L, (readyTick - nowTick + 19L) / 20L);
				if (notifyFailure) {
					player.sendOverlayMessage(Component.literal("Morph on cooldown (" + remSec + "s)"));
				}
				return false;
			}
		}

		EntityDimensions targetDims = dimensionsForForm(targetForm, player.getPose());
		Vec3 fitPos = player.isPassenger()
				? (fitsAt(player, targetDims, player.position()) ? player.position() : null)
				: findFitPosition(player, targetDims);
		if (fitPos == null) {
			if (notifyFailure) {
				player.sendOverlayMessage(Component.literal("Not enough space to morph into " + targetForm.displayName()));
			}
			return false;
		}

		String resolvedVariant = variantParam;
		if (targetForm.type() == MorphForm.FormType.BLOCK_MIMIC) {
			if (resolvedVariant == null || resolvedVariant.isBlank() || MimicBlockHelper.NEARBY_TOKEN.equalsIgnoreCase(resolvedVariant.trim())) {
				resolvedVariant = MimicBlockHelper.serializeBlockState(MimicBlockHelper.pickNearbyBlockState(player));
			} else {
				var parsed = MimicBlockHelper.parseBlockState(resolvedVariant, MimicBlockHelper.defaultBlockState());
				resolvedVariant = MimicBlockHelper.serializeBlockState(parsed);
			}
		}

		MorphState current = MorphAttachments.get(player);
		if (current.formId().isPresent()
				&& current.formId().get().equals(formId)
				&& java.util.Objects.equals(current.variantParam().orElse(null), resolvedVariant)) {
			return true;
		}

		MorphState next = new MorphState(
				Optional.of(formId),
				current.formId(),
				Optional.ofNullable(resolvedVariant),
				current.variantParam(),
				nowTick,
				cfg.fluidEnabled ? cfg.transitionTicks : 0,
				cfg.swapFraction,
				cfg.fluidEnabled
		);

		MorphAttachments.set(player, next);
		if (enforceCooldownAndRules && cfg.morphCooldownTicks > 0) {
			COOLDOWN_UNTIL_TICK.put(player.getUUID(), nowTick + cfg.morphCooldownTicks);
		}

		scheduleSwapAndSync(player, next, nowTick);
		playMorphSquishSound(player, true);
		return true;
	}

	public static boolean unmorphPlayer(ServerPlayer player, boolean checkFit, boolean notifyFailure) {
		MorphState current = MorphAttachments.get(player);
		if (!current.isMorphed()) {
			return false;
		}

		if (checkFit) {
			EntityDimensions rawHuman = player.isShiftKeyDown()
					? EntityDimensions.scalable(0.6f, 1.5f).withEyeHeight(1.27f)
					: EntityDimensions.scalable(0.6f, 1.8f).withEyeHeight(1.62f);
			Vec3 fitPos = player.isPassenger()
					? (fitsAt(player, rawHuman, player.position()) ? player.position() : null)
					: findFitPosition(player, rawHuman);
			if (fitPos == null) {
				if (notifyFailure) {
					player.sendOverlayMessage(Component.literal("Not enough space to unmorph here"));
				}
				return false;
			}
		}

		PlayticleConfig cfg = PlayticleConfig.get();
		long nowTick = player.level().getGameTime();
		MorphState next = new MorphState(
				Optional.empty(),
				current.formId(),
				Optional.empty(),
				current.variantParam(),
				nowTick,
				cfg.fluidEnabled ? cfg.transitionTicks : 0,
				cfg.swapFraction,
				cfg.fluidEnabled
		);

		MorphAttachments.set(player, next);
		MorphAbilityHandler.clearAttributeModifiers(player);
		scheduleSwapAndSync(player, next, nowTick);
		playMorphSquishSound(player, false);
		return true;
	}

	private static void scheduleSwapAndSync(ServerPlayer player, MorphState state, long nowTick) {
		long swapOffset = state.swapTickOffset();
		if (swapOffset <= 0L) {
			PENDING_SWAP_TICK.remove(player.getUUID());
			applySwapHitbox(player);
		} else {
			PENDING_SWAP_TICK.put(player.getUUID(), nowTick + swapOffset);
		}
		broadcastMorphState(player, state);
	}

	private static void applySwapHitbox(ServerPlayer player) {
		MorphState state = MorphAttachments.get(player);
		MorphForm activeForm = state.formId().map(MorphFormRegistry::get).orElse(null);
		EntityDimensions targetDims = activeForm != null
				? dimensionsForForm(activeForm, player.getPose())
				: EntityDimensions.scalable(0.6f, 1.8f).withEyeHeight(1.62f);

		if (!player.isPassenger()) {
			Vec3 safePos = findFitPosition(player, targetDims);
			if (safePos != null && safePos.distanceToSqr(player.position()) > 1.0E-5) {
				player.teleportTo(safePos.x, safePos.y, safePos.z);
			}
		}
		player.refreshDimensions();
	}

	private static @Nullable Vec3 findFitPosition(ServerPlayer player, EntityDimensions dims) {
		Vec3 origin = player.position();
		if (fitsAt(player, dims, origin)) {
			return origin;
		}
		if (!"nudge".equals(PlayticleConfig.get().fitFailureMode)) {
			return null;
		}
		// Try small nudges horizontally and vertically to escape wall clipping cleanly
		double[] horiz = {0.0, 0.35, -0.35, 0.7, -0.7, 1.05, -1.05};
		double[] vert = {0.0, 0.25, 0.55, 1.0};
		for (double dy : vert) {
			for (double dx : horiz) {
				for (double dz : horiz) {
					if (dx == 0.0 && dy == 0.0 && dz == 0.0) continue;
					Vec3 candidate = origin.add(dx, dy, dz);
					if (fitsAt(player, dims, candidate)) {
						return candidate;
					}
				}
			}
		}
		return null;
	}

	private static boolean fitsAt(ServerPlayer player, EntityDimensions dims, Vec3 pos) {
		AABB box = dims.makeBoundingBox(pos).deflate(1.0E-6);
		return player.level().noBlockCollision(player, box);
	}

	public static EntityDimensions dimensionsForForm(MorphForm form, Pose pose) {
		float w = form.dimensions().width();
		float h = form.dimensions().height();
		float eye = form.dimensions().eyeHeight();
		if (form.type() == MorphForm.FormType.ELYTRA) {
			if (pose == Pose.CROUCHING) {
				return EntityDimensions.scalable(0.6f, 1.5f).withEyeHeight(1.27f);
			}
			if (pose == Pose.FALL_FLYING || pose == Pose.SWIMMING || pose == Pose.SPIN_ATTACK) {
				return EntityDimensions.scalable(0.6f, 0.6f).withEyeHeight(0.4f);
			}
			return EntityDimensions.scalable(w, h).withEyeHeight(eye);
		}
		if (pose == Pose.CROUCHING && form.type() != MorphForm.FormType.BLOCK_SKIN && form.type() != MorphForm.FormType.BLOCK_MIMIC) {
			h = Math.max(0.25f, h * 0.85f);
			eye = Math.max(0.15f, eye * 0.85f);
		} else if (pose == Pose.SWIMMING || pose == Pose.FALL_FLYING || pose == Pose.SPIN_ATTACK) {
			h = Math.min(h, Math.max(0.4f, w));
			eye = Math.min(eye, h * 0.7f);
		}
		return EntityDimensions.scalable(w, h).withEyeHeight(eye);
	}

	public static void broadcastMorphState(ServerPlayer target, MorphState state) {
		PlayticleNetworking.sendMorphUpdate(target, target, state);
		for (ServerPlayer tracker : PlayerLookup.tracking(target)) {
			if (!tracker.getUUID().equals(target.getUUID())) {
				PlayticleNetworking.sendMorphUpdate(tracker, target, state);
			}
		}
	}

	public static void syncAllFormsToAllPlayers(MinecraftServer server) {
		for (ServerPlayer p : PlayerLookup.all(server)) {
			PlayticleNetworking.sendSyncForms(p, MorphFormRegistry.allRegisteredForms());
		}
	}

	private static void playMorphSquishSound(ServerPlayer player, boolean morphing) {
		float pitch1 = morphing ? 0.92f + player.getRandom().nextFloat() * 0.16f : 1.08f + player.getRandom().nextFloat() * 0.14f;
		float pitch2 = morphing ? 1.15f : 0.85f;
		player.level().playSound(null, player, SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.55f, pitch1);
		player.level().playSound(null, player, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.PLAYERS, 0.45f, pitch2);
	}
}
