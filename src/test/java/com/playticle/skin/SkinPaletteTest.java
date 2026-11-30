package com.playticle.skin;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SkinPaletteTest {

	@Test
	void colorfulSkinExtractsOrderedRampAndDistinctRoles() {
		SkinImage skin = createColorfulSkin();
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);

		assertEquals(6, palette.ramp().length);
		assertNotNull(palette.hash());
		assertEquals(16, palette.hash().length());

		// Monotonic lightness with minimum gap across ramp
		for (int i = 1; i < 6; i++) {
			float prevL = OklabColor.fromArgb(palette.rampColor(i - 1)).l();
			float currL = OklabColor.fromArgb(palette.rampColor(i)).l();
			assertTrue(currL > prevL + 0.05f, "Ramp stop " + i + " lightness did not increase cleanly: " + prevL + " -> " + currL);
		}

		// Face 8x8 composited hat + base and upscaled 16x16
		assertEquals(64, palette.face8x8().length);
		assertEquals(256, palette.face16x16().length);
		assertEquals(0xFF00E5FF, palette.facePixel8(2, 4)); // cyan eye pixel
		assertEquals(0xFF00E5FF, palette.facePixel16(4, 8));
		assertEquals(0xFF00E5FF, palette.facePixel16(5, 9));

		// Accent should pick up the vibrant cyan or crimson rather than neutral black/gray
		float accentChroma = OklabColor.fromArgb(palette.accent()).chroma();
		assertTrue(accentChroma > 0.05f, "Expected chromatic accent, got " + accentChroma);

		// Different skin colors produce visibly different palettes & textures
		SkinPalette bluePalette = SkinPaletteExtractor.extract(createMonochromeSkin(0xFF2266DD), SkinModelType.WIDE, SkinLayers.ALL);
		assertNotEquals(palette.hash(), bluePalette.hash());
		assertNotEquals(palette.primary(), bluePalette.primary());
	}

	@Test
	void monochromeSkinSynthesizesReadableLightnessRamp() {
		SkinImage skin = createMonochromeSkin(0xFF33AA55);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);

		for (int i = 1; i < 6; i++) {
			float prevL = OklabColor.fromArgb(palette.rampColor(i - 1)).l();
			float currL = OklabColor.fromArgb(palette.rampColor(i)).l();
			assertTrue(currL - prevL >= 0.07f, "Monochrome ramp gap too small at step " + i + ": " + (currL - prevL));
		}
		assertTrue(OklabColor.fromArgb(palette.outline()).l() < OklabColor.fromArgb(palette.highlight()).l());
	}

	@Test
	void allBlackSkinSynthesizesShadableCharcoalRamp() {
		SkinImage skin = createMonochromeSkin(0xFF040404);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);

		float darkL = OklabColor.fromArgb(palette.rampColor(0)).l();
		float lightL = OklabColor.fromArgb(palette.rampColor(5)).l();
		assertTrue(lightL - darkL > 0.35f, "All-black skin failed to synthesize readable contrast ramp");
		assertTrue(OklabColor.fromArgb(palette.outline()).l() < 0.20f);
		assertTrue(OklabColor.fromArgb(palette.highlight()).l() > 0.65f);
	}

	@Test
	void slimModelExcludesFourthArmColumnAndChangesHash() {
		int[] px = new int[64 * 64];
		fillRect(px, 64, 8, 8, 8, 8, 0xFFCC9977); // head front
		fillRect(px, 64, 20, 20, 8, 12, 0xFF3355AA); // torso front
		// Right arm: columns 40..53 used by slim (3px width), columns 54..55 only used by classic wide (4px width)
		fillRect(px, 64, 44, 20, 10, 12, 0xFF3355AA);
		fillRect(px, 64, 54, 20, 2, 12, 0xFF00FF00);
		fillRect(px, 64, 4, 20, 4, 12, 0xFF222233);

		SkinImage img = SkinImage.fromArgb(64, 64, px);
		SkinPalette wide = SkinPaletteExtractor.extract(img, SkinModelType.WIDE, SkinLayers.ALL);
		SkinPalette slim = SkinPaletteExtractor.extract(img, SkinModelType.SLIM, SkinLayers.ALL);

		assertNotEquals(wide.hash(), slim.hash());
		// Slim arm average should stay blue, whereas wide includes neon green column
		int wideArmB = wide.regionAverage(SkinRegion.ARMS) & 0xFF;
		int slimArmB = slim.regionAverage(SkinRegion.ARMS) & 0xFF;
		int wideArmG = (wide.regionAverage(SkinRegion.ARMS) >> 8) & 0xFF;
		int slimArmG = (slim.regionAverage(SkinRegion.ARMS) >> 8) & 0xFF;
		assertTrue(slimArmB > slimArmG, "Slim arm average should be predominantly blue");
		assertTrue(wideArmG > slimArmG, "Wide arm average should incorporate the 4th green column");
	}

	@Test
	void legacy64x32UpgradesLimbsAndTransparencyCorrectly() {
		int[] legacy = new int[64 * 32];
		// Fill opaque legacy skin (so Notch transparency hack clears solid hat layer at x>=32, y<32)
		for (int i = 0; i < legacy.length; i++) {
			legacy[i] = 0xFFAA3333;
		}
		// Distinct right leg front (4,20)-(8,32) and right arm front (44,20)-(48,32)
		fillRect(legacy, 64, 4, 20, 4, 12, 0xFF1155CC);
		fillRect(legacy, 64, 44, 20, 4, 12, 0xFFEEAA22);
		// Head front (8,8)-(16,16)
		fillRect(legacy, 64, 8, 8, 8, 8, 0xFFFFCCAA);

		SkinImage upgraded = SkinImage.fromArgb(64, 32, legacy);
		// Left leg front (20,52) should mirror right leg front
		assertEquals(0xFF1155CC, upgraded.getPixel(20, 52));
		// Left arm front (36,52) should mirror right arm front
		assertEquals(0xFFEEAA22, upgraded.getPixel(36, 52));
		// Hat front (40,8) had opaque alpha across 32..64,0..32 -> Notch hack clears its alpha to 0
		assertEquals(0, (upgraded.getPixel(40, 8) >>> 24) & 0xFF);

		SkinPalette palette = SkinPaletteExtractor.extract(upgraded, SkinModelType.WIDE, SkinLayers.ALL);
		assertEquals(0xFFFFCCAA, palette.facePixel8(0, 0));
	}

	@Test
	void transparentAndPartiallyTransparentSkinsHandledSafely() {
		int[] px = new int[64 * 64]; // all alpha=0
		// Only a few semi-transparent magenta pixels on torso front
		fillRect(px, 64, 20, 20, 8, 12, 0x80DD33AA);
		SkinImage partial = SkinImage.fromArgb(64, 64, px);
		SkinPalette partialPalette = SkinPaletteExtractor.extract(partial, SkinModelType.WIDE, SkinLayers.ALL);

		// Should reflect magenta rather than transparent black
		int r = (partialPalette.primary() >> 16) & 0xFF;
		int g = (partialPalette.primary() >> 8) & 0xFF;
		int b = partialPalette.primary() & 0xFF;
		assertTrue(r > g && b > g, "Primary color should reflect translucent magenta pixels");

		// Fully empty transparent skin falls back cleanly without NaN or exceptions
		SkinImage empty = SkinImage.fromArgb(64, 64, new int[64 * 64]);
		SkinPalette emptyPalette = SkinPaletteExtractor.extract(empty, SkinModelType.WIDE, SkinLayers.ALL);
		assertEquals(6, emptyPalette.ramp().length);
	}

	@Test
	void lruCacheEvictsOldEntriesAndFiresListener() {
		SkinPaletteCache cache = new SkinPaletteCache(2);
		List<String> evicted = new ArrayList<>();
		cache.addEvictionListener(evicted::add);

		SkinImage s1 = createMonochromeSkin(0xFFFF0000);
		SkinImage s2 = createMonochromeSkin(0xFF00FF00);
		SkinImage s3 = createMonochromeSkin(0xFF0000FF);

		SkinPalette p1 = cache.getOrExtract(s1, SkinModelType.WIDE, SkinLayers.ALL);
		SkinPalette p2 = cache.getOrExtract(s2, SkinModelType.WIDE, SkinLayers.ALL);
		// Touch p1 so p2 becomes least-recently-used
		assertSame(p1, cache.getOrExtract(s1, SkinModelType.WIDE, SkinLayers.ALL));

		cache.getOrExtract(s3, SkinModelType.WIDE, SkinLayers.ALL);
		assertEquals(2, cache.size());
		assertEquals(List.of(p2.hash()), evicted);
	}

	@Test
	void generatedTexturesPreserveAlphaAndReflectDifferentSkins() {
		SkinPalette redBlack = SkinPaletteExtractor.extract(createColorfulSkin(), SkinModelType.WIDE, SkinLayers.ALL);
		SkinPalette greenMono = SkinPaletteExtractor.extract(createMonochromeSkin(0xFF22AA44), SkinModelType.WIDE, SkinLayers.ALL);

		int[] src = {
				0x00000000, 0xFF101010,
				0x80FFFFFF, 0xFF808080
		};
		int[] outRed = SkinTextureGenerator.gradientMap(2, 2, src, redBlack);
		int[] outGreen = SkinTextureGenerator.gradientMap(2, 2, src, greenMono);

		assertEquals(0, outRed[0]); // transparent pixel preserved
		assertEquals(0x80, (outRed[2] >>> 24) & 0xFF); // partial alpha preserved
		assertNotEquals(outRed[3], outGreen[3]);

		int[] blockFrontRed = SkinTextureGenerator.generateSkinBlockTexture(16, redBlack, SkinTextureGenerator.BlockFaceRole.FRONT, true);
		int[] blockFrontGreen = SkinTextureGenerator.generateSkinBlockTexture(16, greenMono, SkinTextureGenerator.BlockFaceRole.FRONT, true);
		assertEquals(256, blockFrontRed.length);
		assertNotEquals(blockFrontRed[0], blockFrontGreen[0]);
		// Center of front block embeds the 8x8 face (pixel at (6, 8) corresponds to face (2, 4))
		assertEquals(0xFF00E5FF, blockFrontRed[6 + 8 * 16]);
	}

	private static SkinImage createColorfulSkin() {
		int[] px = new int[64 * 64];
		// Head base: warm skin tone + dark hair + cyan eyes
		fillRect(px, 64, 0, 0, 32, 16, 0xFF2B1D16);
		fillRect(px, 64, 8, 8, 8, 8, 0xFFF2C29B);
		fillRect(px, 64, 8, 8, 8, 2, 0xFF3A2318); // hair bangs
		px[10 + 12 * 64] = 0xFF00E5FF; // left eye
		px[13 + 12 * 64] = 0xFF00E5FF; // right eye
		// Torso: crimson jacket + charcoal trim
		fillRect(px, 64, 16, 20, 24, 12, 0xFFB81D2A);
		fillRect(px, 64, 20, 20, 8, 12, 0xFFD92638);
		fillRect(px, 64, 23, 22, 2, 8, 0xFF1A1A20);
		// Arms & legs: dark charcoal + red accents
		fillRect(px, 64, 40, 20, 16, 12, 0xFF20222A);
		fillRect(px, 64, 32, 52, 16, 12, 0xFF20222A);
		fillRect(px, 64, 0, 20, 16, 12, 0xFF16181F);
		fillRect(px, 64, 16, 52, 16, 12, 0xFF16181F);
		return SkinImage.fromArgb(64, 64, px);
	}

	private static SkinImage createMonochromeSkin(int argb) {
		int[] px = new int[64 * 64];
		fillRect(px, 64, 0, 0, 32, 16, argb);
		fillRect(px, 64, 0, 16, 64, 16, argb);
		fillRect(px, 64, 16, 48, 32, 16, argb);
		return SkinImage.fromArgb(64, 64, px);
	}

	private static void fillRect(int[] buf, int stride, int x0, int y0, int w, int h, int color) {
		for (int y = y0; y < y0 + h; y++) {
			for (int x = x0; x < x0 + w; x++) {
				buf[x + y * stride] = color;
			}
		}
	}
}
