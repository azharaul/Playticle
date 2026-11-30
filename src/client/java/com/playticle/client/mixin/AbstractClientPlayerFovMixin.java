package com.playticle.client.mixin;

import com.mojang.authlib.GameProfile;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds an optional subtle FOV pulse during fluid morph transitions when enabled in config.
 */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerFovMixin extends Player {
	protected AbstractClientPlayerFovMixin(Level level, GameProfile profile) {
		super(level, profile);
	}

	@Inject(method = "getFieldOfViewModifier", at = @At("RETURN"), cancellable = true)
	private void playticle$morphFovPulse(boolean firstPerson, float effectScale, CallbackInfoReturnable<Float> cir) {
		if (!firstPerson || this.isScoping() || !PlayticleConfig.get().firstPersonFovPulse) {
			return;
		}
		ClientMorphTracker.Entry entry = ClientMorphTracker.get(this.getUUID());
		if (entry == null || entry.clientStartTick() < 0L || !entry.state().fluidTransition()) {
			return;
		}
		int dur = entry.state().transitionDurationTicks();
		if (dur <= 0) {
			return;
		}
		float elapsed = this.level().getGameTime() - entry.clientStartTick();
		if (elapsed >= 0.0f && elapsed < dur) {
			float u = elapsed / dur;
			float pulse = 0.045f * (float) Math.sin(u * Math.PI);
			cir.setReturnValue(cir.getReturnValue() * (1.0f + pulse * Mth.clamp(effectScale, 0.0f, 1.0f)));
		}
	}
}
