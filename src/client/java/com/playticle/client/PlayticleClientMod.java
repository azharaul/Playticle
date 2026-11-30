package com.playticle.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.playticle.PlayticleMod;
import com.playticle.client.fluid.ClientFluidDebugManager;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.client.morph.MorphTargetRaycaster;
import com.playticle.client.render.ClientSkinResolver;
import com.playticle.client.render.MorphRenderDispatcher;
import com.playticle.client.render.MorphTextureFactory;
import com.playticle.client.ui.MorphUiHelper;
import com.playticle.client.ui.PaletteDebugScreen;
import com.playticle.client.ui.RadialMenuScreen;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.net.DebugFluidPayload;
import com.playticle.net.MorphUpdatePayload;
import com.playticle.net.OpenDebugPalettePayload;
import com.playticle.net.RequestMorphTargetEntityPayload;
import com.playticle.net.RequestUnmorphPayload;
import com.playticle.net.SyncFormsPayload;
import com.playticle.shatter.client.ShatterClientModule;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;

public class PlayticleClientMod implements ClientModInitializer {
	public static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(PlayticleMod.id("main"));

	public static KeyMapping radialMenuKey;
	public static KeyMapping unmorphKey;
	public static KeyMapping cycleFavoriteKey;
	public static KeyMapping morphTargetKey;

	private static MorphTextureFactory textureFactory;
	private static ClientSkinResolver skinResolver;
	private static boolean wasRadialDown = false;

	@Override
	public void onInitializeClient() {
		PlayticleMod.LOGGER.info("Initializing Playticle Client");

		radialMenuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.playticle.radial_menu",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_G,
				KEY_CATEGORY
		));
		unmorphKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.playticle.unmorph",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_H,
				KEY_CATEGORY
		));
		cycleFavoriteKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.playticle.cycle_favorite",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_J,
				KEY_CATEGORY
		));
		morphTargetKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.playticle.morph_target",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_V,
				KEY_CATEGORY
		));

		textureFactory = new MorphTextureFactory();
		skinResolver = new ClientSkinResolver(textureFactory);
		ClientMorphTracker.init();

		ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
				PlayticleMod.id("skin_palette_cleanup"),
				new SimpleReloadListener<Void>() {
					@Override
					protected Void prepare(PreparableReloadListener.SharedState state) {
						return null;
					}

					@Override
					protected void apply(Void unused, PreparableReloadListener.SharedState state) {
						com.playticle.client.render.EntityMorphRenderer.clearDummyCache();
						com.playticle.client.render.BoatMorphRenderer.clearCache();
						skinResolver.onResourceReload();
					}
				}
		);

		LivingEntityFeatureRenderEvents.ALLOW_CAPE_RENDER.register(state ->
				!(PlayticleConfig.get().hideCapeWhenMorphed && MorphRenderDispatcher.isMorphed(state)));

		LevelRenderEvents.START_MAIN.register(ctx -> ClientMorphTracker.beginRenderFrame());
		HudElementRegistry.addLast(PlayticleMod.id("fluid_debug_hud"), ClientFluidDebugManager::extractHudOverlay);
		HudElementRegistry.addLast(PlayticleMod.id("crosshair_target_hud"), PlayticleClientMod::extractCrosshairTargetHud);

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.level != null) {
				ClientMorphTracker.tick(client.level);
				ClientFluidDebugManager.tick(client);
				if (client.gui.screen() == null && client.player != null) {
					boolean clickedRadial = false;
					while (radialMenuKey.consumeClick()) {
						clickedRadial = true;
					}
					boolean radialDown = radialMenuKey.isDown();
					if (clickedRadial || (radialDown && !wasRadialDown)) {
						wasRadialDown = true;
						client.gui.setScreen(new RadialMenuScreen());
					} else {
						wasRadialDown = radialDown;
					}
					while (morphTargetKey.consumeClick()) {
						MorphTargetRaycaster.CrosshairTarget target = MorphTargetRaycaster.findCrosshairTarget(client, 16.0);
						if (target != null) {
							ClientPlayNetworking.send(new RequestMorphTargetEntityPayload(target.entity().getId()));
						}
					}
				} else {
					wasRadialDown = false;
					while (radialMenuKey.consumeClick()) {
						// Drain buffered clicks while a screen is active
					}
					while (morphTargetKey.consumeClick()) {
						// Ignore crosshair morph clicks while a screen is open
					}
				}
				while (unmorphKey.consumeClick()) {
					if (client.player != null) {
						ClientPlayNetworking.send(RequestUnmorphPayload.INSTANCE);
					}
				}
				while (cycleFavoriteKey.consumeClick()) {
					if (client.player != null) {
						MorphUiHelper.cycleNextFavorite(client);
					}
				}
			}
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ClientFluidDebugManager.stop(client);
			com.playticle.client.render.EntityMorphRenderer.clearDummyCache();
			com.playticle.client.render.BoatMorphRenderer.clearCache();
			skinResolver.onResourceReload();
			ClientMorphTracker.clear();
		});

		ClientEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
			if (entity instanceof net.minecraft.world.entity.player.Player player) {
				skinResolver.onPlayerLeft(player.getUUID());
				ClientMorphTracker.onPlayerUnload(player.getUUID());
			}
		});

		ClientPlayNetworking.registerGlobalReceiver(OpenDebugPalettePayload.TYPE, (payload, context) ->
				context.client().execute(() -> {
					Minecraft mc = context.client();
					mc.gui.setScreen(new PaletteDebugScreen(payload.targetUuid(), payload.targetName(), skinResolver));
				}));

		ClientPlayNetworking.registerGlobalReceiver(DebugFluidPayload.TYPE, (payload, context) ->
				context.client().execute(() -> ClientFluidDebugManager.handlePayload(payload, context.client())));

		ClientPlayNetworking.registerGlobalReceiver(MorphUpdatePayload.TYPE, (payload, context) ->
				context.client().execute(() -> ClientMorphTracker.onMorphUpdate(payload, context.client())));

		ClientPlayNetworking.registerGlobalReceiver(SyncFormsPayload.TYPE, (payload, context) ->
				context.client().execute(() -> MorphFormRegistry.applySyncedForms(payload.forms())));

		ShatterClientModule.init();
	}

	private static void extractCrosshairTargetHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null || mc.gui.screen() != null) {
			return;
		}
		MorphTargetRaycaster.CrosshairTarget target = MorphTargetRaycaster.findCrosshairTarget(mc, 16.0);
		if (target == null) {
			return;
		}
		String keyLabel = morphTargetKey.getTranslatedKeyMessage().getString();
		String text = "[" + keyLabel + "] Morph: " + target.displayName();
		int cx = graphics.guiWidth() / 2;
		int y = graphics.guiHeight() / 2 + 16;
		int color = (skinResolver.resolvePlayer(mc.player).palette().highlight() & 0x00FFFFFF) | 0xFF000000;
		graphics.centeredText(mc.font, text, cx, y, color);
	}

	public static MorphTextureFactory textureFactory() {
		return textureFactory;
	}

	public static ClientSkinResolver skinResolver() {
		return skinResolver;
	}
}
