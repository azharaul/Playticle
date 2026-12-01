package com.playticle.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.playticle.client.PlayticleClientMod;
import com.playticle.client.mixin.KeyMappingAccessor;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MimicBlockHelper;
import com.playticle.morph.MorphAbilityHandler;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.morph.MorphState;
import com.playticle.skin.SkinPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Restrained radial morph wheel supporting hold-and-release flicks, SDL3 tap-clicking,
 * and a contextual quick slot (near water -> Boat, airborne -> Body Wings, looking at block -> Mimic).
 */
public final class RadialMenuScreen extends Screen {
	private static final int MAX_SLICES = 8;
	private static final int DEADZONE_RADIUS = 27;
	private static final int SLICE_W = 86;
	private static final int SLICE_H = 28;
	private static final long HOLD_CONFIRM_MS = 280L;

	private record SliceEntry(MorphForm form, @Nullable String variantParam, String label, boolean contextual) {}

	private final List<SliceEntry> slices = new ArrayList<>(MAX_SLICES);
	private final SkinPalette palette;
	private final long openedAtMs;
	private final InputConstants.Key boundRadialKey;
	private final boolean openedWithKeyDown;

	private int hoveredIndex = -1; // -1 = center hub, -2 = footer button, >= 0 = slice
	private boolean leftDeadzone = false;
	private boolean keyReleasedOnce = false;
	private boolean finished = false;

	private int centerX;
	private int centerY;
	private int wheelRadius;
	private int bottomBarY;

	public RadialMenuScreen() {
		super(Component.literal("Playticle Morph Wheel"));
		this.palette = MorphUiHelper.localPalette();
		this.openedAtMs = System.currentTimeMillis();
		this.boundRadialKey = ((KeyMappingAccessor) PlayticleClientMod.radialMenuKey).playticle$getKey();
		this.openedWithKeyDown = this.boundRadialKey.getType() == InputConstants.Type.KEYBOARD
				&& InputConstants.isKeyDown(this.boundRadialKey.getValue());
		this.keyReleasedOnce = !this.openedWithKeyDown;
		buildSlices();
	}

	private void buildSlices() {
		slices.clear();
		Set<String> seenKeys = new LinkedHashSet<>();

		addContextualSlice(seenKeys);

		for (String rawFav : PlayticleConfig.get().favorites) {
			if (slices.size() >= MAX_SLICES) break;
			MorphUiHelper.FavoriteSpec spec = MorphUiHelper.FavoriteSpec.parse(rawFav);
			if (spec != null && MorphFormRegistry.isAllowed(spec.formId())) {
				addUniqueSlice(spec.formId(), spec.variantParam(), seenKeys, false);
			}
		}

		addUniqueSlice(MorphFormRegistry.SKIN_BLOCK_ID, null, seenKeys, false);
		addUniqueSlice(MorphFormRegistry.ELYTRA_ID, null, seenKeys, false);
		addUniqueSlice(MorphFormRegistry.BOAT_ID, null, seenKeys, false);
		addUniqueSlice(MorphFormRegistry.MIMIC_BLOCK_ID, MimicBlockHelper.NEARBY_TOKEN, seenKeys, false);
		for (MorphForm form : MorphFormRegistry.allRegisteredForms()) {
			if (slices.size() >= MAX_SLICES) break;
			if (form.type() == MorphForm.FormType.ENTITY) continue;
			if (MorphFormRegistry.isAllowed(form.id())) {
				String var = form.type() == MorphForm.FormType.BLOCK_MIMIC ? MimicBlockHelper.NEARBY_TOKEN : null;
				addUniqueSlice(form.id(), var, seenKeys, false);
			}
		}
	}

