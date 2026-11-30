package com.playticle.skin;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/**
 * Immutable perceptual palette extracted from a player's skin.
 * Colors are stored as ARGB ints (opaque 0xFFRRGGBB for palette colors; face pixels retain alpha).
 */
public final class SkinPalette {
	private final String hash;
	private final SkinModelType modelType;
	private final SkinLayers layers;
	private final int[] ramp; // 6 colors sorted dark -> light
	private final int primary;
	private final int secondary;
	private final int accent;
	private final int outline;
	private final int highlight;
	private final EnumMap<SkinRegion, Integer> regionAverages;
	private final int skinTone;
	private final int hair;
	private final int[] face8x8;
	private final int[] face16x16;

	public SkinPalette(
			String hash,
			SkinModelType modelType,
			SkinLayers layers,
			int[] ramp,
			int primary,
			int secondary,
			int accent,
			int outline,
			int highlight,
			Map<SkinRegion, Integer> regionAverages,
			int skinTone,
			int hair,
			int[] face8x8,
			int[] face16x16
	) {
		if (ramp.length != 6) {
			throw new IllegalArgumentException("Ramp must have exactly 6 colors");
		}
		if (face8x8.length != 64 || face16x16.length != 256) {
			throw new IllegalArgumentException("Invalid face array dimensions");
		}
		this.hash = hash;
		this.modelType = modelType;
		this.layers = layers;
		this.ramp = Arrays.copyOf(ramp, 6);
		this.primary = primary;
		this.secondary = secondary;
		this.accent = accent;
		this.outline = outline;
		this.highlight = highlight;
		this.regionAverages = new EnumMap<>(SkinRegion.class);
		this.regionAverages.putAll(regionAverages);
		this.skinTone = skinTone;
		this.hair = hair;
		this.face8x8 = Arrays.copyOf(face8x8, 64);
		this.face16x16 = Arrays.copyOf(face16x16, 256);
	}

	public String hash() {
		return hash;
	}

	public SkinModelType modelType() {
		return modelType;
	}

	public SkinLayers layers() {
		return layers;
	}

	public int[] ramp() {
		return Arrays.copyOf(ramp, 6);
	}

	public int rampColor(int index) {
		return ramp[Math.max(0, Math.min(5, index))];
	}

	/**
	 * Samples the 6-stop palette ramp smoothly at t in [0, 1] using OKLab interpolation.
	 */
	public int sampleRamp(float t) {
		float clamped = Math.max(0.0f, Math.min(1.0f, t));
		float scaled = clamped * 5.0f;
		int idx = Math.min(4, (int) Math.floor(scaled));
		float frac = scaled - idx;
		OklabColor c0 = OklabColor.fromArgb(ramp[idx]);
		OklabColor c1 = OklabColor.fromArgb(ramp[idx + 1]);
		return c0.lerp(c1, frac).toOpaqueArgb();
	}

	public int primary() {
		return primary;
	}

	public int secondary() {
		return secondary;
	}

	public int accent() {
		return accent;
	}

	public int outline() {
		return outline;
	}

	public int highlight() {
		return highlight;
	}

	public int regionAverage(SkinRegion region) {
		return regionAverages.getOrDefault(region, primary);
	}

	public int skinTone() {
		return skinTone;
	}

	public int hair() {
		return hair;
	}

	public int[] face8x8() {
		return Arrays.copyOf(face8x8, 64);
	}

	public int[] face16x16() {
		return Arrays.copyOf(face16x16, 256);
	}

	public int facePixel8(int x, int y) {
		return face8x8[x + y * 8];
	}

	public int facePixel16(int x, int y) {
		return face16x16[x + y * 16];
	}
}
