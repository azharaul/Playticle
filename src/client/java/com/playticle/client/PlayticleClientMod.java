package com.playticle.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.playticle.PlayticleMod;
import com.playticle.client.render.ClientSkinResolver;
import com.playticle.client.render.MorphTextureFactory;
import com.playticle.client.ui.PaletteDebugScreen;
import com.playticle.net.OpenDebugPalettePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;

public class PlayticleClientMod implements ClientModInitializer {
	public static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(PlayticleMod.id("main"));

	public static KeyMapping radialMenuKey;
	public static KeyMapping unmorphKey;
	public static KeyMapping cycleFavoriteKey;

	private static MorphTextureFactory textureFactory;
	private static ClientSkinResolver skinResolver;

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

		textureFactory = new MorphTextureFactory();
		skinResolver = new ClientSkinResolver(textureFactory);

		ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
				PlayticleMod.id("skin_palette_cleanup"),
				new SimpleReloadListener<Void>() {
					@Override
					protected Void prepare(PreparableReloadListener.SharedState state) {
						return null;
					}

					@Override
					protected void apply(Void unused, PreparableReloadListener.SharedState state) {
						skinResolver.onResourceReload();
					}
				}
		);

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> skinResolver.onResourceReload());

		ClientPlayNetworking.registerGlobalReceiver(OpenDebugPalettePayload.TYPE, (payload, context) ->
				context.client().execute(() -> {
					Minecraft mc = context.client();
					mc.gui.setScreen(new PaletteDebugScreen(payload.targetUuid(), payload.targetName(), skinResolver));
				}));
	}

	public static MorphTextureFactory textureFactory() {
		return textureFactory;
	}

	public static ClientSkinResolver skinResolver() {
		return skinResolver;
	}
}
