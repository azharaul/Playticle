package com.playticle.client.ui;

import com.playticle.client.PlayticleClientMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.skin.SkinPalette;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Searchable catalog of built-in forms, favorites, all allowed LivingEntity mobs, and Mimic Blocks.
 */
public final class FormBrowserScreen extends Screen {
	private enum Tab {
		ALL("All"),
		BUILT_IN("Built-In"),
		FAVORITES("Favorites"),
		MOBS("Any Mob"),
		BLOCKS("Mimic Block");

		final String label;

		Tab(String label) {
			this.label = label;
		}
	}

	private record CatalogEntry(MorphForm form, @Nullable String variantParam, String title, String subtitle) {}

	private static final int CARD_H = 34;
	private static final int CARD_GAP_X = 6;
	private static final int CARD_GAP_Y = 5;

	private final @Nullable Screen parent;
	private final SkinPalette palette;
	private final List<CatalogEntry> filtered = new ArrayList<>();

	private Tab activeTab = Tab.ALL;
	private String query = "";
	private EditBox searchBox;
	private int scrollOffset = 0;

	private int gridLeft;
	private int gridTop;
	private int gridBottom;
	private int cols;
	private int cardW;

	public FormBrowserScreen(@Nullable Screen parent) {
		super(Component.literal("Playticle Form Browser"));
		this.parent = parent;
		this.palette = MorphUiHelper.localPalette();
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int tabW = 72;
		int totalTabW = Tab.values().length * (tabW + 4) - 4;
		int tabX = cx - totalTabW / 2;

		for (Tab tab : Tab.values()) {
			Tab t = tab;
			this.addRenderableWidget(Button.builder(Component.literal(t.label), btn -> {
				this.activeTab = t;
				this.scrollOffset = 0;
				rebuildEntries();
			}).bounds(tabX, 16, tabW, 18).build());
			tabX += tabW + 4;
		}

		int searchW = Math.min(360, this.width - 40);
		this.searchBox = new EditBox(this.font, cx - searchW / 2, 38, searchW, 18, Component.literal("Search"));
		this.searchBox.setMaxLength(80);
		this.searchBox.setValue(this.query);
		this.searchBox.setHint(Component.literal("Search forms, entities, or blocks..."));
		this.searchBox.setResponder(text -> {
			this.query = text;
			this.scrollOffset = 0;
			rebuildEntries();
		});
		this.addRenderableWidget(this.searchBox);
		this.setInitialFocus(this.searchBox);

		this.cols = this.width >= 560 ? 3 : 2;
		int availW = Math.min(540, this.width - 28);
		this.cardW = (availW - (cols - 1) * CARD_GAP_X) / cols;
		this.gridLeft = cx - (cols * cardW + (cols - 1) * CARD_GAP_X) / 2;
		this.gridTop = 62;
		this.gridBottom = this.height - 34;

		int btnY = this.height - 26;
		this.addRenderableWidget(Button.builder(Component.literal("Mimic Nearby"), btn -> {
			MorphUiHelper.sendMorph(MorphFormRegistry.MIMIC_BLOCK_ID, MimicBlockHelper.NEARBY_TOKEN);
			this.minecraft.gui.setScreen(null);
		}).bounds(cx - 210, btnY, 92, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Unmorph"), btn -> {
			MorphUiHelper.sendUnmorph();
			this.minecraft.gui.setScreen(null);
		}).bounds(cx - 112, btnY, 72, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Config"), btn ->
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
		Set<Identifier> addedIds = new LinkedHashSet<>();

		switch (activeTab) {
			case BUILT_IN -> {
				for (MorphForm form : MorphFormRegistry.allRegisteredForms()) {
					if (!MorphFormRegistry.isAllowed(form.id())) continue;
					String var = form.type() == MorphForm.FormType.BLOCK_MIMIC ? MimicBlockHelper.NEARBY_TOKEN : null;
					addIfMatches(form, var, form.displayName(), form.id().toString(), q);
				}
			}
			case FAVORITES -> {
				for (String raw : PlayticleConfig.get().favorites) {
					MorphUiHelper.FavoriteSpec spec = MorphUiHelper.FavoriteSpec.parse(raw);
					if (spec == null || !MorphFormRegistry.isAllowed(spec.formId())) continue;
					MorphForm form = MorphFormRegistry.get(spec.formId());
					if (form == null) continue;
					String title = spec.variantParam() != null && form.type() == MorphForm.FormType.BLOCK_MIMIC
							? blockDisplayTitle(spec.variantParam())
							: form.displayName();
					String sub = spec.variantParam() != null ? spec.variantParam() : form.id().toString();
					addIfMatches(form, spec.variantParam(), title, sub, q);
				}
			}
			case MOBS -> addAllAllowedMobs(addedIds, q);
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
					if (!MorphFormRegistry.isAllowed(form.id())) continue;
					addedIds.add(form.id());
					addedIds.add(form.target());
					String var = form.type() == MorphForm.FormType.BLOCK_MIMIC ? MimicBlockHelper.NEARBY_TOKEN : null;
					addIfMatches(form, var, form.displayName(), form.id().toString(), q);
				}
				addAllAllowedMobs(addedIds, q);
			}
		}
		clampScroll();
	}

	private void addAllAllowedMobs(Set<Identifier> skipIds, String q) {
		List<Identifier> ids = MorphFormRegistry.listAutocompleteIds().stream()
				.filter(id -> !skipIds.contains(id))
				.sorted(Comparator.comparing(Identifier::toString))
				.toList();
		for (Identifier id : ids) {
			MorphForm form = MorphFormRegistry.get(id);
			if (form != null && form.type() == MorphForm.FormType.ENTITY) {
				addIfMatches(form, null, form.displayName(), form.target().toString(), q);
			}
		}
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
		graphics.fill(0, 0, this.width, this.height, MorphUiHelper.argbWithAlpha(palette.outline(), 165));
		graphics.centeredText(this.font,
				"Playticle Form Browser  |  Tab: " + activeTab.label + " (" + filtered.size() + ")",
				this.width / 2, 4, palette.highlight() | 0xFF000000);

		ClientMorphTracker.Entry playerEntry = this.minecraft.player != null
				? ClientMorphTracker.get(this.minecraft.player.getUUID())
				: null;
		MorphState current = playerEntry != null ? playerEntry.state() : MorphState.HUMAN;
		Identifier curId = current.formId().orElse(null);

		graphics.enableScissor(0, gridTop, this.width, gridBottom);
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
			boolean active = curId != null && curId.equals(item.form().id())
					&& (item.variantParam() == null || java.util.Objects.equals(item.variantParam(), current.variantParam().orElse(null)));

			MorphUiHelper.drawAdaptivePanel(graphics, cx, cy, cardW, CARD_H, palette, hovered, active);
			MorphUiHelper.drawFormIcon(graphics, item.form(), item.variantParam(), palette, cx + 5, cy + 9);

			int maxChars = Math.max(8, (cardW - 44) / 6);
			graphics.text(this.font, MorphUiHelper.shortenLabel(item.title(), maxChars), cx + 25, cy + 6,
					hovered ? (palette.highlight() | 0xFF000000) : 0xFFF0F0F0, false);
			graphics.text(this.font, MorphUiHelper.shortenLabel(item.subtitle(), maxChars + 2), cx + 25, cy + 18,
					0xFFB0B8C8, false);

			boolean fav = MorphUiHelper.isFavorite(item.form().id(), item.variantParam());
			boolean starHover = mouseX >= cx + cardW - 18 && mouseX < cx + cardW - 2 && mouseY >= cy + 2 && mouseY < cy + 18;
			String star = fav ? "★" : "☆";
			int starColor = fav ? 0xFFFFD84D : (starHover ? 0xFFFFFFFF : 0xFF8892A2);
			graphics.text(this.font, star, cx + cardW - 13, cy + 5, starColor, false);
		}
		graphics.disableScissor();

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseY >= gridTop && mouseY <= gridBottom) {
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
		if (event.button() == 0 && my >= gridTop && my < gridBottom) {
			for (int i = 0; i < filtered.size(); i++) {
				int col = i % cols;
				int row = i / cols;
				int cx = gridLeft + col * (cardW + CARD_GAP_X);
				int cy = gridTop + row * (CARD_H + CARD_GAP_Y) - scrollOffset;
				if (mx >= cx && mx < cx + cardW && my >= cy && my < cy + CARD_H) {
					CatalogEntry item = filtered.get(i);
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
