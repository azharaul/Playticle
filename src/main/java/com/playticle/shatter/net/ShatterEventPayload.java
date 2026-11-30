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
 * S2C shatter impact event carrying only deterministic trigger parameters (zero pixels or colors).
 */
public record ShatterEventPayload(
		UUID playerUuid,
		int entityId,
		double x,
		double y,
		double z,
		float bodyYaw,
		int fallDistanceTenths,
		long seed,
		boolean fatal,
		Optional<Identifier> formId,
		Optional<String> variantParam,
		long serverGameTime
) implements CustomPacketPayload {
	public static final Type<ShatterEventPayload> TYPE = new Type<>(PlayticleMod.id("shatter_event"));

	public static final StreamCodec<RegistryFriendlyByteBuf, ShatterEventPayload> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public ShatterEventPayload decode(RegistryFriendlyByteBuf buf) {
			UUID playerUuid = UUIDUtil.STREAM_CODEC.decode(buf);
			int entityId = ByteBufCodecs.VAR_INT.decode(buf);
			double x = ByteBufCodecs.DOUBLE.decode(buf);
			double y = ByteBufCodecs.DOUBLE.decode(buf);
			double z = ByteBufCodecs.DOUBLE.decode(buf);
			float bodyYaw = ByteBufCodecs.FLOAT.decode(buf);
			int fallTenths = ByteBufCodecs.VAR_INT.decode(buf);
			long seed = ByteBufCodecs.VAR_LONG.decode(buf);
			boolean fatal = ByteBufCodecs.BOOL.decode(buf);
			Optional<Identifier> formId = ByteBufCodecs.optional(Identifier.STREAM_CODEC).decode(buf);
			Optional<String> variant = ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).decode(buf);
			long serverGameTime = ByteBufCodecs.VAR_LONG.decode(buf);
			return new ShatterEventPayload(playerUuid, entityId, x, y, z, bodyYaw, fallTenths, seed, fatal, formId, variant, serverGameTime);
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, ShatterEventPayload p) {
			UUIDUtil.STREAM_CODEC.encode(buf, p.playerUuid());
			ByteBufCodecs.VAR_INT.encode(buf, p.entityId());
			ByteBufCodecs.DOUBLE.encode(buf, p.x());
			ByteBufCodecs.DOUBLE.encode(buf, p.y());
			ByteBufCodecs.DOUBLE.encode(buf, p.z());
			ByteBufCodecs.FLOAT.encode(buf, p.bodyYaw());
			ByteBufCodecs.VAR_INT.encode(buf, p.fallDistanceTenths());
			ByteBufCodecs.VAR_LONG.encode(buf, p.seed());
			ByteBufCodecs.BOOL.encode(buf, p.fatal());
			ByteBufCodecs.optional(Identifier.STREAM_CODEC).encode(buf, p.formId());
			ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).encode(buf, p.variantParam());
			ByteBufCodecs.VAR_LONG.encode(buf, p.serverGameTime());
		}
	};

	public float fallDistance() {
		return fallDistanceTenths * 0.1f;
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
