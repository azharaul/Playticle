package com.playticle.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.playticle.client.morph.ClientGameplayState;
import com.playticle.client.render.MorphRenderDispatcher;
import com.playticle.morph.BlockStealthManager;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<S extends LivingEntityRenderState> {
	@Inject(
			method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
			at = @At("TAIL")
	)
	private void playticle$attachMobSuspicionBadge(LivingEntity entity, S state, float partialTick, CallbackInfo ci) {
		float susp = ClientGameplayState.getMobSuspicion(entity.getId());
		if (susp >= BlockStealthManager.SUSPICION_INVESTIGATE && state.nameTag == null) {
			boolean spotted = susp >= BlockStealthManager.SUSPICION_SPOTTED;
			state.nameTag = Component.literal(spotted ? "!" : "?")
					.withStyle(spotted ? ChatFormatting.RED : ChatFormatting.GOLD, ChatFormatting.BOLD);
			state.nameTagAttachment = entity.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0, entity.getYRot(partialTick));
		}
	}

	@Inject(method = "scale(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("TAIL"))
	private void playticle$applyHumanGapSqueezeScale(S state, PoseStack poseStack, CallbackInfo ci) {
		if (state instanceof AvatarRenderState avatarState && MorphRenderDispatcher.isGapSqueezing(avatarState)) {
			poseStack.scale(0.68f, 1.10f, 0.68f);
		}
	}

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
