package com.playticle.net;

import com.playticle.PlayticleMod;
import com.playticle.morph.MorphState;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

public record MorphUpdatePayload(
		UUID playerUuid,
		int entityId,
		MorphState state,
		long serverCurrentTick
) implements CustomPacketPayload {
	public static final Type<MorphUpdatePayload> TYPE = new Type<>(PlayticleMod.id("morph_update"));

	public static final StreamCodec<FriendlyByteBuf, MorphUpdatePayload> STREAM_CODEC = StreamCodec.composite(
			UUIDUtil.STREAM_CODEC, MorphUpdatePayload::playerUuid,
			ByteBufCodecs.VAR_INT, MorphUpdatePayload::entityId,
			MorphState.STREAM_CODEC, MorphUpdatePayload::state,
			ByteBufCodecs.VAR_LONG, MorphUpdatePayload::serverCurrentTick,
			MorphUpdatePayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
