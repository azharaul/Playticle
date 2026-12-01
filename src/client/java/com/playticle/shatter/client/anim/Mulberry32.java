package com.playticle.shatter.client.anim;

/**
 * Deterministic 32-bit Mulberry32 PRNG matching the HTML5 reference preview.
 */
public final class Mulberry32 {
	private int state;

	public Mulberry32(long seed) {
		this.state = (int) (seed ^ (seed >>> 32));
	}

	public Mulberry32(int seed) {
		this.state = seed;
	}

	public float nextFloat() {
		state += 0x6D2B79F5;
		int t = state;
		t = (t ^ (t >>> 15)) * (t | 1);
		t ^= t + (t ^ (t >>> 7)) * (t | 61);
		long u = Integer.toUnsignedLong(t ^ (t >>> 14));
		return (float) (u / 4294967296.0);
	}
}
