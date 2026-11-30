package com.playticle.morph;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Block-state parsing, "Mimic nearby" selection, and visual grid-snapping helpers for Mimic/Skin blocks.
 * Purely visual — never places or modifies world blocks.
 */
public final class MimicBlockHelper {
	public static final String NEARBY_TOKEN = "nearby";

	private MimicBlockHelper() {}

	public static BlockState defaultBlockState() {
		return Blocks.OAK_PLANKS.defaultBlockState();
	}

	public static String serializeBlockState(BlockState state) {
		return BlockStateParser.serialize(state);
	}

	public static BlockState parseBlockState(@Nullable String raw, BlockState fallback) {
		if (raw == null || raw.isBlank() || NEARBY_TOKEN.equalsIgnoreCase(raw.trim())) {
			return fallback;
		}
		try {
			BlockStateParser.BlockResult result = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, raw.trim(), false);
			BlockState parsed = result.blockState();
			if (parsed != null && isValidMimicCandidate(parsed)) {
				return parsed;
			}
		} catch (CommandSyntaxException ignored) {
		}
		return fallback;
	}

	public static boolean isValidMimicCandidate(BlockState state) {
		return !state.isAir()
				&& state.getFluidState().isEmpty()
				&& state.getRenderShape() != RenderShape.INVISIBLE;
	}

	/**
	 * Picks the block directly underneath the player, or if air/fluid, picks the most common
	 * non-air, non-liquid block in a 3x3x3 neighborhood around the player.
	 */
	public static BlockState pickNearbyBlockState(Entity player) {
		Level level = player.level();
		BlockPos under = BlockPos.containing(player.getX(), player.getY() - 0.12, player.getZ());
		BlockState direct = level.getBlockState(under);
		if (isValidMimicCandidate(direct)) {
			return direct;
		}

		BlockPos feetPos = player.blockPosition();
		BlockState atFeet = level.getBlockState(feetPos);
		if (isValidMimicCandidate(atFeet)) {
			return atFeet;
		}

		Map<BlockState, Integer> counts = new LinkedHashMap<>();
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				for (int dz = -1; dz <= 1; dz++) {
					cursor.set(feetPos.getX() + dx, feetPos.getY() + dy, feetPos.getZ() + dz);
					BlockState candidate = level.getBlockState(cursor);
					if (isValidMimicCandidate(candidate)) {
						counts.merge(candidate, 1, Integer::sum);
					}
				}
			}
		}

		BlockState best = null;
		int bestCount = 0;
		for (Map.Entry<BlockState, Integer> entry : counts.entrySet()) {
			if (entry.getValue() > bestCount) {
				best = entry.getKey();
				bestCount = entry.getValue();
			}
		}
		return best != null ? best : defaultBlockState();
	}

	/**
	 * Snaps any yaw angle in degrees to the nearest 90-degree block grid orientation in {@code [-180, 180)}.
	 */
	public static float snapYawToGrid(float yawDegrees) {
		if (!Float.isFinite(yawDegrees)) {
			return 0.0f;
		}
		int quadrant = Math.round(yawDegrees / 90.0f);
		float snapped = quadrant * 90.0f;
		snapped = ((snapped % 360.0f) + 360.0f) % 360.0f;
		if (snapped >= 180.0f) {
			snapped -= 360.0f;
		}
		return snapped == -0.0f ? 0.0f : snapped;
	}
}
