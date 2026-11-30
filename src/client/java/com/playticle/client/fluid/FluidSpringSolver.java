package com.playticle.client.fluid;

import com.playticle.config.PlayticleConfig;

/**
 * Deterministic semi-implicit Euler spring solver at fixed 20 Hz ticks,
 * interpolated by partial tick for smooth 30-240+ FPS animation.
 */
public final class FluidSpringSolver {
	private static final float FIXED_DT = 0.05f; // 20 Hz tick
	public static final int LANDING_DURATION_TICKS = 26;

	public record FluidParams(
			int durationTicks,
			float swapFraction,
			float frequencyHz,
			float dampingRatio,
			float overshoot,
			float squashiness,
			float wobbleAmplitude,
			float blobness,
			float tintAmount,
			boolean reducedMotion
	) {
		public static FluidParams fromConfig(PlayticleConfig cfg) {
			return new FluidParams(
					cfg.transitionTicks,
					cfg.swapFraction,
					cfg.springFrequencyHz,
					cfg.dampingRatio,
					cfg.overshoot,
					cfg.squashiness,
					cfg.wobbleAmplitude,
					cfg.blobness,
					cfg.tintAmount,
					cfg.reducedMotion
			);
		}
	}

	public record FluidFrame(
			String phaseName,
			float scaleY,
			float blob,
			float wobbleAmp,
			float wobblePhaseTime,
			float oldAlpha,
			float newAlpha,
			float tintFactor,
			float groundSag,
			boolean active
	) {
		public static final FluidFrame REST = new FluidFrame(
				"Rest", 1.0f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, false
		);
	}

	private record TickSample(float scaleY, float wobbleAmp, float blob) {}

	private FluidSpringSolver() {}

	public static FluidFrame evaluateTransition(float elapsedTicks, FluidParams params) {
		int dur = Math.max(4, params.durationTicks());
		if (elapsedTicks < 0.0f || elapsedTicks >= dur) {
			return FluidFrame.REST;
		}

		float u = Math.max(0.0f, Math.min(1.0f, elapsedTicks / dur));
		int tick0 = Math.max(0, Math.min(dur - 1, (int) Math.floor(elapsedTicks)));
		int tick1 = Math.min(dur, tick0 + 1);
		float frac = Math.max(0.0f, Math.min(1.0f, elapsedTicks - tick0));

		TickSample s0 = stepEulerToTick(tick0, dur, params);
		TickSample s1 = stepEulerToTick(tick1, dur, params);

		float scaleY = lerp(s0.scaleY(), s1.scaleY(), frac);
		float wobbleAmp = lerp(s0.wobbleAmp(), s1.wobbleAmp(), frac);
		float blob = lerp(s0.blob(), s1.blob(), frac);

		// End-of-transition smooth settle envelope so there is zero snap at tick == dur
		if (u > 0.86f) {
			float settleT = smoothstep(0.86f, 1.0f, u);
			scaleY = lerp(scaleY, 1.0f, settleT);
			wobbleAmp *= (1.0f - settleT);
			blob *= (1.0f - settleT);
		}

		if (params.reducedMotion()) {
			scaleY = lerp(1.0f, scaleY, 0.45f);
			wobbleAmp = 0.0f;
			blob *= 0.65f;
		}

		scaleY = Math.max(0.35f, Math.min(1.85f, scaleY));

		// Crossfade window centered around swapFraction (~2-3 ticks overlap)
		float swapU = params.swapFraction();
		float halfOverlap = Math.max(0.045f, 1.25f / dur);
		float oldAlpha;
		float newAlpha;
		if (u <= swapU - halfOverlap) {
			oldAlpha = 1.0f;
			newAlpha = 0.0f;
		} else if (u >= swapU + halfOverlap) {
			oldAlpha = 0.0f;
			newAlpha = 1.0f;
		} else {
			float cf = smoothstep(swapU - halfOverlap, swapU + halfOverlap, u);
			// Slight boost during middle of crossfade so translucent overlap stays solid-looking
			oldAlpha = 1.0f - cf;
			newAlpha = cf;
		}

		float tintFactor = Math.max(0.0f, Math.min(1.0f, blob * params.tintAmount())) * (params.reducedMotion() ? 0.5f : 1.0f);
		float groundSag = blob;
		String phase = classifyPhase(u, swapU, halfOverlap);

		return new FluidFrame(
				phase,
				scaleY,
				blob,
				wobbleAmp,
				elapsedTicks * FIXED_DT,
				oldAlpha,
				newAlpha,
				tintFactor,
				groundSag,
				true
		);
	}

