package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * C2S payload toggling block-grid snap alignment while disguised as a block.
 */
public record ToggleGridSnapPayload() implements CustomPacketPayload {
	public static final ToggleGridSnapPayload INSTANCE = new ToggleGridSnapPayload();
	public static final Type<ToggleGridSnapPayload> TYPE = new Type<>(PlayticleMod.id("toggle_grid_snap"));
	public static final StreamCodec<FriendlyByteBuf, ToggleGridSnapPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
