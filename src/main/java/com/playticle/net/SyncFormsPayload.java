package com.playticle.net;

import com.playticle.PlayticleMod;
import com.playticle.morph.MorphForm;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;

public record SyncFormsPayload(List<MorphForm> forms) implements CustomPacketPayload {
	public static final Type<SyncFormsPayload> TYPE = new Type<>(PlayticleMod.id("sync_forms"));

	public static final StreamCodec<FriendlyByteBuf, SyncFormsPayload> STREAM_CODEC = StreamCodec.composite(
			MorphForm.STREAM_CODEC.apply(ByteBufCodecs.list()), SyncFormsPayload::forms,
			SyncFormsPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
