package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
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
 */
public final class SkinBlockRenderer {
	private static final float HALF = 0.5f;

	private SkinBlockRenderer() {}

	public static void render(
			AvatarRenderState state,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			int overlayCoords,
			int tintColor
	) {
		SkinPalette palette = data.resolvedSkin().palette();
		PlayticleConfig cfg = PlayticleConfig.get();
		int res = cfg.skinBlockResolution;
		boolean showFace = form.face().mode() != MorphForm.FaceMode.NONE
				&& !cfg.disableFaceForms.contains(form.id().toString());

		MorphTextureFactory factory = com.playticle.client.PlayticleClientMod.textureFactory();
		Identifier frontTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.FRONT, showFace);
		Identifier sideTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.SIDE, false);
		Identifier topTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.TOP, false);
		Identifier bottomTex = factory.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.BOTTOM, false);

		float yaw = data.solidified() ? data.solidifiedYaw() : data.bodyRot();

		poseStack.pushPose();
		poseStack.rotateDegrees(Axis.YP, -yaw);

		int light = state.lightCoords;

		// Front (+Z)
		submitQuad(poseStack, collector, RenderTypes.entityTranslucent(frontTex), light, overlayCoords, tintColor,
				-HALF, 0.0f, HALF,
				HALF, 0.0f, HALF,
				HALF, 1.0f, HALF,
				-HALF, 1.0f, HALF,
				0.0f, 0.0f, 1.0f);

		// Back (-Z)
		submitQuad(poseStack, collector, RenderTypes.entityTranslucent(sideTex), light, overlayCoords, tintColor,
				HALF, 0.0f, -HALF,
				-HALF, 0.0f, -HALF,
				-HALF, 1.0f, -HALF,
				HALF, 1.0f, -HALF,
				0.0f, 0.0f, -1.0f);

		// East (+X)
		submitQuad(poseStack, collector, RenderTypes.entityTranslucent(sideTex), light, overlayCoords, tintColor,
				HALF, 0.0f, HALF,
				HALF, 0.0f, -HALF,
				HALF, 1.0f, -HALF,
				HALF, 1.0f, HALF,
				1.0f, 0.0f, 0.0f);

		// West (-X)
		submitQuad(poseStack, collector, RenderTypes.entityTranslucent(sideTex), light, overlayCoords, tintColor,
				-HALF, 0.0f, -HALF,
				-HALF, 0.0f, HALF,
				-HALF, 1.0f, HALF,
				-HALF, 1.0f, -HALF,
				-1.0f, 0.0f, 0.0f);

		// Top (+Y)
		submitQuad(poseStack, collector, RenderTypes.entityTranslucent(topTex), light, overlayCoords, tintColor,
				-HALF, 1.0f, HALF,
				HALF, 1.0f, HALF,
				HALF, 1.0f, -HALF,
				-HALF, 1.0f, -HALF,
				0.0f, 1.0f, 0.0f);

		// Bottom (-Y)
		submitQuad(poseStack, collector, RenderTypes.entityTranslucent(bottomTex), light, overlayCoords, tintColor,
				-HALF, 0.0f, -HALF,
				HALF, 0.0f, -HALF,
				HALF, 0.0f, HALF,
				-HALF, 0.0f, HALF,
				0.0f, -1.0f, 0.0f);

		poseStack.popPose();
	}

	private static void submitQuad(
			PoseStack poseStack,
			SubmitNodeCollector collector,
			RenderType renderType,
			int lightCoords,
			int overlayCoords,
			int color,
			float x0, float y0, float z0,
			float x1, float y1, float z1,
			float x2, float y2, float z2,
			float x3, float y3, float z3,
			float nx, float ny, float nz
	) {
		collector.submitCustomGeometry(poseStack, renderType, (pose, consumer) -> {
			Matrix4f mat = pose.pose();
			Vector3f transformedNormal = pose.transformNormal(nx, ny, nz, new Vector3f());
			float tnx = transformedNormal.x();
			float tny = transformedNormal.y();
			float tnz = transformedNormal.z();

			emit(consumer, mat, x0, y0, z0, 0.0f, 1.0f, color, overlayCoords, lightCoords, tnx, tny, tnz);
			emit(consumer, mat, x1, y1, z1, 1.0f, 1.0f, color, overlayCoords, lightCoords, tnx, tny, tnz);
			emit(consumer, mat, x2, y2, z2, 1.0f, 0.0f, color, overlayCoords, lightCoords, tnx, tny, tnz);
			emit(consumer, mat, x3, y3, z3, 0.0f, 0.0f, color, overlayCoords, lightCoords, tnx, tny, tnz);
		});
	}

	private static void emit(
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
