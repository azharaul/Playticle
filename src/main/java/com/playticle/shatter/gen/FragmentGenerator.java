package com.playticle.shatter.gen;

import com.playticle.skin.OklabColor;

import java.util.Random;

/**
 * Deterministic, pure-Java generator for Stage 1 (Crumble) and Stage 2 (Break) skin-colored fragments.
 */
public final class FragmentGenerator {
	public record Params(
			float fallDistance,
			float breakFallDistance,
			float crumbleStartFallDistance,
			int baseFragments,
			int maxFragmentsPerEvent,
			float sizeScale,
			int baseLifetimeTicks,
			boolean gatherEnabled,
			float gatherFraction,
			boolean fatal,
			boolean reducedMotion,
			float bodyYawDeg,
			float lightnessJitterFraction
	) {
		public static Params defaultsForBreak(float fallDistance, boolean fatal) {
			return new Params(fallDistance, 14.0f, 10.0f, 90, 400, 1.0f, 60, true, 0.85f, fatal, false, 0.0f, 0.12f);
		}
	}

	private FragmentGenerator() {}

	public static float computeIntensity(float fallDistance, float breakFallDistance) {
		float raw = (fallDistance - breakFallDistance) / 20.0f + 1.0f;
		return Math.max(1.0f, Math.min(2.5f, raw));
	}

	public static int computeBreakCount(Params params) {
		float intensity = computeIntensity(params.fallDistance(), params.breakFallDistance());
		float mult = params.reducedMotion() ? 0.5f : 1.0f;
		int count = Math.round(params.baseFragments() * intensity * mult);
		return Math.max(1, Math.min(params.maxFragmentsPerEvent(), count));
	}

	public static int computeCrumbleCountPerTick(float fallDistance, float crumbleStartFallDistance, boolean reducedMotion, Random rng) {
		if (reducedMotion || fallDistance <= crumbleStartFallDistance) {
			return 0;
		}
		float extra = Math.max(0.0f, fallDistance - crumbleStartFallDistance);
		float avg = 1.0f + Math.min(3.0f, extra / 8.0f);
		int whole = (int) Math.floor(avg);
		float frac = avg - whole;
		int count = whole + (rng.nextFloat() < frac ? 1 : 0);
		return Math.max(1, Math.min(4, count));
	}

