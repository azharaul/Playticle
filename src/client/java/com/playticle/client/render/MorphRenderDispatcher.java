package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.playticle.PlayticleMod;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.client.fluid.FluidDeformer;
import com.playticle.client.fluid.FluidSpringSolver;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.GapPhaseManager;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central client-side orchestrator for extracting and submitting morphed player visuals,
 * integrating the Fluid Morph Engine for transitions and landing squash.
 * Falls back gracefully to normal vanilla player rendering if any form fails.
 */
public final class MorphRenderDispatcher {
	private static final Set<Identifier> LOGGED_RENDER_FAILURES = ConcurrentHashMap.newKeySet();
	private static final FluidDeformer.EllipsoidBounds HUMAN_BOUNDS = FluidDeformer.EllipsoidBounds.fromDimensions(0.6f, 1.8f);
	private static final RenderStateDataKey<Boolean> GAP_SQUEEZE_KEY = RenderStateDataKey.create(() -> "playticle:gap_squeeze");

	private MorphRenderDispatcher() {}

	public static void extract(AbstractClientPlayer player, AvatarRenderState state, float partialTicks) {
		boolean squeezing = player.isShiftKeyDown() && GapPhaseManager.isInsideAnyGapBlock(player);
		state.setData(GAP_SQUEEZE_KEY, squeezing);

		ClientMorphTracker.Entry entry = ClientMorphTracker.get(player.getUUID());
		if (entry == null) {
			state.setData(MorphRenderData.KEY, null);
			return;
		}
		MorphState morphState = entry.state();
		long gameTime = player.level().getGameTime();
		boolean transitioning = entry.clientStartTick() >= 0L
				&& morphState.fluidTransition()
				&& morphState.transitionDurationTicks() > 0
				&& (gameTime - entry.clientStartTick()) >= 0L
				&& (gameTime - entry.clientStartTick()) < morphState.transitionDurationTicks();

		boolean landingSquash = entry.landingSquashStartTick() >= 0L
				&& (gameTime - entry.landingSquashStartTick()) < FluidSpringSolver.LANDING_DURATION_TICKS;

		if (!morphState.isMorphed() && !transitioning && !landingSquash) {
			state.setData(MorphRenderData.KEY, null);
			return;
		}

		ClientSkinResolver.ResolvedSkin resolvedSkin = PlayticleClientMod.skinResolver().resolvePlayer(player);
		MorphRenderData data = MorphRenderData.fromTracker(
				player.getUUID(),
				entry,
				resolvedSkin,
				gameTime,
				partialTicks,
				state.bodyRot,
				state.yRot,
				state.xRot,
				state.walkAnimationPos,
				state.walkAnimationSpeed,
				state.isInWater,
				player.onGround()
		);
		state.setData(MorphRenderData.KEY, data);
	}

	public static boolean isMorphed(AvatarRenderState state) {
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		return data != null && data.hasActiveMorphOrTransition();
	}

	public static boolean isNonHumanoidMorph(AvatarRenderState state) {
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null || !data.hasActiveMorphOrTransition()) {
			return false;
		}
		Identifier formId = activeVisualFormId(data);
		if (formId == null) {
			return false;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		return form != null && form.type() != MorphForm.FormType.ELYTRA;
	}

