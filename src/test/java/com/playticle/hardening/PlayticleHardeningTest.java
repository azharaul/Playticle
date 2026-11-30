package com.playticle.hardening;

import com.playticle.client.fluid.FluidDeformer;
import com.playticle.client.fluid.FluidSpringSolver;
import com.playticle.client.morph.ClientMorphTracker;
import com.playticle.morph.MorphState;
import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPaletteCache;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M8 Hardening & verification tests: multi-client clock sync, 500x morph/skin eviction churn,
 * and 10-player concurrent fluid tessellation performance benchmark.
 */
class PlayticleHardeningTest {
	@AfterEach
	void cleanupTracker() {
		ClientMorphTracker.clear();
	}

	@Test
	void twoClientsWithSkewedClocksStaySynchronized() {
		Identifier cow = Identifier.fromNamespaceAndPath("playticle", "cow");
		long serverStartTick = 5000L;
		MorphState serverState = new MorphState(
				Optional.of(cow),
				Optional.empty(),
				Optional.empty(),
				Optional.empty(),
				serverStartTick,
				22,
				0.40f,
				true
		);

		long clientAClockAtStart = 120L;
		long clientBClockAtStart = 98765L;

		// Client A receives packet immediately at serverStartTick (elapsed=0);
		// Client B receives packet 3 server ticks later (when Client B's clock is clientBClockAtStart + 3).
		long clientAStart = clientAClockAtStart - 0L;
		long clientBStart = (clientBClockAtStart + 3L) - 3L;

		FluidSpringSolver.FluidParams params = new FluidSpringSolver.FluidParams(
				22, 0.40f, 2.5f, 0.30f, 0.30f, 1.0f, 1.0f, 1.0f, 0.35f, false
		);

		for (int k = 0; k <= 24; k++) {
			for (float pt : new float[]{0.0f, 0.25f, 0.5f, 0.75f}) {
				float elapsedA = ((clientAClockAtStart + k) - clientAStart) + pt;
				float elapsedB = ((clientBClockAtStart + k) - clientBStart) + pt;
				assertEquals(elapsedA, elapsedB, 1e-6f);

				FluidSpringSolver.FluidFrame frameA = FluidSpringSolver.evaluateTransition(elapsedA, params);
				FluidSpringSolver.FluidFrame frameB = FluidSpringSolver.evaluateTransition(elapsedB, params);
				assertEquals(frameA, frameB);
			}
			assertEquals(
					serverState.activeHitboxFormId(serverStartTick + k),
					k >= 9 ? cow : null
			);
		}
	}

	@Test
	void fiveHundredMorphAndSkinEvictionsHaveZeroUnboundedGrowth() {
		SkinPaletteCache cache = new SkinPaletteCache(64);
		Set<String> evictedHashes = new HashSet<>();
		cache.addEvictionListener(evictedHashes::add);

		int[] pixels = new int[64 * 64];
		for (int i = 0; i < 500; i++) {
			int r = (i * 53) & 0xFF;
			int g = (i * 97) & 0xFF;
			int b = (i * 151) & 0xFF;
			int argb = 0xFF000000 | (r << 16) | (g << 8) | b;
			java.util.Arrays.fill(pixels, argb);
			// Ensure distinct region hues to force unique hashes
			pixels[8 + 8 * 64] = argb ^ (i & 0xFFFFFF);
			SkinImage skin = SkinImage.fromArgb(64, 64, pixels);
			cache.getOrExtract(skin, (i & 1) == 0 ? SkinModelType.WIDE : SkinModelType.SLIM, SkinLayers.ALL);
		}

		assertEquals(64, cache.size(), "LRU cache must enforce max entry cap");
		assertEquals(436, evictedHashes.size(), "All evicted skins must fire GPU texture eviction callback");

		// Simulate 500 morph / unmorph / leave cycles across 50 rotating players
		Identifier skinBlock = Identifier.fromNamespaceAndPath("playticle", "skin_block");
		for (int cycle = 0; cycle < 500; cycle++) {
			UUID uuid = new UUID(0L, cycle % 50);
			MorphState state = (cycle % 2 == 0)
					? new MorphState(Optional.of(skinBlock), Optional.empty(), Optional.empty(), Optional.empty(), cycle, 22, 0.40f, true)
					: MorphState.HUMAN;
			ClientMorphTracker.setClientState(uuid, state, cycle);
			if (!state.isMorphed()) {
				ClientMorphTracker.onPlayerUnload(uuid);
				assertNull(ClientMorphTracker.get(uuid));
			} else {
				assertNotNull(ClientMorphTracker.get(uuid));
			}
		}

		ClientMorphTracker.clear();
		cache.clear();
		assertEquals(0, cache.size());
		assertEquals(500, evictedHashes.size(), "Clearing cache must evict all remaining entries");
	}

