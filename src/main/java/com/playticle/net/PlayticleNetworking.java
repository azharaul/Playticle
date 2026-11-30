package com.playticle.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

public final class PlayticleNetworking {
	private static boolean payloadsRegistered = false;

	private PlayticleNetworking() {}

	public static void registerPayloads() {
		if (payloadsRegistered) {
			return;
		}
		payloadsRegistered = true;
		PayloadTypeRegistry.clientboundPlay().register(OpenDebugPalettePayload.TYPE, OpenDebugPalettePayload.STREAM_CODEC);
	}

	public static void sendOpenDebugPalette(ServerPlayer recipient, ServerPlayer target) {
		if (ServerPlayNetworking.canSend(recipient, OpenDebugPalettePayload.TYPE)) {
			ServerPlayNetworking.send(recipient, new OpenDebugPalettePayload(target.getUUID(), target.getGameProfile().name()));
		}
	}
}
