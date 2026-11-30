package com.playticle.shatter.command;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.playticle.shatter.net.ShatterDebugPayload;
import com.playticle.shatter.net.ShatterNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers {@code /playticle debug shatter ...} and {@code /playticle debug crumble} under the Playticle command tree.
 */
public final class ShatterCommands {
	private ShatterCommands() {}

	public static void registerDebugSubcommands(LiteralArgumentBuilder<CommandSourceStack> debugRoot) {
		debugRoot.then(Commands.literal("shatter")
				.executes(ctx -> triggerShatter(ctx.getSource(), ctx.getSource().getPlayerOrException(), 22.0f, false))
				.then(Commands.literal("loop")
						.executes(ctx -> {
							ServerPlayer caller = ctx.getSource().getPlayerOrException();
							ShatterNetworking.sendDebugAction(caller, ShatterDebugPayload.Action.TOGGLE_LOOP);
							return 1;
						})
						.then(Commands.literal("stop")
								.executes(ctx -> {
									ServerPlayer caller = ctx.getSource().getPlayerOrException();
									ShatterNetworking.sendDebugAction(caller, ShatterDebugPayload.Action.STOP_LOOP);
									return 1;
								})
						)
				)
				.then(Commands.argument("player", EntityArgument.player())
						.executes(ctx -> triggerShatter(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"), 22.0f, false))
						.then(Commands.argument("fallDistance", FloatArgumentType.floatArg(1.0f, 256.0f))
								.executes(ctx -> triggerShatter(
										ctx.getSource(),
										EntityArgument.getPlayer(ctx, "player"),
										FloatArgumentType.getFloat(ctx, "fallDistance"),
										false
								))
								.then(Commands.argument("fatal", BoolArgumentType.bool())
										.executes(ctx -> triggerShatter(
												ctx.getSource(),
												EntityArgument.getPlayer(ctx, "player"),
												FloatArgumentType.getFloat(ctx, "fallDistance"),
												BoolArgumentType.getBool(ctx, "fatal")
										))
								)
						)
				)
		);

		debugRoot.then(Commands.literal("crumble")
				.executes(ctx -> {
					ServerPlayer caller = ctx.getSource().getPlayerOrException();
					ShatterNetworking.sendDebugAction(caller, ShatterDebugPayload.Action.PREVIEW_CRUMBLE);
					return 1;
				})
		);
	}

	private static int triggerShatter(CommandSourceStack source, ServerPlayer target, float fallDistance, boolean fatal) {
		long seed = target.getRandom().nextLong();
		ShatterNetworking.broadcastShatter(target, fallDistance, seed, fatal);
		source.sendSuccess(() -> Component.literal(String.format(
				"Triggered shatter on %s (fall=%.1f, fatal=%s)",
				target.getGameProfile().name(), fallDistance, fatal)), false);
		return 1;
	}
}
