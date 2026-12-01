package com.playticle.shatter;

import com.playticle.shatter.gen.BodyLayout;
import com.playticle.shatter.gen.BodyPart;
import com.playticle.shatter.gen.FragmentBatch;
import com.playticle.shatter.gen.FragmentGenerator;
import com.playticle.shatter.gen.PlayerSkinSampler;
import com.playticle.shatter.gen.TextureSkinSampler;
import com.playticle.skin.OklabColor;
import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinPaletteExtractor;
import com.playticle.skin.SkinRegion;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ShatterGeneratorTest {
	@Test
	void breakGenerationIsDeterministicBySeed() {
		SkinImage skin = buildColorfulSkin(SkinModelType.WIDE, true);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		PlayerSkinSampler sampler = new PlayerSkinSampler(skin, palette, SkinModelType.WIDE, SkinLayers.ALL);
		BodyLayout layout = BodyLayout.human(SkinModelType.WIDE);
		FragmentGenerator.Params params = FragmentGenerator.Params.defaultsForBreak(22.0f, false);

		FragmentBatch a = new FragmentBatch(256);
		FragmentBatch b = new FragmentBatch(256);
		FragmentGenerator.generateBreak(sampler, layout, 0xCAFEBABE1234L, params, a);
		FragmentGenerator.generateBreak(sampler, layout, 0xCAFEBABE1234L, params, b);

		assertEquals(a.count, b.count);
		for (int i = 0; i < a.count; i++) {
			assertEquals(a.x[i], b.x[i], 1e-6f);
			assertEquals(a.y[i], b.y[i], 1e-6f);
			assertEquals(a.z[i], b.z[i], 1e-6f);
			assertEquals(a.vx[i], b.vx[i], 1e-6f);
			assertEquals(a.vy[i], b.vy[i], 1e-6f);
			assertEquals(a.vz[i], b.vz[i], 1e-6f);
			assertEquals(a.colorArgb[i], b.colorArgb[i]);
			assertEquals(a.size[i], b.size[i], 1e-6f);
		}
	}

	@Test
	void countsScaleWithIntensityAndRespectCap() {
		SkinImage skin = buildColorfulSkin(SkinModelType.WIDE, false);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		PlayerSkinSampler sampler = new PlayerSkinSampler(skin, palette, SkinModelType.WIDE, SkinLayers.ALL);
		BodyLayout layout = BodyLayout.human(SkinModelType.WIDE);
		FragmentBatch batch = new FragmentBatch(128);

		FragmentGenerator.Params low = new FragmentGenerator.Params(14.0f, 14.0f, 10.0f, 90, 400, 1.0f, 60, true, 0.85f, false, false, 0.0f, 0.12f);
		FragmentGenerator.generateBreak(sampler, layout, 1L, low, batch);
		assertEquals(90, batch.count);

		FragmentGenerator.Params high = new FragmentGenerator.Params(60.0f, 14.0f, 10.0f, 90, 400, 1.0f, 60, true, 0.85f, false, false, 0.0f, 0.12f);
		FragmentGenerator.generateBreak(sampler, layout, 1L, high, batch);
		assertEquals(Math.round(90 * 2.5f), batch.count);

		FragmentGenerator.Params capped = new FragmentGenerator.Params(120.0f, 14.0f, 10.0f, 300, 180, 1.0f, 60, true, 0.85f, false, false, 0.0f, 0.12f);
		FragmentGenerator.generateBreak(sampler, layout, 1L, capped, batch);
		assertEquals(180, batch.count);
	}

	@Test
	void colorsComeFromExactPartUvSetAndNeverTransparent() {
		// Assign distinct unique opaque colors to each body part and sprinkle 40% transparent pixels inside base/overlay
		int[] px = new int[64 * 64];
		int headCol = 0xFFE53935;     // Red
		int torsoCol = 0xFF1E88E5;    // Blue
		int rArmCol = 0xFF43A047;     // Green
		int lArmCol = 0xFFFDD835;     // Yellow
		int rLegCol = 0xFF8E24AA;     // Purple
		int lLegCol = 0xFFFB8C00;     // Orange

		fillPairs(px, SkinRegion.headPairs(), headCol, true);
		fillPairs(px, SkinRegion.torsoPairs(), torsoCol, true);
		fillPairs(px, SkinRegion.rightArmPairs(SkinModelType.SLIM), rArmCol, true);
		fillPairs(px, SkinRegion.leftArmPairs(SkinModelType.SLIM), lArmCol, true);
		fillPairs(px, SkinRegion.rightLegPairs(), rLegCol, true);
		fillPairs(px, SkinRegion.leftLegPairs(), lLegCol, true);

		SkinImage skin = SkinImage.fromArgb(64, 64, px);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.SLIM, SkinLayers.ALL);
		PlayerSkinSampler sampler = new PlayerSkinSampler(skin, palette, SkinModelType.SLIM, SkinLayers.ALL);

		Random rng = new Random(99L);
		for (int i = 0; i < 60; i++) {
			assertPartColor(headCol, sampler.sample(BodyPart.HEAD, rng));
			assertPartColor(torsoCol, sampler.sample(BodyPart.TORSO, rng));
			assertPartColor(rArmCol, sampler.sample(BodyPart.RIGHT_ARM, rng));
			assertPartColor(lArmCol, sampler.sample(BodyPart.LEFT_ARM, rng));
			assertPartColor(rLegCol, sampler.sample(BodyPart.RIGHT_LEG, rng));
			assertPartColor(lLegCol, sampler.sample(BodyPart.LEFT_LEG, rng));
		}

		// Verify 2x2 chunk average stays opaque and matches part color
		assertEquals(torsoCol, sampler.sample2x2Average(BodyPart.TORSO, rng));
	}

	@Test
	void lightnessJitterStaysWithin12PercentAndPreservesHue() {
		int[] testColors = {0xFFCC3344, 0xFF22AA66, 0xFF3366DD, 0xFF888888, 0xFF000000};
		Random rng = new Random(777L);
		for (int base : testColors) {
			OklabColor baseLab = OklabColor.fromArgb(base);
			double baseHue = Math.atan2(baseLab.b(), baseLab.a());
			for (int i = 0; i < 100; i++) {
				int out = FragmentGenerator.applyLightnessJitter(base, rng, 0.12f);
				assertEquals(255, out >>> 24);
				OklabColor outLab = OklabColor.fromArgb(out);
				assertTrue(Math.abs(outLab.l() - baseLab.l()) <= 0.125f,
						String.format("L delta out of bounds for 0x%08X -> 0x%08X (%.3f vs %.3f)", base, out, baseLab.l(), outLab.l()));
				if (baseLab.chroma() > 0.04f && outLab.chroma() > 0.04f) {
					double outHue = Math.atan2(outLab.b(), outLab.a());
					double diff = Math.abs(Math.atan2(Math.sin(outHue - baseHue), Math.cos(outHue - baseHue)));
					assertTrue(diff < 0.08, "Hue drifted too far: " + diff);
				}
			}
		}
	}

	@Test
	void velocityAndSpecialSkinsRespectBounds() {
		int[][] skinsToTest = {
				new int[64 * 64], // all transparent -> falls back cleanly
				filledArray(64 * 64, 0xFF000000), // pure black
				filledArray(64 * 64, 0xFF9E9E9E), // monochrome gray
				buildLegacy64x32Pixels()          // legacy 64x32 upgraded to 64x64
		};

		for (int sIdx = 0; sIdx < skinsToTest.length; sIdx++) {
			SkinImage img = sIdx == 3
					? SkinImage.fromArgb(64, 32, skinsToTest[sIdx])
					: SkinImage.fromArgb(64, 64, skinsToTest[sIdx]);
			SkinModelType model = (sIdx % 2 == 0) ? SkinModelType.WIDE : SkinModelType.SLIM;
			SkinPalette pal = SkinPaletteExtractor.extract(img, model, SkinLayers.ALL);
			PlayerSkinSampler sampler = new PlayerSkinSampler(img, pal, model, SkinLayers.ALL);
			BodyLayout layout = BodyLayout.human(model);
			FragmentBatch batch = new FragmentBatch(256);

			float fall = 28.0f;
			FragmentGenerator.Params params = FragmentGenerator.Params.defaultsForBreak(fall, false);
			float intensity = FragmentGenerator.computeIntensity(fall, params.breakFallDistance());
			FragmentGenerator.generateBreak(sampler, layout, 42L + sIdx, params, batch);

			assertTrue(batch.count > 0 && batch.count <= params.maxFragmentsPerEvent());
			for (int i = 0; i < batch.count; i++) {
				assertEquals(255, batch.colorArgb[i] >>> 24);
				float speed = (float) Math.sqrt(batch.vx[i] * batch.vx[i] + batch.vy[i] * batch.vy[i] + batch.vz[i] * batch.vz[i]);
				assertTrue(speed >= 0.145f * intensity && speed <= 0.605f * intensity,
						"Velocity speed out of bounds: " + speed + " intensity=" + intensity);
				assertTrue(batch.lifetimeTicks[i] >= 40 && batch.lifetimeTicks[i] <= 80);
				if (batch.bigChunk[i]) {
					assertTrue(batch.size[i] >= 0.15f && batch.size[i] <= 0.25f);
				} else {
					assertTrue(batch.size[i] >= 0.05f && batch.size[i] <= 0.14f);
				}
			}
		}

		// Verify morphed texture sampler + layout produce non-transparent fragments with different skins -> different colors
		SkinImage redSkin = buildSolidThemeSkin(0xFFD32F2F);
		SkinImage greenSkin = buildSolidThemeSkin(0xFF388E3C);
		SkinPalette redPal = SkinPaletteExtractor.extract(redSkin, SkinModelType.WIDE, SkinLayers.ALL);
		SkinPalette greenPal = SkinPaletteExtractor.extract(greenSkin, SkinModelType.WIDE, SkinLayers.ALL);

		FragmentBatch redBatch = new FragmentBatch(128);
		FragmentBatch greenBatch = new FragmentBatch(128);
		FragmentGenerator.Params breakParams = FragmentGenerator.Params.defaultsForBreak(20.0f, false);
		FragmentGenerator.generateBreak(TextureSkinSampler.paletteOnly(redPal), BodyLayout.morphed(0.9f, 1.4f), 99L, breakParams, redBatch);
		FragmentGenerator.generateBreak(TextureSkinSampler.paletteOnly(greenPal), BodyLayout.morphed(0.9f, 1.4f), 99L, breakParams, greenBatch);

		Set<Integer> redColors = new HashSet<>();
		Set<Integer> greenColors = new HashSet<>();
		for (int i = 0; i < redBatch.count; i++) redColors.add(redBatch.colorArgb[i]);
		for (int i = 0; i < greenBatch.count; i++) greenColors.add(greenBatch.colorArgb[i]);
		assertTrue(redColors.stream().noneMatch(greenColors::contains), "Distinct skins produced identical cloud colors");
	}

	@Test
	void crumbleSurfaceAndRepeated200ShattersStayBoundedAndLeakFree() {
		SkinImage skinA = buildColorfulSkin(SkinModelType.WIDE, true);
		SkinImage skinB = buildColorfulSkin(SkinModelType.SLIM, true);
		SkinPalette palA = SkinPaletteExtractor.extract(skinA, SkinModelType.WIDE, SkinLayers.ALL);
		SkinPalette palB = SkinPaletteExtractor.extract(skinB, SkinModelType.SLIM, SkinLayers.ALL);
		PlayerSkinSampler samplerA = new PlayerSkinSampler(skinA, palA, SkinModelType.WIDE, SkinLayers.ALL);
		PlayerSkinSampler samplerB = new PlayerSkinSampler(skinB, palB, SkinModelType.SLIM, SkinLayers.ALL);
		BodyLayout layoutA = BodyLayout.human(SkinModelType.WIDE);
		BodyLayout layoutB = BodyLayout.human(SkinModelType.SLIM);

		FragmentBatch pooled = new FragmentBatch(512);
		// Below crumbleStartFallDistance -> 0 fragments
		FragmentGenerator.generateCrumble(samplerA, layoutA, 1L, 0.0f, -0.5f, 0.0f, 0.0f, 8.0f, 10.0f, 1.0f, false, pooled);
		assertEquals(0, pooled.count);

		// Reduced motion -> 0 crumble fragments
		FragmentGenerator.generateCrumble(samplerA, layoutA, 1L, 0.0f, -0.5f, 0.0f, 0.0f, 18.0f, 10.0f, 1.0f, true, pooled);
		assertEquals(0, pooled.count);

		// Active crumble inherits ~40% entity downward velocity + surface spawn
		FragmentGenerator.generateCrumble(samplerA, layoutA, 5L, 0.0f, -1.0f, 0.0f, 0.0f, 22.0f, 10.0f, 1.0f, false, pooled);
		assertTrue(pooled.count >= 1 && pooled.count <= 4);
		for (int i = 0; i < pooled.count; i++) {
			assertTrue(pooled.vy[i] < -0.25f, "Crumble fragment should inherit ~40% of -1.0 vy");
			assertEquals(255, pooled.colorArgb[i] >>> 24);
		}

		// 200 sequential shatters alternating classic/slim + fatal/non-fatal reusing single FragmentBatch
		for (int iter = 0; iter < 200; iter++) {
			boolean slim = (iter % 2 == 1);
			boolean fatal = (iter % 5 == 0);
			FragmentGenerator.Params p = new FragmentGenerator.Params(
					14.0f + (iter % 50), 14.0f, 10.0f, 90, 400, 1.0f, 60, true, 0.85f, fatal, false, iter * 15.0f, 0.12f
			);
			FragmentGenerator.generateBreak(slim ? samplerB : samplerA, slim ? layoutB : layoutA, 1000L + iter, p, pooled);
			assertTrue(pooled.count >= 90 && pooled.count <= 400);
			if (fatal) {
				for (int i = 0; i < pooled.count; i++) {
					assertFalse(pooled.gatherEligible[i], "Fatal shatters must disable gather");
				}
			}
		}
		// Ensure pooled backing arrays did not grow past 512 capacity
		assertEquals(512, pooled.x.length);

		// Verify default threshold prevents 4-5 block falls from triggering mid-air dissolve
		var defaults = new com.playticle.shatter.config.ShatterConfig();
		assertTrue(defaults.crumbleStartFallDistance >= 10.0f);
		assertTrue(defaults.midAirDisperseTicks >= 20);

		// Verify ShatterConfig clamping bounds and null-enum safety
		var cfg = new com.playticle.shatter.config.ShatterConfig();
		cfg.mode = null;
		cfg.onFallDeath = null;
		cfg.crumbleStartFallDistance = -5.0f;
		cfg.breakFallDistance = 1.0f;
		cfg.baseFragments = 9999;
		cfg.maxFragmentsPerEvent = 9999;
		cfg.maxActiveFragments = 1;
		cfg.gatherFraction = 3.0f;
		cfg.clamp();
		assertEquals(com.playticle.shatter.config.ShatterConfig.Mode.CRUMBLE_AND_BREAK, cfg.mode);
		assertEquals(com.playticle.shatter.config.ShatterConfig.OnFallDeath.BREAK, cfg.onFallDeath);
		assertEquals(2.0f, cfg.crumbleStartFallDistance);
		assertTrue(cfg.breakFallDistance >= cfg.crumbleStartFallDistance);
		assertEquals(400, cfg.baseFragments);
		assertEquals(1200, cfg.maxFragmentsPerEvent);
		assertEquals(64, cfg.maxActiveFragments);
		assertEquals(1.0f, cfg.gatherFraction);
	}

	@Test
	void airDisperseGeneratesValidSkinVoxels() {
		SkinImage skin = buildColorfulSkin(SkinModelType.WIDE, true);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		PlayerSkinSampler sampler = new PlayerSkinSampler(skin, palette, SkinModelType.WIDE, SkinLayers.ALL);
		BodyLayout layout = BodyLayout.human(SkinModelType.WIDE);
		FragmentBatch batch = new FragmentBatch(128);

		FragmentGenerator.generateAirDisperse(sampler, layout, 0x12345L, 45.0f, 0.1f, -0.8f, 0.0f, 1.0f, 50, true, batch);
		assertEquals(50, batch.count);
		for (int i = 0; i < batch.count; i++) {
			assertEquals(255, batch.colorArgb[i] >>> 24);
			assertTrue(batch.size[i] > 0.04f);
			assertTrue(Float.isFinite(batch.vx[i]) && Float.isFinite(batch.vy[i]) && Float.isFinite(batch.vz[i]));
		}

		FragmentGenerator.generateAirDisperse(sampler, layout, 0x99999L, 45.0f, 0.0f, -1.0f, 0.0f, 1.0f, 7, false, batch);
		assertEquals(7, batch.count);
	}

	@Test
	void peelBandSamplesCorrectBodyRegionAndHomeCoordinates() {
		SkinImage skin = buildColorfulSkin(SkinModelType.WIDE, false);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		PlayerSkinSampler sampler = new PlayerSkinSampler(skin, palette, SkinModelType.WIDE, SkinLayers.ALL);
		BodyLayout layout = BodyLayout.human(SkinModelType.WIDE);
		FragmentBatch batch = new FragmentBatch(64);

		// Head band [0.80..1.00] -> should only yield HEAD fragments above leg/torso cutoff
		FragmentGenerator.generatePeelBand(sampler, layout, 0xCAFE01L, 0.80f, 1.00f, 0.0f, -0.8f, 0.0f, 90.0f, 1.0f, 24, batch);
		assertEquals(24, batch.count);
		for (int i = 0; i < batch.count; i++) {
			assertEquals(BodyPart.HEAD, batch.sourcePart[i]);
			assertTrue(batch.homeY[i] >= 1.40f && batch.homeY[i] <= 1.88f, "head homeY=" + batch.homeY[i]);
			assertTrue(batch.vy[i] > -0.35f, "peel particles should trail upward vs falling player");
		}

		// Legs band [0.00..0.32] -> should only yield LEFT_LEG / RIGHT_LEG
		FragmentGenerator.generatePeelBand(sampler, layout, 0xCAFE02L, 0.00f, 0.32f, 0.0f, -1.2f, 0.0f, 0.0f, 1.0f, 20, batch);
		assertEquals(20, batch.count);
		for (int i = 0; i < batch.count; i++) {
			assertTrue(batch.sourcePart[i] == BodyPart.LEFT_LEG || batch.sourcePart[i] == BodyPart.RIGHT_LEG);
			assertTrue(batch.homeY[i] >= 0.0f && batch.homeY[i] <= 0.72f);
		}

		// Morphed non-humanoid peel band [0.50..1.00]
		BodyLayout morphLayout = BodyLayout.morphed(0.9f, 1.2f);
		FragmentGenerator.generatePeelBand(sampler, morphLayout, 0xCAFE04L, 0.50f, 1.00f, 0.0f, -0.9f, 0.0f, 0.0f, 1.0f, 16, batch);
		assertEquals(16, batch.count);
		for (int i = 0; i < batch.count; i++) {
			assertTrue(batch.homeY[i] >= 0.58f && batch.homeY[i] <= 1.21f, "morph homeY=" + batch.homeY[i]);
		}

		// Break impact populates body-local silhouette home slots matching 1.875m PlayerModel height
		FragmentGenerator.generateBreak(sampler, layout, 0xCAFE03L, FragmentGenerator.Params.defaultsForBreak(20.0f, false), batch);
		assertTrue(batch.count > 0);
		for (int i = 0; i < batch.count; i++) {
			assertTrue(Float.isFinite(batch.homeX[i]) && Float.isFinite(batch.homeY[i]) && Float.isFinite(batch.homeZ[i]));
			assertTrue(batch.homeY[i] >= 0.0f && batch.homeY[i] <= 1.88f, "break homeY out of silhouette bounds: " + batch.homeY[i]);
		}
	}

	private static void assertPartColor(int expected, int actual) {
		assertEquals(255, actual >>> 24);
		assertEquals(expected, actual);
	}

	private static void fillPairs(int[] px, List<SkinRegion.LayerPair> pairs, int color, boolean sprinkleTransparent) {
		for (SkinRegion.LayerPair pair : pairs) {
			fillRect(px, pair.base(), color, sprinkleTransparent);
			fillRect(px, pair.overlay(), color, sprinkleTransparent);
		}
	}

	private static void fillRect(int[] px, SkinRegion.Rect r, int color, boolean sprinkleTransparent) {
		for (int dy = 0; dy < r.h(); dy++) {
			for (int dx = 0; dx < r.w(); dx++) {
				int x = r.x() + dx;
				int y = r.y() + dy;
				boolean transparent = sprinkleTransparent && ((dx + dy) % 3 == 0) && (dx > 0 || dy > 0);
				px[x + y * 64] = transparent ? 0x00000000 : color;
			}
		}
	}

	private static SkinImage buildColorfulSkin(SkinModelType model, boolean withOverlay) {
		int[] px = new int[64 * 64];
		fillPairs(px, SkinRegion.headPairs(), 0xFFFFD5B8, false);
		fillPairs(px, SkinRegion.torsoPairs(), 0xFFCC2233, false);
		fillPairs(px, SkinRegion.rightArmPairs(model), 0xFF222222, false);
		fillPairs(px, SkinRegion.leftArmPairs(model), 0xFF3366FF, false);
		fillPairs(px, SkinRegion.rightLegPairs(), 0xFF194D33, false);
		fillPairs(px, SkinRegion.leftLegPairs(), 0xFF553311, false);
		// Add distinct eyes/mouth onto face front
		px[10 + 11 * 64] = 0xFF1122EE;
		px[13 + 11 * 64] = 0xFF1122EE;
		px[11 + 14 * 64] = 0xFF661111;
		if (!withOverlay) {
			for (int y = 0; y < 64; y++) {
				for (int x = 0; x < 64; x++) {
					if (y >= 32 || (y < 16 && x >= 32)) {
						px[x + y * 64] = 0;
					}
				}
			}
		}
		return SkinImage.fromArgb(64, 64, px);
	}

	private static SkinImage buildSolidThemeSkin(int color) {
		int[] px = filledArray(64 * 64, color);
		return SkinImage.fromArgb(64, 64, px);
	}

	private static int[] filledArray(int len, int value) {
		int[] arr = new int[len];
		java.util.Arrays.fill(arr, value);
		return arr;
	}

	private static int[] buildLegacy64x32Pixels() {
		int[] px = new int[64 * 32];
		for (int y = 0; y < 32; y++) {
			for (int x = 0; x < 64; x++) {
				px[x + y * 64] = (x + y) % 2 == 0 ? 0xFF3377AA : 0xFF224466;
			}
		}
		return px;
	}
}
