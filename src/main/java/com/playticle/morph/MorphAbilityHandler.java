package com.playticle.morph;

import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Provides authentic passive physics/attributes and active signature abilities ({@code R})
 * tailored to each morphed object, creature, boat, block, or wing form.
 */
public final class MorphAbilityHandler {
	private static final Identifier STEP_MOD_ID = PlayticleMod.id("morph_step_height");
	private static final Identifier KB_MOD_ID = PlayticleMod.id("morph_knockback_resist");

	private record CooldownEntry(long startTick, long untilTick) {}

	private static final Map<UUID, CooldownEntry> ABILITY_COOLDOWNS = new ConcurrentHashMap<>();

	private MorphAbilityHandler() {}

	public static void tickPlayer(ServerPlayer player) {
		PlayticleConfig cfg = PlayticleConfig.get();
		if (!cfg.gameplayAbilities) {
			clearAttributeModifiers(player);
			return;
		}

		MorphState state = MorphAttachments.get(player);
		if (state == null || !state.isMorphed()) {
			clearAttributeModifiers(player);
			return;
		}

		Identifier formId = state.formId().orElse(null);
		MorphForm form = formId != null ? MorphFormRegistry.get(formId) : null;
		if (form == null) {
			clearAttributeModifiers(player);
			return;
		}

		List<String> abilities = form.abilities();
		boolean hasHighStep = abilities != null && abilities.contains("high_step");
		boolean hasSturdyKb = abilities != null && abilities.contains("sturdy_knockback_resist");
		syncAttributeModifier(player, Attributes.STEP_HEIGHT, STEP_MOD_ID, 0.45, hasHighStep);
		syncAttributeModifier(player, Attributes.KNOCKBACK_RESISTANCE, KB_MOD_ID, 0.50, hasSturdyKb);

		if (abilities != null) {
			for (String ability : abilities) {
				switch (ability) {
					case "slow_fall" -> applySlowFall(player);
					case "no_fall_damage" -> player.resetFallDistance();
					case "repel_creeper" -> repelCreepersAndPhantoms(player);
					case "high_jump" -> refreshEffect(player, MobEffects.JUMP_BOOST, 1, 50);
					case "swift_hop", "pack_speed" -> refreshEffect(player, MobEffects.SPEED, 0, 50);
					case "swift_gallop" -> refreshEffect(player, MobEffects.SPEED, player.isSprinting() ? 1 : 0, 50);
					case "bite_bonus" -> refreshEffect(player, MobEffects.STRENGTH, 0, 50);
					case "sturdy_knockback_resist" -> refreshEffect(player, MobEffects.RESISTANCE, 0, 50);
					case "night_agility" -> refreshEffect(player, MobEffects.NIGHT_VISION, 0, 260);
					case "carrot_boost" -> {
						if (player.getMainHandItem().is(Items.CARROT)
								|| player.getMainHandItem().is(Items.CARROT_ON_A_STICK)
								|| player.getMainHandItem().is(Items.GOLDEN_CARROT)) {
							refreshEffect(player, MobEffects.SPEED, 1, 50);
						}
					}
					case "soft_landing" -> {
						if (player.fallDistance > 3.0) {
							player.fallDistance *= 0.65;
						}
					}
					case "water_speed" -> {
						if (player.isInWater()) {
							refreshEffect(player, MobEffects.DOLPHINS_GRACE, 0, 50);
						}
					}
					case "berry_immune" -> {
						if (player.getInBlockState().is(Blocks.SWEET_BERRY_BUSH)) {
							player.setDeltaMovement(player.getDeltaMovement().scale(1.15));
						}
					}
					case "dynamic_block_traits" -> applyMimicBlockTraits(player, state);
					default -> {}
				}
			}
		}

		if (form.type() == MorphForm.FormType.ENTITY && (abilities == null || abilities.isEmpty())) {
			applyGenericEntityTraits(player, form.target());
		}
	}

