package com.playticle.shatter.gen;

import java.util.Random;

/**
 * Pure-Java adaptive skin/form color sampler returning opaque ARGB ({@code 0xFFRRGGBB}) colors.
 */
public interface SkinSampler {
	/**
	 * Samples a single opaque pixel from the given body part's actual UV area (or form texture).
	 */
	int sample(BodyPart part, Random rng);

	/**
	 * Samples an averaged 2x2 neighborhood color from the given part for larger chunk fragments.
	 */
	default int sample2x2Average(BodyPart part, Random rng) {
		return sample(part, rng);
	}

	/**
	 * Samples an opaque eye/mouth/detail pixel from the player's 8x8 face region when applicable.
	 */
	default int sampleFacePixel(Random rng) {
		return sample(BodyPart.HEAD, rng);
	}

	/**
	 * Whether this sampler represents a human skin with recognizable 8x8 face pixels.
	 */
	default boolean hasHumanFace() {
		return false;
	}
}
