package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphForm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.Optional;

/**
 * Renders the Mimic Block morph form as the chosen (or nearby) vanilla {@link BlockState}
 * without placing real world blocks. Uses vanilla's {@link MovingBlockRenderState} when settled
 * and tessellates baked block quads into {@link CapturedQuadBuffer} during fluid transitions.
 */
public final class MimicBlockRenderer {
	private static final float FACE_HALF = 0.34f;
	private static final float FACE_CENTER_Y = 0.50f;
	private static final float FACE_Z = 0.508f;

	private MimicBlockRenderer() {}

	public static BlockState resolveMimicState(MorphRenderData data, MorphForm form, boolean usePreviousVariant) {
		Optional<String> rawVariant = usePreviousVariant ? data.state().previousVariantParam() : data.state().variantParam();
		BlockState defaultFallback = BuiltInRegistries.BLOCK.getOptional(form.target())
				.map(Block::defaultBlockState)
				.filter(MimicBlockHelper::isValidMimicCandidate)
				.orElseGet(MimicBlockHelper::defaultBlockState);
		return MimicBlockHelper.parseBlockState(rawVariant.orElse(null), defaultFallback);
	}

	public static void renderSettled(
			AvatarRenderState state,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			int overlayCoords,
			int tintColor
	) {
		BlockState mimicState = resolveMimicState(data, form, false);
		MovingBlockRenderState movingState = buildMovingBlockState(state, mimicState);

		float yaw = data.solidified() ? data.solidifiedYaw() : data.bodyRot();
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, -yaw);

		poseStack.pushPose();
		poseStack.translate(-0.5f, 0.0f, -0.5f);
		collector.submitMovingBlock(poseStack, movingState, state.outlineColor);
		poseStack.popPose();

		if (shouldShowFace(form)) {
			Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(data.resolvedSkin().palette());
			collector.submitCustomGeometry(poseStack, RenderTypes.entityCutoutZOffset(faceTex), (pose, consumer) -> {
				Matrix4f mat = pose.pose();
				Vector3f tn = pose.transformNormal(0.0f, 0.0f, 1.0f, new Vector3f());
				float yLow = FACE_CENTER_Y - FACE_HALF;
				float yHigh = FACE_CENTER_Y + FACE_HALF;
				emitFaceVertex(consumer, mat, -FACE_HALF, yLow, FACE_Z, 0.0f, 1.0f, tintColor, overlayCoords, state.lightCoords, tn);
				emitFaceVertex(consumer, mat, FACE_HALF, yLow, FACE_Z, 1.0f, 1.0f, tintColor, overlayCoords, state.lightCoords, tn);
				emitFaceVertex(consumer, mat, FACE_HALF, yHigh, FACE_Z, 1.0f, 0.0f, tintColor, overlayCoords, state.lightCoords, tn);
				emitFaceVertex(consumer, mat, -FACE_HALF, yHigh, FACE_Z, 0.0f, 0.0f, tintColor, overlayCoords, state.lightCoords, tn);
			});
		}

