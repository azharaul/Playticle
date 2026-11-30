package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.playticle.PlayticleMod;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.skin.SkinPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Renders any built-in animal or arbitrary {@link LivingEntity} type by driving a cached client-side dummy entity
 * through Minecraft's {@link EntityRenderDispatcher}, recoloring every submitted texture to the player's
 * {@link SkinPalette}, placing a face bake or head-bone decal quad, and supporting {@link CapturedQuadBuffer}
 * fluid deformation with crash-safe runtime blacklisting.
 */
public final class EntityMorphRenderer {
	private static final Map<Identifier, @Nullable LivingEntity> DUMMY_CACHE = new HashMap<>();
	private static final AtomicInteger NEXT_DUMMY_ID = new AtomicInteger(-920001);

	private EntityMorphRenderer() {}

	public static void clearDummyCache() {
		DUMMY_CACHE.clear();
	}

	public static boolean renderSettled(
			AvatarRenderState avatarState,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			CameraRenderState camera
	) {
		return renderInternal(avatarState, data, form, poseStack, collector, null, camera);
	}

	public static boolean captureInto(
			AvatarRenderState avatarState,
			MorphRenderData data,
			MorphForm form,
			CapturedQuadBuffer buffer,
			CameraRenderState camera
	) {
		PoseStack captureStack = new PoseStack();
		return renderInternal(avatarState, data, form, captureStack, null, buffer, camera);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static boolean renderInternal(
			AvatarRenderState avatarState,
			MorphRenderData data,
			MorphForm form,
			PoseStack poseStack,
			@Nullable SubmitNodeCollector realCollector,
			@Nullable CapturedQuadBuffer captureBuffer,
			CameraRenderState camera
	) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) {
			return false;
		}
		LivingEntity dummy = getOrCreateDummy(form.target(), mc.level);
		if (dummy == null) {
			return false;
		}

