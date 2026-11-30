package com.playticle.fluid;

import com.playticle.client.fluid.FluidDeformer;
import com.playticle.client.fluid.FluidSpringSolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FluidSpringAndDeformerTest {
	private static FluidSpringSolver.FluidParams defaultParams() {
		return new FluidSpringSolver.FluidParams(
				22, 0.40f, 2.5f, 0.30f, 0.30f,
				1.0f, 1.0f, 1.0f, 0.35f, false
		);
	}

	@Test
	void springSolverIsDeterministicAcrossEvaluations() {
		FluidSpringSolver.FluidParams params = defaultParams();
		for (int i = 0; i <= 44; i++) {
			float t = i * 0.5f;
			FluidSpringSolver.FluidFrame a = FluidSpringSolver.evaluateTransition(t, params);
			FluidSpringSolver.FluidFrame b = FluidSpringSolver.evaluateTransition(t, params);
			assertEquals(a, b);
		}
	}

	@Test
	void transitionFollowsAnticipationCollapseSwapExpandSettleRest() {
		FluidSpringSolver.FluidParams params = defaultParams();

		FluidSpringSolver.FluidFrame ant = FluidSpringSolver.evaluateTransition(1.5f, params);
		assertTrue(ant.phaseName().contains("Anticipation"));
		assertTrue(ant.scaleY() < 1.0f, "Anticipation should squash down");
		assertEquals(1.0f, ant.oldAlpha(), 1e-4f);

		FluidSpringSolver.FluidFrame collapse = FluidSpringSolver.evaluateTransition(6.0f, params);
		assertTrue(collapse.phaseName().contains("Collapse"));
		assertTrue(collapse.blob() > 0.3f);

		FluidSpringSolver.FluidFrame swap = FluidSpringSolver.evaluateTransition(22 * 0.40f, params);
		assertTrue(swap.phaseName().contains("Swap"));
		assertTrue(swap.blob() > 0.90f, "Blob should peak near swap");
		assertEquals(1.0f, swap.oldAlpha() + swap.newAlpha(), 0.02f);

		float maxScaleAfterSwap = 0.0f;
		for (float t = 9.0f; t <= 16.0f; t += 0.25f) {
			FluidSpringSolver.FluidFrame f = FluidSpringSolver.evaluateTransition(t, params);
			maxScaleAfterSwap = Math.max(maxScaleAfterSwap, f.scaleY());
		}
		assertTrue(maxScaleAfterSwap > 1.12f, "Expand should overshoot > 1.0, got " + maxScaleAfterSwap);

		FluidSpringSolver.FluidFrame end = FluidSpringSolver.evaluateTransition(22.0f, params);
		assertFalse(end.active());
		assertEquals(1.0f, end.scaleY(), 1e-5f);
		assertEquals(0.0f, end.blob(), 1e-5f);
	}

	@Test
	void reducedMotionEliminatesWobbleAndSoftensAmplitude() {
		FluidSpringSolver.FluidParams normal = defaultParams();
		FluidSpringSolver.FluidParams reduced = new FluidSpringSolver.FluidParams(
				22, 0.40f, 2.5f, 0.30f, 0.30f,
				1.0f, 1.0f, 1.0f, 0.35f, true
		);
		FluidSpringSolver.FluidFrame fNorm = FluidSpringSolver.evaluateTransition(11.0f, normal);
		FluidSpringSolver.FluidFrame fRed = FluidSpringSolver.evaluateTransition(11.0f, reduced);
		assertEquals(0.0f, fRed.wobbleAmp(), 1e-5f);
		assertTrue(fRed.blob() < fNorm.blob());
	}

	@Test
	void deformerPreservesVolumeClampGroundAndTints() {
		FluidSpringSolver.FluidFrame squashOnly = new FluidSpringSolver.FluidFrame(
				"Anticipation", 0.64f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f, true
		);
		FluidDeformer.EllipsoidBounds bounds = FluidDeformer.EllipsoidBounds.fromDimensions(1.0f, 1.0f);
		float[] out = new float[3];
		FluidDeformer.deformPoint(0.5f, 1.0f, 0.5f, squashOnly, bounds, out);
		assertEquals(0.5f / 0.8f, out[0], 1e-4f);
		assertEquals(0.64f, out[1], 1e-4f);
		assertEquals(0.5f / 0.8f, out[2], 1e-4f);

		FluidSpringSolver.FluidFrame blobSag = new FluidSpringSolver.FluidFrame(
				"Swap", 0.7f, 1.0f, 0.2f, 0.4f, 0.5f, 0.5f, 0.35f, 1.0f, true
		);
		FluidDeformer.deformPoint(0.2f, 0.01f, 0.2f, blobSag, bounds, out);
		assertTrue(out[1] >= 0.0f, "Ground sag must keep feet >= 0");

		int tinted = FluidDeformer.computeVertexColor(0xFFFFFFFF, 0xFFFF0000, 0.5f, 0.5f);
		assertEquals(128, (tinted >>> 24) & 0xFF);
		assertEquals(255, (tinted >>> 16) & 0xFF);
		assertEquals(128, (tinted >>> 8) & 0xFF);
	}

	@Test
	void landingSquashThresholdsScalesAndSettlesCleanly() {
		FluidSpringSolver.FluidParams params = defaultParams();
		// Normal 1-block drops & flat jumps (~0.38-0.44 blocks/tick) must NOT trigger landing squash
		assertEquals(0.0f, FluidSpringSolver.normalizeLandingImpact(0.42, 0.50f), 1e-5f);
		float small = FluidSpringSolver.normalizeLandingImpact(0.56, 0.50f);
		float large = FluidSpringSolver.normalizeLandingImpact(1.40, 0.50f);
		assertTrue(small >= 0.15f && small < large);
		assertEquals(1.0f, large, 1e-5f);

		float minScale = 1.0f;
		float maxScale = 1.0f;
		for (float t = 0.5f; t < FluidSpringSolver.LANDING_DURATION_TICKS - 0.5f; t += 0.5f) {
			FluidSpringSolver.FluidFrame f = FluidSpringSolver.evaluateLandingSquash(t, large, params);
			assertTrue(f.active());
			minScale = Math.min(minScale, f.scaleY());
			maxScale = Math.max(maxScale, f.scaleY());
			assertEquals(0.0f, f.blob(), 1e-5f);
			assertEquals(0.0f, f.groundSag(), 1e-5f);
		}
		assertTrue(minScale < 0.85f, "Landing squash should compress vertically, minScale=" + minScale);
		assertTrue(maxScale > 1.02f, "Landing rebound should slightly overshoot 1.0, maxScale=" + maxScale);

		FluidSpringSolver.FluidFrame rest = FluidSpringSolver.evaluateLandingSquash(FluidSpringSolver.LANDING_DURATION_TICKS, large, params);
		assertFalse(rest.active());
		assertEquals(1.0f, rest.scaleY(), 1e-5f);
	}
}
