package com.playticle.shatter.mixin;

import com.playticle.shatter.ShatterServerTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Captures cushion impacts (such as Powder Snow when {@code breakOnCushions = true}) before
 * {@code Entity.checkFallDamage} resets {@code fallDistance}.
 */
@Mixin(LivingEntity.class)
public abstract class ShatterLivingCheckFallMixin {
	@Inject(method = "checkFallDamage", at = @At("HEAD"))
	private void playticle$shatterPreCheckFallDamage(
			double ya,
			boolean onGround,
			BlockState onState,
			BlockPos pos,
			CallbackInfo ci
	) {
		if (onGround && (Object) this instanceof ServerPlayer sp && ((Entity) (Object) this).fallDistance > 0.0) {
			if (onState.getBlock() instanceof PowderSnowBlock) {
				ShatterServerTracker.onPowderSnowCheckFall(sp, ((Entity) (Object) this).fallDistance);
			}
		}
	}
}