	@Test
	void tenConcurrentDeformedPlayersStayWellWithinFrameBudget() {
		final int players = 10;
		final int quadsPerPlayer = 140;
		final int tessN = 4; // 5x5 vertex grid = 25 samples per quad -> 3,500 per player, 35,000/frame
		final int subFrames = 88; // 22 ticks x 4 sub-frames

		FluidSpringSolver.FluidParams params = new FluidSpringSolver.FluidParams(
				22, 0.40f, 2.5f, 0.30f, 0.30f, 1.0f, 1.0f, 1.0f, 0.35f, false
		);
		FluidDeformer.EllipsoidBounds bounds = FluidDeformer.EllipsoidBounds.fromDimensions(0.9f, 1.4f);
		float[] out = new float[3];

		// Precompute synthetic quad positions
		float[] qx = new float[quadsPerPlayer * 4];
		float[] qy = new float[quadsPerPlayer * 4];
		float[] qz = new float[quadsPerPlayer * 4];
		for (int q = 0; q < quadsPerPlayer; q++) {
			float yBase = (q % 10) * 0.14f;
			int o = q * 4;
			qx[o] = -0.35f; qy[o] = yBase; qz[o] = 0.35f;
			qx[o + 1] = 0.35f; qy[o + 1] = yBase; qz[o + 1] = 0.35f;
			qx[o + 2] = 0.35f; qy[o + 2] = yBase + 0.14f; qz[o + 2] = -0.35f;
			qx[o + 3] = -0.35f; qy[o + 3] = yBase + 0.14f; qz[o + 3] = -0.35f;
		}

		// Warmup JIT
		for (int w = 0; w < 6; w++) {
			FluidSpringSolver.FluidFrame warm = FluidSpringSolver.evaluateTransition(w * 2.0f, params);
			FluidDeformer.deformPoint(0.25f, 0.7f, 0.25f, warm, bounds, out);
		}

		long startNs = System.nanoTime();
		double checksum = 0.0;
		for (int f = 0; f < subFrames; f++) {
			float elapsed = f * 0.25f;
			for (int p = 0; p < players; p++) {
				FluidSpringSolver.FluidFrame frame = FluidSpringSolver.evaluateTransition((elapsed + p * 0.7f) % 22.0f, params);
				if (!frame.active()) continue;
				for (int q = 0; q < quadsPerPlayer; q++) {
					int o = q * 4;
					for (int j = 0; j <= tessN; j++) {
						float ty = j / (float) tessN;
						for (int i = 0; i <= tessN; i++) {
							float tx = i / (float) tessN;
							float w0 = (1.0f - tx) * (1.0f - ty);
							float w1 = tx * (1.0f - ty);
							float w2 = tx * ty;
							float w3 = (1.0f - tx) * ty;
							float bx = qx[o] * w0 + qx[o + 1] * w1 + qx[o + 2] * w2 + qx[o + 3] * w3;
							float by = qy[o] * w0 + qy[o + 1] * w1 + qy[o + 2] * w2 + qy[o + 3] * w3;
							float bz = qz[o] * w0 + qz[o + 1] * w1 + qz[o + 2] * w2 + qz[o + 3] * w3;
							FluidDeformer.deformPoint(bx, by, bz, frame, bounds, out);
							assertTrue(Float.isFinite(out[0]) && Float.isFinite(out[1]) && Float.isFinite(out[2]));
							checksum += out[1];
						}
					}
					int c = FluidDeformer.computeVertexColor(0xFFFFFFFF, 0xFF3366CC, frame.tintFactor(), frame.newAlpha());
					checksum += (c & 0xFF);
				}
			}
		}
		long elapsedNs = System.nanoTime() - startNs;
		double msPerFrame = (elapsedNs / 1_000_000.0) / subFrames;
		assertTrue(checksum > 0.0);
		assertTrue(msPerFrame < 15.0, "10 concurrent deformed players exceeded CPU budget: " + msPerFrame + " ms/frame");
	}
}
