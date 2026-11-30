package com.playticle.client.ui;

import com.playticle.client.PlayticleClientMod;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.skin.SkinPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Adaptive-skin styled hold-to-open radial morph menu.
 * Release over a slice to morph cleanly, click center hub to unmorph, or release in deadzone to cancel.
 */
public final class RadialMenuScreen extends Screen {
	private static final int MAX_SLICES = 8;
	private static final int DEADZONE_RADIUS = 29;
	private static final int WHEEL_RADIUS = 88;
	private static final int SLICE_W = 74;
	private static final int SLICE_H = 30;

	private record SliceEntry(MorphForm form, @Nullable String variantParam, String label) {}

	private final List<SliceEntry> slices = new ArrayList<>(MAX_SLICES);
	private final SkinPalette palette;
	private final long openedAtMs;

	private int hoveredIndex = -2; // -1 = center hub (unmorph), -2 = none/buttons, >= 0 = slice
	private boolean leftDeadzone = false;
	private int centerX;
	private int centerY;
	private int bottomBarY;

	public RadialMenuScreen() {
		super(Component.literal("Playticle Morph Wheel"));
		this.palette = MorphUiHelper.localPalette();
		this.openedAtMs = System.currentTimeMillis();
		buildSlices();
	}

	private void buildSlices() {
		slices.clear();
		Set<String> seenKeys = new LinkedHashSet<>();

		for (String rawFav : PlayticleConfig.get().favorites) {
			if (slices.size() >= MAX_SLICES) break;
			MorphUiHelper.FavoriteSpec spec = MorphUiHelper.FavoriteSpec.parse(rawFav);
			if (spec != null && MorphFormRegistry.isAllowed(spec.formId())) {
				addUniqueSlice(spec.formId(), spec.variantParam(), seenKeys);
			}
		}

		addUniqueSlice(MorphFormRegistry.SKIN_BLOCK_ID, null, seenKeys);
		addUniqueSlice(MorphFormRegistry.ELYTRA_ID, null, seenKeys);
		addUniqueSlice(MorphFormRegistry.BOAT_ID, null, seenKeys);
		addUniqueSlice(MorphFormRegistry.MIMIC_BLOCK_ID, MimicBlockHelper.NEARBY_TOKEN, seenKeys);
		for (MorphForm form : MorphFormRegistry.allRegisteredForms()) {
			if (slices.size() >= MAX_SLICES) break;
			if (form.type() == MorphForm.FormType.ENTITY) continue;
			if (MorphFormRegistry.isAllowed(form.id())) {
				String var = form.type() == MorphForm.FormType.BLOCK_MIMIC ? MimicBlockHelper.NEARBY_TOKEN : null;
				addUniqueSlice(form.id(), var, seenKeys);
			}
		}
	}

	private void addUniqueSlice(Identifier formId, @Nullable String variantParam, Set<String> seen) {
		if (slices.size() >= MAX_SLICES || !MorphFormRegistry.isAllowed(formId)) {
			return;
		}
		MorphForm form = MorphFormRegistry.get(formId);
		if (form == null || form.type() == MorphForm.FormType.ENTITY) {
			return;
		}
		String resolvedVar = form.type() == MorphForm.FormType.BLOCK_MIMIC && (variantParam == null || variantParam.isBlank())
				? MimicBlockHelper.NEARBY_TOKEN
				: variantParam;
		String dedupeKey = formId + "|" + (resolvedVar == null ? "" : resolvedVar);
		if (!seen.add(dedupeKey)) {
			return;
		}
		String label = form.displayName();
		if (form.type() == MorphForm.FormType.BLOCK_MIMIC) {
			if (MimicBlockHelper.NEARBY_TOKEN.equalsIgnoreCase(resolvedVar)) {
				label = "Mimic Nearby";
			} else if (resolvedVar != null) {
				label = MorphForm.prettifyId(Identifier.tryParse(stripBlockProps(resolvedVar)));
			}
		}
		slices.add(new SliceEntry(form, resolvedVar, MorphUiHelper.shortenLabel(label, 12)));
	}

	private static String stripBlockProps(String raw) {
		int bracket = raw.indexOf('[');
		return bracket >= 0 ? raw.substring(0, bracket) : raw;
	}

