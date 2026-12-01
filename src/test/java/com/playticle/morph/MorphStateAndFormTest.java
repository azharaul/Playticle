package com.playticle.morph;

import com.google.gson.JsonParser;
import com.playticle.client.ui.MorphUiHelper;
import com.playticle.config.PlayticleConfig;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MorphStateAndFormTest {
	@Test
	void formJsonParsesSchemaFields() {
		String json = """
				{
				  "type": "entity",
				  "target": "minecraft:cow",
				  "dimensions": { "width": 0.9, "height": 1.4, "eye_height": 1.3 },
				  "face": { "mode": "bake", "anchor": "head", "uv": [0, 0, 8, 8], "offset": [0, 0, 0] },
				  "recolor": "gradient_map",
				  "abilities": []
				}
				""";
		Identifier id = Identifier.fromNamespaceAndPath("playticle", "cow");
		MorphForm form = MorphForm.fromJson(id, JsonParser.parseString(json).getAsJsonObject());

		assertEquals(MorphForm.FormType.ENTITY, form.type());
		assertEquals(Identifier.fromNamespaceAndPath("minecraft", "cow"), form.target());
		assertEquals(0.9f, form.dimensions().width(), 1e-4f);
		assertEquals(1.4f, form.dimensions().height(), 1e-4f);
		assertEquals(1.3f, form.dimensions().eyeHeight(), 1e-4f);
		assertEquals(MorphForm.FaceMode.BAKE, form.face().mode());
		assertEquals("head", form.face().anchor());
		assertArrayEquals(new int[]{0, 0, 8, 8}, form.face().uv());
	}

	@Test
	void morphStateSwitchesActiveHitboxAtSwapTick() {
		Identifier cow = Identifier.fromNamespaceAndPath("playticle", "cow");
		Identifier skinBlock = Identifier.fromNamespaceAndPath("playticle", "skin_block");
		MorphState transition = new MorphState(
				Optional.of(skinBlock),
				Optional.of(cow),
				Optional.empty(),
				Optional.empty(),
				100L,
				22,
				0.40f,
				true
		);

		assertEquals(9L, transition.swapTickOffset());
		assertFalse(transition.hasReachedSwap(108L));
		assertEquals(cow, transition.activeHitboxFormId(108L));

		assertTrue(transition.hasReachedSwap(109L));
		assertEquals(skinBlock, transition.activeHitboxFormId(109L));

		assertTrue(transition.isTransitioning(115L));
		assertFalse(transition.isTransitioning(122L));

		MorphState settled = transition.settledCopy();
		assertEquals(-1L, settled.transitionStartTick());
		assertEquals(skinBlock, settled.activeHitboxFormId(0L));
	}

	@Test
	void boatAndMimicBlockSchemasParseCorrectly() {
		String boatJson = """
				{
				  "type": "boat",
				  "target": "minecraft:oak_boat",
				  "dimensions": { "width": 1.375, "height": 0.5625, "eye_height": 0.52 },
				  "face": { "mode": "decal", "anchor": "front", "uv": [0, 0, 8, 8], "offset": [0, 0, 0] },
				  "recolor": "gradient_map",
				  "abilities": ["water_float"]
				}
				""";
		MorphForm boat = MorphForm.fromJson(
				Identifier.fromNamespaceAndPath("playticle", "boat"),
				JsonParser.parseString(boatJson).getAsJsonObject()
		);
		assertEquals(MorphForm.FormType.BOAT, boat.type());
		assertEquals(1.375f, boat.dimensions().width(), 1e-4f);
		assertEquals(0.5625f, boat.dimensions().height(), 1e-4f);
		assertEquals(MorphForm.FaceMode.DECAL, boat.face().mode());
		assertEquals("front", boat.face().anchor());

		String mimicJson = """
				{
				  "type": "block_mimic",
				  "target": "minecraft:grass_block",
				  "dimensions": { "width": 1.0, "height": 1.0, "eye_height": 0.82 },
				  "face": { "mode": "none", "anchor": "front", "uv": [0, 0, 8, 8], "offset": [0, 0, 0] },
				  "recolor": "none",
				  "abilities": ["solidify"]
				}
				""";
		MorphForm mimic = MorphForm.fromJson(
				Identifier.fromNamespaceAndPath("playticle", "mimic_block"),
				JsonParser.parseString(mimicJson).getAsJsonObject()
		);
		assertEquals(MorphForm.FormType.BLOCK_MIMIC, mimic.type());
		assertEquals(MorphForm.FaceMode.NONE, mimic.face().mode());
		assertEquals(1.0f, mimic.dimensions().width(), 1e-4f);
		assertEquals(1.0f, mimic.dimensions().height(), 1e-4f);

		String elytraJson = """
				{
				  "type": "elytra",
				  "target": "playticle:elytra",
				  "dimensions": { "width": 0.6, "height": 1.8, "eye_height": 1.62 },
				  "face": { "mode": "none", "anchor": "head", "uv": [0, 0, 8, 8], "offset": [0, 0, 0] },
				  "recolor": "gradient_map",
				  "abilities": ["glide"]
				}
				""";
		MorphForm elytra = MorphForm.fromJson(
				Identifier.fromNamespaceAndPath("playticle", "elytra"),
				JsonParser.parseString(elytraJson).getAsJsonObject()
		);
		assertEquals(MorphForm.FormType.ELYTRA, elytra.type());
		assertEquals(0.6f, elytra.dimensions().width(), 1e-4f);
		assertEquals(1.8f, elytra.dimensions().height(), 1e-4f);
		assertEquals(1.62f, elytra.dimensions().eyeHeight(), 1e-4f);
	}

	@Test
	void mimicBlockSnapYawSnapsToNearestQuadrant() {
		assertEquals(0.0f, MimicBlockHelper.snapYawToGrid(12.0f), 1e-4f);
		assertEquals(0.0f, MimicBlockHelper.snapYawToGrid(-44.9f), 1e-4f);
		assertEquals(90.0f, MimicBlockHelper.snapYawToGrid(46.0f), 1e-4f);
		assertEquals(-180.0f, MimicBlockHelper.snapYawToGrid(179.0f), 1e-4f);
		assertEquals(-180.0f, MimicBlockHelper.snapYawToGrid(-180.0f), 1e-4f);
		assertEquals(-90.0f, MimicBlockHelper.snapYawToGrid(265.0f), 1e-4f);
		assertEquals(0.0f, MimicBlockHelper.snapYawToGrid(Float.NaN), 1e-4f);
	}

	@Test
	void favoriteSpecAndConfigClampHandleEdgeValues() {
		MorphUiHelper.FavoriteSpec cow = MorphUiHelper.FavoriteSpec.parse("playticle:cow");
		assertNotNull(cow);
		assertEquals(Identifier.fromNamespaceAndPath("playticle", "cow"), cow.formId());
		assertNull(cow.variantParam());
		assertEquals("playticle:cow", cow.encode());

		MorphUiHelper.FavoriteSpec block = MorphUiHelper.FavoriteSpec.parse("playticle:mimic_block|minecraft:diamond_block");
		assertNotNull(block);
		assertEquals(Identifier.fromNamespaceAndPath("playticle", "mimic_block"), block.formId());
		assertEquals("minecraft:diamond_block", block.variantParam());
		assertEquals("playticle:mimic_block|minecraft:diamond_block", block.encode());

		assertNull(MorphUiHelper.FavoriteSpec.parse("   "));

		PlayticleConfig cfg = new PlayticleConfig();
		cfg.transitionTicks = -5;
		cfg.tessellation = 99;
		cfg.skinBlockResolution = 24;
		cfg.fitFailureMode = "invalid_mode";
		cfg.blobness = 5.0f;
		cfg.clamp();
		assertEquals(4, cfg.transitionTicks);
		assertEquals(6, cfg.tessellation);
		assertEquals(16, cfg.skinBlockResolution);
		assertEquals("nudge", cfg.fitFailureMode);
		assertEquals(1.0f, cfg.blobness, 1e-5f);
	}

	@Test
	void configPresetsConfigureStealthPhasingAndAirShatter() {
		PlayticleConfig cfg = new PlayticleConfig();

		cfg.applyPreset(PlayticleConfig.Preset.PROP_HUNT);
		assertEquals("prop_hunt", cfg.presetProfile);
		assertTrue(cfg.blockStealthEnabled);
		assertTrue(cfg.blockGridSnapEnabled);
		assertTrue(cfg.hideBlockMorphShadow);
		assertFalse(cfg.faceOnMimicBlock);
		assertEquals(0, cfg.morphCooldownTicks);

		cfg.applyPreset(PlayticleConfig.Preset.SANDBOX);
		assertEquals("sandbox", cfg.presetProfile);
		assertTrue(cfg.gapPhaseUnlimited);
		assertTrue(cfg.gameplayAbilities);
		assertTrue(cfg.shatter.midAirDisperse);

		cfg.applyPreset(PlayticleConfig.Preset.SURVIVAL_PLUS);
		assertEquals("survival_plus", cfg.presetProfile);
		assertFalse(cfg.gapPhaseUnlimited);
		assertTrue(cfg.slimeLandingNoFallDamage);
	}
}
