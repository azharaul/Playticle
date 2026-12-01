package com.playticle.shatter.net;

import com.playticle.PlayticleMod;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Optional;
import java.util.UUID;

/**
 * S2C mid-air shatter lifecycle event: player disperses into skin-colored voxels while falling,
 * bursts radially on impact, and reforms back into one piece.
 */
public record MidAirDispersePayload(
		UUID playerUuid,
		int entityId,
		Phase phase,
		double x,
		double y,
		double z,
		double vx,
		double vy,
		double vz,
		float bodyYaw,
		float fallDistance,
		long seed,
		Optional<Identifier> formId,
		Optional<String> variantParam
) implements CustomPacketPayload {
	public enum Phase {
		DISPERSE_AIR,
		IMPACT_BURST,
		REFORM_COMPLETE
	}

	public static final Type<MidAirDispersePayload> TYPE = new Type<>(PlayticleMod.id("mid_air_disperse"));

	public static final StreamCodec<RegistryFriendlyByteBuf, MidAirDispersePayload> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public MidAirDispersePayload decode(RegistryFriendlyByteBuf buf) {
			UUID uuid = UUIDUtil.STREAM_CODEC.decode(buf);
			int entityId = ByteBufCodecs.VAR_INT.decode(buf);
			int phaseOrd = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), 0, Phase.values().length - 1);
			Phase phase = Phase.values()[phaseOrd];
			double x = ByteBufCodecs.DOUBLE.decode(buf);
			double y = ByteBufCodecs.DOUBLE.decode(buf);
			double z = ByteBufCodecs.DOUBLE.decode(buf);
			double vx = ByteBufCodecs.DOUBLE.decode(buf);
			double vy = ByteBufCodecs.DOUBLE.decode(buf);
			double vz = ByteBufCodecs.DOUBLE.decode(buf);
			float bodyYaw = ByteBufCodecs.FLOAT.decode(buf);
			float fallDist = ByteBufCodecs.FLOAT.decode(buf);
			long seed = ByteBufCodecs.VAR_LONG.decode(buf);
			Optional<Identifier> formId = ByteBufCodecs.optional(Identifier.STREAM_CODEC).decode(buf);
			Optional<String> variant = ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).decode(buf);
			return new MidAirDispersePayload(uuid, entityId, phase, x, y, z, vx, vy, vz, bodyYaw, fallDist, seed, formId, variant);
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, MidAirDispersePayload p) {
			UUIDUtil.STREAM_CODEC.encode(buf, p.playerUuid());
			ByteBufCodecs.VAR_INT.encode(buf, p.entityId());
			ByteBufCodecs.VAR_INT.encode(buf, p.phase().ordinal());
			ByteBufCodecs.DOUBLE.encode(buf, p.x());
			ByteBufCodecs.DOUBLE.encode(buf, p.y());
			ByteBufCodecs.DOUBLE.encode(buf, p.z());
			ByteBufCodecs.DOUBLE.encode(buf, p.vx());
			ByteBufCodecs.DOUBLE.encode(buf, p.vy());
			ByteBufCodecs.DOUBLE.encode(buf, p.vz());
			ByteBufCodecs.FLOAT.encode(buf, p.bodyYaw());
			ByteBufCodecs.FLOAT.encode(buf, p.fallDistance());
			ByteBufCodecs.VAR_LONG.encode(buf, p.seed());
			ByteBufCodecs.optional(Identifier.STREAM_CODEC).encode(buf, p.formId());
			ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).encode(buf, p.variantParam());
		}
	};

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