	@Override
	protected void init() {
		this.centerX = this.width / 2;
		this.centerY = (this.height - 34) / 2;
		this.bottomBarY = this.height - 28;

		this.addRenderableWidget(Button.builder(
						Component.literal("Browse Forms..."),
						btn -> this.minecraft.gui.setScreen(new FormBrowserScreen(this)))
				.bounds(this.centerX - 156, this.bottomBarY, 100, 20)
				.build());

		this.addRenderableWidget(Button.builder(
						Component.literal("Unmorph"),
						btn -> {
							MorphUiHelper.sendUnmorph();
							this.onClose();
						})
				.bounds(this.centerX - 50, this.bottomBarY, 100, 20)
				.build());

		this.addRenderableWidget(Button.builder(
						Component.literal("Config..."),
						btn -> this.minecraft.gui.setScreen(new PlayticleConfigScreen(this)))
				.bounds(this.centerX + 56, this.bottomBarY, 100, 20)
				.build());
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private void updateHover(double mouseX, double mouseY) {
		if (mouseY >= this.bottomBarY - 6) {
			this.hoveredIndex = -2;
			return;
		}
		double dx = mouseX - centerX;
		double dy = mouseY - centerY;
		double dist = Math.hypot(dx, dy);
		if (dist < DEADZONE_RADIUS) {
			this.hoveredIndex = -1;
			return;
		}
		this.leftDeadzone = true;
		if (slices.isEmpty()) {
			this.hoveredIndex = -1;
			return;
		}
		double step = (Math.PI * 2.0) / slices.size();
		double angle = Math.atan2(dy, dx) + Math.PI / 2.0 + step * 0.5;
		while (angle < 0.0) angle += Math.PI * 2.0;
		while (angle >= Math.PI * 2.0) angle -= Math.PI * 2.0;
		this.hoveredIndex = Math.min(slices.size() - 1, (int) (angle / step));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		updateHover(mouseX, mouseY);

		// Subtle adaptive dark veil behind wheel
		graphics.fill(0, 0, this.width, this.height, MorphUiHelper.argbWithAlpha(palette.outline(), 96));

		// Outer wheel ring hint
		int ringOuter = WHEEL_RADIUS + 42;
		graphics.outline(
				centerX - ringOuter, centerY - ringOuter + 14,
				ringOuter * 2, ringOuter * 2 - 28,
				MorphUiHelper.argbWithAlpha(palette.secondary(), 90)
		);

		ClientMorphTracker.Entry entry = this.minecraft.player != null
				? ClientMorphTracker.get(this.minecraft.player.getUUID())
				: null;
		MorphState current = entry != null ? entry.state() : MorphState.HUMAN;
		Identifier curId = current.formId().orElse(null);

		// Render slices radially around center
		int n = slices.size();
		for (int i = 0; i < n; i++) {
			SliceEntry slice = slices.get(i);
			double theta = -Math.PI / 2.0 + (Math.PI * 2.0 * i) / n;
			int sx = centerX + (int) Math.round(Math.cos(theta) * WHEEL_RADIUS) - SLICE_W / 2;
			int sy = centerY + (int) Math.round(Math.sin(theta) * WHEEL_RADIUS) - SLICE_H / 2;

			boolean hovered = (hoveredIndex == i);
			boolean active = curId != null && curId.equals(slice.form().id());

			if (hovered) {
				drawConnector(graphics, centerX, centerY, sx + SLICE_W / 2, sy + SLICE_H / 2,
						MorphUiHelper.argbWithAlpha(palette.accent(), 220));
			}

			MorphUiHelper.drawAdaptivePanel(graphics, sx, sy, SLICE_W, SLICE_H, palette, hovered, active);
			MorphUiHelper.drawFormIcon(graphics, slice.form(), slice.variantParam(), palette, sx + 5, sy + 7);
			int textColor = hovered ? (palette.highlight() | 0xFF000000) : 0xFFEAEAEA;
			graphics.text(this.font, slice.label(), sx + 24, sy + 11, textColor, true);
		}

		// Center hub
		int hubSize = 44;
		int hx = centerX - hubSize / 2;
		int hy = centerY - hubSize / 2;
		boolean centerHovered = (hoveredIndex == -1);
		MorphUiHelper.drawAdaptivePanel(graphics, hx, hy, hubSize, hubSize, palette, centerHovered, curId == null);

		Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(palette);
		graphics.blit(RenderPipelines.GUI_TEXTURED, faceTex, centerX - 8, centerY - 12, 0.0f, 0.0f, 16, 16, 16, 16, 16, 16);
		String hubText = centerHovered ? "Human" : (curId == null ? "Active" : "Cancel");
		graphics.centeredText(this.font, hubText, centerX, centerY + 8, centerHovered ? (palette.highlight() | 0xFF000000) : 0xFFD0D0D0);

		String statusHint;
		if (hoveredIndex >= 0 && hoveredIndex < slices.size()) {
			statusHint = "Release key or click to morph: " + slices.get(hoveredIndex).form().displayName();
		} else if (hoveredIndex == -1) {
			statusHint = "Release in center to cancel  |  Click center to Unmorph";
		} else {
			statusHint = "Shape. Transform. Survive.";
		}
		graphics.centeredText(this.font, statusHint, centerX, 12, palette.highlight() | 0xFF000000);

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	private static void drawConnector(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
		int steps = 10;
		for (int s = 2; s <= steps - 2; s++) {
			float t = s / (float) steps;
			int px = Math.round(x0 + (x1 - x0) * t);
			int py = Math.round(y0 + (y1 - y0) * t);
			graphics.fill(px - 1, py - 1, px + 2, py + 2, color);
		}
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (PlayticleClientMod.radialMenuKey.matches(event)) {
			long heldMs = System.currentTimeMillis() - openedAtMs;
			if (heldMs >= 160L || leftDeadzone) {
				if (hoveredIndex >= 0 && hoveredIndex < slices.size()) {
					SliceEntry chosen = slices.get(hoveredIndex);
					MorphUiHelper.sendMorph(chosen.form().id(), chosen.variantParam());
				}
				this.onClose();
				return true;
			}
		}
		return super.keyReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (PlayticleClientMod.unmorphKey.matches(event)) {
			MorphUiHelper.sendUnmorph();
			this.onClose();
			return true;
		}
		if (PlayticleClientMod.radialMenuKey.matches(event) && (System.currentTimeMillis() - openedAtMs) > 220L) {
			this.onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (event.button() == 1) {
			this.onClose();
			return true;
		}
		if (event.button() == 0) {
			updateHover(event.x(), event.y());
			if (hoveredIndex >= 0 && hoveredIndex < slices.size()) {
				SliceEntry chosen = slices.get(hoveredIndex);
				MorphUiHelper.sendMorph(chosen.form().id(), chosen.variantParam());
				this.onClose();
				return true;
			}
			if (hoveredIndex == -1) {
				MorphUiHelper.sendUnmorph();
				this.onClose();
				return true;
			}
		}
		return false;
	}
}
