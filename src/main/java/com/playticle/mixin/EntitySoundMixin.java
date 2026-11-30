package com.playticle.mixin;

import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(Entity.class)
public abstract class EntitySoundMixin {
	@Inject(method = "playStepSound", at = @At("HEAD"), cancellable = true)
	private void playticle$playMorphedStepSound(BlockPos pos, BlockState blockState, CallbackInfo ci) {
		if (!((Object) this instanceof Player player)) {
			return;
		}
		if (!PlayticleConfig.get().footstepSounds) {
			return;
		}
		Identifier formId = MorphState.resolveHitboxFormId(player);
		if (formId == null) {
			return;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		if (form == null || form.type() != MorphForm.FormType.ENTITY) {
			return;
		}
		Identifier stepId = Identifier.fromNamespaceAndPath(form.target().getNamespace(), "entity." + form.target().getPath() + ".step");
		Optional<SoundEvent> sound = BuiltInRegistries.SOUND_EVENT.getOptional(stepId);
		if (sound.isPresent()) {
			player.playSound(sound.get(), 0.15f, 1.0f);
			ci.cancel();
		}
	}
}
