package com.playticle.morph;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.Function;

/**
 * Authoritative morph state for a player, persisted via Fabric data attachments and synced via packets.
 */
public record MorphState(
		Optional<Identifier> formId,
		Optional<Identifier> previousFormId,
		Optional<String> variantParam,
		Optional<String> previousVariantParam,
		long transitionStartTick,
		int transitionDurationTicks,
		float swapFraction,
		boolean fluidTransition
) {
	public static final MorphState HUMAN = new MorphState(
			Optional.empty(),
			Optional.empty(),
			Optional.empty(),
			Optional.empty(),
			-1L,
			0,
			0.40f,
			false
	);

	public static final Codec<MorphState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Identifier.CODEC.optionalFieldOf("form_id").forGetter(MorphState::formId),
			Identifier.CODEC.optionalFieldOf("previous_form_id").forGetter(MorphState::previousFormId),
			Codec.STRING.optionalFieldOf("variant_param").forGetter(MorphState::variantParam),
			Codec.STRING.optionalFieldOf("previous_variant_param").forGetter(MorphState::previousVariantParam),
			Codec.LONG.optionalFieldOf("transition_start_tick", -1L).forGetter(MorphState::transitionStartTick),
			Codec.INT.optionalFieldOf("transition_duration_ticks", 0).forGetter(MorphState::transitionDurationTicks),
			Codec.FLOAT.optionalFieldOf("swap_fraction", 0.40f).forGetter(MorphState::swapFraction),
			Codec.BOOL.optionalFieldOf("fluid_transition", true).forGetter(MorphState::fluidTransition)
	).apply(instance, MorphState::new));

	public static final StreamCodec<FriendlyByteBuf, MorphState> STREAM_CODEC = StreamCodec.of(
			(buf, state) -> {
				ByteBufCodecs.optional(Identifier.STREAM_CODEC).encode(buf, state.formId());
				ByteBufCodecs.optional(Identifier.STREAM_CODEC).encode(buf, state.previousFormId());
				ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).encode(buf, state.variantParam());
				ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).encode(buf, state.previousVariantParam());
				buf.writeVarLong(state.transitionStartTick());
				buf.writeVarInt(state.transitionDurationTicks());
				buf.writeFloat(state.swapFraction());
				buf.writeBoolean(state.fluidTransition());
			},
			buf -> new MorphState(
					ByteBufCodecs.optional(Identifier.STREAM_CODEC).decode(buf),
					ByteBufCodecs.optional(Identifier.STREAM_CODEC).decode(buf),
					ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).decode(buf),
					ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).decode(buf),
					buf.readVarLong(),
					buf.readVarInt(),
					buf.readFloat(),
					buf.readBoolean()
			)
	);

	private static volatile Function<Player, @Nullable Identifier> clientHitboxResolver = player -> null;

	public static void setClientHitboxResolver(Function<Player, @Nullable Identifier> resolver) {
		clientHitboxResolver = resolver;
	}

	public boolean isMorphed() {
		return formId.isPresent();
	}

	public long swapTickOffset() {
		if (!fluidTransition || transitionDurationTicks <= 0) {
			return 0L;
		}
		return Math.max(0L, Math.round(transitionDurationTicks * swapFraction));
	}

	public boolean hasReachedSwap(long currentGameTick) {
		if (transitionStartTick < 0L || !fluidTransition || transitionDurationTicks <= 0) {
			return true;
		}
		return currentGameTick >= transitionStartTick + swapTickOffset();
	}

	public boolean isTransitioning(long currentGameTick) {
		if (transitionStartTick < 0L || transitionDurationTicks <= 0) {
			return false;
		}
		long elapsed = currentGameTick - transitionStartTick;
		return elapsed >= 0L && elapsed < transitionDurationTicks;
	}

	public @Nullable Identifier activeHitboxFormId(long currentGameTick) {
		if (hasReachedSwap(currentGameTick)) {
			return formId.orElse(null);
		}
		return previousFormId.orElse(null);
	}

	/**
	 * Strips transient transition timing when persisting to disk so relogging renders the settled form immediately.
	 */
	public MorphState settledCopy() {
		return new MorphState(formId, Optional.empty(), variantParam, Optional.empty(), -1L, 0, swapFraction, false);
	}

	public static @Nullable Identifier resolveHitboxFormId(Player player) {
		if (player.level().isClientSide()) {
			return clientHitboxResolver.apply(player);
		}
		MorphState state = MorphAttachments.get(player);
		return state.activeHitboxFormId(player.level().getGameTime());
	}
}
