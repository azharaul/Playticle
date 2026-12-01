package com.playticle.mixin;

import com.playticle.morph.BlockStealthManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents mobs from locking onto block-disguised players and updates mob suspicion on server ticks.
 */
@Mixin(Mob.class)
public abstract class MobTargetStealthMixin {
	@Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
	private void playticle$preventTargetHiddenBlock(@Nullable LivingEntity target, CallbackInfo ci) {
		if (target instanceof Player player) {
			Mob self = (Mob) (Object) this;
			if (BlockStealthManager.isHiddenFromMob(self, player)) {
				ci.cancel();
			}
		}
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void playticle$tickSuspicion(CallbackInfo ci) {
		Mob self = (Mob) (Object) this;
		if (!self.level().isClientSide()) {
			BlockStealthManager.tickMobSuspicion(self);
		}
	}
}
