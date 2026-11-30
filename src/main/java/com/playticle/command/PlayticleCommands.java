package com.playticle.command;

import com.mojang.brigadier.CommandDispatcher;
import com.playticle.PlayticleMod;
import com.playticle.net.PlayticleNetworking;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

public final class PlayticleCommands {
	private PlayticleCommands() {}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> registerCommands(dispatcher));
	}

	private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("playticle")
				.then(Commands.literal("debug")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.debug"), PermissionLevel.ALL))
						.then(Commands.literal("palette")
								.executes(ctx -> executeDebugPalette(ctx.getSource(), ctx.getSource().getPlayerOrException()))
								.then(Commands.argument("player", EntityArgument.player())
										.executes(ctx -> executeDebugPalette(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))
								)
						)
				)
		);
	}

	private static int executeDebugPalette(CommandSourceStack source, ServerPlayer target) {
		ServerPlayer caller = source.getPlayer();
		if (caller == null) {
			source.sendFailure(Component.literal("Palette debug screen must be opened by a player client."));
			return 0;
		}
		PlayticleNetworking.sendOpenDebugPalette(caller, target);
		source.sendSuccess(() -> Component.literal("Opened skin palette debugger for " + target.getGameProfile().name()), false);
		return 1;
	}
}
