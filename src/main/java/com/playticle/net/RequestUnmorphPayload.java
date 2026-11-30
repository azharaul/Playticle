package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record RequestUnmorphPayload() implements CustomPacketPayload {
	public static final RequestUnmorphPayload INSTANCE = new RequestUnmorphPayload();
	public static final Type<RequestUnmorphPayload> TYPE = new Type<>(PlayticleMod.id("request_unmorph"));

	public static final StreamCodec<FriendlyByteBuf, RequestUnmorphPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
