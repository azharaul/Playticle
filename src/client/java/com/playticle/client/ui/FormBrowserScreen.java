package com.playticle.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.client.render.EntityMorphRenderer;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphAbilityHandler;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinTextureGenerator;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Two-column clean form browser with searchable catalog, favorite toggles,
 * and a right-hand live inspector showing 3D entity preview, dimensions, and abilities.
 */
public final class FormBrowserScreen extends Screen {
	private enum Tab {
		ALL("Forms"),
		FAVORITES("Favorites"),
		BLOCKS("Mimic Block");

		final String label;

		Tab(String label) {
			this.label = label;
		}
	}

	private record CatalogEntry(MorphForm form, @Nullable String variantParam, String title, String subtitle) {}

	private static final int CARD_H = 34;
	private static final int CARD_GAP_X = 6;
	private static final int CARD_GAP_Y = 6;

	private final @Nullable Screen parent;
	private final SkinPalette palette;
	private final List<CatalogEntry> filtered = new ArrayList<>();

	private Tab activeTab = Tab.ALL;
	private String query = "";
	private EditBox searchBox;
	private int scrollOffset = 0;
	private @Nullable CatalogEntry inspected;

	private int panelLeft;
	private int gridLeft;
	private int gridTop;
	private int gridBottom;
	private int cols;
	private int cardW;
	private int inspectorX;
	private int inspectorW;

	public FormBrowserScreen(@Nullable Screen parent) {
		super(Component.literal("Playticle Form Browser"));
		this.parent = parent;
		this.palette = MorphUiHelper.localPalette();
	}

	@Override
	protected void init() {
		int totalW = Math.min(580, this.width - 28);
		this.panelLeft = (this.width - totalW) / 2;
		this.inspectorW = Math.min(182, Math.max(146, totalW / 3));
		int leftColW = totalW - inspectorW - 10;

		this.gridLeft = panelLeft;
		this.inspectorX = panelLeft + leftColW + 10;

		int tabW = 74;
		int tabX = panelLeft;
		for (Tab tab : Tab.values()) {
			Tab t = tab;
			this.addRenderableWidget(Button.builder(Component.literal(t.label), btn -> {
				this.activeTab = t;
				this.scrollOffset = 0;
				rebuildEntries();
			}).bounds(tabX, 16, tabW, 18).build());
			tabX += tabW + 4;
		}

		this.searchBox = new EditBox(this.font, panelLeft, 38, leftColW, 18, Component.literal("Search"));
		this.searchBox.setMaxLength(80);
		this.searchBox.setValue(this.query);
		this.searchBox.setHint(Component.literal("Filter forms or blocks..."));
		this.searchBox.setResponder(text -> {
			this.query = text;
			this.scrollOffset = 0;
			rebuildEntries();
		});
		this.addRenderableWidget(this.searchBox);
		this.setInitialFocus(this.searchBox);

		this.cols = leftColW >= 290 ? 2 : 1;
		this.cardW = (leftColW - (cols - 1) * CARD_GAP_X) / cols;
		this.gridTop = 62;
		this.gridBottom = this.height - 34;

		int inspH = Math.max(120, this.gridBottom - this.gridTop);
		int inspMorphY = this.gridTop + inspH - 26;
		this.addRenderableWidget(Button.builder(Component.literal("Morph Selected"), btn -> {
			if (inspected != null) {
				MorphUiHelper.sendMorph(inspected.form().id(), inspected.variantParam());
				this.minecraft.gui.setScreen(null);
			}
		}).bounds(inspectorX + 8, inspMorphY, inspectorW - 16, 20).build());

		int cx = this.width / 2;
		int btnY = this.height - 26;
		this.addRenderableWidget(Button.builder(Component.literal("Mimic Nearby"), btn -> {
			MorphUiHelper.sendMorph(MorphFormRegistry.MIMIC_BLOCK_ID, MimicBlockHelper.NEARBY_TOKEN);
			this.minecraft.gui.setScreen(null);
		}).bounds(cx - 210, btnY, 92, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Unmorph"), btn -> {
			MorphUiHelper.sendUnmorph();
			this.minecraft.gui.setScreen(null);
		}).bounds(cx - 112, btnY, 72, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Settings"), btn ->
				this.minecraft.gui.setScreen(new PlayticleConfigScreen(this)))
				.bounds(cx - 34, btnY, 68, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Palette"), btn -> {
			if (this.minecraft.player != null) {
				this.minecraft.gui.setScreen(new PaletteDebugScreen(
						this.minecraft.player.getUUID(),
						this.minecraft.player.getGameProfile().name(),
						PlayticleClientMod.skinResolver()
				));
			}
		}).bounds(cx + 40, btnY, 68, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Close"), btn -> this.onClose())
				.bounds(cx + 114, btnY, 68, 20).build());

