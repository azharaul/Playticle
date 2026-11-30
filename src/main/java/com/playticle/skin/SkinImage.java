package com.playticle.skin;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * Normalized 64x64 ARGB player skin buffer with legacy 64x32 upgrade and face extraction.
 * Pure Java — zero Minecraft dependencies.
 */
public final class SkinImage {
	public static final int WIDTH = 64;
	public static final int HEIGHT = 64;
	public static final int LEGACY_HEIGHT = 32;

	private final int[] pixels;

	private SkinImage(int[] pixels64x64) {
		if (pixels64x64.length != WIDTH * HEIGHT) {
			throw new IllegalArgumentException("Expected 64x64 pixel array, got " + pixels64x64.length);
		}
		this.pixels = pixels64x64;
	}

	/**
	 * Creates a normalized 64x64 SkinImage from ARGB pixels.
	 * Supports 64x64, legacy 64x32 (upgraded using Mojang's limb-mirroring rules),
	 * and integer-scaled HD skins (e.g. 128x128 -> 64x64 nearest/box sample).
	 */
	public static SkinImage fromArgb(int width, int height, int[] pixels) {
		if (pixels == null || pixels.length != width * height) {
			throw new IllegalArgumentException("Pixel buffer length mismatch");
		}
		if (width == WIDTH && height == HEIGHT) {
			return new SkinImage(Arrays.copyOf(pixels, pixels.length));
		}
		if (width == WIDTH && height == LEGACY_HEIGHT) {
			return new SkinImage(upgradeLegacy64x32(pixels));
		}
		if (width > WIDTH && width % WIDTH == 0 && (height == width || height == width / 2)) {
			int scale = width / WIDTH;
			int downH = height / scale;
			int[] down = new int[WIDTH * downH];
			for (int y = 0; y < downH; y++) {
				for (int x = 0; x < WIDTH; x++) {
					down[x + y * WIDTH] = pixels[(x * scale) + (y * scale) * width];
				}
			}
			return downH == LEGACY_HEIGHT ? new SkinImage(upgradeLegacy64x32(down)) : new SkinImage(down);
		}
		throw new IllegalArgumentException("Unsupported skin dimensions: " + width + "x" + height);
	}

	public int getPixel(int x, int y) {
		if (x < 0 || x >= WIDTH || y < 0 || y >= HEIGHT) {
			return 0;
		}
		return pixels[x + y * WIDTH];
	}

	/**
	 * Extracts the 8x8 front face by compositing the hat front (if enabled) over the head front.
	 */
	public int[] extractFace8x8(boolean includeHatLayer) {
		int[] face = new int[64];
		for (int y = 0; y < 8; y++) {
			for (int x = 0; x < 8; x++) {
				int base = getPixel(SkinRegion.FACE_BASE.x() + x, SkinRegion.FACE_BASE.y() + y);
				// Base head front in skins is conceptually opaque unless explicitly transparent; force alpha 255 if > 0?
				// Preserve actual alpha if partially transparent, only composite hat over it.
				if (includeHatLayer) {
					int hat = getPixel(SkinRegion.FACE_HAT.x() + x, SkinRegion.FACE_HAT.y() + y);
					face[x + y * 8] = compositeOver(base, hat);
				} else {
					face[x + y * 8] = base;
				}
			}
		}
		return face;
	}

	/**
	 * Nearest-neighbor 2x upscale of an 8x8 face to 16x16.
	 */
	public static int[] upscaleFace16x16(int[] face8x8) {
		if (face8x8.length != 64) {
			throw new IllegalArgumentException("Expected 8x8 face array");
		}
		int[] out = new int[256];
		for (int y = 0; y < 16; y++) {
			int sy = y >> 1;
			for (int x = 0; x < 16; x++) {
				int sx = x >> 1;
				out[x + y * 16] = face8x8[sx + sy * 8];
			}
		}
		return out;
	}

