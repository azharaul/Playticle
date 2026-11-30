package com.playticle.shatter.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.client.ShatterClientModule;
import com.playticle.shatter.client.ShatterRenderData;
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

/**
 * Hides the player model, armor, held items, cape, elytra, and shadow while in hidden Shatter phases
 * (prioritized before morph rendering so both human and morphed forms vanish cleanly).
 */
@Mixin(value = LivingEntityRenderer.class, priority = 900)
public abstract class ShatterLivingRendererMixin<S extends LivingEntityRenderState> {
	@Inject(
			method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void playticle$shatterHideModel(
			S state,
			PoseStack poseStack,
			SubmitNodeCollector submitNodeCollector,
			CameraRenderState camera,
			CallbackInfo ci
	) {
		if (ShatterClientModule.isDisabledForSession() || !(state instanceof AvatarRenderState avatarState)) {
			return;
		}
		try {
			ShatterRenderData sData = avatarState.getData(ShatterRenderData.KEY);
			if (sData == null || !sData.hidden()) {
				return;
			}
			// Preserve name tag only if hideNameTag is explicitly disabled
			if (!PlayticleConfig.get().shatter.hideNameTag && avatarState.nameTag != null && avatarState.nameTagAttachment != null) {
				submitNodeCollector.submitNameTag(
						poseStack, avatarState.nameTagAttachment, 0,
						avatarState.nameTag, !avatarState.isDiscrete, avatarState.lightCoords, camera
				);
			}
			ci.cancel();
		} catch (Throwable t) {
			ShatterClientModule.disableForSession("ShatterLivingRendererMixin.submit", t);
		}
	}

	@Inject(
			method = "getShadowRadius(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)F",
			at = @At("RETURN"),
			cancellable = true
	)
	private void playticle$shatterScaleShadow(S state, CallbackInfoReturnable<Float> cir) {
		if (ShatterClientModule.isDisabledForSession() || !(state instanceof AvatarRenderState avatarState)) {
			return;
		}
		try {
			ShatterRenderData sData = avatarState.getData(ShatterRenderData.KEY);
			if (sData == null) {
				return;
			}
			if (sData.hidden()) {
				cir.setReturnValue(0.0F);
			} else {
				float avg = Math.max(0.0F, Math.min(1.5F, (sData.scaleX() + sData.scaleZ()) * 0.5F));
				cir.setReturnValue(cir.getReturnValue() * avg);
			}
		} catch (Throwable t) {
			ShatterClientModule.disableForSession("ShatterLivingRendererMixin.getShadowRadius", t);
		}
	}
}
