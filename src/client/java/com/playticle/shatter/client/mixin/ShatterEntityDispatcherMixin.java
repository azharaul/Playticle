package com.playticle.shatter.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.playticle.shatter.client.ShatterClientModule;
import com.playticle.shatter.client.ShatterRenderData;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies Disintegrate ease-in and Reform ease-out-back scaling around the body center across both
 * vanilla player rendering and morphed forms with balanced {@link PoseStack} push/pop guarantees.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class ShatterEntityDispatcherMixin {
	// [0] = dispatcher recursion depth, [1] = bitmask of depths that pushed PoseStack
	@Unique
	private static final ThreadLocal<int[]> PLAYTICLE_PUSH_STATE = ThreadLocal.withInitial(() -> new int[2]);

	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
					shift = At.Shift.BEFORE
			)
	)
	private <S extends EntityRenderState> void playticle$shatterPushScale(
			S renderState,
			CameraRenderState camera,
			double x,
			double y,
			double z,
			PoseStack poseStack,
			SubmitNodeCollector submitNodeCollector,
			CallbackInfo ci
	) {
		int[] ps = PLAYTICLE_PUSH_STATE.get();
		int depth = ps[0]++;
		if (ShatterClientModule.isDisabledForSession() || !(renderState instanceof AvatarRenderState avatarState) || depth >= 31) {
			return;
		}
		try {
			ShatterRenderData sData = avatarState.getData(ShatterRenderData.KEY);
			if (sData != null && !sData.hidden()) {
				poseStack.pushPose();
				poseStack.translate(0.0F, sData.centerY(), 0.0F);
				poseStack.scale(sData.scaleX(), sData.scaleY(), sData.scaleZ());
				poseStack.translate(0.0F, -sData.centerY(), 0.0F);
				ps[1] |= (1 << depth);
			}
		} catch (Throwable t) {
			ShatterClientModule.disableForSession("ShatterEntityDispatcherMixin.pushScale", t);
		}
	}

	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
					shift = At.Shift.AFTER
			)
	)
	private <S extends EntityRenderState> void playticle$shatterPopScale(
			S renderState,
			CameraRenderState camera,
			double x,
			double y,
			double z,
			PoseStack poseStack,
			SubmitNodeCollector submitNodeCollector,
			CallbackInfo ci
	) {
		int[] ps = PLAYTICLE_PUSH_STATE.get();
		int depth = --ps[0];
		if (depth >= 0 && depth < 31 && (ps[1] & (1 << depth)) != 0) {
			ps[1] &= ~(1 << depth);
			poseStack.popPose();
		}
	}
}
