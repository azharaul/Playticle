package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Optional;

public record DebugFluidPayload(
		Optional<Identifier> fromForm,
		Optional<Identifier> toForm,
		boolean stop
) implements CustomPacketPayload {
	public static final Type<DebugFluidPayload> TYPE = new Type<>(PlayticleMod.id("debug_fluid"));

	public static final StreamCodec<FriendlyByteBuf, DebugFluidPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.optional(Identifier.STREAM_CODEC), DebugFluidPayload::fromForm,
			ByteBufCodecs.optional(Identifier.STREAM_CODEC), DebugFluidPayload::toForm,
			ByteBufCodecs.BOOL, DebugFluidPayload::stop,
			DebugFluidPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
