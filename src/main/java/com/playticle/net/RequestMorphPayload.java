package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Optional;

public record RequestMorphPayload(Identifier formId, Optional<String> variantParam) implements CustomPacketPayload {
	public static final Type<RequestMorphPayload> TYPE = new Type<>(PlayticleMod.id("request_morph"));

	public static final StreamCodec<FriendlyByteBuf, RequestMorphPayload> STREAM_CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC, RequestMorphPayload::formId,
			ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8), RequestMorphPayload::variantParam,
			RequestMorphPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