	private static void applyGenericEntityTraits(ServerPlayer player, Identifier entityId) {
		EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(entityId).orElse(null);
		if (type == null) {
			return;
		}
		MobCategory cat = type.getCategory();
		if (cat == MobCategory.WATER_CREATURE
				|| cat == MobCategory.UNDERGROUND_WATER_CREATURE
				|| cat == MobCategory.WATER_AMBIENT
				|| cat == MobCategory.AXOLOTLS
				|| type == EntityTypes.TURTLE
				|| type == EntityTypes.GUARDIAN
				|| type == EntityTypes.ELDER_GUARDIAN) {
			refreshEffect(player, MobEffects.WATER_BREATHING, 0, 80);
			if (player.isInWater()) {
				refreshEffect(player, MobEffects.DOLPHINS_GRACE, 0, 50);
			}
		} else if (type == EntityTypes.BEE || type == EntityTypes.BAT || type == EntityTypes.PARROT || type == EntityTypes.ALLAY || type == EntityTypes.PHANTOM) {
			applySlowFall(player);
		} else if (type == EntityTypes.BLAZE || type == EntityTypes.MAGMA_CUBE || type == EntityTypes.STRIDER || type == EntityTypes.GHAST) {
			refreshEffect(player, MobEffects.FIRE_RESISTANCE, 0, 80);
		} else if (type == EntityTypes.IRON_GOLEM || type == EntityTypes.RAVAGER) {
			syncAttributeModifier(player, Attributes.KNOCKBACK_RESISTANCE, KB_MOD_ID, 0.75, true);
			refreshEffect(player, MobEffects.RESISTANCE, 0, 50);
		}
	}

	public static boolean triggerActiveAbility(ServerPlayer player) {
		if (!PlayticleConfig.get().gameplayAbilities) {
			player.sendOverlayMessage(Component.literal("Playticle: Gameplay Abilities are OFF in Config"));
			return false;
		}
		MorphState state = MorphAttachments.get(player);
		if (state == null || !state.isMorphed()) {
			return GapPhaseManager.triggerSlipstreamDash(player);
		}
		Identifier formId = state.formId().orElse(null);
		MorphForm form = formId != null ? MorphFormRegistry.get(formId) : null;
		if (form == null) {
			return false;
		}

		long now = player.level().getGameTime();
		CooldownEntry cd = ABILITY_COOLDOWNS.get(player.getUUID());
		if (cd != null && now < cd.untilTick()) {
			float rem = (cd.untilTick() - now) / 20.0f;
			player.sendOverlayMessage(Component.literal(String.format("Ability cooling down (%.1fs)", rem)));
			return false;
		}

		boolean sandbox = "sandbox".equalsIgnoreCase(PlayticleConfig.get().presetProfile);
		int cooldownTicks = sandbox ? 10 : 45;
		boolean activated = false;
		String path = form.target().getPath().toLowerCase(Locale.ROOT);

		switch (form.type()) {
			case BOAT -> {
				Vec3 look = player.getLookAngle();
				Vec3 horiz = new Vec3(look.x, 0.0, look.z);
				if (horiz.lengthSqr() > 1.0E-4) {
					double boost = player.isInWater() ? 0.85 : 0.45;
					horiz = horiz.normalize().scale(boost);
					setMotionSynced(player, horiz.x, Math.max(player.getDeltaMovement().y, 0.08), horiz.z);
					playSoundSafe(player, SoundEvents.BOAT_PADDLE_WATER, 0.7f, 1.05f);
					spawnParticles(player, ParticleTypes.SPLASH, 12, 0.4, 0.15, 0.4, 0.08);
					activated = true;
				}
			}
			case ELYTRA -> {
				Vec3 look = player.getLookAngle().normalize();
				Vec3 boost = look.scale(0.62).add(0.0, 0.36, 0.0);
				setMotionSynced(player, boost.x, Math.max(boost.y, 0.52), boost.z);
				playSoundSafe(player, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 0.55f, 1.35f);
				spawnParticles(player, ParticleTypes.CLOUD, 10, 0.25, 0.2, 0.25, 0.05);
				cooldownTicks = sandbox ? 10 : 50;
				activated = true;
			}
			case BLOCK_SKIN -> {
				BlockStealthManager.toggleGridSnap(player);
				cooldownTicks = 10;
				activated = true;
			}
			case BLOCK_MIMIC -> {
				activated = triggerMimicBlockAbility(player, state);
				cooldownTicks = sandbox ? 10 : 40;
			}
			case ENTITY -> {
				activated = triggerEntityAbility(player, form, path);
				cooldownTicks = sandbox ? 10 : (path.equals("chicken") ? 80 : 45);
			}
		}

		if (activated) {
			ABILITY_COOLDOWNS.put(player.getUUID(), new CooldownEntry(now, now + cooldownTicks));
			String label = getActiveAbilityName(form, state.variantParam().orElse(null));
			player.sendOverlayMessage(Component.literal(label));
		}
		return activated;
	}

