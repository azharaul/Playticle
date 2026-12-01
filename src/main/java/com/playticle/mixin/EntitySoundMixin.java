package com.playticle.mixin;

import com.playticle.config.PlayticleConfig;
import com.playticle.morph.BlockStealthManager;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphAttachments;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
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
		if (form == null) {
			return;
		}

		if (form.type() == MorphForm.FormType.BLOCK_SKIN || form.type() == MorphForm.FormType.BLOCK_MIMIC) {
			if (player.isShiftKeyDown() || BlockStealthManager.isGridSnapped(player.getUUID())) {
				ci.cancel();
				return;
			}
			if (form.type() == MorphForm.FormType.BLOCK_MIMIC) {
				MorphState ms = MorphAttachments.get(player);
				BlockState mimic = MimicBlockHelper.parseBlockState(ms.variantParam().orElse(null), MimicBlockHelper.defaultBlockState());
				player.playSound(mimic.getSoundType().getStepSound(), 0.16f, 1.0f);
			} else {
				player.playSound(SoundEvents.STONE_STEP, 0.16f, 1.0f);
			}
			ci.cancel();
			return;
		}

		if (form.type() == MorphForm.FormType.BOAT) {
			player.playSound(SoundEvents.WOOD_STEP, 0.18f, 0.9f);
			ci.cancel();
			return;
		}

		if (form.type() != MorphForm.FormType.ENTITY) {
			return;
		}
		if (form.abilities() != null && form.abilities().contains("silent_step")) {
			ci.cancel();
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