	/**
	 * Normalizes downward landing velocity above {@code threshold} into a clamped {@code [0.15, 1.0]} impact factor,
	 * returning {@code 0.0f} below threshold.
	 */
	public static float normalizeLandingImpact(double downSpeed, float threshold) {
		if (downSpeed <= threshold) {
			return 0.0f;
		}
		double scaled = (downSpeed - threshold) / 0.85 + 0.22;
		return (float) Math.max(0.15, Math.min(1.0, scaled));
	}

	/**
	 * Evaluates a slime-like melt-splat-and-rebound landing pulse: the body squashes flat & wide
	 * into a wobbling puddle on impact, lingers briefly while melted, then springs elastically back to shape.
	 */
	public static FluidFrame evaluateLandingSquash(float elapsedTicks, float impactSpeed, FluidParams params) {
		int dur = LANDING_DURATION_TICKS;
		if (elapsedTicks < 0.0f || elapsedTicks >= dur) {
			return FluidFrame.REST;
		}
		float strength = Math.max(0.20f, Math.min(1.0f, impactSpeed)) * params.squashiness() * (params.reducedMotion() ? 0.4f : 1.0f);
		float u = Math.max(0.0f, Math.min(1.0f, elapsedTicks / dur));

		float minScaleY = Math.max(0.24f, lerp(0.56f, 0.24f, Math.min(1.0f, strength)));
		float scaleY;
		float blob;
		if (u < 0.14f) {
			// Rapid slime impact splat (ticks 0..3.6)
			float t = smoothstep(0.0f, 0.14f, u);
			scaleY = lerp(1.0f, minScaleY, t);
			blob = t * lerp(0.45f, 0.92f, strength);
		} else if (u < 0.40f) {
			// Puddle hold & gentle spread melt (ticks 3.6..10.4)
			float t = smoothstep(0.14f, 0.40f, u);
			scaleY = lerp(minScaleY, minScaleY + 0.10f, t);
			blob = lerp(lerp(0.45f, 0.92f, strength), lerp(0.40f, 0.84f, strength), t);
		} else {
			// Elastic spring reform with rubber overshoot back to 1.0 (ticks 10.4..26)
			int reformTicks = Math.max(1, dur - Math.round(dur * 0.40f));
			float localTick = elapsedTicks - Math.round(dur * 0.40f);
			int tick0 = Math.max(0, Math.min(reformTicks - 1, (int) Math.floor(localTick)));
			int tick1 = Math.min(reformTicks, tick0 + 1);
			float frac = Math.max(0.0f, Math.min(1.0f, localTick - tick0));
			float s0 = stepLandingReformToTick(tick0, minScaleY + 0.10f, strength, params);
			float s1 = stepLandingReformToTick(tick1, minScaleY + 0.10f, strength, params);
			scaleY = lerp(s0, s1, frac);
			float fade = 1.0f - smoothstep(0.40f, 0.80f, u);
			blob = fade * lerp(0.40f, 0.84f, strength);
			if (u > 0.80f) {
				scaleY = lerp(scaleY, 1.0f, smoothstep(0.80f, 1.0f, u));
			}
		}

		if (params.reducedMotion()) {
			blob *= 0.45f;
		}
		float groundSag = params.reducedMotion() ? 0.0f : Math.max(blob, Math.min(1.0f, blob * 1.15f));
		float wobbleAmp = params.reducedMotion()
				? 0.0f
				: strength * 0.65f * (float) Math.sin(Math.min(1.0f, u * 4.0f) * Math.PI * 0.5) * (float) Math.exp(-u * 2.4) * params.wobbleAmplitude();
		float tintFactor = Math.max(0.0f, Math.min(1.0f, blob * params.tintAmount() * 0.85f));

		return new FluidFrame(
				"Slime Landing",
				Math.max(0.24f, Math.min(1.38f, scaleY)),
				Math.max(0.0f, Math.min(1.0f, blob)),
				wobbleAmp,
				elapsedTicks * FIXED_DT,
				0.0f,
				1.0f,
				tintFactor,
				groundSag,
				true
		);
	}

