package com.playticle.mixin;

import com.playticle.morph.GapPhaseManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Removes collision on phaseable gap blocks (doors, trapdoors, fences, iron bars, glass panes,
 * slabs, chains, scaffolding) while the player is sneaking through them.
 */
@Mixin(BlockBehaviour.class)
public abstract class BlockGapPhaseMixin {
	@Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
	private void playticle$phaseThroughGaps(
			BlockState state,
			BlockGetter level,
			BlockPos pos,
			CollisionContext context,
			CallbackInfoReturnable<VoxelShape> cir
	) {
		if (context instanceof EntityCollisionContext ecc && ecc.getEntity() instanceof Player player) {
			if (GapPhaseManager.canPhaseThrough(player, state, pos)) {
				cir.setReturnValue(Shapes.empty());
			}
		}
	}
}
