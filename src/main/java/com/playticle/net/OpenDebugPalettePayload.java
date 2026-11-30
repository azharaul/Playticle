package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

public record OpenDebugPalettePayload(UUID targetUuid, String targetName) implements CustomPacketPayload {
	public static final Type<OpenDebugPalettePayload> TYPE = new Type<>(PlayticleMod.id("open_debug_palette"));

	public static final StreamCodec<FriendlyByteBuf, OpenDebugPalettePayload> STREAM_CODEC = StreamCodec.composite(
			UUIDUtil.STREAM_CODEC, OpenDebugPalettePayload::targetUuid,
			ByteBufCodecs.STRING_UTF8, OpenDebugPalettePayload::targetName,
			OpenDebugPalettePayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
