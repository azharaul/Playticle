package com.playticle.client.mixin;

import com.playticle.client.morph.ClientMorphTracker;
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
 * Smooths camera eye-height transitions while a player morphs so large height changes
 * glide cleanly instead of snapping.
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
		if (entry == null || entry.clientStartTick() < 0L) {
			return;
		}
		long elapsed = player.level().getGameTime() - entry.clientStartTick();
		int dur = Math.max(0, entry.state().transitionDurationTicks());
		if (elapsed >= 0L && elapsed <= dur + 8L) {
			float target = player.getEyeHeight();
			if (Math.abs(target - this.playticle$preTickEyeHeight) > 0.01f) {
				this.eyeHeight = Mth.lerp(0.24f, this.playticle$preTickEyeHeight, target);
			}
		}
	}
}
