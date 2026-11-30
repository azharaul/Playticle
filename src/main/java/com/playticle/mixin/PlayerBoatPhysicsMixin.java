package com.playticle.mixin;

import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives Boat morphs realistic water-surface floating, prevents swim-pose nose-dives,
 * and enables optional (default-off) water speed boosting.
 */
@Mixin(Player.class)
public abstract class PlayerBoatPhysicsMixin extends LivingEntity {
	protected PlayerBoatPhysicsMixin(EntityType<? extends LivingEntity> entityType, Level level) {
		super(entityType, level);
	}

	@Inject(method = "updateSwimming", at = @At("HEAD"), cancellable = true)
	private void playticle$preventBoatSwimmingPose(CallbackInfo ci) {
		if (playticle$isBoatMorph()) {
			this.setSwimming(false);
			ci.cancel();
		}
	}

	@Inject(method = "travel", at = @At("HEAD"))
	private void playticle$boatWaterBoost(Vec3 input, CallbackInfo ci) {
		Player self = (Player) (Object) this;
		if (!playticle$shouldApplyBoatPhysics(self)) {
			return;
		}
		if (self.isInWater()) {
			self.setSwimming(false);
			PlayticleConfig cfg = PlayticleConfig.get();
			if (cfg.gameplayAbilities && cfg.boatWaterSpeedBoost && input.horizontalDistanceSqr() > 1.0E-4) {
				self.moveRelative(0.042f, new Vec3(input.x, 0.0, input.z));
			}
		}
	}

	@Inject(method = "travel", at = @At("TAIL"))
	private void playticle$boatBuoyancy(Vec3 input, CallbackInfo ci) {
		Player self = (Player) (Object) this;
		if (!playticle$shouldApplyBoatPhysics(self) || !self.isInWater()) {
			return;
		}
		double waterHeight = self.getFluidHeight(FluidTags.WATER);
		if (waterHeight <= 0.04) {
			return;
		}

		double targetSubmersion = 0.14;
		Vec3 dm = self.getDeltaMovement();
		double vy = dm.y;
		if (this.jumping && waterHeight <= 0.30) {
			vy = Math.max(vy, 0.36);
		} else if (waterHeight > targetSubmersion) {
			double lift = Math.min(0.22, (waterHeight - targetSubmersion) * 0.44 + 0.032);
			vy = Math.max(vy * 0.45, lift);
		} else if (vy < 0.0) {
			// Rest near the surface without sinking
			vy = Math.max(vy, -0.015);
		}
		self.setDeltaMovement(dm.x, vy, dm.z);
	}

	@Unique
	private boolean playticle$isBoatMorph() {
		Player self = (Player) (Object) this;
		Identifier formId = MorphState.resolveHitboxFormId(self);
		if (formId == null) {
			return false;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		return form != null && form.type() == MorphForm.FormType.BOAT;
	}

	@Unique
	private boolean playticle$shouldApplyBoatPhysics(Player self) {
		return !self.isSpectator()
				&& !self.getAbilities().flying
				&& !self.isPassenger()
				&& !self.isShiftKeyDown()
				&& playticle$isBoatMorph();
	}
}
