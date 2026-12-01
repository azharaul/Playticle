package com.playticle.mixin;

import com.playticle.morph.BlockStealthManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps block-disguised players hidden during mob AI target acquisition scans.
 */
@Mixin(TargetingConditions.class)
public abstract class TargetingConditionsStealthMixin {
	@Inject(method = "test", at = @At("HEAD"), cancellable = true)
	private void playticle$hideMorphedBlockFromTargeting(
			ServerLevel level,
			@Nullable LivingEntity attacker,
			LivingEntity target,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (target instanceof Player player && attacker instanceof Mob mob) {
			if (BlockStealthManager.isHiddenFromMob(mob, player)) {
				cir.setReturnValue(false);
			}
		}
	}
}