		try {
			syncDummyState(dummy, avatarState, data, mc);
			EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
			EntityRenderer renderer = dispatcher.getRenderer(dummy);
			if (renderer == null) {
				MorphFormRegistry.blacklistRuntime(form.target());
				return false;
			}

			EntityRenderState subState = renderer.createRenderState(dummy, data.partialTick());
			applyPlayerAnimationToRenderState(subState, avatarState, captureBuffer != null);

			Identifier fallbackBodyTex = null;
			if (renderer instanceof LivingEntityRenderer livingRenderer) {
				try {
					fallbackBodyTex = livingRenderer.getTextureLocation((LivingEntityRenderState) subState);
				} catch (Throwable ignored) {
				}
			}

			MorphRecordingCollector recorder = new MorphRecordingCollector(
					realCollector,
					captureBuffer,
					data,
					form,
					fallbackBodyTex
			);
			renderer.submit(subState, poseStack, recorder, camera);
			return recorder.submittedCount() > 0;
		} catch (Throwable t) {
			PlayticleMod.LOGGER.error("Entity morph path crashed for {}; blacklisting at runtime", form.target(), t);
			MorphFormRegistry.blacklistRuntime(form.target());
			DUMMY_CACHE.remove(form.target());
			return false;
		}
	}

	private static @Nullable LivingEntity getOrCreateDummy(Identifier entityId, Level level) {
		if (DUMMY_CACHE.containsKey(entityId)) {
			LivingEntity cached = DUMMY_CACHE.get(entityId);
			if (cached != null && cached.level() == level) {
				return cached;
			}
		}
		Optional<EntityType<?>> opt = BuiltInRegistries.ENTITY_TYPE.getOptional(entityId);
		if (opt.isEmpty()) {
			return null;
		}
		try {
			Entity created = opt.get().create(level, EntitySpawnReason.LOAD);
			if (created instanceof LivingEntity living) {
				living.setId(NEXT_DUMMY_ID.getAndDecrement());
				DUMMY_CACHE.put(entityId, living);
				return living;
			}
			DUMMY_CACHE.put(entityId, null);
			MorphFormRegistry.blacklistRuntime(entityId);
			return null;
		} catch (Throwable t) {
			PlayticleMod.LOGGER.warn("Failed creating dummy entity for {}; blacklisting", entityId, t);
			DUMMY_CACHE.put(entityId, null);
			MorphFormRegistry.blacklistRuntime(entityId);
			return null;
		}
	}

	private static void syncDummyState(LivingEntity dummy, AvatarRenderState avatarState, MorphRenderData data, Minecraft mc) {
		dummy.tickCount = Math.max(0, (int) data.clientGameTime());
		dummy.setPosRaw(avatarState.x, avatarState.y, avatarState.z);
		dummy.xo = avatarState.x;
		dummy.yo = avatarState.y;
		dummy.zo = avatarState.z;

		float totalYaw = data.bodyRot() + data.headYRot();
		dummy.yBodyRot = data.bodyRot();
		dummy.yBodyRotO = data.bodyRot();
		dummy.yHeadRot = totalYaw;
		dummy.yHeadRotO = totalYaw;
		dummy.setYRot(totalYaw);
		dummy.yRotO = totalYaw;
		dummy.setXRot(data.headXRot());
		dummy.xRotO = data.headXRot();

		dummy.setPose(avatarState.pose);
		dummy.setOnGround(data.onGround());
		dummy.hurtTime = avatarState.hasRedOverlay ? 5 : 0;

		if (mc.level != null && mc.level.getPlayerByUUID(data.playerUuid()) instanceof net.minecraft.world.entity.player.Player realPlayer) {
			dummy.setShiftKeyDown(realPlayer.isShiftKeyDown());
			dummy.setSprinting(realPlayer.isSprinting());
			dummy.setSwimming(realPlayer.isSwimming());
		}
	}

	private static void applyPlayerAnimationToRenderState(
			EntityRenderState subState,
			AvatarRenderState avatarState,
			boolean zeroBodyRotForFluidCapture
	) {
		subState.lightCoords = avatarState.lightCoords;
		subState.outlineColor = avatarState.outlineColor;
		subState.ageInTicks = avatarState.ageInTicks;
		subState.nameTag = null;
		subState.scoreText = null;
		subState.leashStates = null;

		if (subState instanceof LivingEntityRenderState living) {
			living.bodyRot = zeroBodyRotForFluidCapture ? 0.0f : avatarState.bodyRot;
			living.yRot = avatarState.yRot;
			living.xRot = avatarState.xRot;
			living.walkAnimationPos = avatarState.walkAnimationPos;
			living.walkAnimationSpeed = avatarState.walkAnimationSpeed;
			living.isBaby = false; // Adult proportions
			living.ageScale = 1.0f;
			living.scale = avatarState.scale;
			living.hasRedOverlay = avatarState.hasRedOverlay;
			living.isInWater = avatarState.isInWater;
			living.isInvisible = avatarState.isInvisible;
			living.isInvisibleToPlayer = avatarState.isInvisibleToPlayer;
			living.pose = avatarState.pose;
		}
	}

	/**
	 * Intercepts entity renderer submit calls, recolors textures via {@link MorphTextureFactory},
	 * attaches the player's face (baked or head-bone decal quad), and routes geometry either to the
	 * real {@link SubmitNodeCollector} or into {@link CapturedQuadBuffer} for fluid deformation.
	 */
	private static final class MorphRecordingCollector implements SubmitNodeCollector {
		private final @Nullable SubmitNodeCollector realCollector;
		private final @Nullable CapturedQuadBuffer captureBuffer;
		private final MorphRenderData data;
		private final MorphForm form;
		private final @Nullable Identifier fallbackBodyTex;
		private int modelIndex = 0;

		MorphRecordingCollector(
				@Nullable SubmitNodeCollector realCollector,
				@Nullable CapturedQuadBuffer captureBuffer,
				MorphRenderData data,
				MorphForm form,
				@Nullable Identifier fallbackBodyTex
		) {
			this.realCollector = realCollector;
			this.captureBuffer = captureBuffer;
			this.data = data;
			this.form = form;
			this.fallbackBodyTex = fallbackBodyTex;
		}

		int submittedCount() {
			return modelIndex;
		}

		@Override
		public OrderedSubmitNodeCollector order(int order) {
			return this;
		}

		@Override
		public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
		}

		@Override
		public void submitNameTag(PoseStack poseStack, net.minecraft.world.phys.@Nullable Vec3 nameTagAttachment, int offset, Component name, boolean seeThrough, int lightCoords, CameraRenderState camera) {
		}

		@Override
		public void submitText(PoseStack poseStack, float x, float y, FormattedCharSequence string, boolean dropShadow, Font.DisplayMode displayMode, int lightCoords, int color, int backgroundColor, int outlineColor) {
		}

		@Override
		public void submitTextBackground(PoseStack poseStack, float x0, float y0, float x1, float y1, int color, Font.DisplayMode displayMode, int lightCoords) {
		}

		@Override
		public void submitFlame(PoseStack poseStack, EntityRenderState renderState, Quaternionf rotation) {
		}

		@Override
		public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
		}

		@Override
		public <S> void submitModel(
				Model<? super S> model,
				S state,
				PoseStack poseStack,
				RenderType renderType,
				int lightCoords,
				int overlayCoords,
				int tintedColor,
				@Nullable UvMapping uvMapping,
				int outlineColor
		) {
			int currentIdx = modelIndex++;
			boolean isPrimary = currentIdx == 0;

			Identifier origTex = RenderTypeTextureExtractor.extractSampler0(renderType);
			if (origTex == null && isPrimary) {
				origTex = fallbackBodyTex;
			}
			Identifier recoloredTex = recolorTexture(origTex, isPrimary, currentIdx);
			RenderType effectiveRt = remapRenderType(renderType, recoloredTex, captureBuffer != null);

			if (captureBuffer != null) {
				model.setupAnim(state);
				VertexConsumer vc = captureBuffer.beginBatch(effectiveRt);
				model.renderToBuffer(poseStack, vc, lightCoords, overlayCoords, tintedColor);
				captureBuffer.endBatch();
			} else if (realCollector != null) {
				realCollector.submitModel(model, state, poseStack, effectiveRt, lightCoords, overlayCoords, tintedColor, uvMapping, outlineColor);
			}

			if (isPrimary && shouldRenderDecalFace()) {
				emitHeadFaceDecal(model, state, poseStack, lightCoords, overlayCoords);
			}
		}

		@Override
		public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int lightCoords, int overlayCoords, int tintedColor, ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
		}

		@Override
		public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlockRenderState, int outlineColor) {
		}

		@Override
		public void submitBlockModel(PoseStack poseStack, RenderType renderType, List<BlockStateModelPart> parts, int[] tintLayers, int lightCoords, int overlayCoords, int outlineColor) {
		}

		@Override
		public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts, int progress, boolean isBlockTranslucent) {
		}

		@Override
		public void submitShapeOutline(PoseStack poseStack, VoxelShape shape, RenderType renderType, int color, float width, boolean afterTerrain) {
		}

		@Override
		public void submitItem(PoseStack poseStack, ItemDisplayContext displayContext, int lightCoords, int overlayCoords, int outlineColor, int[] tintLayers, ItemQuads quads, ItemStackRenderState.FoilType foilType) {
		}

		@Override
		public void submitCustomGeometry(PoseStack poseStack, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer customGeometryRenderer) {
			Identifier origTex = RenderTypeTextureExtractor.extractSampler0(renderType);
			Identifier recoloredTex = recolorTexture(origTex, false, modelIndex++);
			RenderType effectiveRt = remapRenderType(renderType, recoloredTex, captureBuffer != null);
			if (captureBuffer != null) {
				VertexConsumer vc = captureBuffer.beginBatch(effectiveRt);
				customGeometryRenderer.render(poseStack.last(), vc);
				captureBuffer.endBatch();
			} else if (realCollector != null) {
				realCollector.submitCustomGeometry(poseStack, effectiveRt, customGeometryRenderer);
			}
		}

		@Override
		public void submitQuadParticleGroup(QuadParticleRenderState particles) {
		}

		@Override
		public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
		}

		private @Nullable Identifier recolorTexture(@Nullable Identifier vanillaTex, boolean isPrimary, int layerIdx) {
			if (vanillaTex == null) {
				return null;
			}
			SkinPalette palette = data.resolvedSkin().palette();
			PlayticleConfig cfg = PlayticleConfig.get();
			boolean faceDisabled = cfg.disableFaceForms.contains(form.id().toString())
					|| cfg.disableFaceForms.contains(form.target().toString());
			MorphTextureFactory.FaceBakeSpec bake = null;
			if (isPrimary && !faceDisabled && form.face().mode() == MorphForm.FaceMode.BAKE) {
				int[] uv = form.face().uv();
				if (uv.length >= 4 && uv[2] > 0 && uv[3] > 0) {
					bake = new MorphTextureFactory.FaceBakeSpec(uv[0], uv[1], uv[2], uv[3]);
				}
			}
			String formKey = form.target().getNamespace() + "_" + form.target().getPath()
					+ "_l" + layerIdx + "_" + sanitizeTexName(vanillaTex);
			return PlayticleClientMod.textureFactory().getOrGenerateEntityTextureBlocking(palette, formKey, vanillaTex, bake);
		}

		private RenderType remapRenderType(RenderType orig, @Nullable Identifier newTex, boolean forceTranslucent) {
			if (newTex == null) {
				return orig;
			}
			if (forceTranslucent || orig.hasBlending()) {
				return RenderTypes.entityTranslucent(newTex);
			}
			return RenderTypes.entityCutout(newTex);
		}

		private boolean shouldRenderDecalFace() {
			if (form.face().mode() != MorphForm.FaceMode.DECAL) {
				return false;
			}
			PlayticleConfig cfg = PlayticleConfig.get();
			return !cfg.disableFaceForms.contains(form.id().toString())
					&& !cfg.disableFaceForms.contains(form.target().toString());
		}

		private <S> void emitHeadFaceDecal(Model<? super S> model, S state, PoseStack modelPoseStack, int lightCoords, int overlayCoords) {
			// Ensure pose is set before visiting ModelPart tree
			model.setupAnim(state);

			String anchor = form.face().anchor().toLowerCase(Locale.ROOT);
			HeadCubeMatch match = findAnchorCube(model.root(), modelPoseStack, anchor);
			if (match == null) {
				return;
			}

			ModelPart.Cube cube = match.cube();
			float minX = cube.minX / 16.0f;
			float maxX = cube.maxX / 16.0f;
			float minY = cube.minY / 16.0f;
			float maxY = cube.maxY / 16.0f;
			float minZ = cube.minZ / 16.0f;

			float w = Math.abs(maxX - minX);
			float h = Math.abs(maxY - minY);
			if (w < 0.05f || h < 0.05f) {
				return;
			}

			float halfSide = Math.min(w, h) * 0.44f;
			float cx = (minX + maxX) * 0.5f + (form.face().offset().length > 0 ? form.face().offset()[0] : 0.0f);
			float cy = (minY + maxY) * 0.5f + (form.face().offset().length > 1 ? form.face().offset()[1] : 0.0f);
			float z = minZ - 0.014f + (form.face().offset().length > 2 ? form.face().offset()[2] : 0.0f);

			Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(data.resolvedSkin().palette());

			// Match ModelPart NORTH face winding & UVs ((maxX,minY)->(1,0), (minX,minY)->(0,0), (minX,maxY)->(0,1), (maxX,maxY)->(1,1))
			float xLeft = cx - halfSide;
			float xRight = cx + halfSide;
			float yTop = cy - halfSide;
			float yBot = cy + halfSide;

			PoseStack.Pose headPose = match.pose();
			if (captureBuffer != null) {
				VertexConsumer vc = captureBuffer.beginBatch(RenderTypes.entityTranslucent(faceTex));
				Matrix4f mat = headPose.pose();
				Vector3f tn = headPose.transformNormal(0.0f, 0.0f, -1.0f, new Vector3f());
				emitDecalVertex(vc, mat, xRight, yTop, z, 1.0f, 0.0f, overlayCoords, lightCoords, tn);
				emitDecalVertex(vc, mat, xLeft, yTop, z, 0.0f, 0.0f, overlayCoords, lightCoords, tn);
				emitDecalVertex(vc, mat, xLeft, yBot, z, 0.0f, 1.0f, overlayCoords, lightCoords, tn);
				emitDecalVertex(vc, mat, xRight, yBot, z, 1.0f, 1.0f, overlayCoords, lightCoords, tn);
				captureBuffer.endBatch();
			} else if (realCollector != null) {
				PoseStack decalStack = new PoseStack();
				decalStack.last().pose().set(headPose.pose());
				decalStack.last().normal().set(headPose.normal());
				realCollector.submitCustomGeometry(decalStack, RenderTypes.entityCutoutZOffset(faceTex), (pose, vc) -> {
					Matrix4f mat = pose.pose();
					Vector3f tn = pose.transformNormal(0.0f, 0.0f, -1.0f, new Vector3f());
					emitDecalVertex(vc, mat, xRight, yTop, z, 1.0f, 0.0f, overlayCoords, lightCoords, tn);
					emitDecalVertex(vc, mat, xLeft, yTop, z, 0.0f, 0.0f, overlayCoords, lightCoords, tn);
					emitDecalVertex(vc, mat, xLeft, yBot, z, 0.0f, 1.0f, overlayCoords, lightCoords, tn);
					emitDecalVertex(vc, mat, xRight, yBot, z, 1.0f, 1.0f, overlayCoords, lightCoords, tn);
				});
			}
		}

		private record HeadCubeMatch(PoseStack.Pose pose, ModelPart.Cube cube, int score) {}

		private static @Nullable HeadCubeMatch findAnchorCube(ModelPart root, PoseStack baseStack, String anchor) {
			final HeadCubeMatch[] best = new HeadCubeMatch[1];
			PoseStack visitStack = new PoseStack();
			visitStack.last().pose().set(baseStack.last().pose());
			visitStack.last().normal().set(baseStack.last().normal());

			root.visit(visitStack, (pose, partPath, cubeIndex, cube) -> {
				String lower = partPath.toLowerCase(Locale.ROOT);
				int score = 0;
				if (lower.endsWith("/" + anchor) || lower.equals(anchor)) {
					score = 100;
				} else if (lower.contains(anchor)) {
					score = 80;
				} else if (lower.contains("head") || lower.contains("skull")) {
					score = 60;
				} else if (lower.contains("body") || lower.isEmpty()) {
					score = 20;
				} else {
					score = 5;
				}
				if (cubeIndex == 0) {
					score += 5;
				}
				// Prefer substantial cubes (main head box) over tiny ears/noses/horns
				float size = Math.abs(cube.maxX - cube.minX) * Math.abs(cube.maxY - cube.minY);
				if (size >= 16.0f) {
					score += 4;
				}
				if (best[0] == null || score > best[0].score()) {
					best[0] = new HeadCubeMatch(pose.copy(), cube, score);
				}
			});
			return best[0];
		}

		private static void emitDecalVertex(
				VertexConsumer vc, Matrix4f mat,
				float x, float y, float z,
				float u, float v,
				int overlay, int light,
				Vector3f normal
		) {
			Vector3f p = mat.transformPosition(x, y, z, new Vector3f());
			vc.addVertex(p.x(), p.y(), p.z(), -1, u, v, overlay, light, normal.x(), normal.y(), normal.z());
		}

		private static String sanitizeTexName(Identifier tex) {
			String p = tex.getPath();
			int slash = p.lastIndexOf('/');
			if (slash >= 0) p = p.substring(slash + 1);
			if (p.endsWith(".png")) p = p.substring(0, p.length() - 4);
			return p;
		}
	}
}
