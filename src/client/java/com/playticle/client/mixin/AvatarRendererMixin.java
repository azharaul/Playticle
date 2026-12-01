package com.playticle.client.mixin;

import com.playticle.client.render.MorphRenderDispatcher;
import com.playticle.client.render.SkinWingsLayer;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin<AvatarlikeEntity extends Avatar & ClientAvatarEntity>
		extends LivingEntityRenderer<AvatarlikeEntity, AvatarRenderState, PlayerModel> {
	protected AvatarRendererMixin(EntityRendererProvider.Context context, PlayerModel model, float shadowRadius) {
		super(context, model, shadowRadius);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void playticle$addSkinWingsLayer(EntityRendererProvider.Context context, boolean slimSteve, CallbackInfo ci) {
		this.addLayer(new SkinWingsLayer(this));
	}

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void playticle$extractMorphState(AvatarlikeEntity entity, AvatarRenderState state, float partialTicks, CallbackInfo ci) {
		if (entity instanceof AbstractClientPlayer clientPlayer) {
			MorphRenderDispatcher.extract(clientPlayer, state, partialTicks);
			if (MorphRenderDispatcher.shouldHideShadow(state)) {
				state.shadowRadius = 0.0f;
				state.shadowPieces.clear();
			}
		}
	}

	@Inject(method = "getRenderOffset(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
	private void playticle$skipCrouchOffsetWhenMorphed(AvatarRenderState state, CallbackInfoReturnable<Vec3> cir) {
		if (MorphRenderDispatcher.isNonHumanoidMorph(state)) {
			cir.setReturnValue(state.passengerOffset != null ? state.passengerOffset : Vec3.ZERO);
		}
	}
}
