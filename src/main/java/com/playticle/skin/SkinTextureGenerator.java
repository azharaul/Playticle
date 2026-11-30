package com.playticle.skin;

/**
 * Pure-Java procedural texture generation and gradient-mapping algorithms driven by {@link SkinPalette}.
 */
public final class SkinTextureGenerator {
	private SkinTextureGenerator() {}

	public enum BlockFaceRole {
		FRONT,
		SIDE,
		TOP,
		BOTTOM
	}

	/**
	 * Remaps a vanilla ARGB texture onto the player's {@link SkinPalette} ramp using perceptual luminance,
	 * preserving alpha and keeping outlines/eyes crisp.
	 */
	public static int[] gradientMap(int width, int height, int[] srcPixels, SkinPalette palette) {
		if (srcPixels.length != width * height) {
			throw new IllegalArgumentException("Pixel array length mismatch");
		}
		float minL = 1.0f;
		float maxL = 0.0f;
		int opaqueCount = 0;
		float[] lumCache = new float[srcPixels.length];

		for (int i = 0; i < srcPixels.length; i++) {
			int argb = srcPixels[i];
			int a = (argb >>> 24) & 0xFF;
			if (a == 0) {
				continue;
			}
			float l = OklabColor.fromArgb(argb).l();
			lumCache[i] = l;
			minL = Math.min(minL, l);
			maxL = Math.max(maxL, l);
			opaqueCount++;
		}

		float span = opaqueCount > 0 ? Math.max(0.08f, maxL - minL) : 1.0f;
		int[] out = new int[srcPixels.length];

		for (int i = 0; i < srcPixels.length; i++) {
			int argb = srcPixels[i];
			int a = (argb >>> 24) & 0xFF;
			if (a == 0) {
				out[i] = 0;
				continue;
			}

			float absL = lumCache[i];
			float normL = Math.max(0.0f, Math.min(1.0f, (absL - minL) / span));
			// Blend normalized luminance (uses full player ramp richness) with absolute luminance (preserves shadow/eye contrast)
			float t = 0.62f * normL + 0.38f * absL;

			int mapped;
			if (absL < 0.16f || normL < 0.06f) {
				float outlineBlend = Math.max(0.0f, Math.min(1.0f, (0.16f - absL) / 0.16f));
				mapped = OklabColor.lerpArgb(palette.sampleRamp(t), palette.outline(), Math.max(0.6f, outlineBlend));
			} else if (absL > 0.93f && OklabColor.fromArgb(argb).chroma() < 0.04f) {
				mapped = OklabColor.lerpArgb(palette.sampleRamp(t), palette.highlight(), 0.75f);
			} else {
				mapped = palette.sampleRamp(t);
				// Subtle accent inflection on saturated midtone vanilla markings
				float srcChroma = OklabColor.fromArgb(argb).chroma();
				if (srcChroma > 0.12f && t > 0.25f && t < 0.80f) {
					float accentMix = Math.min(0.28f, (srcChroma - 0.12f) * 1.4f);
					mapped = OklabColor.lerpArgb(mapped, palette.accent(), accentMix);
				}
			}

			out[i] = (a << 24) | (mapped & 0x00FFFFFF);
		}
		return out;
	}

	/**
	 * Composites the player's face nearest-neighbor into a rectangular UV region of an existing ARGB texture.
	 */
	public static void bakeFaceInto(int texW, int texH, int[] pixels, int dstX, int dstY, int dstW, int dstH, SkinPalette palette) {
		if (dstW <= 0 || dstH <= 0) {
			return;
		}
		int[] face = palette.face8x8();
		for (int dy = 0; dy < dstH; dy++) {
			int ty = dstY + dy;
			if (ty < 0 || ty >= texH) continue;
			int sy = Math.min(7, (dy * 8) / dstH);
			for (int dx = 0; dx < dstW; dx++) {
				int tx = dstX + dx;
				if (tx < 0 || tx >= texW) continue;
				int sx = Math.min(7, (dx * 8) / dstW);
				int facePx = face[sx + sy * 8];
				int idx = tx + ty * texW;
				pixels[idx] = SkinImage.compositeOver(pixels[idx], facePx);
			}
		}
	}

