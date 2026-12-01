package com.playticle.net;

import com.playticle.PlayticleMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * S2C compact gameplay state snapshot for block stealth, suspicion target, gap phasing,
 * active ability cooldown, and mid-air shatter dispersion.
 */
public record GameplayStatusPayload(
		boolean blockStealthActive,
		float maxSuspicion,
		boolean spotted,
		int suspiciousMobId,
		boolean gridSnapped,
		boolean gapPhasing,
		float gapEnergy,
		float abilityCooldownFraction,
		boolean midAirDispersed
) implements CustomPacketPayload {
	public static final Type<GameplayStatusPayload> TYPE = new Type<>(PlayticleMod.id("gameplay_status"));

	public static final StreamCodec<FriendlyByteBuf, GameplayStatusPayload> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public GameplayStatusPayload decode(FriendlyByteBuf buf) {
			boolean blockStealthActive = ByteBufCodecs.BOOL.decode(buf);
			float maxSuspicion = ByteBufCodecs.FLOAT.decode(buf);
			boolean spotted = ByteBufCodecs.BOOL.decode(buf);
			int suspiciousMobId = ByteBufCodecs.VAR_INT.decode(buf);
			boolean gridSnapped = ByteBufCodecs.BOOL.decode(buf);
			boolean gapPhasing = ByteBufCodecs.BOOL.decode(buf);
			float gapEnergy = ByteBufCodecs.FLOAT.decode(buf);
			float abilityCooldownFraction = ByteBufCodecs.FLOAT.decode(buf);
			boolean midAirDispersed = ByteBufCodecs.BOOL.decode(buf);
			return new GameplayStatusPayload(
					blockStealthActive, maxSuspicion, spotted, suspiciousMobId,
					gridSnapped, gapPhasing, gapEnergy, abilityCooldownFraction, midAirDispersed
			);
		}

		@Override
		public void encode(FriendlyByteBuf buf, GameplayStatusPayload p) {
			ByteBufCodecs.BOOL.encode(buf, p.blockStealthActive());
			ByteBufCodecs.FLOAT.encode(buf, p.maxSuspicion());
			ByteBufCodecs.BOOL.encode(buf, p.spotted());
			ByteBufCodecs.VAR_INT.encode(buf, p.suspiciousMobId());
			ByteBufCodecs.BOOL.encode(buf, p.gridSnapped());
			ByteBufCodecs.BOOL.encode(buf, p.gapPhasing());
			ByteBufCodecs.FLOAT.encode(buf, p.gapEnergy());
			ByteBufCodecs.FLOAT.encode(buf, p.abilityCooldownFraction());
			ByteBufCodecs.BOOL.encode(buf, p.midAirDispersed());
		}
	};

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
