package com.playticle.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.playticle.PlayticleMod;
import com.playticle.shatter.config.ShatterConfig;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Hot-reloadable JSON configuration for Playticle.
 */
public final class PlayticleConfig {
	public enum Preset {
		SURVIVAL_PLUS("survival_plus", "Survival+"),
		PROP_HUNT("prop_hunt", "Prop Hunt"),
		SANDBOX("sandbox", "Sandbox");

		public final String id;
		public final String label;

		Preset(String id, String label) {
			this.id = id;
			this.label = label;
		}
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static PlayticleConfig instance = new PlayticleConfig();

	// Fluid Morph Engine (Section 6)
	public boolean fluidEnabled = true;
	public boolean reducedMotion = false;
	public int transitionTicks = 22;
	public float swapFraction = 0.40f;
	public float springFrequencyHz = 2.5f;
	public float dampingRatio = 0.30f;
	public float overshoot = 0.30f;
	public float squashiness = 1.0f;
	public float wobbleAmplitude = 1.0f;
	public float blobness = 1.0f;
	public float tintAmount = 0.35f;
	public int tessellation = 4;
	public int maxDeformedPlayers = 16;
	public float lodDistance = 32.0f;

	// Real-time transformation rules & gameplay (Sections 5, 7, 8)
	public int morphCooldownTicks = 0;
	public String fitFailureMode = "nudge"; // "nudge" or "deny"
	public boolean persistOnRelog = true;
	public boolean resetOnDeath = false;
	public boolean gameplayAbilities = true;
	public boolean boatWaterSpeedBoost = true;
	public boolean landingSquash = true;
	public boolean slimeLandingNoFallDamage = true;
	public float landingVelocityThreshold = 0.50f;
	public boolean solidifyEnabled = true;
	public int solidifyAfterTicks = 20;

	// Stealth, Camouflage & Gap Phasing
	public boolean blockStealthEnabled = true;
	public boolean blockGridSnapEnabled = true;
	public boolean hideBlockMorphShadow = true;
	public boolean gapPhaseEnabled = true;
	public boolean gapPhaseUnlimited = false;
	public float gapPhaseDrainPerTick = 0.025f;
	public float gapPhaseRegenPerTick = 0.015f;
	public String presetProfile = "survival_plus";

	// Visual & audio polish (Sections 3, 5, 8, 9)
	public int skinBlockResolution = 16; // 16 or 32
	public boolean faceOnMimicBlock = false;
	public boolean firstPersonFovPulse = false;
	public boolean hideArmorWhenMorphed = true;
	public boolean hideHeldItemsWhenMorphed = true;
	public boolean hideCapeWhenMorphed = true;
	public boolean footstepSounds = true;
	public boolean ambientSounds = false;

	// Permissions & lists
	public boolean allowGenericEntityMorphs = true;
	public List<String> allowList = new ArrayList<>();
	public List<String> denyList = new ArrayList<>(List.of("minecraft:ender_dragon", "minecraft:wither", "minecraft:warden"));
	public List<String> disableFaceForms = new ArrayList<>();
	public List<String> favorites = new ArrayList<>(List.of(
			"playticle:skin_block",
			"playticle:elytra",
			"playticle:boat",
			"playticle:mimic_block|nearby"
	));

	// Self-contained Fall & Break (Skin-Colored Shatter) module
	public ShatterConfig shatter = new ShatterConfig();

	public static PlayticleConfig get() {
		return instance;
	}

	public static void applyFrom(PlayticleConfig updated) {
		updated.clamp();
		instance = updated;
		save();
	}

	public static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("playticle.json");
	}

