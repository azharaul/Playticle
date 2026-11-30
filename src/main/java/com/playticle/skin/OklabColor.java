package com.playticle.skin;

/**
 * Perceptual OKLab color representation (pure Java, zero Minecraft dependencies).
 * Uses Bjorn Ottosson's OKLab transform matrices for sRGB D65.
 */
public record OklabColor(float l, float a, float b) {

	public static OklabColor fromArgb(int argb) {
		float r = srgbToLinear((argb >> 16) & 0xFF);
		float g = srgbToLinear((argb >> 8) & 0xFF);
		float bl = srgbToLinear(argb & 0xFF);

		double lLin = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * bl;
		double mLin = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * bl;
		double sLin = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * bl;

		double lC = Math.cbrt(lLin);
		double mC = Math.cbrt(mLin);
		double sC = Math.cbrt(sLin);

		float okl = (float) (0.2104542553 * lC + 0.7936177850 * mC - 0.0040720468 * sC);
		float oka = (float) (1.9779984951 * lC - 2.4285922050 * mC + 0.4505937099 * sC);
		float okb = (float) (0.0259040371 * lC + 0.7827717662 * mC - 0.8086757660 * sC);
		return new OklabColor(okl, oka, okb);
	}

	public int toArgb(int alpha) {
		int aClamped = Math.max(0, Math.min(255, alpha));
		// Soft-clip chroma within the sRGB gamut to preserve hue when shifting lightness.
		float scale = 1.0f;
		if (!inGamut(l, a, b)) {
			float lo = 0.0f;
			float hi = 1.0f;
			for (int i = 0; i < 10; i++) {
				float mid = 0.5f * (lo + hi);
				if (inGamut(l, a * mid, b * mid)) {
					lo = mid;
				} else {
					hi = mid;
				}
			}
			scale = lo;
		}
		float sa = a * scale;
		float sb = b * scale;

		double lC = l + 0.3963377774 * sa + 0.2158037573 * sb;
		double mC = l - 0.1055613458 * sa - 0.0638541728 * sb;
		double sC = l - 0.0894841775 * sa - 1.2914855480 * sb;

		double lLin = lC * lC * lC;
		double mLin = mC * mC * mC;
		double sLin = sC * sC * sC;

		double rLin = +4.0767416621 * lLin - 3.3077115913 * mLin + 0.2309699292 * sLin;
		double gLin = -1.2684380046 * lLin + 2.6097574011 * mLin - 0.3413193965 * sLin;
		double bLin = -0.0041960863 * lLin - 0.7034186147 * mLin + 1.7076147010 * sLin;

		int r = linearToSrgb(rLin);
		int g = linearToSrgb(gLin);
		int bl = linearToSrgb(bLin);
		return (aClamped << 24) | (r << 16) | (g << 8) | bl;
	}

	public int toOpaqueArgb() {
		return toArgb(255);
	}

	public float chroma() {
		return (float) Math.hypot(a, b);
	}

	public float distanceSq(OklabColor other) {
		float dl = l - other.l;
		float da = a - other.a;
		float db = b - other.b;
		return dl * dl + da * da + db * db;
	}

	public float distance(OklabColor other) {
		return (float) Math.sqrt(distanceSq(other));
	}

	public OklabColor withLightness(float newL) {
		float clampedL = Math.max(0.0f, Math.min(1.0f, newL));
		return new OklabColor(clampedL, a, b);
	}

	public OklabColor lerp(OklabColor other, float t) {
		float u = Math.max(0.0f, Math.min(1.0f, t));
		return new OklabColor(
				l + (other.l - l) * u,
				a + (other.a - a) * u,
				b + (other.b - b) * u
		);
	}

	public static float relativeLuminance(int argb) {
		float r = srgbToLinear((argb >> 16) & 0xFF);
		float g = srgbToLinear((argb >> 8) & 0xFF);
		float b = srgbToLinear(argb & 0xFF);
		return 0.2126f * r + 0.7152f * g + 0.0722f * b;
	}

	public static int lerpArgb(int c0, int c1, float t) {
		float u = Math.max(0.0f, Math.min(1.0f, t));
		int a0 = (c0 >>> 24) & 0xFF;
		int r0 = (c0 >>> 16) & 0xFF;
		int g0 = (c0 >>> 8) & 0xFF;
		int b0 = c0 & 0xFF;

		int a1 = (c1 >>> 24) & 0xFF;
		int r1 = (c1 >>> 16) & 0xFF;
		int g1 = (c1 >>> 8) & 0xFF;
		int b1 = c1 & 0xFF;

		int a = Math.round(a0 + (a1 - a0) * u);
		int r = Math.round(r0 + (r1 - r0) * u);
		int g = Math.round(g0 + (g1 - g0) * u);
		int b = Math.round(b0 + (b1 - b0) * u);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	private static boolean inGamut(float l, float a, float b) {
		if (l < 0.0f || l > 1.0f) {
			return false;
		}
		double lC = l + 0.3963377774 * a + 0.2158037573 * b;
		double mC = l - 0.1055613458 * a - 0.0638541728 * b;
		double sC = l - 0.0894841775 * a - 1.2914855480 * b;
		double lLin = lC * lC * lC;
		double mLin = mC * mC * mC;
		double sLin = sC * sC * sC;
		double r = +4.0767416621 * lLin - 3.3077115913 * mLin + 0.2309699292 * sLin;
		double g = -1.2684380046 * lLin + 2.6097574011 * mLin - 0.3413193965 * sLin;
		double bl = -0.0041960863 * lLin - 0.7034186147 * mLin + 1.7076147010 * sLin;
		return r >= -0.001 && r <= 1.001 && g >= -0.001 && g <= 1.001 && bl >= -0.001 && bl <= 1.001;
	}

	private static float srgbToLinear(int channel) {
		double c = channel / 255.0;
		return (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
	}

	private static int linearToSrgb(double linear) {
		double c = Math.max(0.0, Math.min(1.0, linear));
		double srgb = c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1.0 / 2.4) - 0.055;
		return Math.max(0, Math.min(255, (int) Math.round(srgb * 255.0)));
	}
}
