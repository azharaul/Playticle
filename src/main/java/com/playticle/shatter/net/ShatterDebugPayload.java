package com.playticle.shatter.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * S2C debug control payload for `/playticle debug shatter loop` and `/playticle debug crumble`.
 */
public record ShatterDebugPayload(
		Action action
) implements CustomPacketPayload {
	public enum Action {
		TOGGLE_LOOP,
		STOP_LOOP,
		PREVIEW_CRUMBLE
	}

	public static final Type<ShatterDebugPayload> TYPE = new Type<>(PlayticleMod.id("shatter_debug"));

	public static final StreamCodec<RegistryFriendlyByteBuf, ShatterDebugPayload> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public ShatterDebugPayload decode(RegistryFriendlyByteBuf buf) {
			int idx = ByteBufCodecs.VAR_INT.decode(buf);
			Action[] values = Action.values();
			Action act = (idx >= 0 && idx < values.length) ? values[idx] : Action.STOP_LOOP;
			return new ShatterDebugPayload(act);
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, ShatterDebugPayload p) {
			ByteBufCodecs.VAR_INT.encode(buf, p.action().ordinal());
		}
	};

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
