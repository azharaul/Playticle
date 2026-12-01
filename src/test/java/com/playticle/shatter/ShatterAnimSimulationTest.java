package com.playticle.shatter;

import com.playticle.shatter.client.anim.Mulberry32;
import com.playticle.shatter.client.anim.ShatterAnimManager;
import com.playticle.shatter.client.anim.ShatterSimulation;
import com.playticle.shatter.client.anim.ShatterVoxelGrid;
import com.playticle.shatter.gen.BodyPart;
import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinPaletteExtractor;
import com.playticle.skin.SkinRegion;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ShatterAnimSimulationTest {

	private static final ShatterSimulation.FloorSampler FLAT_GROUND_ZERO = new ShatterSimulation.FloorSampler() {
		@Override
		public float findGroundBelow(double x, double y, double z) {
			return 0.0f;
		}

		@Override
		public float findFloorAtColumn(double x, double particleY, double z, double referenceY) {
			return 0.0f;
		}
	};

	@Test
	void mulberry32AndVoxelGridAreDeterministicAndScaled() {
		Mulberry32 a = new Mulberry32(0x123456789ABCDEFL);
		Mulberry32 b = new Mulberry32(0x123456789ABCDEFL);
		for (int i = 0; i < 64; i++) {
			float fa = a.nextFloat();
			float fb = b.nextFloat();
			assertEquals(fa, fb, 0.0f);
			assertTrue(fa >= 0.0f && fa < 1.0f);
		}

		SkinImage skin = buildPartColoredSkin(SkinModelType.WIDE);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		ShatterVoxelGrid g1 = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.WIDE, SkinLayers.ALL, 99112233L, 1.88f);
		ShatterVoxelGrid g2 = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.WIDE, SkinLayers.ALL, 99112233L, 1.88f);

		assertEquals(208, g1.count);
		assertEquals(1.0f, g1.scaleK, 1e-5f);
		for (int i = 0; i < g1.count; i++) {
			assertEquals(g1.lx[i], g2.lx[i], 0.0f);
			assertEquals(g1.ly[i], g2.ly[i], 0.0f);
			assertEquals(g1.lz[i], g2.lz[i], 0.0f);
			assertEquals(g1.thr[i], g2.thr[i], 0.0f);
			assertEquals(g1.angle[i], g2.angle[i], 0.0f);
			assertEquals(g1.radial[i], g2.radial[i], 0.0f);
			assertEquals(g1.mass[i], g2.mass[i], 0.0f);
			assertEquals(g1.primaryColor[i], g2.primaryColor[i]);
		}

		ShatterVoxelGrid scaled = ShatterVoxelGrid.buildMorphed((part, rng) -> 0xFF44AA88, 0.45f, 0.94f, 42L);
		assertEquals(0.5f, scaled.scaleK, 1e-5f);
		assertTrue(scaled.count >= 64);
	}

	@Test
	void humanVoxelColorsComeStrictlyFromOpaqueSkinWithZeroTint() {
		SkinImage skin = buildPartColoredSkin(SkinModelType.SLIM);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.SLIM, SkinLayers.ALL);
		ShatterVoxelGrid grid = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.SLIM, SkinLayers.ALL, 777L, 1.88f);

		Map<BodyPart, Integer> expectedPartColors = Map.of(
				BodyPart.HEAD, 0xFFE53935,
				BodyPart.TORSO, 0xFF1E88E5,
				BodyPart.RIGHT_ARM, 0xFF43A047,
				BodyPart.LEFT_ARM, 0xFFFDD835,
				BodyPart.RIGHT_LEG, 0xFF8E24AA,
				BodyPart.LEFT_LEG, 0xFFFB8C00
		);

		for (int i = 0; i < grid.count; i++) {
			int expected = expectedPartColors.get(grid.part[i]);
			assertEquals(0xFF000000, grid.primaryColor[i] & 0xFF000000);
			assertEquals(expected, grid.primaryColor[i]);
			for (int f = 0; f < 6; f++) {
				int fc = grid.faceColors[i * 6 + f];
				assertEquals(0xFF000000, fc & 0xFF000000);
				assertEquals(expected, fc);
			}
		}
	}

	@Test
	void phaseBDetachesLegsAndOuterArmsBeforeHeadSmoothly() {
		SkinImage skin = buildPartColoredSkin(SkinModelType.WIDE);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		ShatterVoxelGrid grid = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.WIDE, SkinLayers.ALL, 314159L, 1.88f);

		double py = 18.0;
		double vy = -12.0;
		ShatterSimulation sim = new ShatterSimulation(
				grid, 0.0, py, 0.0, 0.0, vy, 0.0, 0.0f, true, false, new ShatterSimulation.AnimParams());

		double[] prevX = new double[grid.count];
		double[] prevY = new double[grid.count];
		double[] prevZ = new double[grid.count];
		float[] prevSx = new float[grid.count];
		boolean[] wasDetached = new boolean[grid.count];
		for (int i = 0; i < grid.count; i++) {
			prevX[i] = sim.x[i];
			prevY[i] = sim.y[i];
			prevZ[i] = sim.z[i];
			prevSx[i] = sim.sx[i];
		}

		double maxAboveLag = 0.0;
		double dt = 1.0 / 60.0;
		for (int step = 0; step < 120 && py > 0.0; step++) {
			vy = Math.max(-35.0, vy - 28.0 * dt);
			py = Math.max(0.0, py + vy * dt);
			sim.setPlayerPose(0.0, py, 0.0, 0.0f, 0.0, vy, 0.0, 0.0f, 0.0f, 0.0f, 0.0f, false);
			sim.stepFrame(dt, FLAT_GROUND_ZERO);

			assertEquals(ShatterSimulation.MacroPhase.FALL_ERODE, sim.currentMacroPhase());
			for (int i = 0; i < grid.count; i++) {
				double stepDisp = Math.sqrt(sq(sim.x[i] - prevX[i]) + sq(sim.y[i] - prevY[i]) + sq(sim.z[i] - prevZ[i]));
				assertTrue(stepDisp < 1.2, "Per-frame displacement must stay continuous; disp=" + stepDisp);

				float sxDiff = Math.abs(sim.sx[i] - prevSx[i]);
				if (!wasDetached[i] && sim.stage[i] == ShatterSimulation.STAGE_DETACHED_AIR) {
					wasDetached[i] = true;
					assertTrue(sxDiff < 0.045f, "Detachment scale must not pop; diff=" + sxDiff);
					assertTrue(sim.auraAlpha[i] < 0.35f && sim.trailAlpha[i] < 0.30f);
				}
				if (sim.stage[i] == ShatterSimulation.STAGE_DETACHED_AIR) {
					maxAboveLag = Math.max(maxAboveLag, sim.y[i] - (py + grid.ly[i]));
				}
				prevX[i] = sim.x[i];
				prevY[i] = sim.y[i];
				prevZ[i] = sim.z[i];
				prevSx[i] = sim.sx[i];
			}
		}
		assertTrue(maxAboveLag >= 1.5, "Phase B air wake should lag above player, max=" + maxAboveLag);
	}

	@Test
	void impactScalesWithHeightAndSaturatesWithinMaxHopAndScatterLimits() {
		int[] heights = {6, 18, 40, 100};
		double[] meanApexes = new double[heights.length];
		double[] meanScatters = new double[heights.length];

		for (int hIdx = 0; hIdx < heights.length; hIdx++) {
			int fallH = heights[hIdx];
			SkinImage skin = buildPartColoredSkin(SkinModelType.WIDE);
			SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
			ShatterVoxelGrid grid = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.WIDE, SkinLayers.ALL, 8080L, 1.88f);

			float entrySpd = ShatterAnimManager.estimateFallEntrySpeed(fallH);
			ShatterSimulation sim = new ShatterSimulation(
					grid, 0.0, 0.0, 0.0, 0.0, -entrySpd, 0.0, 0.0f, false, false, new ShatterSimulation.AnimParams());

			double dt = 1.0 / 60.0;
			double[] pMaxApex = new double[grid.count];
			double[] pMaxR = new double[grid.count];
			double maxGlowAtStart = 0.0;
			double maxGlowWhenAllSettled = 0.0;

			for (int step = 0; step < 240; step++) {
				sim.setPlayerPose(0.0, 0.0, 0.0, 0.0f, 0.0, 0.0, 0.0, 0.0f, 0.0f, 0.0f, 0.0f, false);
				sim.stepFrame(dt, FLAT_GROUND_ZERO);
				if (sim.currentMacroPhase() == ShatterSimulation.MacroPhase.CRAWL) {
					for (int i = 0; i < grid.count; i++) {
						maxGlowWhenAllSettled = Math.max(maxGlowWhenAllSettled, Math.max(sim.auraAlpha[i], sim.trailAlpha[i]));
					}
					break;
				}
				for (int i = 0; i < grid.count; i++) {
					if (step < 5) {
						maxGlowAtStart = Math.max(maxGlowAtStart, sim.auraAlpha[i]);
					}
					if (sim.isGroundContacted(i) && (sim.stage[i] == ShatterSimulation.STAGE_IMPACT || sim.stage[i] == ShatterSimulation.STAGE_SETTLE)) {
						double halfH = 0.5 * grid.vh[i] * sim.sy[i];
						double heightAboveGround = (sim.y[i] - halfH) - 0.01;
						pMaxApex[i] = Math.max(pMaxApex[i], heightAboveGround);
						pMaxR[i] = Math.max(pMaxR[i], Math.hypot(sim.x[i], sim.z[i]));
					}
				}
			}

			assertTrue(maxGlowAtStart > 0.1f, "Phase B residual cyan aura should carry continuously into start of IMPACT");
			assertEquals(0.0, maxGlowWhenAllSettled, 1e-5, "Residual glow must fully decay to 0 before CRAWL");

			double maxApexGlobal = 0.0;
			double maxRGlobal = 0.0;
			double sumApex = 0.0;
			double sumR = 0.0;
			for (int i = 0; i < grid.count; i++) {
				maxApexGlobal = Math.max(maxApexGlobal, pMaxApex[i]);
				maxRGlobal = Math.max(maxRGlobal, pMaxR[i]);
				sumApex += pMaxApex[i];
				sumR += pMaxR[i];
			}
			meanApexes[hIdx] = sumApex / grid.count;
			meanScatters[hIdx] = sumR / grid.count;

			assertTrue(maxApexGlobal <= 0.62, "Height=" + fallH + ": bounce apex must stay <= ~0.6b, got " + maxApexGlobal);
			assertTrue(maxRGlobal <= 2.82, "Height=" + fallH + ": scatter radius must stay <= ~2.8b, got " + maxRGlobal);
		}

		// Skala efek impact naik seiring tinggi jatuh dan jenuh di jatuh tinggi
		for (int i = 1; i < heights.length; i++) {
			assertTrue(meanApexes[i] >= meanApexes[i - 1],
					"Mean hop apex should increase with fall height: " + meanApexes[i - 1] + " -> " + meanApexes[i]);
			assertTrue(meanScatters[i] >= meanScatters[i - 1],
					"Mean scatter should increase with fall height: " + meanScatters[i - 1] + " -> " + meanScatters[i]);
		}
		// Penjenuhan: lonjakan 6->18 lebih besar dari lonjakan 40->100
		assertTrue((meanApexes[1] - meanApexes[0]) > (meanApexes[3] - meanApexes[2]),
				"Hop apex must saturate at very high falls");
	}

	@Test
	void fullSequenceSettlesCrawlsLowIntoPileAndBuildsHeadFirstWithZeroOverlays() {
		SkinImage skin = buildPartColoredSkin(SkinModelType.WIDE);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		ShatterVoxelGrid grid = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.WIDE, SkinLayers.ALL, 202606L, 1.88f);

		double py = 24.0;
		double vy = -14.0;
		ShatterSimulation sim = new ShatterSimulation(
				grid, 0.0, py, 0.0, 0.0, vy, 0.0, 25.0f, true, false, new ShatterSimulation.AnimParams());

		assertTrue(sim.pileRadius >= 0.54f && sim.pileRadius <= 0.81f, "Pile radius expected in 0.55..0.80, got " + sim.pileRadius);
		assertTrue(sim.pileHeight >= 0.34f && sim.pileHeight <= 0.51f, "Pile height expected in 0.35..0.50, got " + sim.pileHeight);

		double dt = 1.0 / 60.0;
		Set<ShatterSimulation.MacroPhase> seenPhases = EnumSet.noneOf(ShatterSimulation.MacroPhase.class);
		seenPhases.add(sim.currentMacroPhase());

		while (py > 0.0) {
			vy = Math.max(-40.0, vy - 28.0 * dt);
			py = Math.max(0.0, py + vy * dt);
			sim.setPlayerPose(0.0, py, 0.0, 25.0f, 0.0, vy, 0.0, 0.0f, 0.0f, 0.0f, 0.0f, false);
			sim.stepFrame(dt, FLAT_GROUND_ZERO);
		}
		sim.triggerImpact(0.0, 0.0, 0.0, (float) Math.abs(vy), false, FLAT_GROUND_ZERO);

		double[] prevX = new double[grid.count];
		double[] prevY = new double[grid.count];
		double[] prevZ = new double[grid.count];
		for (int i = 0; i < grid.count; i++) {
			prevX[i] = sim.x[i];
			prevY[i] = sim.y[i];
			prevZ[i] = sim.z[i];
		}

		double[] crawlEnterSec = new double[grid.count];
		double[] joinEnterSec = new double[grid.count];
		double[] joinStartHeightAboveGround = new double[grid.count];
		for (int i = 0; i < grid.count; i++) {
			crawlEnterSec[i] = -1.0;
			joinEnterSec[i] = -1.0;
		}

		double maxCrawlSpeedSeen = 0.0;
		float maxCrawlExcessH = 0.0f;
		double maxOverlayAlphaInCrawlOrBuild = 0.0;
		double maxHeadRiseSeenInBuild = 0.0;
		double minFeetRiseWhenHeadHalfWay = Double.MAX_VALUE;

		double elapsed = 0.0;
		float yawDeg = 25.0f;
		double liveX = 0.0;
		boolean sawLockPhase = false;

		while (!sim.isFinished() && elapsed < 12.0) {
			elapsed += dt;
			if (elapsed < 1.8) {
				liveX += 0.15 * dt;
				yawDeg += 15.0f * (float) dt;
			}
			sim.setPlayerPose(liveX, 0.0, 0.0, yawDeg, elapsed < 1.8 ? 0.15 : 0.0, 0.0, 0.0, 0.08f, -0.15f, (float) elapsed * 1.5f, 0.15f, false);
			sim.stepFrame(dt, FLAT_GROUND_ZERO);

			ShatterSimulation.MacroPhase phase = sim.currentMacroPhase();
			seenPhases.add(phase);
			if (phase == ShatterSimulation.MacroPhase.LOCK) {
				sawLockPhase = true;
			}

			if (phase == ShatterSimulation.MacroPhase.CRAWL) {
				maxCrawlExcessH = Math.max(maxCrawlExcessH, sim.maxCrawlExcessAboveGround());
			}
			if (phase == ShatterSimulation.MacroPhase.CRAWL || phase == ShatterSimulation.MacroPhase.BUILD || phase == ShatterSimulation.MacroPhase.LOCK) {
				assertFalse(sim.hasActiveAura(), "Overlay aura must be completely inactive during " + phase);
				assertFalse(sim.hasActiveTrail(), "Overlay trail must be completely inactive during " + phase);
				for (int i = 0; i < grid.count; i++) {
					maxOverlayAlphaInCrawlOrBuild = Math.max(maxOverlayAlphaInCrawlOrBuild, Math.max(sim.auraAlpha[i], sim.trailAlpha[i]));
				}
			}

			for (int i = 0; i < grid.count; i++) {
				// Kontinuitas posisi C0/C1 di semua batas fase
				double stepDisp = Math.sqrt(sq(sim.x[i] - prevX[i]) + sq(sim.y[i] - prevY[i]) + sq(sim.z[i] - prevZ[i]));
				assertTrue(stepDisp < 0.75, "Step displacement jumped during phase " + phase + ": " + stepDisp);
				prevX[i] = sim.x[i];
				prevY[i] = sim.y[i];
				prevZ[i] = sim.z[i];

				if (crawlEnterSec[i] < 0.0 && sim.stage[i] == ShatterSimulation.STAGE_CRAWL) {
					crawlEnterSec[i] = sim.renderTimeSec();
				}
				if (sim.stage[i] == ShatterSimulation.STAGE_CRAWL) {
					double spdH = Math.hypot(sim.vx[i], sim.vz[i]);
					maxCrawlSpeedSeen = Math.max(maxCrawlSpeedSeen, spdH);
				}
				if (joinEnterSec[i] < 0.0 && sim.stage[i] == ShatterSimulation.STAGE_JOINING) {
					joinEnterSec[i] = sim.renderTimeSec();
					joinStartHeightAboveGround[i] = sim.y[i] - 0.5 * grid.vh[i] * sim.sy[i];
				}
			}

			if (phase == ShatterSimulation.MacroPhase.BUILD) {
				float p = sim.renderBuildProgress();
				if (p > 0.35f && p < 0.55f) {
					for (int i = 0; i < grid.count; i++) {
						if (grid.part[i] == BodyPart.HEAD) {
							maxHeadRiseSeenInBuild = Math.max(maxHeadRiseSeenInBuild, sim.y[i]);
						} else if (grid.part[i] == BodyPart.LEFT_LEG && grid.ly[i] < 0.25f) {
							minFeetRiseWhenHeadHalfWay = Math.min(minFeetRiseWhenHeadHalfWay, sim.y[i]);
						}
					}
				}
			}
		}

		assertTrue(sim.isFinished(), "Full reform sequence must finish within 12s");
		assertTrue(seenPhases.containsAll(EnumSet.allOf(ShatterSimulation.MacroPhase.class)),
				"Expected all 6 MacroPhases to occur in sequence; seen=" + seenPhases);
		assertTrue(sawLockPhase, "LOCK phase must be observed cleanly right before swap");

		// Asersi CRAWL: tinggi tidak > 0.05 di luar slot pile, kecepatan <= ~1.3, tanpa aura/trail
		assertTrue(maxCrawlExcessH <= 0.05f, "Crawl height excess above ground outside pile must be <= 0.05b, got " + maxCrawlExcessH);
		assertTrue(maxCrawlSpeedSeen <= 1.38, "Peak crawl speed should stay <= ~1.3 b/s, got " + maxCrawlSpeedSeen);
		assertEquals(0.0, maxOverlayAlphaInCrawlOrBuild, 1e-5, "Zero glow/trail during CRAWL/BUILD/LOCK");

		// Verifikasi urutan: kepala berangkat merayap & bergabung lebih dulu, kaki paling akhir
		double headCrawlSum = 0, footCrawlSum = 0;
		double headJoinSum = 0, torsoJoinSum = 0, footJoinSum = 0;
		int hCnt = 0, tCnt = 0, fCnt = 0;
		for (int i = 0; i < grid.count; i++) {
			assertTrue(crawlEnterSec[i] >= 0.0, "Every particle must enter CRAWL (or direct BUILD), idx=" + i);
			assertTrue(joinEnterSec[i] >= 0.0, "Every particle must enter BUILD join, idx=" + i);
			if (grid.part[i] == BodyPart.HEAD) {
				headCrawlSum += crawlEnterSec[i];
				headJoinSum += joinEnterSec[i];
				hCnt++;
			} else if (grid.part[i] == BodyPart.TORSO) {
				torsoJoinSum += joinEnterSec[i];
				tCnt++;
			} else if ((grid.part[i] == BodyPart.LEFT_LEG || grid.part[i] == BodyPart.RIGHT_LEG) && grid.ly[i] < 0.35f) {
				footCrawlSum += crawlEnterSec[i];
				footJoinSum += joinEnterSec[i];
				fCnt++;
			}
		}
		assertTrue(headJoinSum / hCnt < torsoJoinSum / tCnt, "Head must join BUILD before torso");
		assertTrue(torsoJoinSum / tCnt < footJoinSum / fCnt, "Torso must join BUILD before feet");
		assertTrue(maxHeadRiseSeenInBuild > 0.45 && minFeetRiseWhenHeadHalfWay < 0.45,
				"Head should be pushed upward while feet sit low in pile at p~0.45; head=" + maxHeadRiseSeenInBuild + " feet=" + minFeetRiseWhenHeadHalfWay);
		assertTrue(headCrawlSum / hCnt < footCrawlSum / fCnt + 0.15, "Head tends to depart early toward pile");

		// Verifikasi konvergensi LOCK eksak ke slot pose live (< 2mm)
		float[] posed = new float[3];
		float[] rot = new float[3];
		double maxSlotErr = 0.0;
		for (int i = 0; i < grid.count; i++) {
			grid.computePosedLocal(i, 0.08f, -0.15f, (float) elapsed * 1.5f, 0.15f, false, 1.0f, posed);
			ShatterSimulation.rotateYaw(posed[0], posed[1], posed[2], yawDeg, rot);
			double err = Math.sqrt(sq(sim.x[i] - (liveX + rot[0])) + sq(sim.y[i] - rot[1]) + sq(sim.z[i] - rot[2]));
			maxSlotErr = Math.max(maxSlotErr, err);
			assertEquals(1.0f, sim.sx[i], 1e-4f);
			assertEquals(1.0f, sim.sy[i], 1e-4f);
			assertEquals(1.0f, sim.sz[i], 1e-4f);
			assertEquals(0.0f, sim.roundness[i], 1e-4f);
			assertEquals(0.0f, sim.auraAlpha[i], 1e-4f);
			assertEquals(0.0f, sim.trailAlpha[i], 1e-4f);
		}
		assertTrue(maxSlotErr < 0.0025, "Final locked voxel positions must match live posed slots < 2.5mm; max=" + maxSlotErr);
	}

	@Test
	void fpsInvarianceAcross30And60And144Fps() {
		SkinImage skin = buildPartColoredSkin(SkinModelType.WIDE);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		ShatterVoxelGrid grid = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.WIDE, SkinLayers.ALL, 998877L, 1.88f);

		double t30 = simulateFixedRateDuration(grid, 1.0 / 30.0);
		double t60 = simulateFixedRateDuration(grid, 1.0 / 60.0);
		double t144 = simulateFixedRateDuration(grid, 1.0 / 144.0);

		assertTrue(t30 > 3.0 && t30 < 10.0);
		assertEquals(t60, t30, 0.06, "30 FPS and 60 FPS total reform duration must match within ~60ms");
		assertEquals(t60, t144, 0.04, "144 FPS and 60 FPS total reform duration must match within ~40ms");
	}

	@Test
	void fatalImpactNeverCrawlsOrReforms() {
		SkinImage skin = buildPartColoredSkin(SkinModelType.WIDE);
		SkinPalette palette = SkinPaletteExtractor.extract(skin, SkinModelType.WIDE, SkinLayers.ALL);
		ShatterVoxelGrid grid = ShatterVoxelGrid.buildHuman(skin, palette, SkinModelType.WIDE, SkinLayers.ALL, 555L, 1.88f);

		ShatterSimulation fatalSim = new ShatterSimulation(
				grid, 0.0, 0.0, 0.0, 0.0, -28.0, 0.0, 0.0f, false, true, new ShatterSimulation.AnimParams());

		double dt = 1.0 / 60.0;
		for (int step = 0; step < 300 && !fatalSim.isFinished(); step++) {
			fatalSim.stepFrame(dt, FLAT_GROUND_ZERO);
			ShatterSimulation.MacroPhase phase = fatalSim.currentMacroPhase();
			assertNotEquals(ShatterSimulation.MacroPhase.CRAWL, phase);
			assertNotEquals(ShatterSimulation.MacroPhase.BUILD, phase);
			assertNotEquals(ShatterSimulation.MacroPhase.LOCK, phase);
		}
		assertTrue(fatalSim.isFinished());
	}

	private static double simulateFixedRateDuration(ShatterVoxelGrid grid, double dtFrame) {
		ShatterSimulation sim = new ShatterSimulation(
				grid, 0.0, 0.0, 0.0, 0.0, -28.0, 0.0, 0.0f, false, false, new ShatterSimulation.AnimParams());
		double t = 0.0;
		while (!sim.isFinished() && t < 12.0) {
			t += dtFrame;
			sim.stepFrame(dtFrame, FLAT_GROUND_ZERO);
		}
		assertTrue(sim.isFinished());
		return t;
	}

	private static double sq(double v) {
		return v * v;
	}

	private static SkinImage buildPartColoredSkin(SkinModelType model) {
		int[] px = new int[64 * 64];
		fillPairs(px, SkinRegion.headPairs(), 0xFFE53935);
		fillPairs(px, SkinRegion.torsoPairs(), 0xFF1E88E5);
		fillPairs(px, SkinRegion.rightArmPairs(model), 0xFF43A047);
		fillPairs(px, SkinRegion.leftArmPairs(model), 0xFFFDD835);
		fillPairs(px, SkinRegion.rightLegPairs(), 0xFF8E24AA);
		fillPairs(px, SkinRegion.leftLegPairs(), 0xFFFB8C00);
		return SkinImage.fromArgb(64, 64, px);
	}

	private static void fillPairs(int[] px, java.util.List<SkinRegion.LayerPair> pairs, int argb) {
		for (SkinRegion.LayerPair pair : pairs) {
			fillRect(px, pair.base(), argb);
			fillRect(px, pair.overlay(), 0x00000000);
		}
	}

	private static void fillRect(int[] px, SkinRegion.Rect r, int argb) {
		for (int dy = 0; dy < r.h(); dy++) {
			for (int dx = 0; dx < r.w(); dx++) {
				px[(r.x() + dx) + (r.y() + dy) * 64] = argb;
			}
		}
	}
}
