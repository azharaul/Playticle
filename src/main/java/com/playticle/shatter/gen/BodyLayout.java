package com.playticle.shatter.gen;

import com.playticle.skin.SkinModelType;

import java.util.Random;

/**
 * Pure-Java 3D spawn volume layout (in blocks relative to entity feet {@code (0, 0, 0)} and yaw)
 * for humanoid classic/slim players and arbitrary morphed forms.
 */
public final class BodyLayout {
	public record PartBox(
			BodyPart part,
			float minX, float minY, float minZ,
			float maxX, float maxY, float maxZ,
			float volume
	) {
		public float width() {
			return maxX - minX;
		}

		public float height() {
			return maxY - minY;
		}

		public float depth() {
			return maxZ - minZ;
		}
	}

	private static final float PX = 1.0f / 16.0f;

	private final boolean humanoid;
	private final PartBox[] parts;
	private final float[] cumulativeVolume;
	private final float totalVolume;
	private final float width;
	private final float height;

	private BodyLayout(boolean humanoid, PartBox[] parts, float width, float height) {
		this.humanoid = humanoid;
		this.parts = parts;
		this.width = width;
		this.height = height;
		this.cumulativeVolume = new float[parts.length];
		float sum = 0.0f;
		for (int i = 0; i < parts.length; i++) {
			sum += Math.max(1e-5f, parts[i].volume());
			this.cumulativeVolume[i] = sum;
		}
		this.totalVolume = sum;
	}

	/**
	 * Standard humanoid player box volumes scaled by {@code 1/16}:
	 * head 8x8x8, torso 8x12x4, legs 4x12x4, arms 4x12x4 (3x12x4 when slim).
	 */
	public static BodyLayout human(SkinModelType modelType) {
		float armW = (modelType == SkinModelType.SLIM) ? 3.0f * PX : 4.0f * PX;
		PartBox rightLeg = box(BodyPart.RIGHT_LEG, -4.0f * PX, 0.0f, -2.0f * PX, 0.0f, 12.0f * PX, 2.0f * PX);
		PartBox leftLeg = box(BodyPart.LEFT_LEG, 0.0f, 0.0f, -2.0f * PX, 4.0f * PX, 12.0f * PX, 2.0f * PX);
		PartBox torso = box(BodyPart.TORSO, -4.0f * PX, 12.0f * PX, -2.0f * PX, 4.0f * PX, 24.0f * PX, 2.0f * PX);
		PartBox rightArm = box(BodyPart.RIGHT_ARM, -4.0f * PX - armW, 12.0f * PX, -2.0f * PX, -4.0f * PX, 24.0f * PX, 2.0f * PX);
		PartBox leftArm = box(BodyPart.LEFT_ARM, 4.0f * PX, 12.0f * PX, -2.0f * PX, 4.0f * PX + armW, 24.0f * PX, 2.0f * PX);
		PartBox head = box(BodyPart.HEAD, -4.0f * PX, 24.0f * PX, -4.0f * PX, 4.0f * PX, 32.0f * PX, 4.0f * PX);
		return new BodyLayout(true, new PartBox[]{head, torso, leftArm, rightArm, leftLeg, rightLeg}, 0.6f, 1.8f);
	}

	/**
	 * Box/ellipsoid approximation for morphed entity, block, or boat forms using form dimensions.
	 */
	public static BodyLayout morphed(float width, float height) {
		float w = Math.max(0.25f, width);
		float h = Math.max(0.25f, height);
		float hw = w * 0.5f;
		PartBox body = box(BodyPart.TORSO, -hw, 0.0f, -hw, hw, h, hw);
		return new BodyLayout(false, new PartBox[]{body}, w, h);
	}

	private static PartBox box(BodyPart part, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
		float vol = Math.abs((maxX - minX) * (maxY - minY) * (maxZ - minZ));
		return new PartBox(part, minX, minY, minZ, maxX, maxY, maxZ, vol);
	}

	public boolean isHumanoid() {
		return humanoid;
	}

	public PartBox[] parts() {
		return parts;
	}

	public float width() {
		return width;
	}

	public float height() {
		return height;
	}

	public float centerY() {
		return height * 0.5f;
	}

	public PartBox headOrPrimaryBox() {
		return parts[0];
	}

	public PartBox pickVolumeWeightedPart(Random rng) {
		float r = rng.nextFloat() * totalVolume;
		for (int i = 0; i < cumulativeVolume.length; i++) {
			if (r <= cumulativeVolume[i]) {
				return parts[i];
			}
		}
		return parts[parts.length - 1];
	}

	/**
	 * Samples an interior point (for Break) or surface point (for Crumble) in rotated local coordinates.
	 */
	public void samplePoint(PartBox box, boolean surfaceOnly, float yawDeg, Random rng, float[] outXyzNormal) {
		float lx;
		float ly;
		float lz;
		float nx = 0.0f;
		float ny = 0.0f;
		float nz = 0.0f;

		if (humanoid) {
			if (!surfaceOnly) {
				lx = lerp(box.minX(), box.maxX(), rng.nextFloat());
				ly = lerp(box.minY(), box.maxY(), rng.nextFloat());
				lz = lerp(box.minZ(), box.maxZ(), rng.nextFloat());
			} else {
				int face = rng.nextInt(6);
				lx = lerp(box.minX(), box.maxX(), rng.nextFloat());
				ly = lerp(box.minY(), box.maxY(), rng.nextFloat());
				lz = lerp(box.minZ(), box.maxZ(), rng.nextFloat());
				switch (face) {
					case 0 -> { lx = box.minX(); nx = -1.0f; }
					case 1 -> { lx = box.maxX(); nx = 1.0f; }
					case 2 -> { ly = box.minY(); ny = -1.0f; }
					case 3 -> { ly = box.maxY(); ny = 1.0f; }
					case 4 -> { lz = box.minZ(); nz = -1.0f; }
					default -> { lz = box.maxZ(); nz = 1.0f; }
				}
			}
		} else {
			// Smooth ellipsoid distribution for non-humanoid morphed forms
			double theta = rng.nextDouble() * Math.PI * 2.0;
			double cosPhi = rng.nextDouble() * 2.0 - 1.0;
			double sinPhi = Math.sqrt(Math.max(0.0, 1.0 - cosPhi * cosPhi));
			double r = surfaceOnly ? 1.0 : Math.cbrt(rng.nextDouble());
			double ux = sinPhi * Math.cos(theta);
			double uy = cosPhi;
			double uz = sinPhi * Math.sin(theta);
			float rx = Math.max(0.12f, width * 0.5f);
			float ry = Math.max(0.12f, height * 0.5f);
			lx = (float) (ux * rx * r);
			ly = (float) (ry + uy * ry * r);
			lz = (float) (uz * rx * r);
			nx = (float) ux;
			ny = (float) uy;
			nz = (float) uz;
		}

		// Rotate around Y to match Minecraft entity bodyYaw (facing +Z at yaw=0)
		double yawRad = Math.toRadians(-yawDeg);
		float cos = (float) Math.cos(yawRad);
		float sin = (float) Math.sin(yawRad);
		outXyzNormal[0] = lx * cos + lz * sin;
		outXyzNormal[1] = ly;
		outXyzNormal[2] = -lx * sin + lz * cos;
		outXyzNormal[3] = nx * cos + nz * sin;
		outXyzNormal[4] = ny;
		outXyzNormal[5] = -nx * sin + nz * cos;
	}

	private static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}
}