	private void addContextualSlice(Set<String> seenKeys) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			return;
		}
		if (mc.player.isInWater()) {
			addUniqueSlice(MorphFormRegistry.BOAT_ID, null, seenKeys, true);
			return;
		}
		if (!mc.player.onGround() && mc.player.fallDistance > 1.2 && !mc.player.getAbilities().flying) {
			addUniqueSlice(MorphFormRegistry.ELYTRA_ID, null, seenKeys, true);
			return;
		}
		if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
			BlockState state = mc.level.getBlockState(bhr.getBlockPos());
			if (MimicBlockHelper.isValidMimicCandidate(state)) {
				String serialized = MimicBlockHelper.serializeBlockState(state);
				addUniqueSlice(MorphFormRegistry.MIMIC_BLOCK_ID, serialized, seenKeys, true);
			}
		}
	}

	private void addUniqueSlice(Identifier formId, @Nullable String variantParam, Set<String> seen, boolean contextual) {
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
		slices.add(new SliceEntry(form, resolvedVar, MorphUiHelper.shortenLabel(label, 12), contextual));
	}

	private static String stripBlockProps(String raw) {
		int bracket = raw.indexOf('[');
		return bracket >= 0 ? raw.substring(0, bracket) : raw;
	}

	@Override
	protected void init() {
		this.centerX = this.width / 2;
		this.bottomBarY = this.height - 28;
		this.centerY = (this.height - 34) / 2;
		this.wheelRadius = Math.min(88, Math.max(56, (this.bottomBarY - 40) / 2 - SLICE_H / 2));

		this.addRenderableWidget(Button.builder(
						Component.literal("Forms"),
						btn -> this.minecraft.gui.setScreen(new FormBrowserScreen(this)))
				.bounds(this.centerX - 134, this.bottomBarY, 84, 20)
				.build());

		this.addRenderableWidget(Button.builder(
						Component.literal("Unmorph"),
						btn -> {
							MorphUiHelper.sendUnmorph();
							closeSafe();
						})
				.bounds(this.centerX - 42, this.bottomBarY, 84, 20)
				.build());

		this.addRenderableWidget(Button.builder(
						Component.literal("Settings"),
						btn -> this.minecraft.gui.setScreen(new PlayticleConfigScreen(this)))
				.bounds(this.centerX + 50, this.bottomBarY, 84, 20)
				.build());
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, this.width, this.height, MorphUiHelper.SURFACE_BACKDROP);
	}

	@Override
	public void tick() {
		super.tick();
		if (finished || keyReleasedOnce || !openedWithKeyDown) {
			return;
		}
		if (boundRadialKey.getType() == InputConstants.Type.KEYBOARD
				&& !InputConstants.isKeyDown(boundRadialKey.getValue())
				&& (System.currentTimeMillis() - openedAtMs) > 40L) {
			handleKeyReleaseComplete();
		}
	}

	private void updateHover(double mouseX, double mouseY) {
		for (GuiEventListener child : this.children()) {
			if (child instanceof Button b && b.isMouseOver(mouseX, mouseY)) {
				this.hoveredIndex = -2;
				return;
			}
		}

		int n = slices.size();
		for (int i = 0; i < n; i++) {
			double theta = -Math.PI / 2.0 + (Math.PI * 2.0 * i) / n;
			int sx = centerX + (int) Math.round(Math.cos(theta) * wheelRadius) - SLICE_W / 2;
			int sy = centerY + (int) Math.round(Math.sin(theta) * wheelRadius) - SLICE_H / 2;
			if (mouseX >= sx && mouseX < sx + SLICE_W && mouseY >= sy && mouseY < sy + SLICE_H) {
				this.leftDeadzone = true;
				this.hoveredIndex = i;
				return;
			}
		}

		double dx = mouseX - centerX;
		double dy = mouseY - centerY;
		if (Math.hypot(dx, dy) < DEADZONE_RADIUS) {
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

		int accent = MorphUiHelper.accessibleAccent(palette);
		drawRadialGuideRing(graphics, centerX, centerY, wheelRadius, MorphUiHelper.BORDER_SUBTLE);

		ClientMorphTracker.Entry entry = this.minecraft.player != null
				? ClientMorphTracker.get(this.minecraft.player.getUUID())
				: null;
		MorphState current = entry != null ? entry.state() : MorphState.HUMAN;
		Identifier curId = current.formId().orElse(null);

		int n = slices.size();
		for (int i = 0; i < n; i++) {
			SliceEntry slice = slices.get(i);
			double theta = -Math.PI / 2.0 + (Math.PI * 2.0 * i) / n;
			int sx = centerX + (int) Math.round(Math.cos(theta) * wheelRadius) - SLICE_W / 2;
			int sy = centerY + (int) Math.round(Math.sin(theta) * wheelRadius) - SLICE_H / 2;

			boolean hovered = (hoveredIndex == i);
			boolean active = curId != null && curId.equals(slice.form().id())
					&& (slice.variantParam() == null
					|| java.util.Objects.equals(slice.variantParam(), current.variantParam().orElse(null)));

			if (hovered) {
				drawConnector(graphics, centerX, centerY, sx + SLICE_W / 2, sy + SLICE_H / 2,
						MorphUiHelper.argbWithAlpha(accent, 190));
			}

			MorphUiHelper.drawAdaptivePanel(graphics, sx, sy, SLICE_W, SLICE_H, palette, hovered, active);
			if (slice.contextual() && !active) {
				graphics.fill(sx + SLICE_W - 5, sy + 4, sx + SLICE_W - 3, sy + 6, accent);
			}
			MorphUiHelper.drawFormIcon(graphics, slice.form(), slice.variantParam(), palette, sx + 6, sy + 6);
			int textColor = hovered ? MorphUiHelper.TEXT_PRIMARY : MorphUiHelper.TEXT_SECONDARY;
			graphics.text(this.font, slice.label(), sx + 26, sy + 10, textColor, false);
		}

		// Clean center hub
		int hubSize = 46;
		int hx = centerX - hubSize / 2;
		int hy = centerY - hubSize / 2;
		boolean centerHovered = (hoveredIndex == -1);
		MorphUiHelper.drawAdaptivePanel(graphics, hx, hy, hubSize, hubSize, palette, centerHovered, curId == null);

		Identifier faceTex = PlayticleClientMod.textureFactory().getOrGenerateFace16Texture(palette);
		graphics.blit(RenderPipelines.GUI_TEXTURED, faceTex, centerX - 8, centerY - 13, 0.0f, 0.0f, 16, 16, 16, 16, 16, 16);
		String hubLabel = centerHovered && curId != null ? "Unmorph" : (curId == null ? "Human" : "Reset");
		graphics.centeredText(this.font, hubLabel, centerX, centerY + 8,
				centerHovered ? accent : MorphUiHelper.TEXT_MUTED);

		if (hoveredIndex >= 0 && hoveredIndex < slices.size()) {
			SliceEntry chosen = slices.get(hoveredIndex);
			String title = chosen.form().displayName();
			if (chosen.variantParam() != null && chosen.form().type() == MorphForm.FormType.BLOCK_MIMIC) {
				title = MimicBlockHelper.NEARBY_TOKEN.equalsIgnoreCase(chosen.variantParam())
						? "Mimic Nearby"
						: MorphForm.prettifyId(Identifier.tryParse(stripBlockProps(chosen.variantParam())));
			}
			String ability = MorphAbilityHandler.getActiveAbilityName(chosen.form(), chosen.variantParam());
			String hint = title + "  ·  [R] " + ability;
			graphics.centeredText(this.font, hint, centerX, 14, MorphUiHelper.TEXT_PRIMARY);
		} else if (hoveredIndex == -1) {
			graphics.centeredText(this.font, "Select a form or click center to unmorph", centerX, 14, MorphUiHelper.TEXT_SECONDARY);
		}

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	private static void drawRadialGuideRing(GuiGraphicsExtractor graphics, int cx, int cy, int r, int color) {
		int segments = 48;
		int argb = MorphUiHelper.argbWithAlpha(color, 130);
		for (int i = 0; i < segments; i++) {
			double a = (Math.PI * 2.0 * i) / segments;
			int px = cx + (int) Math.round(Math.cos(a) * r);
			int py = cy + (int) Math.round(Math.sin(a) * r);
			graphics.fill(px, py, px + 1, py + 1, argb);
		}
	}

	private static void drawConnector(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
		int steps = 12;
		for (int s = 3; s <= steps - 3; s++) {
			float t = s / (float) steps;
			int px = Math.round(x0 + (x1 - x0) * t);
			int py = Math.round(y0 + (y1 - y0) * t);
			graphics.fill(px, py, px + 2, py + 2, color);
		}
	}

	private void handleKeyReleaseComplete() {
		if (finished || keyReleasedOnce) {
			return;
		}
		keyReleasedOnce = true;
		long heldMs = System.currentTimeMillis() - openedAtMs;
		if (leftDeadzone || heldMs >= HOLD_CONFIRM_MS) {
			if (hoveredIndex >= 0 && hoveredIndex < slices.size()) {
				SliceEntry chosen = slices.get(hoveredIndex);
				MorphUiHelper.sendMorph(chosen.form().id(), chosen.variantParam());
			}
			closeSafe();
		}
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (PlayticleClientMod.radialMenuKey.matches(event)) {
			handleKeyReleaseComplete();
			return true;
		}
		return super.keyReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (PlayticleClientMod.unmorphKey.matches(event)) {
			MorphUiHelper.sendUnmorph();
			closeSafe();
			return true;
		}
		if (PlayticleClientMod.radialMenuKey.matches(event)) {
			if (keyReleasedOnce) {
				closeSafe();
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
			closeSafe();
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			updateHover(event.x(), event.y());
			if (hoveredIndex >= 0 && hoveredIndex < slices.size()) {
				SliceEntry chosen = slices.get(hoveredIndex);
				MorphUiHelper.sendMorph(chosen.form().id(), chosen.variantParam());
				closeSafe();
				return true;
			}
			if (hoveredIndex == -1) {
				MorphUiHelper.sendUnmorph();
				closeSafe();
				return true;
			}
		}
		return false;
	}

	private void closeSafe() {
		finished = true;
		this.onClose();
	}
}
