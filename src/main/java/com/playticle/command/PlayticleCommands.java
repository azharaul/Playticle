package com.playticle.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphAttachments;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphManager;
import com.playticle.morph.MorphState;
import com.playticle.net.PlayticleNetworking;
import com.playticle.shatter.command.ShatterCommands;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.blocks.BlockStateArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public final class PlayticleCommands {
	private static final SuggestionProvider<CommandSourceStack> FORM_SUGGESTIONS = (ctx, builder) ->
			SharedSuggestionProvider.suggestResource(MorphFormRegistry.listAutocompleteIds(), builder);

	private PlayticleCommands() {}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> registerCommands(dispatcher, buildContext));
	}

	private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext buildContext) {
		var debugRoot = Commands.literal("debug")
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
				);
		ShatterCommands.registerDebugSubcommands(debugRoot);

		dispatcher.register(Commands.literal("playticle")
				.then(Commands.literal("morph")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.morph"), PermissionLevel.ALL))
						.then(Commands.argument("form", IdentifierArgument.id())
								.suggests(FORM_SUGGESTIONS)
								.executes(ctx -> executeMorph(
										ctx.getSource(),
										IdentifierArgument.getId(ctx, "form"),
										null,
										List.of(ctx.getSource().getPlayerOrException())
								))
								.then(Commands.argument("targets", EntityArgument.players())
										.requires(PermissionPredicates.require(PlayticleMod.id("command.morph.others"), PermissionLevel.GAMEMASTERS))
										.executes(ctx -> executeMorph(
												ctx.getSource(),
												IdentifierArgument.getId(ctx, "form"),
												null,
												EntityArgument.getPlayers(ctx, "targets")
										))
								)
						)
				)
				.then(Commands.literal("mimic")
						.requires(PermissionPredicates.require(PlayticleMod.id("command.morph"), PermissionLevel.ALL))
						.then(Commands.literal("nearby")
								.executes(ctx -> executeMorph(
										ctx.getSource(),
										MorphFormRegistry.MIMIC_BLOCK_ID,
										MimicBlockHelper.NEARBY_TOKEN,
										List.of(ctx.getSource().getPlayerOrException())
								))
								.then(Commands.argument("targets", EntityArgument.players())
										.requires(PermissionPredicates.require(PlayticleMod.id("command.morph.others"), PermissionLevel.GAMEMASTERS))
										.executes(ctx -> executeMorph(
												ctx.getSource(),
												MorphFormRegistry.MIMIC_BLOCK_ID,
												MimicBlockHelper.NEARBY_TOKEN,
												EntityArgument.getPlayers(ctx, "targets")
										))
								)
						)
						.then(Commands.argument("block", BlockStateArgument.block(buildContext))
								.executes(ctx -> executeMorph(
										ctx.getSource(),
										MorphFormRegistry.MIMIC_BLOCK_ID,
										MimicBlockHelper.serializeBlockState(BlockStateArgument.getBlock(ctx, "block").getState()),
										List.of(ctx.getSource().getPlayerOrException())
								))
								.then(Commands.argument("targets", EntityArgument.players())
										.requires(PermissionPredicates.require(PlayticleMod.id("command.morph.others"), PermissionLevel.GAMEMASTERS))
										.executes(ctx -> executeMorph(
												ctx.getSource(),
												MorphFormRegistry.MIMIC_BLOCK_ID,
												MimicBlockHelper.serializeBlockState(BlockStateArgument.getBlock(ctx, "block").getState()),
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
				.then(debugRoot)
		);
	}

	private static int executeMorph(CommandSourceStack source, Identifier formId, @Nullable String variantParam, Collection<ServerPlayer> targets) {
		int count = 0;
		ServerPlayer lastTarget = null;
		for (ServerPlayer target : targets) {
			if (MorphManager.morphPlayer(target, formId, variantParam, false, true)) {
				count++;
				lastTarget = target;
			}
		}
		if (count == 0) {
			source.sendFailure(Component.literal("Could not morph into " + formId));
			return 0;
		}
		final int morphedCount = count;
		MorphForm form = MorphFormRegistry.get(formId);
		String baseLabel = form != null ? form.displayName() : formId.toString();
		String detail = "";
		if (form != null && form.type() == MorphForm.FormType.BLOCK_MIMIC && lastTarget != null) {
			MorphState st = MorphAttachments.get(lastTarget);
			if (st.variantParam().isPresent()) {
				detail = " (" + st.variantParam().get() + ")";
			}
		}
		final String label = baseLabel + detail;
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
