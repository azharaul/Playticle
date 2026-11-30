package com.playticle.shatter.mixin;

import com.playticle.shatter.ShatterServerTracker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts player landing fall-damage checks before fallDistance resets (head) and
 * evaluates post-damage mortality accurately (return).
 */
@Mixin(value = Player.class, priority = 900)
public abstract class ShatterPlayerFallMixin {
	@Inject(method = "causeFallDamage", at = @At("HEAD"))
	private void playticle$shatterPreFallDamage(
			double fallDistance,
			float damageModifier,
			DamageSource damageSource,
			CallbackInfoReturnable<Boolean> cir
	) {
		if ((Object) this instanceof ServerPlayer sp) {
			ShatterServerTracker.onPreCauseFallDamage(sp, fallDistance, damageModifier, damageSource);
		}
	}

	@Inject(method = "causeFallDamage", at = @At("RETURN"))
	private void playticle$shatterPostFallDamage(
			double fallDistance,
			float damageModifier,
			DamageSource damageSource,
			CallbackInfoReturnable<Boolean> cir
	) {
		if ((Object) this instanceof ServerPlayer sp) {
			ShatterServerTracker.onPostCauseFallDamage(sp);
		}
	}
}