	/**
	 * Porter-Duff SRC_OVER compositing of {@code fg} over {@code bg} in ARGB.
	 */
	public static int compositeOver(int bg, int fg) {
		int fa = (fg >>> 24) & 0xFF;
		if (fa == 0) {
			return bg;
		}
		if (fa == 255) {
			return fg;
		}
		int ba = (bg >>> 24) & 0xFF;
		if (ba == 0) {
			return fg;
		}
		float fA = fa / 255.0f;
		float bA = ba / 255.0f;
		float outA = fA + bA * (1.0f - fA);
		if (outA <= 0.0f) {
			return 0;
		}
		int fr = (fg >>> 16) & 0xFF;
		int fgC = (fg >>> 8) & 0xFF;
		int fb = fg & 0xFF;
		int br = (bg >>> 16) & 0xFF;
		int bgC = (bg >>> 8) & 0xFF;
		int bb = bg & 0xFF;

		int r = Math.round((fr * fA + br * bA * (1.0f - fA)) / outA);
		int g = Math.round((fgC * fA + bgC * bA * (1.0f - fA)) / outA);
		int b = Math.round((fb * fA + bb * bA * (1.0f - fA)) / outA);
		int a = Math.round(outA * 255.0f);
		return (clampByte(a) << 24) | (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
	}

	/**
	 * Computes a stable content hash covering skin pixels, model type, and overlay layer flags.
	 */
	public String computeContentHash(SkinModelType modelType, SkinLayers layers) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			ByteBuffer buf = ByteBuffer.allocate(WIDTH * HEIGHT * 4 + 8);
			for (int p : pixels) {
				buf.putInt(p);
			}
			buf.putInt(modelType.ordinal());
			buf.putInt(layers.mask());
			byte[] digest = md.digest(buf.array());
			StringBuilder hex = new StringBuilder(16);
			for (int i = 0; i < 8; i++) {
				hex.append(Character.forDigit((digest[i] >>> 4) & 0xF, 16));
				hex.append(Character.forDigit(digest[i] & 0xF, 16));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}

	private static int[] upgradeLegacy64x32(int[] src) {
		int[] dst = new int[WIDTH * HEIGHT];
		System.arraycopy(src, 0, dst, 0, WIDTH * LEGACY_HEIGHT);

		// Mirror right leg -> left leg
		copyRect(dst, 4, 16, 16, 32, 4, 4, true, false);
		copyRect(dst, 8, 16, 16, 32, 4, 4, true, false);
		copyRect(dst, 0, 20, 24, 32, 4, 12, true, false);
		copyRect(dst, 4, 20, 16, 32, 4, 12, true, false);
		copyRect(dst, 8, 20, 8, 32, 4, 12, true, false);
		copyRect(dst, 12, 20, 16, 32, 4, 12, true, false);

		// Mirror right arm -> left arm
		copyRect(dst, 44, 16, -8, 32, 4, 4, true, false);
		copyRect(dst, 48, 16, -8, 32, 4, 4, true, false);
		copyRect(dst, 40, 20, 0, 32, 4, 12, true, false);
		copyRect(dst, 44, 20, -8, 32, 4, 12, true, false);
		copyRect(dst, 48, 20, -16, 32, 4, 12, true, false);
		copyRect(dst, 52, 20, -8, 32, 4, 12, true, false);

		// Notch transparency hack for legacy hat layer (32,0)-(64,32) if fully opaque
		doNotchTransparencyHack(dst, 32, 0, 64, 32);
		return dst;
	}

	private static void copyRect(int[] img, int startX, int startY, int offsetX, int offsetY,
								 int sizeX, int sizeY, boolean swapX, boolean swapY) {
		int targetX = startX + offsetX;
		int targetY = startY + offsetY;
		for (int y = 0; y < sizeY; y++) {
			for (int x = 0; x < sizeX; x++) {
				int dx = swapX ? sizeX - 1 - x : x;
				int dy = swapY ? sizeY - 1 - y : y;
				img[(targetX + dx) + (targetY + dy) * WIDTH] = img[(startX + x) + (startY + y) * WIDTH];
			}
		}
	}

	private static void doNotchTransparencyHack(int[] img, int x0, int y0, int x1, int y1) {
		for (int y = y0; y < y1; y++) {
			for (int x = x0; x < x1; x++) {
				int alpha = (img[x + y * WIDTH] >>> 24) & 0xFF;
				if (alpha < 128) {
					return;
				}
			}
		}
		for (int y = y0; y < y1; y++) {
			for (int x = x0; x < x1; x++) {
				img[x + y * WIDTH] &= 0x00FFFFFF;
			}
		}
	}

	private static int clampByte(int v) {
		return Math.max(0, Math.min(255, v));
	}
}
