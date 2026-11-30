package com.playticle.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.fluid.CapturedQuadBuffer;
import com.playticle.skin.SkinPalette;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Renders procedural skin-stretched wings attached directly to the player's torso back
 * whenever the Playticle Body Wings (Elytra) morph is settled.
 */
public final class SkinWingsLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
	private static @Nullable SkinWingsModel sharedModel;

	public SkinWingsLayer(RenderLayerParent<AvatarRenderState, PlayerModel> renderer) {
		super(renderer);
	}

	public static SkinWingsModel getOrCreateModel() {
		if (sharedModel == null) {
			sharedModel = new SkinWingsModel(SkinWingsModel.createLayer().bakeRoot());
		}
		return sharedModel;
	}

	@Override
	public void submit(
			PoseStack poseStack,
			SubmitNodeCollector collector,
			int lightCoords,
			AvatarRenderState state,
			float yRot,
			float xRot
	) {
		if (!MorphRenderDispatcher.hasSettledBodyWings(state)) {
			return;
		}
		MorphRenderData data = state.getData(MorphRenderData.KEY);
		if (data == null) {
			return;
		}
		Identifier wingsTex = PlayticleClientMod.textureFactory()
				.getOrGenerateBodyWingsTexture(data.resolvedSkin().palette());

		SkinWingsModel wings = getOrCreateModel();
		wings.setupAnim(state);

		poseStack.pushPose();
		this.getParentModel().body.translateAndRotate(poseStack);
		poseStack.translate(0.0f, state.isCrouching ? 0.12f : 0.0f, 0.135f);
		collector.submitModel(
				wings,
				state,
				poseStack,
				RenderTypes.entityCutout(wingsTex),
				lightCoords,
				LivingEntityRenderer.getOverlayCoords(state, 0.0f),
				-1,
				null,
				state.outlineColor
		);
		poseStack.popPose();
	}

	/**
	 * Captures stretched skin wings aligned to {@link PlayerModel#body} into {@link CapturedQuadBuffer}
	 * so fluid morphing stretches wings smoothly out of the player's back.
	 */
	public static void captureWingsAlignedToBody(
			AvatarRenderState state,
			PlayerModel playerModel,
			PoseStack playerModelSpaceStack,
			SkinPalette palette,
			CapturedQuadBuffer buffer,
			int overlayCoords
	) {
		Identifier wingsTex = PlayticleClientMod.textureFactory().getOrGenerateBodyWingsTexture(palette);
		SkinWingsModel wings = getOrCreateModel();
		wings.setupAnim(state);

		playerModelSpaceStack.pushPose();
		playerModel.body.translateAndRotate(playerModelSpaceStack);
		playerModelSpaceStack.translate(0.0f, state.isCrouching ? 0.12f : 0.0f, 0.135f);

		VertexConsumer vc = buffer.beginBatch(RenderTypes.entityTranslucent(wingsTex));
		wings.renderToBuffer(playerModelSpaceStack, vc, state.lightCoords, overlayCoords, -1);
		buffer.endBatch();
		playerModelSpaceStack.popPose();
	}
}
