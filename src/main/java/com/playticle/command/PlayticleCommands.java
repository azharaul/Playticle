package com.playticle.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphManager;
import com.playticle.net.PlayticleNetworking;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public final class PlayticleCommands {
	private static final SuggestionProvider<CommandSourceStack> FORM_SUGGESTIONS = (ctx, builder) ->
			SharedSuggestionProvider.suggestResource(MorphFormRegistry.listAutocompleteIds(), builder);

	private PlayticleCommands() {}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> registerCommands(dispatcher));
	}

	private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("playticle")
				.then(Commands.literal("morph")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.morph"), PermissionLevel.ALL))
						.then(Commands.argument("form", IdentifierArgument.id())
								.suggests(FORM_SUGGESTIONS)
								.executes(ctx -> executeMorph(
										ctx.getSource(),
										IdentifierArgument.getId(ctx, "form"),
										List.of(ctx.getSource().getPlayerOrException())
								))
								.then(Commands.argument("targets", EntityArgument.players())
										.requires(PermissionPredicates.require(PlayticleMod.id("command.morph.others"), PermissionLevel.GAMEMASTERS))
										.executes(ctx -> executeMorph(
												ctx.getSource(),
												IdentifierArgument.getId(ctx, "form"),
												EntityArgument.getPlayers(ctx, "targets")
										))
								)
						)
				)
				.then(Commands.literal("unmorph")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.morph"), PermissionLevel.ALL))
						.executes(ctx -> executeUnmorph(ctx.getSource(), List.of(ctx.getSource().getPlayerOrException())))
						.then(Commands.argument("targets", EntityArgument.players())
								.requires(PermissionPredicates.require(PlayticleMod.id("command.morph.others"), PermissionLevel.GAMEMASTERS))
								.executes(ctx -> executeUnmorph(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
						)
				)
				.then(Commands.literal("list")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.list"), PermissionLevel.ALL))
						.executes(ctx -> executeList(ctx.getSource()))
				)
				.then(Commands.literal("reload")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.reload"), PermissionLevel.GAMEMASTERS))
						.executes(ctx -> executeReload(ctx.getSource()))
				)
				.then(Commands.literal("debug")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.debug"), PermissionLevel.ALL))
						.then(Commands.literal("palette")
								.executes(ctx -> executeDebugPalette(ctx.getSource(), ctx.getSource().getPlayerOrException()))
								.then(Commands.argument("player", EntityArgument.player())
										.executes(ctx -> executeDebugPalette(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))
								)
						)
						.then(Commands.literal("fluid")
								.executes(ctx -> executeDebugFluid(ctx.getSource(), Optional.empty(), Optional.empty(), false))
								.then(Commands.literal("stop")
										.executes(ctx -> executeDebugFluid(ctx.getSource(), Optional.empty(), Optional.empty(), true))
								)
								.then(Commands.argument("from", IdentifierArgument.id())
										.suggests(FORM_SUGGESTIONS)
										.executes(ctx -> executeDebugFluid(ctx.getSource(), Optional.empty(), Optional.of(IdentifierArgument.getId(ctx, "from")), false))
										.then(Commands.argument("to", IdentifierArgument.id())
												.suggests(FORM_SUGGESTIONS)
												.executes(ctx -> executeDebugFluid(
														ctx.getSource(),
														Optional.of(IdentifierArgument.getId(ctx, "from")),
														Optional.of(IdentifierArgument.getId(ctx, "to")),
														false
												))
										)
								)
						)
				)
		);
	}

	private static int executeMorph(CommandSourceStack source, Identifier formId, Collection<ServerPlayer> targets) {
		int count = 0;
		for (ServerPlayer target : targets) {
			if (MorphManager.morphPlayer(target, formId, null, false, true)) {
				count++;
			}
		}
		if (count == 0) {
			source.sendFailure(Component.literal("Could not morph into " + formId));
			return 0;
		}
		final int morphedCount = count;
		MorphForm form = MorphFormRegistry.get(formId);
		String label = form != null ? form.displayName() : formId.toString();
		source.sendSuccess(() -> Component.literal("Morphed " + morphedCount + " player(s) into " + label), true);
		return morphedCount;
	}

	private static int executeUnmorph(CommandSourceStack source, Collection<ServerPlayer> targets) {
		int count = 0;
		for (ServerPlayer target : targets) {
			if (MorphManager.unmorphPlayer(target, true, true)) {
				count++;
			}
		}
		final int finalCount = count;
		source.sendSuccess(() -> Component.literal("Unmorphed " + finalCount + " player(s)"), true);
		return finalCount;
	}

	private static int executeList(CommandSourceStack source) {
		List<MorphForm> forms = MorphFormRegistry.allRegisteredForms();
		if (forms.isEmpty()) {
			source.sendSuccess(() -> Component.literal("No data-driven forms loaded."), false);
			return 0;
		}
		StringBuilder sb = new StringBuilder("Playticle forms (" + forms.size() + "): ");
		boolean first = true;
		for (MorphForm form : forms) {
			if (!MorphFormRegistry.isAllowed(form.id())) continue;
			if (!first) sb.append(", ");
			sb.append(form.id());
			first = false;
		}
		source.sendSuccess(() -> Component.literal(sb.toString()), false);
		return forms.size();
	}

	private static int executeReload(CommandSourceStack source) {
		PlayticleConfig.load();
		MorphManager.syncAllFormsToAllPlayers(source.getServer());
		source.sendSuccess(() -> Component.literal("Reloaded Playticle config (" + MorphFormRegistry.allRegisteredForms().size() + " forms)."), true);
		return 1;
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

	private static int executeDebugFluid(
			CommandSourceStack source,
			Optional<Identifier> from,
			Optional<Identifier> to,
			boolean stop
	) {
		ServerPlayer caller = source.getPlayer();
		if (caller == null) {
			source.sendFailure(Component.literal("Fluid debug preview must be run by a player client."));
			return 0;
		}
		PlayticleNetworking.sendDebugFluid(caller, from, to, stop);
		return 1;
	}
}
