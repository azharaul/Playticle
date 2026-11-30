package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.playticle.PlayticleMod;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.skin.SkinPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.object.boat.BoatModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.BoatRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * Renders the Boat morph form using vanilla's {@link BoatModel} recolored via the player's
 * {@link SkinPalette}, adds a bow face decal that deforms during fluid transitions, and applies
 * gentle water-surface bobbing and paddle rowing animation.
 */
public final class BoatMorphRenderer {
	private static final BoatRenderState BOAT_STATE = new BoatRenderState();
	private static @Nullable BoatModel cachedOakBoat;

	private BoatMorphRenderer() {}

	public static void clearCache() {
		cachedOakBoat = null;
	}

	public static boolean renderSettled(
			AvatarRenderState avatarState,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			int overlayCoords,
			int tintColor
	) {
		return renderInternal(avatarState, data, form, poseStack, collector, null, overlayCoords, tintColor);
	}

	public static boolean captureInto(
			AvatarRenderState avatarState,
			MorphRenderData data,
			MorphForm form,
			CapturedQuadBuffer buffer,
			int overlayCoords,
			int tintColor
	) {
		PoseStack captureStack = new PoseStack();
		return renderInternal(avatarState, data, form, captureStack, null, buffer, overlayCoords, tintColor);
	}

	private static boolean renderInternal(
			AvatarRenderState avatarState,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			@Nullable SubmitNodeCollector collector,
			@Nullable CapturedQuadBuffer captureBuffer,
			int overlayCoords,
			int tintColor
	) {
		BoatModel boatModel = getOakBoatModel();
		if (boatModel == null) {
			return false;
		}

		String woodName = resolveWoodName(form.target());
		Identifier vanillaTex = Identifier.withDefaultNamespace("textures/entity/boat/" + woodName + ".png");
		SkinPalette palette = data.resolvedSkin().palette();
		Identifier recoloredTex = PlayticleClientMod.textureFactory()
				.getOrGenerateEntityTextureBlocking(palette, "boat_" + woodName, vanillaTex, null);
		if (recoloredTex == null) {
			recoloredTex = vanillaTex;
		}

		boolean forFluidCapture = captureBuffer != null;
		float time = data.clientGameTime() + data.partialTick();
		float bobY = data.isInWater() ? 0.032f * (float) Math.sin(time * 0.16f) : 0.0f;
		float bobRollDeg = data.isInWater() ? 1.8f * (float) Math.cos(time * 0.13f) : 0.0f;
		float bobPitchDeg = data.isInWater() ? 1.4f * (float) Math.sin(time * 0.19f) : 0.0f;

		BOAT_STATE.lightCoords = avatarState.lightCoords;
		BOAT_STATE.outlineColor = avatarState.outlineColor;
		BOAT_STATE.ageInTicks = avatarState.ageInTicks;
		BOAT_STATE.yRot = forFluidCapture ? 0.0f : data.bodyRot();
		BOAT_STATE.isUnderWater = false;
		BOAT_STATE.hurtTime = avatarState.hasRedOverlay ? 6.0f : 0.0f;
		BOAT_STATE.hurtDir = 1;
		BOAT_STATE.damageTime = 0.0f;
		BOAT_STATE.bubbleAngle = 0.0f;

		float movePhase = avatarState.walkAnimationSpeed > 0.02f ? avatarState.walkAnimationPos * 1.15f : 0.0f;
		BOAT_STATE.rowingTimeLeft = movePhase;
		BOAT_STATE.rowingTimeRight = movePhase;

		poseStack.pushPose();
		poseStack.translate(0.0f, 0.375f + bobY, 0.0f);
		poseStack.rotateDegrees(Axis.YP, forFluidCapture ? 180.0f : (180.0f - data.bodyRot()));
		if (bobRollDeg != 0.0f) {
			poseStack.rotateDegrees(Axis.ZP, bobRollDeg);
		}
		if (bobPitchDeg != 0.0f) {
			poseStack.rotateDegrees(Axis.XP, bobPitchDeg);
		}
		poseStack.scale(-1.0f, -1.0f, 1.0f);
		poseStack.rotateDegrees(Axis.YP, 90.0f);

		boatModel.setupAnim(BOAT_STATE);

		if (forFluidCapture) {
			VertexConsumer vc = captureBuffer.beginBatch(RenderTypes.entityTranslucent(recoloredTex));
			boatModel.renderToBuffer(poseStack, vc, avatarState.lightCoords, overlayCoords, tintColor);
			captureBuffer.endBatch();
		} else if (collector != null) {
			collector.submitModel(
					boatModel,
					BOAT_STATE,
					poseStack,
					RenderTypes.entityCutout(recoloredTex),
					avatarState.lightCoords,
					overlayCoords,
					tintColor,
					null,
					avatarState.outlineColor
			);
		}

		if (shouldShowFace(form)) {
			emitBowFaceDecal(boatModel, poseStack, form, palette, collector, captureBuffer, avatarState.lightCoords, overlayCoords, tintColor);
		}

		poseStack.popPose();
		return true;
	}