	public static PlayticleConfig load() {
		Path path = configPath();
		PlayticleConfig loaded = new PlayticleConfig();
		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path)) {
				PlayticleConfig parsed = GSON.fromJson(reader, PlayticleConfig.class);
				if (parsed != null) {
					loaded = parsed;
				}
			} catch (Exception e) {
				PlayticleMod.LOGGER.error("Failed loading config from {}, using defaults", path, e);
			}
		}
		loaded.clamp();
		instance = loaded;
		save();
		return loaded;
	}

	public static void save() {
		Path path = configPath();
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path)) {
				GSON.toJson(instance, writer);
			}
		} catch (IOException e) {
			PlayticleMod.LOGGER.warn("Failed saving config to {}", path, e);
		}
	}

	public void clamp() {
		transitionTicks = Math.max(4, Math.min(80, transitionTicks));
		swapFraction = Math.max(0.2f, Math.min(0.65f, swapFraction));
		springFrequencyHz = Math.max(0.5f, Math.min(8.0f, springFrequencyHz));
		dampingRatio = Math.max(0.08f, Math.min(1.5f, dampingRatio));
		overshoot = Math.max(0.0f, Math.min(0.8f, overshoot));
		squashiness = Math.max(0.0f, Math.min(2.0f, squashiness));
		wobbleAmplitude = Math.max(0.0f, Math.min(2.0f, wobbleAmplitude));
		blobness = Math.max(0.0f, Math.min(1.0f, blobness));
		tintAmount = Math.max(0.0f, Math.min(1.0f, tintAmount));
		tessellation = Math.max(2, Math.min(6, tessellation));
		maxDeformedPlayers = Math.max(1, Math.min(64, maxDeformedPlayers));
		lodDistance = Math.max(8.0f, Math.min(128.0f, lodDistance));
		skinBlockResolution = (skinBlockResolution == 32) ? 32 : 16;
		morphCooldownTicks = Math.max(0, morphCooldownTicks);
		landingVelocityThreshold = Math.max(0.1f, Math.min(2.0f, landingVelocityThreshold));
		solidifyAfterTicks = Math.max(5, Math.min(200, solidifyAfterTicks));
		if (!"deny".equals(fitFailureMode) && !"nudge".equals(fitFailureMode)) {
			fitFailureMode = "nudge";
		}
		gapPhaseDrainPerTick = Math.max(0.002f, Math.min(0.15f, gapPhaseDrainPerTick));
		gapPhaseRegenPerTick = Math.max(0.002f, Math.min(0.15f, gapPhaseRegenPerTick));
		if (presetProfile == null || presetProfile.isBlank()) presetProfile = "survival_plus";
		if (allowList == null) allowList = new ArrayList<>();
		if (denyList == null) denyList = new ArrayList<>();
		if (disableFaceForms == null) disableFaceForms = new ArrayList<>();
		if (favorites == null) favorites = new ArrayList<>();
		if (shatter == null) shatter = new ShatterConfig();
		shatter.clamp();
	}

	public void applyPreset(Preset preset) {
		this.presetProfile = preset.id;
		switch (preset) {
			case SURVIVAL_PLUS -> {
				this.gameplayAbilities = true;
				this.boatWaterSpeedBoost = true;
				this.slimeLandingNoFallDamage = true;
				this.blockStealthEnabled = true;
				this.blockGridSnapEnabled = true;
				this.hideBlockMorphShadow = true;
				this.gapPhaseEnabled = true;
				this.gapPhaseUnlimited = false;
				this.gapPhaseDrainPerTick = 0.025f;
				this.gapPhaseRegenPerTick = 0.015f;
				this.morphCooldownTicks = 20;
				this.solidifyAfterTicks = 16;
				this.shatter.midAirDisperse = true;
			}
			case PROP_HUNT -> {
				this.gameplayAbilities = true;
				this.blockStealthEnabled = true;
				this.blockGridSnapEnabled = true;
				this.hideBlockMorphShadow = true;
				this.faceOnMimicBlock = false;
				this.solidifyAfterTicks = 10;
				this.gapPhaseEnabled = true;
				this.gapPhaseUnlimited = false;
				this.gapPhaseDrainPerTick = 0.03f;
				this.morphCooldownTicks = 0;
				this.shatter.midAirDisperse = true;
			}
			case SANDBOX -> {
				this.gameplayAbilities = true;
				this.boatWaterSpeedBoost = true;
				this.slimeLandingNoFallDamage = true;
				this.blockStealthEnabled = true;
				this.blockGridSnapEnabled = true;
				this.hideBlockMorphShadow = true;
				this.gapPhaseEnabled = true;
				this.gapPhaseUnlimited = true;
				this.morphCooldownTicks = 0;
				this.shatter.midAirDisperse = true;
			}
		}
		clamp();
	}
}