	/**
	 * Generates Stage 2 Break impact fragments into {@code out}.
	 */
	public static void generateBreak(
			SkinSampler sampler,
			BodyLayout layout,
			long seed,
			Params params,
			FragmentBatch out
	) {
		out.clear();
		Random rng = new Random(seed);
		float intensity = computeIntensity(params.fallDistance(), params.breakFallDistance());
		int count = computeBreakCount(params);
		out.ensureCapacity(count);

		float[] pt = new float[6];
		float[] localPt = new float[3];
		float visScale = layout.visualHeightScale();
		float speedScale = params.reducedMotion() ? 0.55f : 1.0f;
		float centerY = layout.centerY();
		int minLife = Math.max(20, params.baseLifetimeTicks() - 20);
		int lifeSpan = Math.max(1, (params.baseLifetimeTicks() + 20) - minLife);

		int faceCount = sampler.hasHumanFace() ? Math.min(count, 1 + rng.nextInt(3)) : 0;
		BodyLayout.PartBox headBox = layout.headOrPrimaryBox();

		for (int i = 0; i < count; i++) {
			boolean forceFace = i < faceCount;
			BodyLayout.PartBox box = forceFace ? headBox : layout.pickVolumeWeightedPart(rng);
			layout.samplePointWithLocal(box, false, params.bodyYawDeg(), rng, pt, localPt);

			float px = pt[0];
			float py = pt[1] * visScale;
			float pz = pt[2];

			boolean isChunk = !forceFace && rng.nextFloat() < 0.08f; // ~8% (within 6-10% spec)
			int baseArgb;
			if (forceFace) {
				baseArgb = sampler.sampleFacePixel(rng);
			} else if (isChunk) {
				baseArgb = sampler.sample2x2Average(box.part(), rng);
			} else {
				baseArgb = sampler.sample(box.part(), rng);
			}

			int finalArgb = applyLightnessJitter(baseArgb, rng, params.lightnessJitterFraction());
			float baseSize = isChunk
					? (0.15f + rng.nextFloat() * 0.10f)
					: (0.05f + rng.nextFloat() * 0.09f);
			float size = baseSize * params.sizeScale();

			// Outward burst direction with upward bias, then normalized strictly into [0.15, 0.60] * intensity
			float dx = px + (rng.nextFloat() - 0.5f) * 0.65f;
			float dy = (py - centerY) + 0.35f + rng.nextFloat() * 0.45f;
			float dz = pz + (rng.nextFloat() - 0.5f) * 0.65f;
			float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (len < 1e-4f) {
				dx = rng.nextFloat() - 0.5f;
				dy = 0.8f;
				dz = rng.nextFloat() - 0.5f;
				len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
			}
			float targetSpeed = (0.15f + rng.nextFloat() * 0.45f) * intensity * speedScale;
			float invLen = targetSpeed / Math.max(1e-4f, len);

			out.x[i] = px;
			out.y[i] = py;
			out.z[i] = pz;
			out.homeX[i] = localPt[0] * visScale;
			out.homeY[i] = localPt[1] * visScale;
			out.homeZ[i] = localPt[2] * visScale;
			out.vx[i] = dx * invLen;
			out.vy[i] = dy * invLen;
			out.vz[i] = dz * invLen;
			out.size[i] = size;
			out.spinSpeed[i] = (params.reducedMotion() ? 0.08f : 0.32f) * (rng.nextFloat() * 2.0f - 1.0f);
			out.colorArgb[i] = finalArgb;
			out.lifetimeTicks[i] = minLife + rng.nextInt(lifeSpan + 1);
			out.bigChunk[i] = isChunk;
			out.gatherEligible[i] = !params.fatal() && params.gatherEnabled() && !params.reducedMotion()
					&& rng.nextFloat() < params.gatherFraction();
			out.sourcePart[i] = box.part();
		}
		out.count = count;
	}

	/**
	 * Generates Stage 1 Crumble surface fragments peeling off the body mid-fall.
	 */
	public static void generateCrumble(
			SkinSampler sampler,
			BodyLayout layout,
			long seed,
			float entityVx,
			float entityVy,
			float entityVz,
			float bodyYawDeg,
			float fallDistance,
			float crumbleStartFallDistance,
			float sizeScale,
			boolean reducedMotion,
			FragmentBatch out
	) {
		out.clear();
		Random rng = new Random(seed);
		int count = computeCrumbleCountPerTick(fallDistance, crumbleStartFallDistance, reducedMotion, rng);
		if (count <= 0) {
			return;
		}
		out.ensureCapacity(count);
		float[] pt = new float[6];
		for (int i = 0; i < count; i++) {
			BodyLayout.PartBox box = layout.pickVolumeWeightedPart(rng);
			layout.samplePoint(box, true, bodyYawDeg, rng, pt);
			int raw = sampler.sample(box.part(), rng);
			int jittered = applyLightnessJitter(raw, rng, 0.12f);

			float drift = 0.025f + rng.nextFloat() * 0.045f;
			out.x[i] = pt[0] + pt[3] * 0.02f;
			out.y[i] = pt[1] + pt[4] * 0.02f;
			out.z[i] = pt[2] + pt[5] * 0.02f;
			// Inherit ~40% of player velocity + outward surface drift
			out.vx[i] = entityVx * 0.40f + pt[3] * drift + (rng.nextFloat() - 0.5f) * 0.03f;
			out.vy[i] = entityVy * 0.40f + pt[4] * drift * 0.5f + rng.nextFloat() * 0.02f;
			out.vz[i] = entityVz * 0.40f + pt[5] * drift + (rng.nextFloat() - 0.5f) * 0.03f;
			out.size[i] = (0.055f + rng.nextFloat() * 0.075f) * sizeScale;
			out.spinSpeed[i] = 0.24f * (rng.nextFloat() * 2.0f - 1.0f);
			out.colorArgb[i] = jittered;
			out.lifetimeTicks[i] = 22 + rng.nextInt(18);
			out.bigChunk[i] = false;
			out.gatherEligible[i] = false;
			out.sourcePart[i] = box.part();
		}
		out.count = count;
	}

