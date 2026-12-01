package com.playticle.client.ui;

import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.config.ShatterConfig;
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
 * Clean 4-tab configuration screen with 1-click gameplay presets
 * (Survival+, Prop Hunt, Sandbox) and balanced toggle/stepper alignment.
 */
public final class PlayticleConfigScreen extends Screen {
	private final @Nullable Screen parent;
	private final SkinPalette palette;
	private int page = 0;
	private static final int PAGE_COUNT = 4;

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

		// 1-Click Presets row
		int presetW = 104;
		int presetX = cx - (3 * presetW + 12) / 2;
		for (PlayticleConfig.Preset preset : PlayticleConfig.Preset.values()) {
			boolean active = preset.id.equals(cfg.presetProfile);
			String label = (active ? "● " : "") + preset.label;
			this.addRenderableWidget(Button.builder(Component.literal(label), btn -> {
				cfg.applyPreset(preset);
				PlayticleConfig.save();
				init();
			}).bounds(presetX, 24, presetW, 18).build());
			presetX += presetW + 6;
		}

		// Clean 4-tab bar
		String[] tabNames = {"Fluid", "Abilities", "Stealth & Gaps", "Shatter"};
		int tabW = 80;
		int tabX = cx - (tabNames.length * tabW + (tabNames.length - 1) * 4) / 2;
		for (int i = 0; i < tabNames.length; i++) {
			final int tabIdx = i;
			String label = (page == tabIdx ? "[" + tabNames[i] + "]" : tabNames[i]);
			this.addRenderableWidget(Button.builder(Component.literal(label), btn -> {
				page = tabIdx;
				init();
			}).bounds(tabX, 46, tabW, 18).build());
			tabX += tabW + 4;
		}

