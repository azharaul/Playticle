package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinTextureGenerator;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Renders the 1x1x1 procedural Skin Block centered at the player's footprint (y in [0, 1])
 * with the player's face on the front (+Z rotated by -bodyRot) and darkened edges.
 * Supports both settled direct submission and {@link CapturedQuadBuffer} capture for fluid deformation.
 */
public final class SkinBlockRenderer {
	private static final float HALF = 0.5f;

	private SkinBlockRenderer() {}

	public static void renderSettled(
			AvatarRenderState state,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			int overlayCoords,
			int tintColor
	) {
		float yaw = data.solidified() ? data.solidifiedYaw() : data.bodyRot();
		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, -yaw);

		emitFaces(state.lightCoords, overlayCoords, tintColor, data, form, (renderType, x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, nx, ny, nz) ->
				collector.submitCustomGeometry(poseStack, renderType, (pose, consumer) -> {
					Matrix4f mat = pose.pose();
					Vector3f tn = pose.transformNormal(nx, ny, nz, new Vector3f());
					emitVertex(consumer, mat, x0, y0, z0, 0.0f, 1.0f, tintColor, overlayCoords, state.lightCoords, tn.x(), tn.y(), tn.z());
					emitVertex(consumer, mat, x1, y1, z1, 1.0f, 1.0f, tintColor, overlayCoords, state.lightCoords, tn.x(), tn.y(), tn.z());
					emitVertex(consumer, mat, x2, y2, z2, 1.0f, 0.0f, tintColor, overlayCoords, state.lightCoords, tn.x(), tn.y(), tn.z());
					emitVertex(consumer, mat, x3, y3, z3, 0.0f, 0.0f, tintColor, overlayCoords, state.lightCoords, tn.x(), tn.y(), tn.z());
				}));

		poseStack.popPose();
	}

	/**
	 * Captures the Skin Block's 6 faces in feet-at-origin Y-up (+Z forward) local space for fluid deformation.
	 */
	public static void captureInto(
			AvatarRenderState state,
			MorphRenderData data,
			MorphForm form,
			CapturedQuadBuffer buffer,
			int overlayCoords,
			int tintColor
	) {
		emitFaces(state.lightCoords, overlayCoords, tintColor, data, form, (renderType, x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, nx, ny, nz) -> {
			VertexConsumer vc = buffer.beginBatch(renderType);
			vc.addVertex(x0, y0, z0, tintColor, 0.0f, 1.0f, overlayCoords, state.lightCoords, nx, ny, nz);
			vc.addVertex(x1, y1, z1, tintColor, 1.0f, 1.0f, overlayCoords, state.lightCoords, nx, ny, nz);
			vc.addVertex(x2, y2, z2, tintColor, 1.0f, 0.0f, overlayCoords, state.lightCoords, nx, ny, nz);
			vc.addVertex(x3, y3, z3, tintColor, 0.0f, 0.0f, overlayCoords, state.lightCoords, nx, ny, nz);
			buffer.endBatch();
		});
	}

	@FunctionalInterface
	private interface FaceSink {
		void accept(RenderType rt,
					float x0, float y0, float z0,
					float x1, float y1, float z1,
					float x2, float y2, float z2,
					float x3, float y3, float z3,
					float nx, float ny, float nz);
	}

	private static void emitFaces(int light, int overlay, int tintColor, MorphRenderData data, MorphForm form, FaceSink sink) {
		SkinPalette palette = data.resolvedSkin().palette();
		PlayticleConfig cfg = PlayticleConfig.get();
		int res = cfg.skinBlockResolution;
		boolean showFace = form.face().mode() != MorphForm.FaceMode.NONE
				&& !cfg.disableFaceForms.contains(form.id().toString());

		MorphTextureFactory factory = PlayticleClientMod.textureFactory();
		Identifier frontTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.FRONT, showFace);
		Identifier sideTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.SIDE, false);
		Identifier topTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.TOP, false);
		Identifier bottomTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.BOTTOM, false);

		RenderType frontRt = RenderTypes.entityTranslucent(frontTex);
		RenderType sideRt = RenderTypes.entityTranslucent(sideTex);
		RenderType topRt = RenderTypes.entityTranslucent(topTex);
		RenderType bottomRt = RenderTypes.entityTranslucent(bottomTex);

		// Front (+Z)
		sink.accept(frontRt, -HALF, 0.0f, HALF, HALF, 0.0f, HALF, HALF, 1.0f, HALF, -HALF, 1.0f, HALF, 0.0f, 0.0f, 1.0f);
		// Back (-Z)
		sink.accept(sideRt, HALF, 0.0f, -HALF, -HALF, 0.0f, -HALF, -HALF, 1.0f, -HALF, HALF, 1.0f, -HALF, 0.0f, 0.0f, -1.0f);
		// East (+X)
		sink.accept(sideRt, HALF, 0.0f, HALF, HALF, 0.0f, -HALF, HALF, 1.0f, -HALF, HALF, 1.0f, HALF, 1.0f, 0.0f, 0.0f);
		// West (-X)
		sink.accept(sideRt, -HALF, 0.0f, -HALF, -HALF, 0.0f, HALF, -HALF, 1.0f, HALF, -HALF, 1.0f, -HALF, -1.0f, 0.0f, 0.0f);
		// Top (+Y)
		sink.accept(topRt, -HALF, 1.0f, HALF, HALF, 1.0f, HALF, HALF, 1.0f, -HALF, -HALF, 1.0f, -HALF, 0.0f, 1.0f, 0.0f);
		// Bottom (-Y)
		sink.accept(bottomRt, -HALF, 0.0f, -HALF, HALF, 0.0f, -HALF, HALF, 0.0f, HALF, -HALF, 0.0f, HALF, 0.0f, -1.0f, 0.0f);
	}

	private static void emitVertex(
			VertexConsumer consumer, Matrix4f mat,
			float x, float y, float z,
			float u, float v,
			int color, int overlay, int light,
			float nx, float ny, float nz
	) {
		Vector3f p = mat.transformPosition(x, y, z, new Vector3f());
		consumer.addVertex(p.x(), p.y(), p.z(), color, u, v, overlay, light, nx, ny, nz);
	}
}