	/**
	 * Generates mid-air full-body voxel dispersion shards (both initial burst and trailing falling stream).
	 */
	public static void generateAirDisperse(
			SkinSampler sampler,
			BodyLayout layout,
			long seed,
			float entityVx,
			float entityVy,
			float entityVz,
			float bodyYawDeg,
			float sizeScale,
			int count,
			boolean initialPop,
			FragmentBatch out
	) {
		out.clear();
		if (count <= 0) {
			return;
		}
		Random rng = new Random(seed);
		out.ensureCapacity(count);
		float[] pt = new float[6];
		float centerY = layout.centerY();

		for (int i = 0; i < count; i++) {
			BodyLayout.PartBox box = layout.pickVolumeWeightedPart(rng);
			layout.samplePoint(box, !initialPop, bodyYawDeg, rng, pt);
			int raw = sampler.sample(box.part(), rng);
			int jittered = applyLightnessJitter(raw, rng, 0.12f);

			float dx = pt[0];
			float dy = pt[1] - centerY;
			float dz = pt[2];
			float spread = initialPop ? (0.10f + rng.nextFloat() * 0.16f) : (0.03f + rng.nextFloat() * 0.05f);

			out.x[i] = pt[0] + (rng.nextFloat() - 0.5f) * (initialPop ? 0.35f : 0.25f);
			out.y[i] = pt[1] + (rng.nextFloat() - 0.5f) * 0.20f;
			out.z[i] = pt[2] + (rng.nextFloat() - 0.5f) * (initialPop ? 0.35f : 0.25f);
			out.vx[i] = entityVx * 0.65f + dx * spread + (rng.nextFloat() - 0.5f) * 0.06f;
			out.vy[i] = entityVy * (initialPop ? 0.55f : 0.60f) + dy * spread * 0.5f + rng.nextFloat() * 0.06f;
			out.vz[i] = entityVz * 0.65f + dz * spread + (rng.nextFloat() - 0.5f) * 0.06f;
			out.size[i] = ((initialPop && rng.nextFloat() < 0.10f) ? 0.14f : (0.065f + rng.nextFloat() * 0.075f)) * sizeScale;
			out.spinSpeed[i] = 0.28f * (rng.nextFloat() * 2.0f - 1.0f);
			out.colorArgb[i] = jittered;
			out.lifetimeTicks[i] = initialPop ? (22 + rng.nextInt(14)) : (12 + rng.nextInt(10));
			out.bigChunk[i] = initialPop;
			out.gatherEligible[i] = false;
			out.sourcePart[i] = box.part();
		}
		out.count = count;
	}

