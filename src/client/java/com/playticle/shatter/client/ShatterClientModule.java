package com.playticle.shatter.client;

import com.playticle.PlayticleMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.shatter.ShatterModule;
import com.playticle.shatter.client.particle.ShatterFragmentParticle;
import com.playticle.shatter.client.particle.ShatterParticleManager;
import com.playticle.shatter.net.ShatterDebugPayload;
import com.playticle.shatter.net.ShatterEventPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Client-side entry point for the Fall &amp; Break (Skin-Colored Shatter) module.
 */
public final class ShatterClientModule {
	private static boolean initialized = false;
	private static volatile boolean disabledForSession = false;
	private static @Nullable ClientLevel lastLevel = null;
	private static int pruneTicker = 0;

	private ShatterClientModule() {}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		ParticleProviderRegistry.getInstance().register(ShatterModule.SHATTER_FRAGMENT_PARTICLE, spriteSet -> {
			ShatterParticleManager.setSpriteSet(spriteSet);
			return (options, level, x, y, z, xd, yd, zd, random) -> new ShatterFragmentParticle(
					level, x, y, z, xd, yd, zd,
					0xFFFFFFFF, 0.10f, 0.25f, PlayticleConfig.get().shatter.gravity,
					60, -1, false, 0, 0,
					spriteSet.first()
			);
		});

		HudElementRegistry.addLast(PlayticleMod.id("shatter_debug_hud"), ShatterDebugManager::extractHudOverlay);

		ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
				PlayticleMod.id("shatter_cleanup"),
				new SimpleReloadListener<Void>() {
					@Override
					protected Void prepare(PreparableReloadListener.SharedState state) {
						return null;
					}

					@Override
					protected void apply(Void unused, PreparableReloadListener.SharedState state) {
						clearAllClientState();
					}
				}
		);

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc.level != lastLevel) {
				lastLevel = mc.level;
				clearAllClientState();
			}
			if (mc.level == null) {
				return;
			}
			try {
				ShatterStateManager.tick(mc.level, PlayticleConfig.get().shatter);
				if (!disabledForSession) {
					CrumbleTracker.tick(mc, mc.level);
					ShatterDebugManager.tick(mc, mc.level);
				}
				if (++pruneTicker % 5 == 0) {
					ShatterParticleManager.tickPrune();
				}
			} catch (Throwable t) {
				disableForSession("ClientTick", t);
			}
		});

		ClientEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
			if (entity instanceof Player player) {
				ShatterStateManager.removePlayer(player.getUUID());
				CrumbleTracker.removePlayer(player.getUUID());
			}
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
			lastLevel = null;
			clearAllClientState();
		});

		ClientPlayNetworking.registerGlobalReceiver(ShatterEventPayload.TYPE, (payload, context) ->
				context.client().execute(() -> handleShatterEvent(payload, context.client())));

		ClientPlayNetworking.registerGlobalReceiver(ShatterDebugPayload.TYPE, (payload, context) ->
				context.client().execute(() -> ShatterDebugManager.handlePayload(payload, context.client())));
	}

	private static void handleShatterEvent(ShatterEventPayload payload, Minecraft mc) {
		if (disabledForSession || !PlayticleConfig.get().shatter.enabled || mc.level == null) {
			return;
		}
		try {
			Entity target = mc.level.getEntity(payload.entityId());
			if (!(target instanceof Player)) {
				target = mc.level.getPlayerByUUID(payload.playerUuid());
			}
			MorphForm form = payload.formId().map(MorphFormRegistry::get).orElse(null);
			float height = form != null && form.type() != MorphForm.FormType.ELYTRA
					? form.dimensions().height()
					: (target != null ? target.getBbHeight() : 1.8f);

			ClientMorphTracker.Entry morphEntry = ClientMorphTracker.get(payload.playerUuid());
			if (morphEntry != null) {
				morphEntry.triggerLandingSquash(-1000L, 0.0f);
			}

			ShatterStateManager.startBreak(
					mc,
					payload.playerUuid(),
					payload.entityId(),
					payload.serverGameTime(),
					payload.x(),
					payload.y(),
					payload.z(),
					payload.fallDistance(),
					payload.fatal(),
					height
			);

			ShatterParticleManager.spawnBreakBurst(
					mc,
					payload.playerUuid(),
					payload.entityId(),
					payload.x(),
					payload.y(),
					payload.z(),
					payload.bodyYaw(),
					payload.fallDistance(),
					payload.seed(),
					payload.fatal(),
					payload.formId(),
					payload.variantParam()
			);
		} catch (Throwable t) {
			disableForSession("handleShatterEvent", t);
		}
	}

	public static void clearAllClientState() {
		ShatterStateManager.clear();
		CrumbleTracker.clear();
		ShatterParticleManager.clearAll();
		ShatterDebugManager.clear();
	}

	public static boolean isDisabledForSession() {
		return disabledForSession;
	}

	public static void disableForSession(String context, Throwable t) {
		if (!disabledForSession) {
			disabledForSession = true;
			clearAllClientState();
			PlayticleMod.LOGGER.error("Playticle Shatter disabled for this session due to error in {}: ", context, t);
		}
	}
}
