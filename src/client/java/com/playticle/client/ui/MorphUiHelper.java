package com.playticle.client.ui;

import com.playticle.client.PlayticleClientMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.client.render.ClientSkinResolver;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.net.RequestMorphPayload;
import com.playticle.net.RequestUnmorphPayload;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinTextureGenerator;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Shared palette-driven UI drawing helpers, form icon resolution, and favorite management.
 */
public final class MorphUiHelper {
	private MorphUiHelper() {}

	public record FavoriteSpec(Identifier formId, @Nullable String variantParam) {
		public String encode() {
			return variantParam == null || variantParam.isBlank()
					? formId.toString()
					: formId + "|" + variantParam;
		}

		public static @Nullable FavoriteSpec parse(String raw) {
			if (raw == null || raw.isBlank()) {
				return null;
			}
			int pipe = raw.indexOf('|');
			String idStr = pipe >= 0 ? raw.substring(0, pipe).trim() : raw.trim();
			String varStr = pipe >= 0 ? raw.substring(pipe + 1).trim() : null;
			if (varStr != null && varStr.isEmpty()) {
				varStr = null;
			}
			Identifier id = Identifier.tryParse(idStr);
			return id != null ? new FavoriteSpec(id, varStr) : null;
		}
	}

	public static SkinPalette localPalette() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			return PlayticleClientMod.skinResolver().resolvePlayer(mc.player).palette();
		}
		ClientSkinResolver.ResolvedSkin fallback = PlayticleClientMod.skinResolver()
				.resolveByUuid(new java.util.UUID(0L, 0L));
		return fallback.palette();
	}

	public static int argbWithAlpha(int rgbOrArgb, int alpha) {
		return ((alpha & 0xFF) << 24) | (rgbOrArgb & 0x00FFFFFF);
	}

	public static void drawAdaptivePanel(
			GuiGraphicsExtractor graphics,
			int x, int y, int w, int h,
			SkinPalette palette,
			boolean highlighted,
			boolean activeForm
	) {
		int bg = highlighted
				? argbWithAlpha(palette.secondary(), 220)
				: argbWithAlpha(palette.outline(), 205);
		int border = activeForm
				? (palette.highlight() | 0xFF000000)
				: (highlighted ? (palette.accent() | 0xFF000000) : argbWithAlpha(palette.secondary(), 235));
		int topStrip = highlighted
				? (palette.highlight() | 0xFF000000)
				: (palette.primary() | 0xFF000000);

		graphics.fill(x, y, x + w, y + h, bg);
		graphics.fill(x + 1, y + 1, x + w - 1, y + 3, topStrip);
		graphics.outline(x, y, w, h, border);
	}

	public static void drawFormIcon(
			GuiGraphicsExtractor graphics,
			MorphForm form,
			@Nullable String variantParam,
			SkinPalette palette,
			int x, int y
	) {
		switch (form.type()) {
			case BLOCK_SKIN -> {
				Identifier tex = PlayticleClientMod.textureFactory()
						.getOrGenerateSkinBlockFace(palette, 16, SkinTextureGenerator.BlockFaceRole.FRONT, true);
				graphics.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0.0f, 0.0f, 16, 16, 16, 16, 16, 16);
			}
			case BLOCK_MIMIC -> {
				BlockState state = MimicBlockHelper.parseBlockState(variantParam, Blocks.GRASS_BLOCK.defaultBlockState());
				Item item = state.getBlock().asItem();
				if (item != Items.AIR) {
					graphics.fakeItem(new ItemStack(item), x, y);
				} else {
					Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(palette);
					graphics.blit(RenderPipelines.GUI_TEXTURED, faceTex, x, y, 0.0f, 0.0f, 16, 16, 16, 16, 16, 16);
				}
			}
			case BOAT -> graphics.fakeItem(new ItemStack(Items.OAK_BOAT), x, y);
			case ELYTRA -> {
				Identifier wingsTex = PlayticleClientMod.textureFactory().getOrGenerateBodyWingsTexture(palette);
				graphics.fill(x - 1, y - 1, x + 17, y + 17, argbWithAlpha(palette.primary(), 160));
				graphics.blit(RenderPipelines.GUI_TEXTURED, wingsTex, x, y, 0.0f, 0.0f, 16, 16, 32, 32, 32, 32);
			}
			case ENTITY -> {
				Optional<EntityType<?>> typeOpt = BuiltInRegistries.ENTITY_TYPE.getOptional(form.target());
				ItemStack egg = typeOpt
						.flatMap(SpawnEggItem::byId)
						.map(h -> new ItemStack(h.value()))
						.orElse(ItemStack.EMPTY);
				if (!egg.isEmpty()) {
					graphics.fill(x - 1, y - 1, x + 17, y + 17, argbWithAlpha(palette.primary(), 180));
					graphics.fakeItem(egg, x, y);
				} else {
					Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(palette);
					graphics.fill(x - 1, y - 1, x + 17, y + 17, argbWithAlpha(palette.accent(), 180));
					graphics.blit(RenderPipelines.GUI_TEXTURED, faceTex, x, y, 0.0f, 0.0f, 16, 16, 16, 16, 16, 16);
				}
			}
		}
	}

	public static void sendMorph(Identifier formId, @Nullable String variantParam) {
		MorphForm form = MorphFormRegistry.get(formId);
		String resolvedVar = variantParam;
		if (form != null && form.type() == MorphForm.FormType.BLOCK_MIMIC && (resolvedVar == null || resolvedVar.isBlank())) {
			resolvedVar = MimicBlockHelper.NEARBY_TOKEN;
		}
		ClientPlayNetworking.send(new RequestMorphPayload(formId, Optional.ofNullable(resolvedVar)));
	}

	public static void sendUnmorph() {
		ClientPlayNetworking.send(RequestUnmorphPayload.INSTANCE);
	}

	public static boolean isFavorite(Identifier formId, @Nullable String variantParam) {
		List<String> favs = PlayticleConfig.get().favorites;
		String encoded = new FavoriteSpec(formId, variantParam).encode();
		if (favs.contains(encoded)) {
			return true;
		}
		return variantParam == null && favs.contains(formId.toString());
	}

	public static boolean toggleFavorite(Identifier formId, @Nullable String variantParam) {
		PlayticleConfig cfg = PlayticleConfig.get();
		String encoded = new FavoriteSpec(formId, variantParam).encode();
		boolean removed = cfg.favorites.remove(encoded);
		if (!removed && variantParam == null) {
			removed = cfg.favorites.remove(formId.toString());
		}
		if (!removed) {
			cfg.favorites.add(encoded);
		}
		PlayticleConfig.save();
		return !removed;
	}

	public static void cycleNextFavorite(Minecraft mc) {
		if (mc.player == null) {
			return;
		}
		List<FavoriteSpec> valid = PlayticleConfig.get().favorites.stream()
				.map(FavoriteSpec::parse)
				.filter(spec -> {
					if (spec == null || !MorphFormRegistry.isAllowed(spec.formId())) {
						return false;
					}
					MorphForm f = MorphFormRegistry.get(spec.formId());
					return f != null && f.type() != MorphForm.FormType.ENTITY;
				})
				.toList();
		if (valid.isEmpty()) {
			mc.player.sendOverlayMessage(Component.literal("Playticle: No favorites configured"));
			return;
		}

		ClientMorphTracker.Entry entry = ClientMorphTracker.get(mc.player.getUUID());
		MorphState current = entry != null ? entry.state() : MorphState.HUMAN;
		Identifier curId = current.formId().orElse(null);
		String curVar = current.variantParam().orElse(null);

		int nextIdx = 0;
		if (curId != null) {
			for (int i = 0; i < valid.size(); i++) {
				FavoriteSpec spec = valid.get(i);
				boolean sameId = spec.formId().equals(curId);
				boolean sameVar = spec.variantParam() == null || java.util.Objects.equals(spec.variantParam(), curVar);
				if (sameId && sameVar) {
					nextIdx = (i + 1) % valid.size();
					break;
				}
			}
		}

		FavoriteSpec target = valid.get(nextIdx);
		sendMorph(target.formId(), target.variantParam());
		MorphForm form = MorphFormRegistry.get(target.formId());
		String label = form != null ? form.displayName() : MorphForm.prettifyId(target.formId());
		if (target.variantParam() != null && !target.variantParam().isBlank()) {
			label = label + " (" + target.variantParam() + ")";
		}
		mc.player.sendOverlayMessage(Component.literal("Morphing: " + label));
	}

	public static String shortenLabel(String text, int maxChars) {
		if (text.length() <= maxChars) {
			return text;
		}
		return text.substring(0, Math.max(1, maxChars - 1)) + "…";
	}
}