	/**
	 * Generates Preview 1 vertical-peel voxels specifically from the active height slice {@code [bandMinNorm, bandMaxNorm]}
	 * ({@code 0.0} = feet, {@code 1.0} = crown of head) so particles match the exact body part currently peeling off.
	 */
	public static void generatePeelBand(
			SkinSampler sampler,
			BodyLayout layout,
			long seed,
			float bandMinNorm,
			float bandMaxNorm,
			float entityVx,
			float entityVy,
			float entityVz,
			float bodyYawDeg,
			float sizeScale,
			int count,
			FragmentBatch out
	) {
		out.clear();
		if (count <= 0) {
			return;
		}
		Random rng = new Random(seed);
		out.ensureCapacity(count);
		float maxBoxY = layout.maxBoxY();
		float visScale = layout.visualHeightScale();
		float lo = Math.max(0.0f, Math.min(bandMinNorm, bandMaxNorm)) * maxBoxY;
		float hi = Math.min(maxBoxY, Math.max(bandMinNorm, bandMaxNorm) * maxBoxY);
		if (hi <= lo + 1.0E-3f) {
			lo = Math.max(0.0f, hi - 0.14f);
		}

		float[] pt = new float[6];
		float[] localPt = new float[3];
		for (int i = 0; i < count; i++) {
			BodyPart part = layout.samplePointInBand(lo, hi, bodyYawDeg, rng, pt, localPt);
			int raw = (part == BodyPart.HEAD && sampler.hasHumanFace() && rng.nextFloat() < 0.35f)
					? sampler.sampleFacePixel(rng)
					: sampler.sample(part, rng);
			int jittered = applyLightnessJitter(raw, rng, 0.12f);

			float peelSpread = 0.022f + rng.nextFloat() * 0.032f;
			float phaseAngle = rng.nextFloat() * (float) (Math.PI * 2.0);
			float sway = 0.018f + rng.nextFloat() * 0.024f;

			out.x[i] = pt[0] + pt[3] * 0.025f;
			out.y[i] = pt[1] * visScale + rng.nextFloat() * 0.05f;
			out.z[i] = pt[2] + pt[5] * 0.025f;
			out.homeX[i] = localPt[0] * visScale;
			out.homeY[i] = localPt[1] * visScale;
			out.homeZ[i] = localPt[2] * visScale;
			boolean isWetClump = rng.nextFloat() < 0.22f;
			// Upward aerodynamic blast + outward peel scatter as wind shears falling wet sand
			out.vx[i] = entityVx * 0.50f + pt[3] * peelSpread + (float) Math.cos(phaseAngle) * sway;
			out.vy[i] = entityVy * 0.34f + 0.068f + rng.nextFloat() * 0.065f;
			out.vz[i] = entityVz * 0.50f + pt[5] * peelSpread + (float) Math.sin(phaseAngle) * sway;
			out.size[i] = (isWetClump ? (0.105f + rng.nextFloat() * 0.045f) : (0.052f + rng.nextFloat() * 0.052f)) * sizeScale;
			out.spinSpeed[i] = (isWetClump ? 0.16f : 0.28f) * (rng.nextFloat() * 2.0f - 1.0f);
			out.colorArgb[i] = jittered;
			out.lifetimeTicks[i] = 22 + rng.nextInt(16);
			out.bigChunk[i] = isWetClump;
			out.gatherEligible[i] = false;
			out.sourcePart[i] = part;
		}
		out.count = count;
	}

	/**
	 * Applies up to {@code ±jitterFraction} lightness variation in OKLab L while leaving hue unchanged.
	 */
	public static int applyLightnessJitter(int argb, Random rng, float jitterFraction) {
		if (jitterFraction <= 0.0f) {
			return argb | 0xFF000000;
		}
		OklabColor lab = OklabColor.fromArgb(argb);
		float maxDelta = Math.min(0.115f, Math.max(0.05f, lab.l() * jitterFraction));
		float delta;
		if (lab.l() < 0.04f && lab.chroma() < 0.015f) {
			// Pure-black skins receive subtle dark charcoal highlights so shards stay readable
			delta = rng.nextFloat() * Math.min(0.08f, jitterFraction);
		} else {
			delta = (rng.nextFloat() * 2.0f - 1.0f) * maxDelta;
		}
		float minL = lab.chroma() > 0.02f ? 0.04f : 0.0f;
		float maxL = lab.chroma() > 0.02f ? 0.96f : 0.98f;
		float targetL = Math.max(minL, Math.min(maxL, lab.l() + delta));
		return lab.withLightness(targetL).toOpaqueArgb();
	}
}
