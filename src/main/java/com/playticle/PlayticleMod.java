package com.playticle;

import com.playticle.command.PlayticleCommands;
import com.playticle.net.PlayticleNetworking;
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
		PlayticleNetworking.registerPayloads();
		PlayticleCommands.register();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