	private static @Nullable BoatModel getOakBoatModel() {
		if (cachedOakBoat == null) {
			try {
				ModelPart root = Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.OAK_BOAT);
				cachedOakBoat = new BoatModel(root);
			} catch (Throwable t) {
				PlayticleMod.LOGGER.error("Failed baking OAK_BOAT model layer for BoatMorphRenderer", t);
				return null;
			}
		}
		return cachedOakBoat;
	}

	private static boolean shouldShowFace(MorphForm form) {
		if (form.face().mode() == MorphForm.FaceMode.NONE) {
			return false;
		}
		PlayticleConfig cfg = PlayticleConfig.get();
		return !cfg.disableFaceForms.contains(form.id().toString())
				&& !cfg.disableFaceForms.contains(form.target().toString());
	}

	private static String resolveWoodName(Identifier target) {
		String path = target.getPath().toLowerCase(Locale.ROOT);
		if (path.endsWith("_boat")) {
			path = path.substring(0, path.length() - "_boat".length());
		}
		return switch (path) {
			case "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak" -> path;
			default -> "oak";
		};
	}

	private static void emitBowFaceDecal(
			BoatModel model,
			PoseStack boatPoseStack,
			MorphForm form,
			SkinPalette palette,
			@Nullable SubmitNodeCollector collector,
			@Nullable CapturedQuadBuffer captureBuffer,
			int lightCoords,
			int overlayCoords,
			int tintColor
	) {
		PoseStack visitStack = new PoseStack();
		visitStack.last().pose().set(boatPoseStack.last().pose());
		visitStack.last().normal().set(boatPoseStack.last().normal());

		String anchor = form.face().anchor().toLowerCase(Locale.ROOT);
		final BowCubeMatch[] best = new BowCubeMatch[1];
		model.root().visit(visitStack, (pose, partPath, cubeIndex, cube) -> {
			String lower = partPath.toLowerCase(Locale.ROOT);
			int score = (lower.endsWith("/" + anchor) || lower.equals(anchor) || lower.contains("front")) ? 100
					: (lower.contains("bottom") ? 20 : 5);
			if (best[0] == null || score > best[0].score()) {
				best[0] = new BowCubeMatch(pose.copy(), cube, score);
			}
		});
		BowCubeMatch match = best[0];
		if (match == null) {
			return;
		}

		ModelPart.Cube cube = match.cube();
		float minX = cube.minX / 16.0f;
		float maxX = cube.maxX / 16.0f;
		float minY = cube.minY / 16.0f;
		float maxY = cube.maxY / 16.0f;
		float maxZ = cube.maxZ / 16.0f;

		float w = Math.abs(maxX - minX);
		float h = Math.abs(maxY - minY);
		if (w < 0.05f || h < 0.05f) {
			return;
		}

		float halfSide = Math.min(w, h) * 0.48f;
		float cx = (minX + maxX) * 0.5f + (form.face().offset().length > 0 ? form.face().offset()[0] : 0.0f);
		float cy = (minY + maxY) * 0.5f + (form.face().offset().length > 1 ? form.face().offset()[1] : 0.0f);
		float z = maxZ + 0.015f + (form.face().offset().length > 2 ? form.face().offset()[2] : 0.0f);

		// Under BoatModel's (+PI/2, scale(-1,-1,1), rotY(180)) transform chain,
		// local +Z points outward forward from the bow, local +X maps to world -X, and local +Y maps to world -Y.
		float xLeft = cx + halfSide;
		float xRight = cx - halfSide;
		float yTop = cy - halfSide;
		float yBot = cy + halfSide;

		Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(palette);
		PoseStack.Pose bowPose = match.pose();

		if (captureBuffer != null) {
			VertexConsumer vc = captureBuffer.beginBatch(RenderTypes.entityTranslucent(faceTex));
			Matrix4f mat = bowPose.pose();
			Vector3f tn = bowPose.transformNormal(0.0f, 0.0f, 1.0f, new Vector3f());
			emitDecalVertex(vc, mat, xLeft, yTop, z, 0.0f, 0.0f, tintColor, overlayCoords, lightCoords, tn);
			emitDecalVertex(vc, mat, xLeft, yBot, z, 0.0f, 1.0f, tintColor, overlayCoords, lightCoords, tn);
			emitDecalVertex(vc, mat, xRight, yBot, z, 1.0f, 1.0f, tintColor, overlayCoords, lightCoords, tn);
			emitDecalVertex(vc, mat, xRight, yTop, z, 1.0f, 0.0f, tintColor, overlayCoords, lightCoords, tn);
			captureBuffer.endBatch();
		} else if (collector != null) {
			PoseStack decalStack = new PoseStack();
			decalStack.last().pose().set(bowPose.pose());
			decalStack.last().normal().set(bowPose.normal());
			collector.submitCustomGeometry(decalStack, RenderTypes.entityCutoutZOffset(faceTex), (pose, vc) -> {
				Matrix4f mat = pose.pose();
				Vector3f tn = pose.transformNormal(0.0f, 0.0f, 1.0f, new Vector3f());
				emitDecalVertex(vc, mat, xLeft, yTop, z, 0.0f, 0.0f, tintColor, overlayCoords, lightCoords, tn);
				emitDecalVertex(vc, mat, xLeft, yBot, z, 0.0f, 1.0f, tintColor, overlayCoords, lightCoords, tn);
				emitDecalVertex(vc, mat, xRight, yBot, z, 1.0f, 1.0f, tintColor, overlayCoords, lightCoords, tn);
				emitDecalVertex(vc, mat, xRight, yTop, z, 1.0f, 0.0f, tintColor, overlayCoords, lightCoords, tn);
			});
		}
	}

	private record BowCubeMatch(PoseStack.Pose pose, ModelPart.Cube cube, int score) {}

	private static void emitDecalVertex(
			VertexConsumer vc, Matrix4f mat,
			float x, float y, float z,
			float u, float v,
			int color, int overlay, int light,
			Vector3f normal
	) {
		Vector3f p = mat.transformPosition(x, y, z, new Vector3f());
		vc.addVertex(p.x(), p.y(), p.z(), color, u, v, overlay, light, normal.x(), normal.y(), normal.z());
	}
}
