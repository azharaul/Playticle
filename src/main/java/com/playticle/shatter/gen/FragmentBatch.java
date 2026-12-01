package com.playticle.shatter.gen;

import java.util.Arrays;

/**
 * Pooled struct-of-arrays container holding deterministic fragment spawn parameters.
 * Zero per-fragment object allocations during generation or spawning.
 */
public final class FragmentBatch {
	public float[] x;
	public float[] y;
	public float[] z;
	public float[] vx;
	public float[] vy;
	public float[] vz;
	public float[] size;
	public float[] spinSpeed;
	public float[] homeX;
	public float[] homeY;
	public float[] homeZ;
	public int[] colorArgb;
	public int[] lifetimeTicks;
	public boolean[] bigChunk;
	public boolean[] gatherEligible;
	public BodyPart[] sourcePart;
	public int count;

	public FragmentBatch(int initialCapacity) {
		int cap = Math.max(16, initialCapacity);
		this.x = new float[cap];
		this.y = new float[cap];
		this.z = new float[cap];
		this.vx = new float[cap];
		this.vy = new float[cap];
		this.vz = new float[cap];
		this.size = new float[cap];
		this.spinSpeed = new float[cap];
		this.homeX = new float[cap];
		this.homeY = new float[cap];
		this.homeZ = new float[cap];
		this.colorArgb = new int[cap];
		this.lifetimeTicks = new int[cap];
		this.bigChunk = new boolean[cap];
		this.gatherEligible = new boolean[cap];
		this.sourcePart = new BodyPart[cap];
	}

	public void ensureCapacity(int required) {
		if (required <= x.length) {
			return;
		}
		int newCap = Math.max(required, x.length * 2);
		x = Arrays.copyOf(x, newCap);
		y = Arrays.copyOf(y, newCap);
		z = Arrays.copyOf(z, newCap);
		vx = Arrays.copyOf(vx, newCap);
		vy = Arrays.copyOf(vy, newCap);
		vz = Arrays.copyOf(vz, newCap);
		size = Arrays.copyOf(size, newCap);
		spinSpeed = Arrays.copyOf(spinSpeed, newCap);
		homeX = Arrays.copyOf(homeX, newCap);
		homeY = Arrays.copyOf(homeY, newCap);
		homeZ = Arrays.copyOf(homeZ, newCap);
		colorArgb = Arrays.copyOf(colorArgb, newCap);
		lifetimeTicks = Arrays.copyOf(lifetimeTicks, newCap);
		bigChunk = Arrays.copyOf(bigChunk, newCap);
		gatherEligible = Arrays.copyOf(gatherEligible, newCap);
		sourcePart = Arrays.copyOf(sourcePart, newCap);
	}

	public void clear() {
		this.count = 0;
	}
}