		poseStack.popPose();
	}

	/**
	 * Captures baked block quads into {@link CapturedQuadBuffer} in feet-at-origin Y-up local space
	 * for fluid morphing. Falls back to {@link SkinBlockRenderer} for empty/block-entity-only models.
	 */
	public static void captureInto(
			AvatarRenderState state,
			MorphRenderData data,
			MorphForm form,
			boolean usePreviousVariant,
			CapturedQuadBuffer buffer,
			int overlayCoords,
			int tintColor
	) {
		Minecraft mc = Minecraft.getInstance();
		BlockState mimicState = resolveMimicState(data, form, usePreviousVariant);
		BlockStateModel model = mc.getModelManager().getBlockStateModelSet().get(mimicState);
		MovingBlockRenderState movingState = buildMovingBlockState(state, mimicState);

		boolean ao = Boolean.TRUE.equals(mc.options.ambientOcclusion().get());
		ModelBlockRenderer blockRenderer = new ModelBlockRenderer(ao, false, mc.getBlockColors());

		int quadsBefore = buffer.quadCount();
		VertexConsumer vc = buffer.beginBatch(RenderTypes.entityTranslucent(TextureAtlas.LOCATION_BLOCKS));
		BlockQuadOutput quadOutput = (qx, qy, qz, quad, instance) -> {
			Vector3fc dir = quad.direction().getUnitVec3f();
			int lightEmission = quad.materialInfo().lightEmission();
			for (int k = 0; k < 4; k++) {
				Vector3fc p = quad.position(k);
				long packedUv = quad.packedUV(k);
				int light = lightEmission > 0
						? instance.getLightCoordsWithEmission(k, lightEmission)
						: state.lightCoords;
				vc.addVertex(
						qx + p.x() - 0.5f,
						qy + p.y(),
						qz + p.z() - 0.5f,
						instance.getColor(k),
						UVPair.unpackU(packedUv),
						UVPair.unpackV(packedUv),
						overlayCoords,
						light,
						dir.x(),
						dir.y(),
						dir.z()
				);
			}
		};
		long seed = mimicState.getSeed(movingState.randomSeedPos);
		blockRenderer.tesselateBlock(quadOutput, 0.0f, 0.0f, 0.0f, movingState, movingState.blockPos, mimicState, model, seed);
		buffer.endBatch();

		if (buffer.quadCount() == quadsBefore) {
			SkinBlockRenderer.captureInto(state, data, form, buffer, overlayCoords, tintColor);
			return;
		}

		if (shouldShowFace(form)) {
			Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(data.resolvedSkin().palette());
			VertexConsumer fvc = buffer.beginBatch(RenderTypes.entityTranslucent(faceTex));
			float yLow = FACE_CENTER_Y - FACE_HALF;
			float yHigh = FACE_CENTER_Y + FACE_HALF;
			fvc.addVertex(-FACE_HALF, yLow, FACE_Z, tintColor, 0.0f, 1.0f, overlayCoords, state.lightCoords, 0.0f, 0.0f, 1.0f);
			fvc.addVertex(FACE_HALF, yLow, FACE_Z, tintColor, 1.0f, 1.0f, overlayCoords, state.lightCoords, 0.0f, 0.0f, 1.0f);
			fvc.addVertex(FACE_HALF, yHigh, FACE_Z, tintColor, 1.0f, 0.0f, overlayCoords, state.lightCoords, 0.0f, 0.0f, 1.0f);
			fvc.addVertex(-FACE_HALF, yHigh, FACE_Z, tintColor, 0.0f, 0.0f, overlayCoords, state.lightCoords, 0.0f, 0.0f, 1.0f);
			buffer.endBatch();
		}
	}

	private static MovingBlockRenderState buildMovingBlockState(AvatarRenderState state, BlockState mimicState) {
		Minecraft mc = Minecraft.getInstance();
		BlockPos blockPos = BlockPos.containing(state.x, state.y + 0.5, state.z);
		MovingBlockRenderState movingState = new MovingBlockRenderState();
		movingState.blockPos = blockPos;
		movingState.randomSeedPos = BlockPos.ZERO;
		movingState.blockState = mimicState;
		if (mc.level != null) {
			movingState.biome = mc.level.getBiome(blockPos);
			movingState.cardinalLighting = mc.level.cardinalLighting();
			movingState.lightEngine = mc.level.getLightEngine();
		} else {
			movingState.cardinalLighting = CardinalLighting.DEFAULT;
			movingState.lightEngine = LevelLightEngine.EMPTY;
		}
		return movingState;
	}

	private static boolean shouldShowFace(MorphForm form) {
		PlayticleConfig cfg = PlayticleConfig.get();
		if (!cfg.faceOnMimicBlock) {
			return false;
		}
		return !cfg.disableFaceForms.contains(form.id().toString())
				&& !cfg.disableFaceForms.contains(form.target().toString());
	}

	private static void emitFaceVertex(
			VertexConsumer consumer, Matrix4f mat,
			float x, float y, float z,
			float u, float v,
			int color, int overlay, int light,
			Vector3f normal
	) {
		Vector3f p = mat.transformPosition(x, y, z, new Vector3f());
		consumer.addVertex(p.x(), p.y(), p.z(), color, u, v, overlay, light, normal.x(), normal.y(), normal.z());
	}
}