	private static float stepLandingReformToTick(int targetTick, float startScaleY, float strength, FluidParams params) {
		float omega0 = (float) (2.0 * Math.PI * params.frequencyHz() * 1.05);
		float k = omega0 * omega0;
		float c = 2.0f * Math.max(0.22f, params.dampingRatio() * 1.05f) * omega0;

		float x = startScaleY;
		float v = (2.6f + 3.8f * strength) * Math.max(0.5f, params.squashiness());
		for (int t = 0; t < targetTick; t++) {
			float accel = -k * (x - 1.0f) - c * v;
			v += accel * FIXED_DT;
			x += v * FIXED_DT;
		}
		return x;
	}

	private static TickSample stepEulerToTick(int targetTick, int dur, FluidParams params) {
		float omega0 = (float) (2.0 * Math.PI * params.frequencyHz());
		float k = omega0 * omega0;
		float c = 2.0f * params.dampingRatio() * omega0;

		float swapTickFloat = dur * params.swapFraction();
		int antEndTick = Math.max(1, Math.round(dur * 0.14f));
		int swapTick = Math.max(antEndTick + 1, Math.round(swapTickFloat));

		float scaleX = 1.0f;
		float scaleV = 0.0f;

		float wobX = 0.0f;
		float wobV = 0.0f;
		float wobK = omega0 * omega0 * 1.35f;
		float wobC = 2.0f * Math.max(0.14f, params.dampingRatio() * 0.72f) * (float) Math.sqrt(wobK);

		for (int t = 0; t < targetTick; t++) {
			float u = (float) t / dur;
			float targetScale;
			if (t < antEndTick) {
				targetScale = 1.0f - 0.24f * params.squashiness();
			} else if (t < swapTick) {
				targetScale = Math.max(0.45f, 0.68f - 0.14f * params.squashiness());
			} else {
				targetScale = 1.0f;
			}

			// Kick spring upward at swap so Expand produces signature rubber overshoot (~30%)
			if (t == swapTick) {
				scaleV += (3.8f + 9.5f * params.overshoot()) * Math.max(0.4f, params.squashiness());
				wobV += 6.2f * params.wobbleAmplitude();
			} else if (t == antEndTick) {
				wobV += 2.6f * params.wobbleAmplitude();
			}

			float scaleAccel = -k * (scaleX - targetScale) - c * scaleV;
			scaleV += scaleAccel * FIXED_DT;
			scaleX += scaleV * FIXED_DT;

			float wobAccel = -wobK * wobX - wobC * wobV;
			wobV += wobAccel * FIXED_DT;
			wobX += wobV * FIXED_DT;
		}

		float uNow = (float) targetTick / dur;
		float blob = computeBlobCurve(uNow, params.swapFraction()) * params.blobness();
		float wobbleEnv = (float) Math.max(Math.abs(wobX), 0.15 * Math.abs(wobV) / Math.max(1.0, omega0))
				* params.wobbleAmplitude()
				* (float) Math.sin(Math.min(1.0f, uNow * 2.5f) * Math.PI * 0.5f);

		return new TickSample(scaleX, Math.min(1.6f, wobbleEnv), blob);
	}

	private static float computeBlobCurve(float u, float swapU) {
		float antU = 0.10f;
		float settleEndU = Math.min(0.88f, swapU + 0.34f);
		if (u <= antU) {
			return 0.0f;
		}
		if (u < swapU) {
			return smoothstep(antU, swapU, u);
		}
		if (u < settleEndU) {
			return 1.0f - smoothstep(swapU, settleEndU, u);
		}
		return 0.0f;
	}

	private static String classifyPhase(float u, float swapU, float halfOverlap) {
		if (u < 0.14f) return "1. Anticipation";
		if (u < swapU - halfOverlap) return "2. Collapse";
		if (u <= swapU + halfOverlap) return "3. Swap (Peak Blob)";
		if (u < 0.68f) return "4. Expand";
		return "5. Jelly Settle";
	}

	private static float smoothstep(float edge0, float edge1, float x) {
		if (edge1 <= edge0) return x >= edge1 ? 1.0f : 0.0f;
		float t = Math.max(0.0f, Math.min(1.0f, (x - edge0) / (edge1 - edge0)));
		return t * t * (3.0f - 2.0f * t);
	}

	private static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}
}
