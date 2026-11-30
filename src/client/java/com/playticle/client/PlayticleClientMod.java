package com.playticle.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.playticle.PlayticleMod;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

public class PlayticleClientMod implements ClientModInitializer {
	public static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(PlayticleMod.id("main"));

	public static KeyMapping radialMenuKey;
	public static KeyMapping unmorphKey;
	public static KeyMapping cycleFavoriteKey;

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
	}
}