		rebuildEntries();
	}

	private void rebuildEntries() {
		filtered.clear();
		String q = query.trim().toLowerCase(Locale.ROOT);

		switch (activeTab) {
			case FAVORITES -> {
				for (String raw : PlayticleConfig.get().favorites) {
					MorphUiHelper.FavoriteSpec spec = MorphUiHelper.FavoriteSpec.parse(raw);
					if (spec == null || !MorphFormRegistry.isAllowed(spec.formId())) continue;
					MorphForm form = MorphFormRegistry.get(spec.formId());
					if (form == null || form.type() == MorphForm.FormType.ENTITY) continue;
					String title = spec.variantParam() != null && form.type() == MorphForm.FormType.BLOCK_MIMIC
							? blockDisplayTitle(spec.variantParam())
							: form.displayName();
					String sub = spec.variantParam() != null ? spec.variantParam() : form.id().toString();
					addIfMatches(form, spec.variantParam(), title, sub, q);
				}
			}
			case BLOCKS -> {
				MorphForm mimicForm = MorphFormRegistry.get(MorphFormRegistry.MIMIC_BLOCK_ID);
				if (mimicForm != null) {
					addIfMatches(mimicForm, MimicBlockHelper.NEARBY_TOKEN, "Mimic Nearby (Auto)", "Block under feet or adjacent", q);
					List<Block> blocks = new ArrayList<>();
					for (Block block : BuiltInRegistries.BLOCK) {
						if (MimicBlockHelper.isValidMimicCandidate(block.defaultBlockState())) {
							blocks.add(block);
						}
					}
					blocks.sort(Comparator.comparing(b -> BuiltInRegistries.BLOCK.getKey(b).getPath()));
					for (Block b : blocks) {
						Identifier blockId = BuiltInRegistries.BLOCK.getKey(b);
						BlockState state = b.defaultBlockState();
						String serialized = MimicBlockHelper.serializeBlockState(state);
						addIfMatches(mimicForm, serialized, blockDisplayTitle(blockId.toString()), blockId.toString(), q);
					}
				}
			}
			case ALL -> {
				for (MorphForm form : MorphFormRegistry.allRegisteredForms()) {
					if (form.type() == MorphForm.FormType.ENTITY || !MorphFormRegistry.isAllowed(form.id())) continue;
					String var = form.type() == MorphForm.FormType.BLOCK_MIMIC ? MimicBlockHelper.NEARBY_TOKEN : null;
					addIfMatches(form, var, form.displayName(), form.id().toString(), q);
				}
			}
		}
		if (inspected == null || !filtered.contains(inspected)) {
			inspected = filtered.isEmpty() ? null : filtered.get(0);
		}
		clampScroll();
	}

	private void addIfMatches(MorphForm form, @Nullable String variantParam, String title, String subtitle, String q) {
		if (!q.isEmpty()) {
			String hay = (title + " " + subtitle + " " + form.id()).toLowerCase(Locale.ROOT);
			if (!hay.contains(q)) {
				return;
			}
		}
		filtered.add(new CatalogEntry(form, variantParam, title, subtitle));
	}

	private static String blockDisplayTitle(String blockIdOrState) {
		int bracket = blockIdOrState.indexOf('[');
		String base = bracket >= 0 ? blockIdOrState.substring(0, bracket) : blockIdOrState;
		Identifier id = Identifier.tryParse(base);
		return id != null ? MorphForm.prettifyId(id) : blockIdOrState;
	}

	private int maxScrollPx() {
		int rows = (filtered.size() + cols - 1) / cols;
		int totalH = rows * (CARD_H + CARD_GAP_Y);
		int viewH = Math.max(1, gridBottom - gridTop);
		return Math.max(0, totalH - viewH);
	}

	private void clampScroll() {
		scrollOffset = Math.max(0, Math.min(maxScrollPx(), scrollOffset));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, this.width, this.height, MorphUiHelper.SURFACE_BACKDROP);
		graphics.text(this.font,
				"Forms  ·  " + activeTab.label + " (" + filtered.size() + ")",
				panelLeft, 5, MorphUiHelper.TEXT_PRIMARY, false);

		ClientMorphTracker.Entry playerEntry = this.minecraft.player != null
				? ClientMorphTracker.get(this.minecraft.player.getUUID())
				: null;
		MorphState current = playerEntry != null ? playerEntry.state() : MorphState.HUMAN;
		Identifier curId = current.formId().orElse(null);

		int leftColW = cols * cardW + (cols - 1) * CARD_GAP_X;
		graphics.enableScissor(gridLeft - 2, gridTop, gridLeft + leftColW + 2, gridBottom);
		for (int i = 0; i < filtered.size(); i++) {
			int col = i % cols;
			int row = i / cols;
			int cx = gridLeft + col * (cardW + CARD_GAP_X);
			int cy = gridTop + row * (CARD_H + CARD_GAP_Y) - scrollOffset;
			if (cy + CARD_H < gridTop || cy > gridBottom) {
				continue;
			}

			CatalogEntry item = filtered.get(i);
			boolean hovered = mouseX >= cx && mouseX < cx + cardW && mouseY >= cy && mouseY < cy + CARD_H
					&& mouseY >= gridTop && mouseY < gridBottom;
			if (hovered) {
				inspected = item;
			}
			boolean active = curId != null && curId.equals(item.form().id())
					&& (item.variantParam() == null || java.util.Objects.equals(item.variantParam(), current.variantParam().orElse(null)));

			MorphUiHelper.drawAdaptivePanel(graphics, cx, cy, cardW, CARD_H, palette, hovered, active);
			MorphUiHelper.drawFormIcon(graphics, item.form(), item.variantParam(), palette, cx + 6, cy + 9);

			int maxChars = Math.max(10, (cardW - 44) / 6);
			graphics.text(this.font, MorphUiHelper.shortenLabel(item.title(), maxChars), cx + 27, cy + 7,
					hovered ? MorphUiHelper.TEXT_PRIMARY : MorphUiHelper.TEXT_SECONDARY, false);
			graphics.text(this.font, MorphUiHelper.shortenLabel(item.subtitle(), maxChars + 2), cx + 27, cy + 19,
					MorphUiHelper.TEXT_MUTED, false);

			boolean fav = MorphUiHelper.isFavorite(item.form().id(), item.variantParam());
			boolean starHover = mouseX >= cx + cardW - 18 && mouseX < cx + cardW - 2 && mouseY >= cy + 2 && mouseY < cy + 18;
			String star = fav ? "★" : "☆";
			int starColor = fav ? 0xFFFFD84D : (starHover ? MorphUiHelper.TEXT_PRIMARY : MorphUiHelper.TEXT_MUTED);
			graphics.text(this.font, star, cx + cardW - 13, cy + 6, starColor, false);
		}
		graphics.disableScissor();

		renderInspector(graphics, mouseX, mouseY);
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	private void renderInspector(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		int inspH = Math.max(120, gridBottom - gridTop);
		MorphUiHelper.drawCleanCard(g, inspectorX, gridTop, inspectorW, inspH,
				MorphUiHelper.SURFACE_BG, MorphUiHelper.BORDER_SUBTLE);

		if (inspected == null) {
			g.centeredText(this.font, "No form selected", inspectorX + inspectorW / 2, gridTop + 40, MorphUiHelper.TEXT_MUTED);
			return;
		}

		int prevX = inspectorX + 8;
		int prevY = gridTop + 8;
		int prevW = inspectorW - 16;
		int prevH = Math.max(46, Math.min(78, inspH - 116));
		MorphUiHelper.drawCleanCard(g, prevX, prevY, prevW, prevH, 0xFF101319, MorphUiHelper.BORDER_SUBTLE);

		MorphForm form = inspected.form();
		renderFormPreview(g, form, inspected.variantParam(), prevX, prevY, prevW, prevH, mouseX, mouseY);

		int ty = prevY + prevH + 8;
		int accent = MorphUiHelper.accessibleAccent(palette);
		g.text(this.font, MorphUiHelper.shortenLabel(inspected.title(), 22), prevX, ty, MorphUiHelper.TEXT_PRIMARY, false);
		ty += 12;

		String dimsText = String.format("%.2f x %.2fm  ·  %s",
				form.dimensions().width(), form.dimensions().height(), prettifyType(form.type()));
		g.text(this.font, dimsText, prevX, ty, MorphUiHelper.TEXT_MUTED, false);
		ty += 13;

		String activeAbility = MorphAbilityHandler.getActiveAbilityName(form, inspected.variantParam());
		g.text(this.font, "[R] " + activeAbility, prevX, ty, accent, false);
		ty += 12;

		String traits = form.abilities().isEmpty()
				? "Standard physics & visual morph"
				: formatTraits(form.abilities());
		List<FormattedCharSequence> lines = this.font.split(Component.literal(traits), prevW);
		for (int i = 0; i < Math.min(3, lines.size()); i++) {
			g.text(this.font, lines.get(i), prevX, ty, MorphUiHelper.TEXT_SECONDARY, false);
			ty += 10;
		}
	}

	private void renderFormPreview(
			GuiGraphicsExtractor g,
			MorphForm form,
			@Nullable String variantParam,
			int x, int y, int w, int h,
			int mouseX, int mouseY
	) {
		int cx = x + w / 2;
		int cy = y + h / 2;
		switch (form.type()) {
			case ENTITY -> {
				if (this.minecraft.level != null) {
					LivingEntity dummy = EntityMorphRenderer.getOrCreateDummy(form.target(), this.minecraft.level);
					if (dummy != null) {
						float maxDim = Math.max(0.6f, Math.max(form.dimensions().height(), form.dimensions().width()));
						int scale = Math.round(28.0f / maxDim);
						InventoryScreen.extractEntityInInventoryFollowsMouse(
								g, x, y, x + w, y + h, Math.clamp(scale, 14, 34), 0.0625f, mouseX, mouseY, dummy
						);
						return;
					}
				}
				MorphUiHelper.drawFormIcon(g, form, variantParam, palette, cx - 8, cy - 8);
			}
			case BLOCK_SKIN -> {
				int res = PlayticleConfig.get().skinBlockResolution;
				Identifier front = PlayticleClientMod.textureFactory()
						.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.FRONT, true);
				Identifier side = PlayticleClientMod.textureFactory()
						.getOrGenerateSkinBlockFace(palette, res, SkinTextureGenerator.BlockFaceRole.SIDE, false);
				g.blit(RenderPipelines.GUI_TEXTURED, front, cx - 34, cy - 20, 0.0f, 0.0f, 40, 40, res, res, res, res);
				g.blit(RenderPipelines.GUI_TEXTURED, side, cx + 10, cy - 14, 0.0f, 0.0f, 28, 28, res, res, res, res);
			}
			case BLOCK_MIMIC -> {
				BlockState bs = MimicBlockHelper.parseBlockState(variantParam, Blocks.GRASS_BLOCK.defaultBlockState());
				Item item = bs.getBlock().asItem();
				if (item != Items.AIR) {
					g.fakeItem(new ItemStack(item), cx - 8, cy - 12);
				} else {
					MorphUiHelper.drawFormIcon(g, form, variantParam, palette, cx - 8, cy - 12);
				}
				g.centeredText(this.font, MimicBlockHelper.NEARBY_TOKEN.equalsIgnoreCase(variantParam) ? "Auto Nearby" : "Camouflage",
						cx, y + h - 14, MorphUiHelper.TEXT_MUTED);
			}
			case BOAT -> {
				g.fakeItem(new ItemStack(Items.OAK_BOAT), cx - 8, cy - 12);
				g.centeredText(this.font, "Water + Ice", cx, y + h - 14, MorphUiHelper.TEXT_MUTED);
			}
			case ELYTRA -> {
				Identifier wingsTex = PlayticleClientMod.textureFactory().getOrGenerateBodyWingsTexture(palette);
				g.blit(RenderPipelines.GUI_TEXTURED, wingsTex, cx - 18, cy - 18, 0.0f, 0.0f, 36, 36, 32, 32, 32, 32);
			}
		}
	}

	private static String prettifyType(MorphForm.FormType type) {
		return switch (type) {
			case BLOCK_SKIN -> "Skin Block";
			case BLOCK_MIMIC -> "Mimic Block";
			case BOAT -> "Boat";
			case ELYTRA -> "Wings";
			case ENTITY -> "Creature";
		};
	}

	private static String formatTraits(List<String> abilities) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < abilities.size(); i++) {
			if (i > 0) sb.append(", ");
			sb.append(abilities.get(i).replace('_', ' '));
		}
		return sb.toString();
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseY >= gridTop && mouseY <= gridBottom && mouseX < inspectorX) {
			this.scrollOffset -= (int) Math.round(scrollY * 22.0);
			clampScroll();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		double mx = event.x();
		double my = event.y();
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && my >= gridTop && my < gridBottom && mx < inspectorX) {
			for (int i = 0; i < filtered.size(); i++) {
				int col = i % cols;
				int row = i / cols;
				int cx = gridLeft + col * (cardW + CARD_GAP_X);
				int cy = gridTop + row * (CARD_H + CARD_GAP_Y) - scrollOffset;
				if (mx >= cx && mx < cx + cardW && my >= cy && my < cy + CARD_H) {
					CatalogEntry item = filtered.get(i);
					this.inspected = item;
					if (mx >= cx + cardW - 18) {
						MorphUiHelper.toggleFavorite(item.form().id(), item.variantParam());
						if (activeTab == Tab.FAVORITES) {
							rebuildEntries();
						}
						return true;
					}
					MorphUiHelper.sendMorph(item.form().id(), item.variantParam());
					if (!event.hasShiftDown()) {
						this.minecraft.gui.setScreen(null);
					}
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
