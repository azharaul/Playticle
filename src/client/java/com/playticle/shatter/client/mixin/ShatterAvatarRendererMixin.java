package com.playticle.shatter.client.mixin;

import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.client.ShatterClientModule;
import com.playticle.shatter.client.ShatterRenderData;
import com.playticle.shatter.client.ShatterStateManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Extracts active Shatter Break animation phase onto {@link AvatarRenderState}
 * and suppresses vanilla death tilt / name tag / shadow when active.
 */
@Mixin(AvatarRenderer.class)
public abstract class ShatterAvatarRendererMixin {
	@Inject(
			method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
			at = @At("TAIL")
	)
	private void playticle$shatterExtract(Avatar entity, AvatarRenderState state, float partialTicks, CallbackInfo ci) {
		if (ShatterClientModule.isDisabledForSession() || !PlayticleConfig.get().shatter.enabled) {
			state.setData(ShatterRenderData.KEY, null);
			return;
		}
		try {
			if (!(entity instanceof AbstractClientPlayer clientPlayer)) {
				state.setData(ShatterRenderData.KEY, null);
				return;
			}
			ShatterStateManager.Evaluation eval = ShatterStateManager.evaluate(clientPlayer, partialTicks);
			if (eval == null) {
				state.setData(ShatterRenderData.KEY, null);
				return;
			}

			state.setData(ShatterRenderData.KEY, new ShatterRenderData(
					eval.phase(),
					eval.hidden(),
					eval.fatal(),
					eval.scaleX(),
					eval.scaleY(),
					eval.scaleZ(),
					eval.centerY()
			));

			if (eval.fatal()) {
				// Suppress vanilla 90-degree death tilt during shatter disintegration & lingering
				state.deathTime = 0.0F;
				state.hasRedOverlay = false;
			}
			if (eval.hidden()) {
				state.displayFireAnimation = false;
				state.shadowRadius = 0.0F;
				state.shadowPieces.clear();
				if (PlayticleConfig.get().shatter.hideNameTag) {
					state.nameTag = null;
					state.scoreText = null;
				}
			}
		} catch (Throwable t) {
			state.setData(ShatterRenderData.KEY, null);
			ShatterClientModule.disableForSession("ShatterAvatarRendererMixin.extractRenderState", t);
		}
	}
}