	public static boolean hasSettledBodyWings(AvatarRenderState state) {
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null || data.isTransitioning()) {
			return false;
		}
		Identifier id = data.state().formId().orElse(null);
		if (id == null) {
			return false;
		}
		MorphForm form = MorphFormRegistry.get(id);
		return form != null && form.type() == MorphForm.FormType.ELYTRA;
	}

	public static boolean isGapSqueezing(AvatarRenderState state) {
		Boolean b = state.getData(GAP_SQUEEZE_KEY);
		return Boolean.TRUE.equals(b);
	}

	public static boolean shouldHideShadow(AvatarRenderState state) {
		if (!PlayticleConfig.get().hideBlockMorphShadow) {
			return false;
		}
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null || !data.hasActiveMorphOrTransition() || data.isTransitioning()) {
			return false;
		}
		Identifier id = data.state().formId().orElse(null);
		if (id == null) {
			return false;
		}
		MorphForm form = MorphFormRegistry.get(id);
		return form != null && (form.type() == MorphForm.FormType.BLOCK_SKIN || form.type() == MorphForm.FormType.BLOCK_MIMIC);
	}

	public static float getShadowRadius(AvatarRenderState state, float originalRadius) {
		if (shouldHideShadow(state)) {
			return 0.0f;
		}
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null || !data.hasActiveMorphOrTransition()) {
			return originalRadius;
		}
		Identifier formId = activeVisualFormId(data);
		if (formId == null) {
			return originalRadius;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		if (form == null) {
			return originalRadius;
		}
		return Math.max(0.25f, form.dimensions().width() * 0.55f);
	}

	public static boolean submit(
			AvatarRenderState state,
			Object rawModel,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera
	) {
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null || !data.hasActiveMorphOrTransition()) {
			return false;
		}

		if (state.isInvisible && state.isInvisibleToPlayer && !state.appearsGlowing()) {
			submitDecorations(state, poseStack, collector, camera);
			return true;
		}

		PlayticleConfig cfg = PlayticleConfig.get();
		int overlayCoords = LivingEntityRenderer.getOverlayCoords(state, 0.0f);
		int baseTint = (state.isInvisible && !state.isInvisibleToPlayer) ? 0x26FFFFFF : 0xFFFFFFFF;

		try {
			// 1. Check active Fluid Morph transition (F1)
			if (data.isTransitioning() && cfg.fluidEnabled) {
				FluidSpringSolver.FluidParams params = FluidSpringSolver.FluidParams.fromConfig(cfg);
				FluidSpringSolver.FluidFrame frame = FluidSpringSolver.evaluateTransition(data.elapsedTicks(), params);
				if (frame.active()) {
					boolean withinLod = state.distanceToCameraSq <= (double) cfg.lodDistance * cfg.lodDistance
							&& ClientMorphTracker.tryAcquireDeformedSlot(cfg.maxDeformedPlayers);
					renderTransition(state, data, rawModel, poseStack, collector, camera, overlayCoords, baseTint, frame, cfg, withinLod);
					submitDecorations(state, poseStack, collector, camera);
					return true;
				}
			}

			// 2. Check active Jelly Landing squash (F5)
			if (cfg.landingSquash && data.landingSquashStartTick() >= 0L) {
				float landElapsed = (data.clientGameTime() - data.landingSquashStartTick()) + data.partialTick();
				if (landElapsed >= 0.0f && landElapsed < FluidSpringSolver.LANDING_DURATION_TICKS) {
					FluidSpringSolver.FluidFrame frame = FluidSpringSolver.evaluateLandingSquash(
							landElapsed, data.landingImpactSpeed(), FluidSpringSolver.FluidParams.fromConfig(cfg));
					if (frame.active()) {
						boolean withinLod = state.distanceToCameraSq <= (double) cfg.lodDistance * cfg.lodDistance
								&& ClientMorphTracker.tryAcquireDeformedSlot(cfg.maxDeformedPlayers);
						Identifier curFormId = data.state().formId().orElse(null);
						if (withinLod) {
							renderSingleDeformedForm(
									state, data, curFormId, false, rawModel, poseStack, collector, camera,
									overlayCoords, baseTint, frame, boundsForForm(curFormId),
									1.0f, cfg.tessellation, data.entry().newQuadBuffer()
							);
							submitDecorations(state, poseStack, collector, camera);
							return true;
						} else if (curFormId == null) {
							// Far LOD on human: let vanilla human render normally
							return false;
						}
					}
				}
			}

			// 3. Settled morphed form (zero fluid overhead)
			Identifier settledId = data.state().formId().orElse(null);
			if (settledId == null) {
				return false;
			}
			MorphForm form = MorphFormRegistry.get(settledId);
			if (form == null) {
				return false;
			}
			if (form.type() == MorphForm.FormType.ELYTRA) {
				// Let vanilla AvatarRenderer draw the player naturally + SkinWingsLayer on back
				return false;
			}
			boolean squeezing = isGapSqueezing(state);
			if (squeezing) {
				poseStack.pushPose();
				poseStack.scale(0.70f, 1.10f, 0.70f);
			}
			boolean rendered = renderSettledForm(state, data, form, poseStack, collector, camera, overlayCoords, baseTint);
			if (squeezing) {
				poseStack.popPose();
			}
			if (!rendered) {
				return false;
			}
			submitDecorations(state, poseStack, collector, camera);
			return true;
		} catch (Throwable t) {
			Identifier failId = data.state().formId().orElse(PlayticleMod.id("unknown"));
			if (LOGGED_RENDER_FAILURES.add(failId)) {
				PlayticleMod.LOGGER.error("Morph rendering failed for form {}, falling back to player model", failId, t);
			}
			return false;
		}
	}

	private static void renderTransition(
			AvatarRenderState state,
			MorphRenderData data,
			Object rawModel,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera,
			int overlayCoords,
			int baseTint,
			FluidSpringSolver.FluidFrame frame,
			PlayticleConfig cfg,
			boolean useTessellation
	) {
		MorphState ms = data.state();
		Identifier oldFormId = ms.previousFormId().orElse(null);
		Identifier newFormId = ms.formId().orElse(null);

		FluidDeformer.EllipsoidBounds oldBounds = boundsForForm(oldFormId);
		FluidDeformer.EllipsoidBounds newBounds = boundsForForm(newFormId);
		float blend = frame.newAlpha();
		FluidDeformer.EllipsoidBounds sharedBlobBounds = FluidDeformer.EllipsoidBounds.lerp(oldBounds, newBounds, blend);

		if (!useTessellation) {
			// Distance/capacity LOD: lightweight volume-preserving scale spring without NxN tessellation
			Identifier activeId = frame.newAlpha() >= frame.oldAlpha() ? newFormId : oldFormId;
			float s = Math.max(0.35f, frame.scaleY());
			float xz = 1.0f / (float) Math.sqrt(s);
			poseStack.pushPose();
			poseStack.scale(xz, s, xz);
			if (activeId != null) {
				MorphForm form = MorphFormRegistry.get(activeId);
				if (form != null && form.type() == MorphForm.FormType.ELYTRA && rawModel instanceof PlayerModel playerModel) {
					captureHumanWithWingsIntoBuffer(state, data, playerModel, overlayCoords, data.entry().newQuadBuffer());
					data.entry().newQuadBuffer().submitDeformed(
							poseStack, collector,
							FluidSpringSolver.FluidFrame.REST, sharedBlobBounds,
							1, data.resolvedSkin().palette().primary(),
							1.0f, state.lightCoords, overlayCoords
					);
				} else if (form != null) {
					renderSettledForm(state, data, form, poseStack, collector, camera, overlayCoords, baseTint);
				}
			} else if (rawModel instanceof PlayerModel playerModel) {
				captureHumanIntoBuffer(state, playerModel, overlayCoords, data.entry().newQuadBuffer());
				data.entry().newQuadBuffer().submitDeformed(
						poseStack, collector,
						FluidSpringSolver.FluidFrame.REST, sharedBlobBounds,
						1, data.resolvedSkin().palette().primary(),
						1.0f, state.lightCoords, overlayCoords
				);
			}
			poseStack.popPose();
			return;
		}

		if (frame.oldAlpha() > 0.01f) {
			renderSingleDeformedForm(
					state, data, oldFormId, true, rawModel, poseStack, collector, camera,
					overlayCoords, baseTint, frame, sharedBlobBounds,
					frame.oldAlpha(), cfg.tessellation, data.entry().oldQuadBuffer()
			);
		}
		if (frame.newAlpha() > 0.01f) {
			renderSingleDeformedForm(
					state, data, newFormId, false, rawModel, poseStack, collector, camera,
					overlayCoords, baseTint, frame, sharedBlobBounds,
					frame.newAlpha(), cfg.tessellation, data.entry().newQuadBuffer()
			);
		}
	}

	private static void renderSingleDeformedForm(
			AvatarRenderState state,
			MorphRenderData data,
			@Nullable Identifier formId,
			boolean usePreviousVariant,
			Object rawModel,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera,
			int overlayCoords,
			int baseTint,
			FluidSpringSolver.FluidFrame frame,
			FluidDeformer.EllipsoidBounds bounds,
			float alpha,
			int tessellationN,
			CapturedQuadBuffer buffer
	) {
		buffer.reset();
		if (formId == null) {
			if (!(rawModel instanceof PlayerModel playerModel)) {
				return;
			}
			captureHumanIntoBuffer(state, playerModel, overlayCoords, buffer);
		} else {
			MorphForm form = MorphFormRegistry.get(formId);
			if (form == null) {
				return;
			}
			captureFormIntoBuffer(state, data, form, usePreviousVariant, rawModel, buffer, camera, overlayCoords, baseTint);
		}

		if (buffer.quadCount() == 0) {
			return;
		}

		float yaw = data.solidified() ? data.solidifiedYaw() : data.bodyRot();
		poseStack.pushPose();
		poseStack.scale(state.scale, state.scale, state.scale);
		poseStack.rotateDegrees(Axis.YP, -yaw);

		int primaryRgb = data.resolvedSkin().palette().primary();
		buffer.submitDeformed(
				poseStack,
				collector,
				frame,
				bounds,
				tessellationN,
				primaryRgb,
				alpha,
				state.lightCoords,
				overlayCoords
		);
		poseStack.popPose();
	}

	private static void captureHumanIntoBuffer(
			AvatarRenderState state,
			PlayerModel playerModel,
			int overlayCoords,
			CapturedQuadBuffer buffer
	) {
		PoseStack captureStack = buildPlayerCaptureStack();
		playerModel.setupAnim(state);
		VertexConsumer vc = buffer.beginBatch(RenderTypes.entityTranslucent(state.skin.body().texturePath()));
		playerModel.renderToBuffer(captureStack, vc, state.lightCoords, overlayCoords, -1);
		buffer.endBatch();
	}

	private static void captureHumanWithWingsIntoBuffer(
			AvatarRenderState state,
			MorphRenderData data,
			PlayerModel playerModel,
			int overlayCoords,
			CapturedQuadBuffer buffer
	) {
		PoseStack captureStack = buildPlayerCaptureStack();
		playerModel.setupAnim(state);
		VertexConsumer vc = buffer.beginBatch(RenderTypes.entityTranslucent(state.skin.body().texturePath()));
		playerModel.renderToBuffer(captureStack, vc, state.lightCoords, overlayCoords, -1);
		buffer.endBatch();

		SkinWingsLayer.captureWingsAlignedToBody(
				state,
				playerModel,
				captureStack,
				data.resolvedSkin().palette(),
				buffer,
				overlayCoords
		);
	}

	private static PoseStack buildPlayerCaptureStack() {
		PoseStack captureStack = new PoseStack();
		// Align PlayerModel (Y-down, -Z face, 0.9375 scale) into feet-at-origin Y-up +Z-forward frame
		captureStack.rotateDegrees(Axis.YP, 180.0F);
		captureStack.scale(-0.9375F, -0.9375F, 0.9375F);
		captureStack.translate(0.0F, -1.501F, 0.0F);
		return captureStack;
	}

	private static void captureFormIntoBuffer(
			AvatarRenderState state,
			MorphRenderData data,
			MorphForm form,
			boolean usePreviousVariant,
			Object rawModel,
			CapturedQuadBuffer buffer,
			CameraRenderState camera,
			int overlayCoords,
			int tintColor
	) {
		switch (form.type()) {
			case BLOCK_SKIN -> SkinBlockRenderer.captureInto(state, data, form, buffer, overlayCoords, tintColor);
			case BLOCK_MIMIC -> MimicBlockRenderer.captureInto(state, data, form, usePreviousVariant, buffer, overlayCoords, tintColor);
			case BOAT -> {
				if (!BoatMorphRenderer.captureInto(state, data, form, buffer, overlayCoords, tintColor)) {
					SkinBlockRenderer.captureInto(state, data, form, buffer, overlayCoords, tintColor);
				}
			}
			case ELYTRA -> {
				if (rawModel instanceof PlayerModel playerModel) {
					captureHumanWithWingsIntoBuffer(state, data, playerModel, overlayCoords, buffer);
				}
			}
			case ENTITY -> {
				if (!EntityMorphRenderer.captureInto(state, data, form, buffer, camera)) {
					SkinBlockRenderer.captureInto(state, data, form, buffer, overlayCoords, tintColor);
				}
			}
		}
	}

	private static boolean renderSettledForm(
			AvatarRenderState state,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera,
			int overlayCoords,
			int tintColor
	) {
		return switch (form.type()) {
			case BLOCK_SKIN -> {
				SkinBlockRenderer.renderSettled(state, data, form, poseStack, collector, overlayCoords, tintColor);
				yield true;
			}
			case BLOCK_MIMIC -> {
				MimicBlockRenderer.renderSettled(state, data, form, poseStack, collector, overlayCoords, tintColor);
				yield true;
			}
			case BOAT -> BoatMorphRenderer.renderSettled(state, data, form, poseStack, collector, overlayCoords, tintColor);
			case ELYTRA -> false;
			case ENTITY -> EntityMorphRenderer.renderSettled(state, data, form, poseStack, collector, camera);
		};
	}

	private static FluidDeformer.EllipsoidBounds boundsForForm(@Nullable Identifier formId) {
		if (formId == null) {
			return HUMAN_BOUNDS;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		if (form == null) {
			return HUMAN_BOUNDS;
		}
		return FluidDeformer.EllipsoidBounds.fromDimensions(form.dimensions().width(), form.dimensions().height());
	}

	private static @Nullable Identifier activeVisualFormId(MorphRenderData data) {
		MorphState ms = data.state();
		if (data.isTransitioning()) {
			long elapsed = data.clientGameTime() - data.clientStartTick();
			long swapOffset = ms.swapTickOffset();
			return elapsed >= swapOffset ? ms.formId().orElse(null) : ms.previousFormId().orElse(null);
		}
		return ms.formId().orElse(null);
	}

	private static void submitDecorations(
			AvatarRenderState state,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera
	) {
		if (state.leashStates != null) {
			for (EntityRenderState.LeashState leashState : state.leashStates) {
				collector.submitLeash(poseStack, leashState);
			}
		}
		poseStack.pushPose();
		if (state.scoreText != null) {
			collector.submitNameTag(poseStack, state.nameTagAttachment, 0, state.scoreText, !state.isDiscrete, state.lightCoords, camera);
			poseStack.translate(0.0F, 9.0F * 1.15F * 0.025F, 0.0F);
		}
		if (state.nameTag != null) {
			collector.submitNameTag(poseStack, state.nameTagAttachment, 0, state.nameTag, !state.isDiscrete, state.lightCoords, camera);
		}
		poseStack.popPose();
	}
}
