package com.playticle.client.ui;

import com.playticle.config.PlayticleConfig;
import com.playticle.skin.SkinPalette;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * In-game and Mod Menu configuration screen for Fluid Morph Engine and gameplay/visual options.
 */
public final class PlayticleConfigScreen extends Screen {
	private final @Nullable Screen parent;
	private final SkinPalette palette;
	private int page = 0;
	private static final int PAGE_COUNT = 3;

	public PlayticleConfigScreen(@Nullable Screen parent) {
		super(Component.literal("Playticle Configuration"));
		this.parent = parent;
		this.palette = MorphUiHelper.localPalette();
	}

	@Override
	protected void init() {
		this.clearWidgets();
		PlayticleConfig cfg = PlayticleConfig.get();
		int cx = this.width / 2;

		String pageTitle = switch (page) {
			case 0 -> "Fluid Engine";
			case 1 -> "Visual & Rules";
			default -> "Fall & Break (Shatter)";
		};
		this.addRenderableWidget(Button.builder(
						Component.literal("Page " + (page + 1) + "/" + PAGE_COUNT + ": " + pageTitle),
						btn -> {
							page = (page + 1) % PAGE_COUNT;
							init();
						})
				.bounds(cx - 110, 22, 220, 20)
				.build());

		int y = 50;
		if (page == 0) {
			addToggleRow(cx - 170, y, "Fluid Transitions", () -> cfg.fluidEnabled, v -> cfg.fluidEnabled = v);
			addToggleRow(cx + 8, y, "Reduced Motion", () -> cfg.reducedMotion, v -> cfg.reducedMotion = v);
			y += 24;
			addStepperRow(cx - 170, y, "Duration (ticks)",
					() -> String.valueOf(cfg.transitionTicks),
					() -> cfg.transitionTicks = Math.max(6, cfg.transitionTicks - 2),
					() -> cfg.transitionTicks = Math.min(60, cfg.transitionTicks + 2));
			addStepperRow(cx + 8, y, "Spring Hz",
					() -> String.format("%.1f", cfg.springFrequencyHz),
					() -> cfg.springFrequencyHz = Math.max(0.8f, cfg.springFrequencyHz - 0.2f),
					() -> cfg.springFrequencyHz = Math.min(6.0f, cfg.springFrequencyHz + 0.2f));
			y += 24;
			addStepperRow(cx - 170, y, "Damping Ratio",
					() -> String.format("%.2f", cfg.dampingRatio),
					() -> cfg.dampingRatio = Math.max(0.10f, cfg.dampingRatio - 0.05f),
					() -> cfg.dampingRatio = Math.min(0.95f, cfg.dampingRatio + 0.05f));
			addStepperRow(cx + 8, y, "Overshoot",
					() -> String.format("%.2f", cfg.overshoot),
					() -> cfg.overshoot = Math.max(0.0f, cfg.overshoot - 0.05f),
					() -> cfg.overshoot = Math.min(0.65f, cfg.overshoot + 0.05f));
			y += 24;
			addStepperRow(cx - 170, y, "Blobness",
					() -> String.format("%.1f", cfg.blobness),
					() -> cfg.blobness = Math.max(0.0f, cfg.blobness - 0.1f),
					() -> cfg.blobness = Math.min(1.0f, cfg.blobness + 0.1f));
			addStepperRow(cx + 8, y, "Squashiness",
					() -> String.format("%.1f", cfg.squashiness),
					() -> cfg.squashiness = Math.max(0.0f, cfg.squashiness - 0.1f),
					() -> cfg.squashiness = Math.min(1.5f, cfg.squashiness + 0.1f));
			y += 24;
			addStepperRow(cx - 170, y, "Wobble Amp",
					() -> String.format("%.1f", cfg.wobbleAmplitude),
					() -> cfg.wobbleAmplitude = Math.max(0.0f, cfg.wobbleAmplitude - 0.1f),
					() -> cfg.wobbleAmplitude = Math.min(1.6f, cfg.wobbleAmplitude + 0.1f));
			addStepperRow(cx + 8, y, "Palette Tint",
					() -> String.format("%.2f", cfg.tintAmount),
					() -> cfg.tintAmount = Math.max(0.0f, cfg.tintAmount - 0.05f),
					() -> cfg.tintAmount = Math.min(1.0f, cfg.tintAmount + 0.05f));
			y += 24;
			addStepperRow(cx - 170, y, "Tessellation",
					() -> cfg.tessellation + "x" + cfg.tessellation,
					() -> cfg.tessellation = Math.max(2, cfg.tessellation - 1),
					() -> cfg.tessellation = Math.min(6, cfg.tessellation + 1));
			addStepperRow(cx + 8, y, "LOD Distance",
					() -> String.format("%.0fm", cfg.lodDistance),
					() -> cfg.lodDistance = Math.max(12.0f, cfg.lodDistance - 4.0f),
					() -> cfg.lodDistance = Math.min(96.0f, cfg.lodDistance + 4.0f));
		} else if (page == 1) {
			addToggleRow(cx - 170, y, "Jelly Landing (F5)", () -> cfg.landingSquash, v -> cfg.landingSquash = v);
			addToggleRow(cx + 8, y, "Block Solidify", () -> cfg.solidifyEnabled, v -> cfg.solidifyEnabled = v);
			y += 24;
			addToggleRow(cx - 170, y, "Face on Mimic Block", () -> cfg.faceOnMimicBlock, v -> cfg.faceOnMimicBlock = v);
			addToggleRow(cx + 8, y, "FOV Transition Pulse", () -> cfg.firstPersonFovPulse, v -> cfg.firstPersonFovPulse = v);
			y += 24;
			addToggleRow(cx - 170, y, "Hide Armor", () -> cfg.hideArmorWhenMorphed, v -> cfg.hideArmorWhenMorphed = v);
			addToggleRow(cx + 8, y, "Hide Held Items", () -> cfg.hideHeldItemsWhenMorphed, v -> cfg.hideHeldItemsWhenMorphed = v);
			y += 24;
			addToggleRow(cx - 170, y, "Hide Cape", () -> cfg.hideCapeWhenMorphed, v -> cfg.hideCapeWhenMorphed = v);
			addToggleRow(cx + 8, y, "Footstep Sounds", () -> cfg.footstepSounds, v -> cfg.footstepSounds = v);
			y += 24;
			addToggleRow(cx - 170, y, "Ambient Sounds", () -> cfg.ambientSounds, v -> cfg.ambientSounds = v);
			addToggleRow(cx + 8, y, "Boat Water Boost", () -> cfg.boatWaterSpeedBoost, v -> {
				cfg.boatWaterSpeedBoost = v;
				if (v) cfg.gameplayAbilities = true;
			});
			y += 24;
			addToggleRow(cx - 170, y, "Skin Block 32x32",
					() -> cfg.skinBlockResolution == 32,
					v -> cfg.skinBlockResolution = v ? 32 : 16);
			addToggleRow(cx + 8, y, "Slime No Fall Dmg",
					() -> cfg.slimeLandingNoFallDamage,
					v -> cfg.slimeLandingNoFallDamage = v);
		} else {
			var sc = cfg.shatter;
			addToggleRow(cx - 170, y, "Shatter Enabled", () -> sc.enabled, v -> sc.enabled = v);
			addToggleRow(cx + 8, y, "Crumble + Break",
					() -> sc.mode == com.playticle.shatter.config.ShatterConfig.Mode.CRUMBLE_AND_BREAK,
					v -> sc.mode = v ? com.playticle.shatter.config.ShatterConfig.Mode.CRUMBLE_AND_BREAK
							: com.playticle.shatter.config.ShatterConfig.Mode.BREAK_ONLY);
			y += 24;
			addToggleRow(cx - 170, y, "Gather Phase", () -> sc.gatherEnabled, v -> sc.gatherEnabled = v);
			addToggleRow(cx + 8, y, "3D Voxel Cubes", () -> sc.cube3D, v -> sc.cube3D = v);
			y += 24;
			addToggleRow(cx - 170, y, "Fullbright Shards", () -> sc.fullbright, v -> sc.fullbright = v);
			addToggleRow(cx + 8, y, "Shatter Sounds", () -> sc.sounds, v -> sc.sounds = v);
			y += 24;
			addToggleRow(cx - 170, y, "Hide Name Tag", () -> sc.hideNameTag, v -> sc.hideNameTag = v);
			addToggleRow(cx + 8, y, "Break On Cushions", () -> sc.breakOnCushions, v -> sc.breakOnCushions = v);
			y += 24;
			addToggleRow(cx - 170, y, "Shatter on Death",
					() -> sc.onFallDeath == com.playticle.shatter.config.ShatterConfig.OnFallDeath.BREAK,
					v -> sc.onFallDeath = v ? com.playticle.shatter.config.ShatterConfig.OnFallDeath.BREAK
							: com.playticle.shatter.config.ShatterConfig.OnFallDeath.VANILLA);
			addToggleRow(cx + 8, y, "Reduced Motion", () -> sc.reducedMotion, v -> sc.reducedMotion = v);
			y += 24;
			addStepperRow(cx - 170, y, "Break Height",
					() -> String.format("%.0f", sc.breakFallDistance),
					() -> { sc.breakFallDistance = Math.max(4.0f, sc.breakFallDistance - 1.0f); sc.clamp(); },
					() -> { sc.breakFallDistance = Math.min(64.0f, sc.breakFallDistance + 1.0f); sc.clamp(); });
			addStepperRow(cx + 8, y, "Frag Budget",
					() -> String.valueOf(sc.maxActiveFragments),
					() -> sc.maxActiveFragments = Math.max(200, sc.maxActiveFragments - 100),
					() -> sc.maxActiveFragments = Math.min(4000, sc.maxActiveFragments + 100));
		}

		this.addRenderableWidget(Button.builder(Component.literal("Save & Apply"), btn -> {
			cfg.clamp();
			PlayticleConfig.save();
			this.onClose();
		}).bounds(cx - 156, this.height - 28, 100, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Reset Defaults"), btn -> {
			PlayticleConfig defaults = new PlayticleConfig();
			defaults.favorites = cfg.favorites;
			PlayticleConfig.applyFrom(defaults);
			init();
		}).bounds(cx - 50, this.height - 28, 100, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Back"), btn -> {
			PlayticleConfig.save();
			this.onClose();
		}).bounds(cx + 56, this.height - 28, 100, 20).build());
	}

	private void addToggleRow(int x, int y, String label, BooleanSupplier getter, Consumer<Boolean> setter) {
		this.addRenderableWidget(Button.builder(
						Component.literal(label + ": " + (getter.getAsBoolean() ? "ON" : "OFF")),
						btn -> {
							boolean next = !getter.getAsBoolean();
							setter.accept(next);
							btn.setMessage(Component.literal(label + ": " + (next ? "ON" : "OFF")));
						})
				.bounds(x, y, 162, 20)
				.build());
	}

	private void addStepperRow(int x, int y, String label, Supplier<String> text, Runnable dec, Runnable inc) {
		this.addRenderableWidget(Button.builder(Component.literal("-"), btn -> {
			dec.run();
			init();
		}).bounds(x, y, 20, 20).build());

		Button center = Button.builder(Component.literal(label + ": " + text.get()), btn -> {})
				.bounds(x + 22, y, 118, 20).build();
		center.active = false;
		this.addRenderableWidget(center);

		this.addRenderableWidget(Button.builder(Component.literal("+"), btn -> {
			inc.run();
			init();
		}).bounds(x + 142, y, 20, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, this.width, this.height, MorphUiHelper.argbWithAlpha(palette.outline(), 180));
		graphics.centeredText(this.font, "Playticle Configuration", this.width / 2, 7, palette.highlight() | 0xFF000000);
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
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
