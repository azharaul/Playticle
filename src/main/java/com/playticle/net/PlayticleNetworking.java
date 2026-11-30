package com.playticle.net;

import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphManager;
import com.playticle.morph.MorphState;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

public final class PlayticleNetworking {
	private static boolean registered = false;

	private PlayticleNetworking() {}

	public static void registerPayloads() {
		if (registered) {
			return;
		}
		registered = true;

		// S2C
		PayloadTypeRegistry.clientboundPlay().register(OpenDebugPalettePayload.TYPE, OpenDebugPalettePayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(DebugFluidPayload.TYPE, DebugFluidPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MorphUpdatePayload.TYPE, MorphUpdatePayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(SyncFormsPayload.TYPE, SyncFormsPayload.STREAM_CODEC);

		// C2S
		PayloadTypeRegistry.serverboundPlay().register(RequestMorphPayload.TYPE, RequestMorphPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(RequestMorphTargetEntityPayload.TYPE, RequestMorphTargetEntityPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(RequestUnmorphPayload.TYPE, RequestUnmorphPayload.STREAM_CODEC);

		ServerPlayNetworking.registerGlobalReceiver(RequestMorphPayload.TYPE, (payload, context) ->
				context.server().execute(() ->
						MorphManager.handleClientRequestMorph(context.player(), payload.formId(), payload.variantParam().orElse(null))
				));

		ServerPlayNetworking.registerGlobalReceiver(RequestMorphTargetEntityPayload.TYPE, (payload, context) ->
				context.server().execute(() ->
						MorphManager.handleClientRequestMorphTargetEntity(context.player(), payload.entityId())
				));

		ServerPlayNetworking.registerGlobalReceiver(RequestUnmorphPayload.TYPE, (payload, context) ->
				context.server().execute(() ->
						MorphManager.handleClientRequestUnmorph(context.player())
				));
	}

	public static void sendOpenDebugPalette(ServerPlayer recipient, ServerPlayer target) {
		if (ServerPlayNetworking.canSend(recipient, OpenDebugPalettePayload.TYPE)) {
			ServerPlayNetworking.send(recipient, new OpenDebugPalettePayload(target.getUUID(), target.getGameProfile().name()));
		}
	}

	public static void sendMorphUpdate(ServerPlayer recipient, ServerPlayer subject, MorphState state) {
		if (ServerPlayNetworking.canSend(recipient, MorphUpdatePayload.TYPE)) {
			long serverTick = subject.level().getGameTime();
			ServerPlayNetworking.send(recipient, new MorphUpdatePayload(subject.getUUID(), subject.getId(), state, serverTick));
		}
	}

	public static void sendSyncForms(ServerPlayer recipient, List<MorphForm> forms) {
		if (ServerPlayNetworking.canSend(recipient, SyncFormsPayload.TYPE)) {
			ServerPlayNetworking.send(recipient, new SyncFormsPayload(forms));
		}
	}

	public static void sendDebugFluid(ServerPlayer recipient, Optional<Identifier> from, Optional<Identifier> to, boolean stop) {
		if (ServerPlayNetworking.canSend(recipient, DebugFluidPayload.TYPE)) {
			ServerPlayNetworking.send(recipient, new DebugFluidPayload(from, to, stop));
		}
	}
}
