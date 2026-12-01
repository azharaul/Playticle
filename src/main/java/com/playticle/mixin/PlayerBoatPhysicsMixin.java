package com.playticle.mixin;

import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives Boat morphs full vanilla Minecraft boat cruising speed on water, smooth surface buoyancy,
 * and prevents sprint-swim nose-dive poses while floating.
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

	@Inject(method = "travel", at = @At("HEAD"), cancellable = true)
	private void playticle$boatWaterTravel(Vec3 input, CallbackInfo ci) {
		Player self = (Player) (Object) this;
		if (!playticle$shouldApplyBoatPhysics(self)) {
			return;
		}
		if (!self.isInWater()) {
			if (self.onGround() && input.horizontalDistanceSqr() > 1.0E-4) {
				BlockState below = self.level().getBlockState(self.getBlockPosBelowThatAffectsMyMovement());
				boolean onIce = below.is(Blocks.ICE) || below.is(Blocks.PACKED_ICE)
						|| below.is(Blocks.BLUE_ICE) || below.is(Blocks.FROSTED_ICE);
				if (onIce) {
					float iceAccel = below.is(Blocks.BLUE_ICE) ? 0.088f : 0.068f;
					self.moveRelative(iceAccel, new Vec3(input.x * 0.45, 0.0, Math.max(-0.3, input.z)));
					self.move(MoverType.SELF, self.getDeltaMovement());
					Vec3 afterIce = self.getDeltaMovement();
					self.setDeltaMovement(afterIce.x * 0.985, afterIce.y, afterIce.z * 0.985);
					self.calculateEntityAnimation(false);
					ci.cancel();
				}
			}
			return;
		}
		double waterHeight = self.getFluidHeight(FluidTags.WATER);
		if (waterHeight <= 0.04) {
			return;
		}

		self.setSwimming(false);

		PlayticleConfig cfg = PlayticleConfig.get();
		// Vanilla Minecraft boats reach ~8.0 m/s (~0.40 b/tick) with 0.044 acceleration and 0.90 water glide friction
		float forwardAccel = (cfg.gameplayAbilities && cfg.boatWaterSpeedBoost) ? 0.064f : 0.044f;
		float strafeScale = 0.75f;
		if (input.horizontalDistanceSqr() > 1.0E-4) {
			float speed = input.z >= 0.0 ? forwardAccel : forwardAccel * 0.55f;
			self.moveRelative(speed, new Vec3(input.x * strafeScale, 0.0, input.z));
		}

		double targetSubmersion = 0.14;
		Vec3 dm = self.getDeltaMovement();
		double vy = dm.y;
		if (this.jumping && waterHeight <= 0.34) {
			vy = 0.38;
		} else if (waterHeight > targetSubmersion) {
			double lift = Math.min(0.24, (waterHeight - targetSubmersion) * 0.48 + 0.035);
			vy = Math.max(vy * 0.45, lift);
		} else if (vy < 0.0) {
			vy = Math.max(vy * 0.6 - 0.008, -0.015);
		}

		self.setDeltaMovement(dm.x, vy, dm.z);
		self.move(MoverType.SELF, self.getDeltaMovement());

		Vec3 after = self.getDeltaMovement();
		self.setDeltaMovement(after.x * 0.90, after.y * 0.85, after.z * 0.90);
		self.calculateEntityAnimation(false);
		ci.cancel();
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
