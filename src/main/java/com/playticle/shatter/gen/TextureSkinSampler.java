package com.playticle.shatter.gen;

import com.playticle.skin.SkinPalette;
import org.jspecify.annotations.Nullable;

import java.util.Random;

/**
 * Adaptive {@link SkinSampler} for morphed forms: samples the form's generated/resolved ARGB texture
 * when provided, or falls back to {@link SkinPalette} weighted toward primary/secondary colors.
 */
public final class TextureSkinSampler implements SkinSampler {
	private final int width;
	private final int height;
	private final int @Nullable [] texturePixels;
	private final int[] opaqueIndices;
	private final SkinPalette fallbackPalette;

	public TextureSkinSampler(SkinPalette fallbackPalette, int width, int height, int @Nullable [] texturePixels) {
		this.fallbackPalette = fallbackPalette;
		this.width = width;
		this.height = height;
		if (texturePixels != null && width > 0 && height > 0 && texturePixels.length >= width * height) {
			this.texturePixels = texturePixels;
			int opaqueCount = 0;
			int len = width * height;
			for (int i = 0; i < len; i++) {
				if ((texturePixels[i] >>> 24) > 0) {
					opaqueCount++;
				}
			}
			this.opaqueIndices = new int[opaqueCount];
			int idx = 0;
			for (int i = 0; i < len; i++) {
				if ((texturePixels[i] >>> 24) > 0) {
					opaqueIndices[idx++] = i;
				}
			}
		} else {
			this.texturePixels = null;
			this.opaqueIndices = new int[0];
		}
	}

	public static TextureSkinSampler paletteOnly(SkinPalette palette) {
		return new TextureSkinSampler(palette, 0, 0, null);
	}

	@Override
	public int sample(BodyPart part, Random rng) {
		if (texturePixels != null && opaqueIndices.length > 0) {
			for (int attempt = 0; attempt < 8; attempt++) {
				int px = texturePixels[rng.nextInt(width * height)];
				if ((px >>> 24) > 0) {
					return px | 0xFF000000;
				}
			}
			return texturePixels[opaqueIndices[rng.nextInt(opaqueIndices.length)]] | 0xFF000000;
		}
		return samplePaletteWeighted(rng);
	}

	@Override
	public int sample2x2Average(BodyPart part, Random rng) {
		if (texturePixels == null || opaqueIndices.length == 0 || width <= 0 || height <= 0) {
			return samplePaletteWeighted(rng);
		}
		int anchorIdx = -1;
		for (int attempt = 0; attempt < 8; attempt++) {
			int idx = rng.nextInt(width * height);
			if ((texturePixels[idx] >>> 24) > 0) {
				anchorIdx = idx;
				break;
			}
		}
		if (anchorIdx < 0) {
			anchorIdx = opaqueIndices[rng.nextInt(opaqueIndices.length)];
		}
		int ax = anchorIdx % width;
		int ay = anchorIdx / width;
		int rSum = 0, gSum = 0, bSum = 0, count = 0;
		for (int dy = 0; dy <= 1; dy++) {
			int y = Math.min(height - 1, ay + dy);
			for (int dx = 0; dx <= 1; dx++) {
				int x = Math.min(width - 1, ax + dx);
				int px = texturePixels[x + y * width];
				if ((px >>> 24) > 0) {
					rSum += (px >>> 16) & 0xFF;
					gSum += (px >>> 8) & 0xFF;
					bSum += px & 0xFF;
					count++;
				}
			}
		}
		if (count == 0) {
			return samplePaletteWeighted(rng);
		}
		return 0xFF000000 | ((rSum / count) << 16) | ((gSum / count) << 8) | (bSum / count);
	}

	private int samplePaletteWeighted(Random rng) {
		float roll = rng.nextFloat();
		if (roll < 0.45f) {
			return fallbackPalette.primary() | 0xFF000000;
		} else if (roll < 0.72f) {
			return fallbackPalette.secondary() | 0xFF000000;
		} else if (roll < 0.85f) {
			return fallbackPalette.accent() | 0xFF000000;
		}
		return fallbackPalette.sampleRamp(rng.nextFloat()) | 0xFF000000;
	}
}
