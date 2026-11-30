package com.playticle.client.morph;

import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Resolves the morphable {@link LivingEntity} directly under the local player's crosshair,
 * blocked cleanly by solid walls so players can morph into entities only by aiming at them.
 */
public final class MorphTargetRaycaster {
	public record CrosshairTarget(LivingEntity entity, Identifier formId, String displayName) {}

	private MorphTargetRaycaster() {}

	public static @Nullable CrosshairTarget findCrosshairTarget(Minecraft mc, double maxDistance) {
		if (mc.player == null || mc.level == null) {
			return null;
		}
		Player player = mc.player;
		Vec3 eyePos = player.getEyePosition(1.0f);
		Vec3 look = player.getViewVector(1.0f);
		Vec3 rawEnd = eyePos.add(look.scale(maxDistance));

		BlockHitResult blockHit = mc.level.clip(new ClipContext(
				eyePos, rawEnd, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
		double reachSq = maxDistance * maxDistance;
		Vec3 clampedEnd = rawEnd;
		if (blockHit.getType() != HitResult.Type.MISS) {
			reachSq = blockHit.getLocation().distanceToSqr(eyePos);
			clampedEnd = blockHit.getLocation();
		}

		AABB box = player.getBoundingBox().expandTowards(look.scale(maxDistance)).inflate(1.0);
		EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
				player,
				eyePos,
				clampedEnd,
				box,
				e -> e instanceof LivingEntity living
						&& !(e instanceof Player)
						&& living.isAlive()
						&& e.isPickable(),
				reachSq
		);
		if (entityHit == null || !(entityHit.getEntity() instanceof LivingEntity living)) {
			return null;
		}

		Identifier entityTypeId = BuiltInRegistries.ENTITY_TYPE.getKey(living.getType());
		Identifier resolvedFormId = MorphFormRegistry.findFormIdForEntityType(entityTypeId);
		if (resolvedFormId == null) {
			return null;
		}
		MorphForm form = MorphFormRegistry.get(resolvedFormId);
		String label = form != null ? form.displayName() : living.getType().getDescription().getString();
		return new CrosshairTarget(living, resolvedFormId, label);
	}
}