		int y = 72;
		if (page == 0) {
			addToggleRow(cx - 170, y, "Fluid Morphs", () -> cfg.fluidEnabled, v -> cfg.fluidEnabled = v);
			addToggleRow(cx + 8, y, "Reduced Motion", () -> cfg.reducedMotion, v -> cfg.reducedMotion = v);
			y += 24;
			addStepperRow(cx - 170, y, "Duration",
					() -> cfg.transitionTicks + "t",
					() -> cfg.transitionTicks = Math.max(6, cfg.transitionTicks - 2),
					() -> cfg.transitionTicks = Math.min(60, cfg.transitionTicks + 2));
			addStepperRow(cx + 8, y, "Spring Hz",
					() -> String.format("%.1f", cfg.springFrequencyHz),
					() -> cfg.springFrequencyHz = Math.max(0.8f, cfg.springFrequencyHz - 0.2f),
					() -> cfg.springFrequencyHz = Math.min(6.0f, cfg.springFrequencyHz + 0.2f));
			y += 24;
			addStepperRow(cx - 170, y, "Damping",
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
			addStepperRow(cx + 8, y, "Squash",
					() -> String.format("%.1f", cfg.squashiness),
					() -> cfg.squashiness = Math.max(0.0f, cfg.squashiness - 0.1f),
					() -> cfg.squashiness = Math.min(1.5f, cfg.squashiness + 0.1f));
			y += 24;
			addStepperRow(cx - 170, y, "Tessellation",
					() -> cfg.tessellation + "x" + cfg.tessellation,
					() -> cfg.tessellation = Math.max(2, cfg.tessellation - 1),
					() -> cfg.tessellation = Math.min(6, cfg.tessellation + 1));
			addStepperRow(cx + 8, y, "LOD Range",
					() -> String.format("%.0fm", cfg.lodDistance),
					() -> cfg.lodDistance = Math.max(12.0f, cfg.lodDistance - 4.0f),
					() -> cfg.lodDistance = Math.min(96.0f, cfg.lodDistance + 4.0f));
		} else if (page == 1) {
			addToggleRow(cx - 170, y, "Morph Abilities", () -> cfg.gameplayAbilities, v -> cfg.gameplayAbilities = v);
			addToggleRow(cx + 8, y, "Boat Water Boost", () -> cfg.boatWaterSpeedBoost, v -> {
				cfg.boatWaterSpeedBoost = v;
				if (v) cfg.gameplayAbilities = true;
			});
			y += 24;
			addToggleRow(cx - 170, y, "Jelly Landing", () -> cfg.landingSquash, v -> cfg.landingSquash = v);
			addToggleRow(cx + 8, y, "No Fall Damage", () -> cfg.slimeLandingNoFallDamage, v -> cfg.slimeLandingNoFallDamage = v);
			y += 24;
			addToggleRow(cx - 170, y, "Hide Armor", () -> cfg.hideArmorWhenMorphed, v -> cfg.hideArmorWhenMorphed = v);
			addToggleRow(cx + 8, y, "Hide Held Items", () -> cfg.hideHeldItemsWhenMorphed, v -> cfg.hideHeldItemsWhenMorphed = v);
			y += 24;
			addToggleRow(cx - 170, y, "Hide Cape", () -> cfg.hideCapeWhenMorphed, v -> cfg.hideCapeWhenMorphed = v);
			addToggleRow(cx + 8, y, "Morph Footsteps", () -> cfg.footstepSounds, v -> cfg.footstepSounds = v);
			y += 24;
			addToggleRow(cx - 170, y, "Skin Block 32x",
					() -> cfg.skinBlockResolution == 32,
					v -> cfg.skinBlockResolution = v ? 32 : 16);
			addStepperRow(cx + 8, y, "Cooldown",
					() -> cfg.morphCooldownTicks + "t",
					() -> cfg.morphCooldownTicks = Math.max(0, cfg.morphCooldownTicks - 10),
					() -> cfg.morphCooldownTicks = Math.min(200, cfg.morphCooldownTicks + 10));
		} else if (page == 2) {
			addToggleRow(cx - 170, y, "Block Stealth", () -> cfg.blockStealthEnabled, v -> cfg.blockStealthEnabled = v);
			addToggleRow(cx + 8, y, "Block Grid-Snap", () -> cfg.blockGridSnapEnabled, v -> cfg.blockGridSnapEnabled = v);
			y += 24;
			addToggleRow(cx - 170, y, "Hide Block Shadow", () -> cfg.hideBlockMorphShadow, v -> cfg.hideBlockMorphShadow = v);
			addToggleRow(cx + 8, y, "Block Solidify", () -> cfg.solidifyEnabled, v -> cfg.solidifyEnabled = v);
			y += 24;
			addToggleRow(cx - 170, y, "Mimic Face Decal", () -> cfg.faceOnMimicBlock, v -> cfg.faceOnMimicBlock = v);
			addStepperRow(cx + 8, y, "Snap Delay",
					() -> cfg.solidifyAfterTicks + "t",
					() -> cfg.solidifyAfterTicks = Math.max(5, cfg.solidifyAfterTicks - 5),
					() -> cfg.solidifyAfterTicks = Math.min(80, cfg.solidifyAfterTicks + 5));
			y += 24;
			addToggleRow(cx - 170, y, "Gap Phasing", () -> cfg.gapPhaseEnabled, v -> cfg.gapPhaseEnabled = v);
			addToggleRow(cx + 8, y, "Unlimited Phase", () -> cfg.gapPhaseUnlimited, v -> cfg.gapPhaseUnlimited = v);
			y += 24;
			addToggleRow(cx - 170, y, "Persist On Relog", () -> cfg.persistOnRelog, v -> cfg.persistOnRelog = v);
			addToggleRow(cx + 8, y, "Reset On Death", () -> cfg.resetOnDeath, v -> cfg.resetOnDeath = v);
		} else {
			ShatterConfig sc = cfg.shatter;
			int rowStep = (this.height < 252) ? 21 : 24;
			addToggleRow(cx - 170, y, "Shatter Enabled", () -> sc.enabled, v -> sc.enabled = v);
			addToggleRow(cx + 8, y, "Mid-Air Disperse", () -> sc.midAirDisperse, v -> sc.midAirDisperse = v);
			y += rowStep;
			addToggleRow(cx - 170, y, "3D Voxel Cubes", () -> sc.cube3D, v -> sc.cube3D = v);
			addToggleRow(cx + 8, y, "Shatter Sounds", () -> sc.sounds, v -> sc.sounds = v);
			y += rowStep;
			addToggleRow(cx - 170, y, "Hide Name Tag", () -> sc.hideNameTag, v -> sc.hideNameTag = v);
			addStepperRow(cx + 8, y, "Break Height",
					() -> String.format("%.0fb", sc.breakFallDistance),
					() -> { sc.breakFallDistance = Math.max(4.0f, sc.breakFallDistance - 1.0f); sc.clamp(); },
					() -> { sc.breakFallDistance = Math.min(64.0f, sc.breakFallDistance + 1.0f); sc.clamp(); });
			y += rowStep;
			addStepperRow(cx - 170, y, "Crawl Sec",
					() -> String.format("%.1fs", sc.crawlDuration),
					() -> { sc.crawlDuration = Math.max(0.5f, sc.crawlDuration - 0.2f); sc.clamp(); },
					() -> { sc.crawlDuration = Math.min(6.0f, sc.crawlDuration + 0.2f); sc.clamp(); });
			addStepperRow(cx + 8, y, "Crawl Spd",
					() -> String.format("%.1f", sc.crawlMaxSpeed),
					() -> { sc.crawlMaxSpeed = Math.max(0.4f, sc.crawlMaxSpeed - 0.1f); sc.clamp(); },
					() -> { sc.crawlMaxSpeed = Math.min(4.0f, sc.crawlMaxSpeed + 0.1f); sc.clamp(); });
			y += rowStep;
			addStepperRow(cx - 170, y, "Build Sec",
					() -> String.format("%.1fs", sc.buildDuration),
					() -> { sc.buildDuration = Math.max(0.5f, sc.buildDuration - 0.2f); sc.clamp(); },
					() -> { sc.buildDuration = Math.min(8.0f, sc.buildDuration + 0.2f); sc.clamp(); });
			addStepperRow(cx + 8, y, "Hop Apex",
					() -> String.format("%.2fb", sc.maxHopApex),
					() -> { sc.maxHopApex = Math.max(0.10f, sc.maxHopApex - 0.05f); sc.clamp(); },
					() -> { sc.maxHopApex = Math.min(1.50f, sc.maxHopApex + 0.05f); sc.clamp(); });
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
							PlayticleConfig.get().presetProfile = "custom";
							btn.setMessage(Component.literal(label + ": " + (next ? "ON" : "OFF")));
						})
				.bounds(x, y, 162, 20)
				.build());
	}

	private void addStepperRow(int x, int y, String label, Supplier<String> text, Runnable dec, Runnable inc) {
		this.addRenderableWidget(Button.builder(Component.literal("-"), btn -> {
			dec.run();
			PlayticleConfig.get().presetProfile = "custom";
			init();
		}).bounds(x, y, 20, 20).build());

		Button center = Button.builder(Component.literal(label + ": " + text.get()), btn -> {})
				.bounds(x + 22, y, 118, 20).build();
		center.active = false;
		this.addRenderableWidget(center);

		this.addRenderableWidget(Button.builder(Component.literal("+"), btn -> {
			inc.run();
			PlayticleConfig.get().presetProfile = "custom";
			init();
		}).bounds(x + 142, y, 20, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, this.width, this.height, MorphUiHelper.SURFACE_BACKDROP);
		graphics.centeredText(this.font, "Playticle Settings", this.width / 2, 8, MorphUiHelper.TEXT_PRIMARY);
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
