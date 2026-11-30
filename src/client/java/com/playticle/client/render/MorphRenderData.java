package com.playticle.client.render;

import com.playticle.client.fluid.FluidSpringSolver;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.morph.MorphState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Per-frame extracted morph state attached to {@code AvatarRenderState} via Fabric's RenderStateDataKey.
 */
public record MorphRenderData(
		UUID playerUuid,
		ClientMorphTracker.Entry entry,
		MorphState state,
		ClientSkinResolver.ResolvedSkin resolvedSkin,
		long clientGameTime,
		long clientStartTick,
		float partialTick,
		float bodyRot,
		float headYRot,
		float headXRot,
		float walkPos,
		float walkSpeed,
		boolean isInWater,
		boolean onGround,
		boolean solidified,
		float solidifiedYaw,
		long landingSquashStartTick,
		float landingImpactSpeed
) {
	public static final RenderStateDataKey<@Nullable MorphRenderData> KEY = RenderStateDataKey.create(() -> "playticle:morph_render_data");

	public static MorphRenderData fromTracker(
			UUID uuid,
			ClientMorphTracker.Entry entry,
			ClientSkinResolver.ResolvedSkin skin,
			long gameTime,
			float partialTick,
			float bodyRot,
			float headYRot,
			float headXRot,
			float walkPos,
			float walkSpeed,
			boolean isInWater,
			boolean onGround
	) {
		return new MorphRenderData(
				uuid,
				entry,
				entry.state(),
				skin,
				gameTime,
				entry.clientStartTick(),
				partialTick,
				bodyRot,
				headYRot,
				headXRot,
				walkPos,
				walkSpeed,
				isInWater,
				onGround,
				entry.isSolidified(),
				entry.solidifiedYaw(),
				entry.landingSquashStartTick(),
				entry.landingImpactSpeed()
		);
	}

	public float elapsedTicks() {
		if (clientStartTick < 0L) {
			return -1.0f;
		}
		return (clientGameTime - clientStartTick) + partialTick;
	}

	public boolean isTransitioning() {
		if (clientStartTick < 0L || !state.fluidTransition() || state.transitionDurationTicks() <= 0) {
			return false;
		}
		float elapsed = elapsedTicks();
		return elapsed >= 0.0f && elapsed < state.transitionDurationTicks();
	}

	public boolean hasActiveMorphOrTransition() {
		return state.isMorphed()
				|| isTransitioning()
				|| (landingSquashStartTick >= 0L && (clientGameTime - landingSquashStartTick) < FluidSpringSolver.LANDING_DURATION_TICKS);
	}
}
