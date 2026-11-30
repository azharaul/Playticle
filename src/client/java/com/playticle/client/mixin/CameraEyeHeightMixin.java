package com.playticle.client.mixin;

import com.playticle.client.fluid.FluidSpringSolver;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Smooths camera eye-height transitions while morphing and lowers camera softly
 * during first-person slime landing splats.
 */
@Mixin(Camera.class)
public abstract class CameraEyeHeightMixin {
	@Shadow
	private @Nullable Entity entity;

	@Shadow
	private float eyeHeight;

	@Unique
	private float playticle$preTickEyeHeight;

	@Inject(method = "tick", at = @At("HEAD"))
	private void playticle$captureEyeHeight(CallbackInfo ci) {
		this.playticle$preTickEyeHeight = this.eyeHeight;
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void playticle$smoothMorphEyeHeight(CallbackInfo ci) {
		if (!(this.entity instanceof Player player) || player.level() == null) {
			return;
		}
		ClientMorphTracker.Entry entry = ClientMorphTracker.get(player.getUUID());
		if (entry == null) {
			return;
		}
		long gameTime = player.level().getGameTime();
		if (entry.clientStartTick() >= 0L) {
			long elapsed = gameTime - entry.clientStartTick();
			int dur = Math.max(0, entry.state().transitionDurationTicks());
			if (elapsed >= 0L && elapsed <= dur + 8L) {
				float target = player.getEyeHeight();
				if (Math.abs(target - this.playticle$preTickEyeHeight) > 0.01f) {
					this.eyeHeight = Mth.lerp(0.24f, this.playticle$preTickEyeHeight, target);
				}
			}
		}

		PlayticleConfig cfg = PlayticleConfig.get();
		if (cfg.landingSquash && entry.landingSquashStartTick() >= 0L) {
			float landElapsed = gameTime - entry.landingSquashStartTick();
			if (landElapsed >= 0.0f && landElapsed < FluidSpringSolver.LANDING_DURATION_TICKS) {
				FluidSpringSolver.FluidFrame frame = FluidSpringSolver.evaluateLandingSquash(
						landElapsed, entry.landingImpactSpeed(), FluidSpringSolver.FluidParams.fromConfig(cfg));
				if (frame.active()) {
					float scaledTarget = Math.max(0.22f, player.getEyeHeight() * frame.scaleY());
					this.eyeHeight = Mth.lerp(0.55f, this.eyeHeight, scaledTarget);
				}
			}
		}
	}
}
