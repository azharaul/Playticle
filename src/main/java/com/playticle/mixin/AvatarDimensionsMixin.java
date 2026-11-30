package com.playticle.mixin;

import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphManager;
import com.playticle.morph.MorphState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Avatar.class)
public abstract class AvatarDimensionsMixin {
	@Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
	private void playticle$overrideMorphedDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
		if (!((Object) this instanceof Player player)) {
			return;
		}
		if (pose == Pose.SLEEPING || pose == Pose.DYING) {
			return;
		}
		Identifier activeFormId = MorphState.resolveHitboxFormId(player);
		if (activeFormId == null) {
			return;
		}
		MorphForm form = MorphFormRegistry.get(activeFormId);
		if (form != null) {
			cir.setReturnValue(MorphManager.dimensionsForForm(form, pose));
		}
	}
}
