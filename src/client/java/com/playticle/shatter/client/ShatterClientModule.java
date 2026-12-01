package com.playticle.shatter.client;

import com.playticle.PlayticleMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.ShatterModule;
import com.playticle.shatter.client.anim.ShatterAnimManager;
import com.playticle.shatter.client.anim.ShatterRenderer;
import com.playticle.shatter.client.particle.ShatterFragmentParticle;
import com.playticle.shatter.client.particle.ShatterParticleManager;
import com.playticle.shatter.net.MidAirDispersePayload;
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

		ShatterAnimManager.init();
		ShatterRenderer.init();

		ParticleProviderRegistry.getInstance().register(ShatterModule.SHATTER_FRAGMENT_PARTICLE, spriteSet -> {
			ShatterParticleManager.setSpriteSet(spriteSet);
			return (options, level, x, y, z, xd, yd, zd, random) -> new ShatterFragmentParticle(
					level, x, y, z, xd, yd, zd,
					0xFFFFFFFF, 0.10f, 0.25f, PlayticleConfig.get().shatter.gravity,
					60, -1, false, 0, 0,
					0.0f, 0.0f, 0.0f, 1.88f,
					spriteSet.first(), null, true
			);
		});

		ParticleProviderRegistry.getInstance().register(ShatterModule.WIND_AURA_PARTICLE, spriteSet -> {
			ShatterParticleManager.setAuraSpriteSet(spriteSet);
			return (options, level, x, y, z, xd, yd, zd, random) -> new ShatterFragmentParticle(
					level, x, y, z, xd, yd, zd,
					0xFFBAE6FD, 0.08f, 0.2f, 0.01f,
					16, -1, false, 0, 0,
					0.0f, 0.0f, 0.0f, 1.88f,
					spriteSet.first(), spriteSet.first(), false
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
						ShatterRenderer.invalidateTextures();
						clearAllClientState();
					}
				}
		);

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc.level != null && mc.level != lastLevel) {
				lastLevel = mc.level;
				clearAllClientState();
			} else if (mc.level == null && lastLevel != null) {
				lastLevel = null;
				clearAllClientState();
			}
			if (mc.level == null) {
				return;
			}
			try {
				if (!disabledForSession) {
					CrumbleTracker.tick(mc, mc.level);
					applyAirDriftSteering(mc, mc.level);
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

		ClientPlayNetworking.registerGlobalReceiver(MidAirDispersePayload.TYPE, (payload, context) ->
				context.client().execute(() -> handleMidAirDisperse(payload, context.client())));
	}

	private static void applyAirDriftSteering(Minecraft mc, ClientLevel level) {
		var sc = PlayticleConfig.get().shatter;
		if (!sc.enabled || !sc.midAirDisperse || sc.midAirDriftStrength <= 0.0f) {
			return;
		}
		Player p = mc.player;
		if (p == null || p.onGround()) {
			return;
		}
		var inst = ShatterAnimManager.get(p.getUUID());
		if (inst == null || inst.sim.isMainLanded()) {
			return;
		}
		double forward = (mc.options.keyUp.isDown() ? 1.0 : 0.0) - (mc.options.keyDown.isDown() ? 1.0 : 0.0);
		double strafe = (mc.options.keyLeft.isDown() ? 1.0 : 0.0) - (mc.options.keyRight.isDown() ? 1.0 : 0.0);
		if (forward != 0.0 || strafe != 0.0) {
			double yawRad = Math.toRadians(p.getYRot());
			double fx = -Math.sin(yawRad);
			double fz = Math.cos(yawRad);
			double sx = Math.cos(yawRad);
			double sz = Math.sin(yawRad);
			double dx = fx * forward + sx * strafe;
			double dz = fz * forward + sz * strafe;
			double len = Math.hypot(dx, dz);
			if (len > 1.0E-4) {
				var vel = p.getDeltaMovement();
				double step = sc.midAirDriftStrength / len;
				double nx = Math.clamp(vel.x + dx * step, -0.42, 0.42);
				double nz = Math.clamp(vel.z + dz * step, -0.42, 0.42);
				p.setDeltaMovement(nx, vel.y, nz);
			}
		}
	}

	private static void handleMidAirDisperse(MidAirDispersePayload payload, Minecraft mc) {
		if (disabledForSession || !PlayticleConfig.get().shatter.enabled || mc.level == null) {
			return;
		}
		try {
			switch (payload.phase()) {
				case DISPERSE_AIR -> ShatterAnimManager.startMidAirDisperse(
						mc,
						payload.playerUuid(),
						payload.entityId(),
						payload.x(), payload.y(), payload.z(),
						payload.vx(), payload.vy(), payload.vz(),
						payload.bodyYaw(),
						payload.fallDistance(),
						payload.seed(),
						payload.formId(),
						payload.variantParam()
				);
				case IMPACT_BURST -> {
					ClientMorphTracker.Entry morphEntry = ClientMorphTracker.get(payload.playerUuid());
					if (morphEntry != null) {
						morphEntry.triggerLandingSquash(-1000L, 0.0f);
					}
					ShatterAnimManager.onImpactBurst(
							mc,
							payload.playerUuid(),
							payload.entityId(),
							payload.x(), payload.y(), payload.z(),
							payload.vx(), payload.vy(), payload.vz(),
							payload.bodyYaw(),
							payload.fallDistance(),
							payload.seed(),
							payload.formId(),
							payload.variantParam()
					);
				}
				case REFORM_COMPLETE -> ShatterAnimManager.onReformComplete(payload.playerUuid());
			}
		} catch (Throwable t) {
			disableForSession("handleMidAirDisperse", t);
		}
	}

	private static void handleShatterEvent(ShatterEventPayload payload, Minecraft mc) {
		if (disabledForSession || !PlayticleConfig.get().shatter.enabled || mc.level == null) {
			return;
		}
		try {
			ClientMorphTracker.Entry morphEntry = ClientMorphTracker.get(payload.playerUuid());
			if (morphEntry != null) {
				morphEntry.triggerLandingSquash(-1000L, 0.0f);
			}
			ShatterAnimManager.startGroundBreak(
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
		ShatterAnimManager.clear();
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
