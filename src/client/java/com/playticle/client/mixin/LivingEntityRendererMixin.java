package com.playticle.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.playticle.client.render.MorphRenderDispatcher;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<S extends LivingEntityRenderState> {
	@Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At("HEAD"), cancellable = true)
	private void playticle$submitMorphedPlayer(
			S state,
			PoseStack poseStack,
			SubmitNodeCollector submitNodeCollector,
			CameraRenderState camera,
			CallbackInfo ci
	) {
		if (state instanceof AvatarRenderState avatarState) {
			Object model = ((LivingEntityRenderer<?, ?, ?>) (Object) this).getModel();
			if (MorphRenderDispatcher.submit(avatarState, model, poseStack, submitNodeCollector, camera)) {
				ci.cancel();
			}
		}
	}

	@Inject(method = "getShadowRadius(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)F", at = @At("RETURN"), cancellable = true)
	private void playticle$adjustShadowRadius(S state, CallbackInfoReturnable<Float> cir) {
		if (state instanceof AvatarRenderState avatarState) {
			cir.setReturnValue(MorphRenderDispatcher.getShadowRadius(avatarState, cir.getReturnValue()));
		}
	}
}