	private static boolean triggerMimicBlockAbility(ServerPlayer player, MorphState state) {
		String param = state.variantParam().orElse("").toLowerCase(Locale.ROOT);
		if (param.contains("slime")) {
			Vec3 dm = player.getDeltaMovement();
			setMotionSynced(player, dm.x, 0.86, dm.z);
			playSoundSafe(player, SoundEvents.SLIME_SQUISH, 0.8f, 0.95f);
			spawnParticles(player, ParticleTypes.ITEM_SLIME, 12, 0.35, 0.2, 0.35, 0.05);
			return true;
		}
		if (param.contains("tnt")) {
			playSoundSafe(player, SoundEvents.TNT_PRIMED, 0.85f, 1.0f);
			spawnParticles(player, ParticleTypes.SMOKE, 18, 0.5, 0.4, 0.5, 0.08);
			AABB box = player.getBoundingBox().inflate(3.5);
			for (LivingEntity le : player.level().getEntitiesOfClass(LivingEntity.class, box)) {
				if (le == player) continue;
				Vec3 push = le.position().subtract(player.position());
				if (push.lengthSqr() > 1.0E-4) {
					Vec3 norm = push.normalize().scale(0.85);
					le.push(norm.x, 0.42, norm.z);
				}
			}
			return true;
		}
		if (param.contains("bell")) {
			playSoundSafe(player, SoundEvents.BELL_BLOCK, 1.0f, 1.0f);
			spawnParticles(player, ParticleTypes.NOTE, 8, 0.4, 0.4, 0.4, 0.3);
			return true;
		}
		if (param.contains("note_block")) {
			playSoundSafe(player, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.9f, 0.8f + player.getRandom().nextFloat() * 0.7f);
			spawnParticles(player, ParticleTypes.NOTE, 4, 0.25, 0.3, 0.25, 0.5);
			return true;
		}
		if (param.contains("magma") || param.contains("campfire")) {
			playSoundById(player, "item.firecharge.use", 0.65f, 1.15f);
			spawnParticles(player, ParticleTypes.FLAME, 14, 0.55, 0.25, 0.55, 0.04);
			for (LivingEntity le : player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(2.5))) {
				if (le != player) {
					le.igniteForSeconds(3.0f);
				}
			}
			return true;
		}
		BlockStealthManager.toggleGridSnap(player);
		return true;
	}

	private static boolean triggerEntityAbility(ServerPlayer player, MorphForm form, String path) {
		switch (path) {
			case "chicken" -> {
				Vec3 dm = player.getDeltaMovement();
				setMotionSynced(player, dm.x, 0.50, dm.z);
				playSoundSafe(player, SoundEvents.CHICKEN_EGG, 0.8f, 1.0f);
				if (player.level() instanceof ServerLevel level) {
					ItemEntity egg = new ItemEntity(level, player.getX(), player.getY() + 0.2, player.getZ(), new ItemStack(Items.EGG));
					egg.setDefaultPickUpDelay();
					level.addFreshEntity(egg);
				}
				return true;
			}
			case "horse" -> {
				Vec3 horiz = horizontalLook(player).scale(0.65);
				setMotionSynced(player, horiz.x, 0.80, horiz.z);
				playSoundSafe(player, SoundEvents.HORSE_JUMP, 0.8f, 1.0f);
				spawnParticles(player, ParticleTypes.CLOUD, 10, 0.35, 0.1, 0.35, 0.04);
				return true;
			}
			case "fox" -> {
				Vec3 dir = player.getLookAngle().normalize();
				setMotionSynced(player, dir.x * 0.82, Math.max(0.48, dir.y * 0.55 + 0.35), dir.z * 0.82);
				playSoundSafe(player, SoundEvents.FOX_AMBIENT, 0.8f, 1.1f);
				return true;
			}
			case "rabbit" -> {
				Vec3 horiz = horizontalLook(player).scale(0.35);
				setMotionSynced(player, horiz.x, 0.72, horiz.z);
				playSoundSafe(player, SoundEvents.RABBIT_JUMP, 0.85f, 1.05f);
				return true;
			}
			case "cat" -> {
				Vec3 horiz = horizontalLook(player).scale(0.75);
				setMotionSynced(player, horiz.x, 0.35, horiz.z);
				playSoundById(player, "entity.cat.ambient", 0.75f, 1.1f);
				repelCreepersAndPhantoms(player);
				return true;
			}
			case "wolf" -> {
				playSoundById(player, "entity.wolf.ambient", 0.85f, 0.9f);
				player.addEffect(new MobEffectInstance(MobEffects.SPEED, 80, 1, true, false, true));
				player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 80, 0, true, false, true));
				spawnParticles(player, ParticleTypes.CRIT, 10, 0.4, 0.3, 0.4, 0.05);
				return true;
			}
			case "pig" -> {
				Vec3 horiz = horizontalLook(player).scale(0.60);
				setMotionSynced(player, horiz.x, 0.25, horiz.z);
				playSoundById(player, "entity.pig.ambient", 0.8f, 1.0f);
				player.addEffect(new MobEffectInstance(MobEffects.SPEED, 70, 1, true, false, true));
				return true;
			}
			case "cow" -> {
				playSoundSafe(player, SoundEvents.COW_MILK, 0.8f, 1.0f);
				var toRemove = player.getActiveEffects().stream()
						.map(MobEffectInstance::getEffect)
						.filter(eff -> !eff.value().isBeneficial())
						.toList();
				toRemove.forEach(player::removeEffect);
				spawnParticles(player, ParticleTypes.HAPPY_VILLAGER, 10, 0.45, 0.45, 0.45, 0.05);
				return true;
			}
			case "sheep" -> {
				Vec3 dm = player.getDeltaMovement();
				setMotionSynced(player, dm.x, 0.56, dm.z);
				playSoundSafe(player, SoundEvents.SHEEP_AMBIENT, 0.8f, 1.05f);
				spawnParticles(player, ParticleTypes.CLOUD, 10, 0.35, 0.2, 0.35, 0.04);
				return true;
			}
			default -> {
				Vec3 horiz = horizontalLook(player).scale(0.55);
				setMotionSynced(player, horiz.x, 0.36, horiz.z);
				playSoundById(player, "entity." + path + ".ambient", 0.7f, 1.0f);
				return true;
			}
		}
	}

	private static void applySlowFall(ServerPlayer player) {
		Vec3 vel = player.getDeltaMovement();
		if (!player.onGround() && vel.y < -0.16 && !player.isShiftKeyDown()) {
			setMotionSynced(player, vel.x, -0.16, vel.z);
			player.resetFallDistance();
		}
	}

	private static void repelCreepersAndPhantoms(ServerPlayer player) {
		if ((player.tickCount & 7) != 0) {
			return;
		}
		AABB box = player.getBoundingBox().inflate(10.0);
		for (Creeper creeper : player.level().getEntitiesOfClass(Creeper.class, box)) {
			if (creeper.getTarget() == player) {
				creeper.setTarget(null);
			}
			Vec3 diff = creeper.position().subtract(player.position());
			if (diff.lengthSqr() > 1.0E-4) {
				Vec3 away = diff.normalize().scale(7.0);
				creeper.getNavigation().moveTo(creeper.getX() + away.x, creeper.getY(), creeper.getZ() + away.z, 1.25);
			}
		}
		for (Phantom phantom : player.level().getEntitiesOfClass(Phantom.class, box)) {
			if (phantom.getTarget() == player) {
				phantom.setTarget(null);
			}
		}
	}

	private static void applyMimicBlockTraits(ServerPlayer player, MorphState state) {
		String blockParam = state.variantParam().orElse("").toLowerCase(Locale.ROOT);
		if (blockParam.contains("magma") || blockParam.contains("obsidian") || blockParam.contains("netherrack")) {
			refreshEffect(player, MobEffects.FIRE_RESISTANCE, 0, 80);
			if (blockParam.contains("magma") && (player.tickCount & 7) == 0) {
				for (LivingEntity le : player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(0.35))) {
					if (le != player) {
						le.igniteForSeconds(2.0f);
					}
				}
			}
		} else if (blockParam.contains("slime")) {
			if (player.fallDistance > 2.2 && player.onGround() && !player.isShiftKeyDown()) {
				Vec3 v = player.getDeltaMovement();
				setMotionSynced(player, v.x, Math.min(1.15, Math.max(0.45, player.fallDistance * 0.14)), v.z);
				playSoundSafe(player, SoundEvents.SLIME_SQUISH, 0.55f, 1.1f);
				player.resetFallDistance();
			}
		} else if (blockParam.contains("ice")) {
			if (player.onGround() && player.isSprinting()) {
				refreshEffect(player, MobEffects.SPEED, 1, 45);
			}
		} else if (blockParam.contains("glowstone") || blockParam.contains("lantern")
				|| blockParam.contains("shroomlight") || blockParam.contains("jack_o_lantern")) {
			refreshEffect(player, MobEffects.NIGHT_VISION, 0, 260);
		} else if (blockParam.contains("honey")) {
			if ((player.tickCount & 7) == 0) {
				for (LivingEntity le : player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(1.2))) {
					if (le != player) {
						le.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 1, true, false, false));
					}
				}
			}
		}
	}

	private static void syncAttributeModifier(
			ServerPlayer player,
			Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr,
			Identifier id,
			double amount,
			boolean active
	) {
		AttributeInstance inst = player.getAttribute(attr);
		if (inst == null) {
			return;
		}
		if (active) {
			if (!inst.hasModifier(id)) {
				inst.addTransientModifier(new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_VALUE));
			}
		} else if (inst.hasModifier(id)) {
			inst.removeModifier(id);
		}
	}

	public static void clearAttributeModifiers(ServerPlayer player) {
		syncAttributeModifier(player, Attributes.STEP_HEIGHT, STEP_MOD_ID, 0.0, false);
		syncAttributeModifier(player, Attributes.KNOCKBACK_RESISTANCE, KB_MOD_ID, 0.0, false);
	}

	private static void refreshEffect(ServerPlayer player, Holder<MobEffect> effect, int amplifier, int durationTicks) {
		MobEffectInstance existing = player.getEffect(effect);
		if (existing == null || existing.getDuration() < (durationTicks - 40)) {
			player.addEffect(new MobEffectInstance(effect, durationTicks, amplifier, true, false, false));
		}
	}

	private static void setMotionSynced(ServerPlayer player, double vx, double vy, double vz) {
		player.setDeltaMovement(vx, vy, vz);
		player.connection.send(new ClientboundSetEntityMotionPacket(player));
	}

	private static Vec3 horizontalLook(Player player) {
		Vec3 look = player.getLookAngle();
		Vec3 horiz = new Vec3(look.x, 0.0, look.z);
		return horiz.lengthSqr() > 1.0E-4 ? horiz.normalize() : Vec3.ZERO;
	}

	private static void playSoundSafe(ServerPlayer player, SoundEvent sound, float vol, float pitch) {
		player.level().playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, vol, pitch);
	}

	private static void playSoundById(ServerPlayer player, String path, float vol, float pitch) {
		SoundEvent se = BuiltInRegistries.SOUND_EVENT.getOptional(Identifier.withDefaultNamespace(path))
				.orElse(SoundEvents.SLIME_SQUISH_SMALL);
		playSoundSafe(player, se, vol, pitch);
	}

	private static void spawnParticles(ServerPlayer player, net.minecraft.core.particles.ParticleOptions type,
									   int count, double sx, double sy, double sz, double speed) {
		if (player.level() instanceof ServerLevel level) {
			level.sendParticles(type, player.getX(), player.getY() + 0.4, player.getZ(), count, sx, sy, sz, speed);
		}
	}

	public static float getCooldownFraction(UUID uuid, long nowTick) {
		CooldownEntry cd = ABILITY_COOLDOWNS.get(uuid);
		if (cd == null || nowTick >= cd.untilTick()) {
			return 0.0f;
		}
		long total = Math.max(1L, cd.untilTick() - cd.startTick());
		return Math.clamp((cd.untilTick() - nowTick) / (float) total, 0.0f, 1.0f);
	}

	public static String getActiveAbilityName(MorphForm form, @Nullable String variantParam) {
		String path = form.target().getPath().toLowerCase(Locale.ROOT);
		return switch (form.type()) {
			case BOAT -> "Row Surge";
			case ELYTRA -> "Wing Gust";
			case BLOCK_SKIN -> "Camouflage Snap";
			case BLOCK_MIMIC -> {
				String p = variantParam == null ? "" : variantParam.toLowerCase(Locale.ROOT);
				if (p.contains("slime")) yield "Slime Bounce";
				if (p.contains("tnt")) yield "Decoy Blast";
				if (p.contains("bell")) yield "Bell Chime";
				if (p.contains("note_block")) yield "Note Chime";
				if (p.contains("magma")) yield "Magma Flare";
				yield "Camouflage Snap";
			}
			case ENTITY -> switch (path) {
				case "chicken" -> "Flutter & Egg";
				case "horse" -> "Charge Jump";
				case "fox" -> "Fox Pounce";
				case "rabbit" -> "Super Hop";
				case "cat" -> "Nimble Dash";
				case "wolf" -> "Pack Howl";
				case "pig" -> "Oink Dash";
				case "cow" -> "Milk Cleanse";
				case "sheep" -> "Wool Spring";
				default -> "Mob Instinct";
			};
		};
	}

	public static void clearPlayer(UUID uuid) {
		ABILITY_COOLDOWNS.remove(uuid);
	}
}
