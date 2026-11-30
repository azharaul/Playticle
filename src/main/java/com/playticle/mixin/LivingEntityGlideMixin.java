package com.playticle.mixin;

import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps Playticle Body Wings (Elytra) gliding active without crashing vanilla durability checks
 * when no chestplate Elytra item is equipped.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityGlideMixin extends Entity {
	@Shadow
	protected int fallFlyTicks;

	@Shadow
	protected abstract boolean canGlide();

	protected LivingEntityGlideMixin(EntityType<?> entityType, Level level) {
		super(entityType, level);
	}

	@Inject(method = "updateFallFlying", at = @At("HEAD"), cancellable = true)
	private void playticle$updateBodyWingsGlide(CallbackInfo ci) {
		if (!((Object) this instanceof Player player) || !playticle$isElytraMorph(player)) {
			return;
		}
		this.checkFallDistanceAccumulation();
		if (!this.level().isClientSide()) {
			if (!this.canGlide()) {
				this.setSharedFlag(7, false);
				ci.cancel();
				return;
			}
			int nextTicks = this.fallFlyTicks + 1;
			if (nextTicks % 10 == 0) {
				this.gameEvent(GameEvent.ELYTRA_GLIDE);
			}
		}
		ci.cancel();
	}

	@Unique
	private static boolean playticle$isElytraMorph(Player player) {
		Identifier formId = MorphState.resolveHitboxFormId(player);
		if (formId == null) {
			return false;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		return form != null && form.type() == MorphForm.FormType.ELYTRA;
	}
}