	/**
	 * Generates a procedural 16x16 or 32x32 Skin Block face texture derived purely from {@link SkinPalette}.
	 */
	public static int[] generateSkinBlockTexture(int size, SkinPalette palette, BlockFaceRole role, boolean includeFaceOnFront) {
		if (size != 16 && size != 32) {
			throw new IllegalArgumentException("Block texture resolution must be 16 or 32, got " + size);
		}
		int[] out = new int[size * size];
		int border = size / 16; // 1px for 16x16, 2px for 32x32
		int[][] bayer2x2 = {{0, 2}, {3, 1}};

		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				boolean isOuterEdge = x < border || y < border || x >= size - border || y >= size - border;
				boolean isInnerBevel = x == border || y == border || x == size - 1 - border || y == size - 1 - border;

				int hash = mixHash(x, y, role.ordinal());
				float noise = ((hash & 0xFF) / 255.0f - 0.5f) * 0.14f;
				float dither = (bayer2x2[y & 1][x & 1] / 3.0f - 0.5f) * 0.08f;

				float baseT = switch (role) {
					case TOP -> 0.72f;
					case BOTTOM -> 0.28f;
					case FRONT -> 0.58f;
					case SIDE -> 0.52f;
				};

				// Subtle checker/woven pattern on sides & top
				if (((x / border + y / border) & 1) == 0 && role != BlockFaceRole.FRONT) {
					baseT += 0.05f;
				}
				// Accent band near top/bottom on sides
				if (role == BlockFaceRole.SIDE && y >= border * 2 && y < border * 4) {
					int c = OklabColor.lerpArgb(palette.sampleRamp(0.6f), palette.accent(), 0.55f);
					out[x + y * size] = c | 0xFF000000;
					continue;
				}

				int color;
				if (isOuterEdge) {
					color = OklabColor.lerpArgb(palette.rampColor(0), palette.outline(), 0.65f);
				} else if (isInnerBevel) {
					color = (x == border || y == border)
							? OklabColor.lerpArgb(palette.sampleRamp(baseT + 0.18f), palette.highlight(), 0.35f)
							: palette.sampleRamp(baseT - 0.18f);
				} else {
					color = palette.sampleRamp(baseT + noise + dither);
				}
				out[x + y * size] = color | 0xFF000000;
			}
		}

		if (role == BlockFaceRole.FRONT && includeFaceOnFront) {
			int pad = size / 4; // 4px margin on 16x16 -> 8x8 centered face; 8px on 32x32 -> 16x16 face
			int faceSize = size - pad * 2;
			// Thin dark frame around the face
			for (int y = pad - border; y < pad + faceSize + border; y++) {
				for (int x = pad - border; x < pad + faceSize + border; x++) {
					if (x >= 0 && y >= 0 && x < size && y < size) {
						out[x + y * size] = palette.outline() | 0xFF000000;
					}
				}
			}
			bakeFaceInto(size, size, out, pad, pad, faceSize, faceSize, palette);
		}
		return out;
	}

	/**
	 * Produces a 16x16 standalone nearest-neighbor face decal texture with opaque fallback background.
	 */
	public static int[] generateFaceDecal16(SkinPalette palette) {
		int[] face16 = palette.face16x16();
		for (int i = 0; i < face16.length; i++) {
			int a = (face16[i] >>> 24) & 0xFF;
			if (a == 0) {
				face16[i] = 0;
			}
		}
		return face16;
	}

	/**
	 * Generates an original 32x32 procedural stretched-body wing texture derived purely from
	 * the player's {@link SkinPalette} (skin tendons + rubber webbing + accent veins).
	 */
	public static int[] generateBodyWingsTexture(SkinPalette palette) {
		final int w = 32;
		final int h = 32;
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				// Rectangular faces mapped inside UV [0..16] x [0..24] for shoulder spar & primary membrane,
				// plus organic trailing scalloped wingtips across x in [0..32), y in [0..32)
				float u = x / 31.0f;
				float v = y / 31.0f;

				// Scalloped organic trailing edge shape when rendered onto outer feathered panels (v > 0.65 cutouts)
				float scallop = 0.08f * (float) Math.sin(u * Math.PI * 3.0);
				if (v > 0.92f + scallop * 0.4f && (x % 6 == 0 || x > 26)) {
					out[x + y * w] = 0;
					continue;
				}

				boolean leadingSpar = y < 4 || x < 4;
				boolean ribVein = Math.abs((y - x * 0.72f)) < 1.2f
						|| Math.abs((y - x * 1.35f)) < 1.1f
						|| (x >= 14 && x <= 16);
				boolean outerOutline = x == 0 || y == 0 || x == 31 || y >= 30;

				int color;
				if (outerOutline) {
					color = palette.outline();
				} else if (leadingSpar) {
					float t = Math.min(1.0f, 0.35f + (1.0f - v) * 0.55f);
					color = OklabColor.lerpArgb(palette.skinTone(), palette.primary(), 0.45f + 0.25f * (1.0f - t));
				} else if (ribVein) {
					color = OklabColor.lerpArgb(palette.accent(), palette.highlight(), 0.28f * (1.0f - u));
				} else {
					float diag = Math.max(0.0f, Math.min(1.0f, 0.35f * (1.0f - u) + 0.65f * (1.0f - v)));
					int base = OklabColor.lerpArgb(palette.secondary(), palette.primary(), diag);
					int n = mixHash(x, y, 77) & 0xFF;
					if ((n & 7) == 0) {
						base = OklabColor.lerpArgb(base, palette.highlight(), 0.22f);
					}
					color = base;
				}
				out[x + y * w] = color | 0xFF000000;
			}
		}
		return out;
	}

	private static int mixHash(int x, int y, int salt) {
		int h = x * 374761393 + y * 668265263 + salt * 1442695041;
		h = (h ^ (h >>> 13)) * 1274126177;
		return h ^ (h >>> 16);
	}
}
