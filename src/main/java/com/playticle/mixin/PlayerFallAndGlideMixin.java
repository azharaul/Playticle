package com.playticle.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Grants slime-cushion fall damage immunity when slime landing is active and enables
 * vanilla-equivalent gliding for the Playticle Body Wings (Elytra) morph.
 */
@Mixin(Player.class)
public abstract class PlayerFallAndGlideMixin extends LivingEntity {
	protected PlayerFallAndGlideMixin(EntityType<? extends LivingEntity> entityType, Level level) {
		super(entityType, level);
	}

	@WrapOperation(
			method = "causeFallDamage",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/entity/Avatar;causeFallDamage(DFLnet/minecraft/world/damagesource/DamageSource;)Z"
			)
	)
	private boolean playticle$preventFallDamageOnSlimeLanding(
			Player instance,
			double fallDistance,
			float damageModifier,
			DamageSource damageSource,
			Operation<Boolean> original
	) {
		if (PlayticleConfig.get().slimeLandingNoFallDamage) {
			return false;
		}
		return original.call(instance, fallDistance, damageModifier, damageSource);
	}

	@Inject(method = "canGlide", at = @At("HEAD"), cancellable = true)
	private void playticle$allowBodyWingsGlide(CallbackInfoReturnable<Boolean> cir) {
		Player self = (Player) (Object) this;
		if (playticle$isElytraMorph(self)
				&& !self.getAbilities().flying
				&& !self.onGround()
				&& !self.isPassenger()
				&& !self.hasEffect(MobEffects.LEVITATION)) {
			cir.setReturnValue(true);
		}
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
