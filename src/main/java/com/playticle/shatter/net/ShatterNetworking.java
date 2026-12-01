package com.playticle.shatter.net;

import com.playticle.morph.MorphAttachments;
import com.playticle.morph.MorphState;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * Payload registration and S2C broadcasting helpers for the Shatter module.
 */
public final class ShatterNetworking {
	private static boolean registered = false;

	private ShatterNetworking() {}

	public static void registerPayloads() {
		if (registered) {
			return;
		}
		registered = true;
		PayloadTypeRegistry.clientboundPlay().register(ShatterEventPayload.TYPE, ShatterEventPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ShatterDebugPayload.TYPE, ShatterDebugPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MidAirDispersePayload.TYPE, MidAirDispersePayload.STREAM_CODEC);
	}

	public static void broadcastShatter(ServerPlayer target, double fallDistance, long seed, boolean fatal) {
		MorphState state = MorphAttachments.get(target);
		int fallTenths = Math.max(0, (int) Math.round(fallDistance * 10.0));
		ShatterEventPayload payload = new ShatterEventPayload(
				target.getUUID(),
				target.getId(),
				target.getX(),
				target.getY(),
				target.getZ(),
				target.yBodyRot,
				fallTenths,
				seed,
				fatal,
				state.formId(),
				state.variantParam(),
				target.level().getGameTime()
		);
		if (ServerPlayNetworking.canSend(target, ShatterEventPayload.TYPE)) {
			ServerPlayNetworking.send(target, payload);
		}
		for (ServerPlayer watcher : PlayerLookup.tracking(target)) {
			if (watcher != target && ServerPlayNetworking.canSend(watcher, ShatterEventPayload.TYPE)) {
				ServerPlayNetworking.send(watcher, payload);
			}
		}
	}

	public static void sendDebugAction(ServerPlayer recipient, ShatterDebugPayload.Action action) {
		if (ServerPlayNetworking.canSend(recipient, ShatterDebugPayload.TYPE)) {
			ServerPlayNetworking.send(recipient, new ShatterDebugPayload(action));
		}
	}
}
