package com.playticle;

import com.playticle.command.PlayticleCommands;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphAttachments;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphManager;
import com.playticle.net.PlayticleNetworking;
import com.playticle.shatter.ShatterModule;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PlayticleMod implements ModInitializer {
	public static final String MOD_ID = "playticle";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Initializing Playticle (Shape. Transform. Survive.)");
		PlayticleConfig.load();
		MorphAttachments.init();
		MorphFormRegistry.registerReloadListener();
		PlayticleNetworking.registerPayloads();
		MorphManager.registerEvents();
		ShatterModule.init();
		PlayticleCommands.register();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
