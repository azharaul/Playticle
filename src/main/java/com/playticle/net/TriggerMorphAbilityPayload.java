package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * C2S payload sent when the player triggers their morph's signature active ability ({@code R})
 * or gap slipstream dash.
 */
public record TriggerMorphAbilityPayload(byte action) implements CustomPacketPayload {
	public static final byte ACTION_MORPH_ABILITY = 0;
	public static final byte ACTION_GAP_DASH = 1;

	public static final Type<TriggerMorphAbilityPayload> TYPE = new Type<>(PlayticleMod.id("trigger_morph_ability"));
	public static final StreamCodec<FriendlyByteBuf, TriggerMorphAbilityPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BYTE, TriggerMorphAbilityPayload::action,
			TriggerMorphAbilityPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
