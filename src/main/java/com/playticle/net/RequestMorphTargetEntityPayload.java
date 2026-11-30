package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * C2S payload sent when the player presses the crosshair target morph keybind
 * while aiming directly at an in-world living entity.
 */
public record RequestMorphTargetEntityPayload(int entityId) implements CustomPacketPayload {
	public static final Type<RequestMorphTargetEntityPayload> TYPE = new Type<>(PlayticleMod.id("request_morph_target"));

	public static final StreamCodec<FriendlyByteBuf, RequestMorphTargetEntityPayload> STREAM_CODEC = StreamCodec.of(
			(buf, p) -> buf.writeVarInt(p.entityId()),
			buf -> new RequestMorphTargetEntityPayload(buf.readVarInt())
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
