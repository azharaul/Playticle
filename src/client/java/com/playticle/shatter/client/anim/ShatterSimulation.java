package com.playticle.shatter.client.anim;

/**
 * Pure-Java 120 Hz fixed-timestep particle simulation with prev/curr interpolation:
 * Fase B (FALL_ERODE: Preview 1 pelepasan di udara)
 * -> Fase C (IMPACT: pantulan pasir natural + gesekan lantai + peluruhan aura/trail Fase B)
 * -> Fase D (SETTLE: diam dengan getar pasir mikro + jeda kepala-dulu)
 * -> Fase E (CRAWL: merayap pelan di tanah ke titik kumpul C membentuk gundukan)
 * -> Fase F (BUILD: tubuh tumbuh kepala-dulu di tanah, didorong naik dari bawah via offset-spring C1)
 * -> Fase G (LOCK: kunci eksak slot sebelum swap tak terlihat ke model player asli).
 */
public final class ShatterSimulation {
	public static final double FIXED_DT = 1.0 / 120.0;
	private static final int MAX_SUBSTEPS_PER_FRAME = 8;

	public static final int STAGE_ATTACHED = 0;
	public static final int STAGE_DETACHED_AIR = 1;
	public static final int STAGE_IMPACT = 2;
	public static final int STAGE_SETTLE = 3;
	public static final int STAGE_CRAWL = 4;
	public static final int STAGE_PILED = 5;
	public static final int STAGE_JOINING = 6;
	public static final int STAGE_LOCKED = 7;

	public enum MacroPhase {
		FALL_ERODE,
		IMPACT,
		SETTLE,
		CRAWL,
		BUILD,
		LOCK
	}

	/**
	 * Floor/ground height sampler callback so the pure-Java simulation stays testable without Minecraft levels.
	 */
	public interface FloorSampler {
		float findGroundBelow(double x, double y, double z);

		float findFloorAtColumn(double x, double particleY, double z, double referenceY);
	}

	/**
	 * Parameter simulasi yang di-sync dari {@code ShatterConfig}.
	 */
	public static final class AnimParams {
		public float impactGlowFade = 0.25f;
		public float particleGravity = 28.0f;
		public float impactSpeedRef = 18.0f;
		public float maxHopApex = 0.6f;
		public float scatterScale = 1.0f;
		public float groundFrictionMuMin = 3.5f;
		public float groundFrictionMuMax = 5.0f;
		public float settleJitter = 0.015f;
		public float crawlDuration = 1.8f;
		public float crawlMaxSpeed = 1.3f;
		public float crawlStartDelayBase = 0.10f;
		public float crawlStartDelayHead = 0.30f;
		public float crawlStartDelayRand = 0.10f;
		public float pileRadiusMin = 0.55f;
		public float pileRadiusMax = 0.80f;
		public float pileHeightMin = 0.35f;
		public float pileHeightMax = 0.50f;
		public float buildDuration = 2.2f;
		public float joinSpringOmega = 10.0f;
		public float buildStartRatio = 0.90f;
		public float sizeScale = 1.0f;
	}

	public final ShatterVoxelGrid grid;
	public final int count;
	public final float pileRadius;
	public final float pileHeight;

	// Dynamic particle arrays (curr + prev for sub-tick interpolation)
	public final double[] x, y, z;
	public final double[] prevX, prevY, prevZ;
	public final float[] vx, vy, vz;
	public final float[] sx, sy, sz;
	public final float[] prevSx, prevSy, prevSz;
	public final float[] roundness, prevRoundness;
	public final float[] pitch, yaw, roll;
	public final float[] prevPitch, prevYaw, prevRoll;
	public final float[] auraRadius, prevAuraRadius;
	public final float[] auraAlpha, prevAuraAlpha;
	public final float[] trailLen, prevTrailLen;
	public final float[] trailAlpha, prevTrailAlpha;
	public final float[] trailSpread, prevTrailSpread;
	public final float[] preShakeAmp, prevPreShakeAmp;
	public final float[] settleJitterAmp, prevSettleJitterAmp;

	// Per-particle lifecycle state
	public final int[] stage;
	private final double[] detachSec;
	private final float[] scaleAtDetach;
	private final double[] prevEnvX, prevEnvY, prevEnvZ;
	private final boolean[] hasPrevEnv;

	// Phase C floor bounce & friction state
	private final boolean[] groundContacted;
	private final boolean[] onFloorSlide;
	private final int[] bounceCount;
	private final float[] firstApex;
	private final float[] muFriction;
	private final float[] floorSmooth;
	private final double[] impactSec;

	// Phase D Settle -> Phase E Crawl -> Pile state
	private final double[] settleStartSec;
	private final float[] settleDelay;
	private final float[] pileR;
	private final float[] pileH;
	private final float[] pileAngle;
	private final double[] crawlStartSecPer;
	private final float[] crawlDurationPer;
	private final double[] crawlOriginX, crawlOriginZ;
	private final double[] prevCrawlTgtX, prevCrawlTgtY, prevCrawlTgtZ;
	private final boolean[] hasPrevCrawlTgt;
	private final double[] relOffX, relOffY, relOffZ;
	private final float[] relOffVx, relOffVy, relOffVz;

	// Phase F Build join-offset spring state
	private final double[] joinStartSec;
	private final float[] joinStartScale, joinStartRound;
	private final double[] prevJoinTgtX, prevJoinTgtY, prevJoinTgtZ;
	private final boolean[] hasPrevJoinTgt;
	private final float[] omegaVar;

	// Params copy (zero allocation)
	private final AnimParams cfg = new AnimParams();

	// Simulation state & timing
	private double prevSimSec = 0.0;
	private double currSimSec = 0.0;
	private double accumSec = 0.0;
	private float renderAlpha = 0.0f;

	private boolean mainLanded = false;
	private boolean fatal = false;
	private double impactStartSec = -1.0;
	private double firstSettleSec = -1.0;
	private double firstCrawlSec = -1.0;
	private boolean buildStarted = false;
	private double buildStartSec = -1.0;
	private boolean lockReached = false;
	private double lockEnteredSec = -1.0;

	// Smoothed gather center C & ground height under C
	private double pileCx, pileCy, pileCz;
	private double impactCenterY;
	private float buildProgress = 0.0f, prevBuildProgress = 0.0f;

	// Phase B erosion state
	private final double triggerY;
	private float e = 0.0f;
	private float prevE = 0.0f;
	private float maxComputedE = 0.0f;

	// Player tracking (prev/curr for substep interpolation + live pose)
	private double simPlayerX, simPlayerY, simPlayerZ;
	private double prevPlayerX, prevPlayerY, prevPlayerZ;
	private double targetPlayerX, targetPlayerY, targetPlayerZ;
	private float simPlayerYawDeg, prevPlayerYawDeg, targetPlayerYawDeg;
	private float smoothVelX, smoothVelY, smoothVelZ;
	private float headPitchRad, headYawRelRad, walkPos, walkSpeed;
	private boolean crouching;

	// Scratch arrays (zero per-frame allocations)
	private final float[] scratchLocal = new float[3];
	private final float[] scratchRot = new float[3];
	private final double[] scratchPrevTgt = new double[3];
	private final double[] scratchCurrTgt = new double[3];

	public ShatterSimulation(
			ShatterVoxelGrid grid,
			double startX, double startY, double startZ,
			double startVx, double startVy, double startVz,
			float startYawDeg,
			boolean startInAir,
			boolean fatal,
			AnimParams params
	) {
		this.grid = grid;
		this.count = grid.count;
		this.fatal = fatal;
		copyParams(params);

		// Hitung dimensi kubah gundukan dari volume total partikel (~1.3x volume) dalam batas config
		float totalVol = 0.0f;
		float scatterS3 = 0.72f * 0.72f * 0.72f;
		for (int i = 0; i < count; i++) {
			totalVol += grid.vw[i] * grid.vh[i] * grid.vd[i] * scatterS3;
		}
		float k = grid.scaleK;
		float targetDomeVol = Math.max(0.02f * k * k * k, 1.30f * totalVol);
		float rMin = cfg.pileRadiusMin * k;
		float rMax = cfg.pileRadiusMax * k;
		float hMin = cfg.pileHeightMin * k;
		float hMax = cfg.pileHeightMax * k;
		float rEst = (float) Math.sqrt(targetDomeVol / (0.5 * Math.PI * Math.max(0.05f, hMin)));
		this.pileRadius = clamp(rEst, rMin, rMax);
		float hEst = (float) (targetDomeVol / (0.5 * Math.PI * this.pileRadius * this.pileRadius));
		this.pileHeight = clamp(hEst, hMin, hMax);

		this.x = new double[count];
		this.y = new double[count];
		this.z = new double[count];
		this.prevX = new double[count];
		this.prevY = new double[count];
		this.prevZ = new double[count];
		this.vx = new float[count];
		this.vy = new float[count];
		this.vz = new float[count];
		this.sx = new float[count];
		this.sy = new float[count];
		this.sz = new float[count];
		this.prevSx = new float[count];
		this.prevSy = new float[count];
		this.prevSz = new float[count];
		this.roundness = new float[count];
		this.prevRoundness = new float[count];
		this.pitch = new float[count];
		this.yaw = new float[count];
		this.roll = new float[count];
		this.prevPitch = new float[count];
		this.prevYaw = new float[count];
		this.prevRoll = new float[count];
		this.auraRadius = new float[count];
		this.prevAuraRadius = new float[count];
		this.auraAlpha = new float[count];
		this.prevAuraAlpha = new float[count];
		this.trailLen = new float[count];
		this.prevTrailLen = new float[count];
		this.trailAlpha = new float[count];
		this.prevTrailAlpha = new float[count];
		this.trailSpread = new float[count];
		this.prevTrailSpread = new float[count];
		this.preShakeAmp = new float[count];
		this.prevPreShakeAmp = new float[count];
		this.settleJitterAmp = new float[count];
		this.prevSettleJitterAmp = new float[count];

		this.stage = new int[count];
		this.detachSec = new double[count];
		this.scaleAtDetach = new float[count];
		this.prevEnvX = new double[count];
		this.prevEnvY = new double[count];
		this.prevEnvZ = new double[count];
		this.hasPrevEnv = new boolean[count];

		this.groundContacted = new boolean[count];
		this.onFloorSlide = new boolean[count];
		this.bounceCount = new int[count];
		this.firstApex = new float[count];
		this.muFriction = new float[count];
		this.floorSmooth = new float[count];
		this.impactSec = new double[count];

		this.settleStartSec = new double[count];
		this.settleDelay = new float[count];
		this.pileR = new float[count];
		this.pileH = new float[count];
		this.pileAngle = new float[count];
		this.crawlStartSecPer = new double[count];
		this.crawlDurationPer = new float[count];
		this.crawlOriginX = new double[count];
		this.crawlOriginZ = new double[count];
		this.prevCrawlTgtX = new double[count];
		this.prevCrawlTgtY = new double[count];
		this.prevCrawlTgtZ = new double[count];
		this.hasPrevCrawlTgt = new boolean[count];
		this.relOffX = new double[count];
		this.relOffY = new double[count];
		this.relOffZ = new double[count];
		this.relOffVx = new float[count];
		this.relOffVy = new float[count];
		this.relOffVz = new float[count];

		this.joinStartSec = new double[count];
		this.joinStartScale = new float[count];
		this.joinStartRound = new float[count];
		this.prevJoinTgtX = new double[count];
		this.prevJoinTgtY = new double[count];
		this.prevJoinTgtZ = new double[count];
		this.hasPrevJoinTgt = new boolean[count];
		this.omegaVar = new float[count];

		this.triggerY = startY;
		this.simPlayerX = this.prevPlayerX = this.targetPlayerX = startX;
		this.simPlayerY = this.prevPlayerY = this.targetPlayerY = startY;
		this.simPlayerZ = this.prevPlayerZ = this.targetPlayerZ = startZ;
		this.simPlayerYawDeg = this.prevPlayerYawDeg = this.targetPlayerYawDeg = startYawDeg;
		this.pileCx = startX;
		this.pileCy = startY;
		this.pileCz = startZ;
		this.impactCenterY = startY;
		this.smoothVelX = (float) startVx;
		this.smoothVelY = (float) startVy;
		this.smoothVelZ = (float) startVz;

		float yawRad = (float) Math.toRadians(-startYawDeg);
		float H = grid.height;
		for (int i = 0; i < count; i++) {
			rotateYaw(grid.lx[i], grid.ly[i], grid.lz[i], startYawDeg, scratchRot);
			x[i] = prevX[i] = startX + scratchRot[0];
			y[i] = prevY[i] = startY + scratchRot[1];
			z[i] = prevZ[i] = startZ + scratchRot[2];
			vx[i] = (float) startVx;
			vy[i] = (float) startVy;
			vz[i] = (float) startVz;
			sx[i] = sy[i] = sz[i] = 1.0f;
			prevSx[i] = prevSy[i] = prevSz[i] = 1.0f;
			yaw[i] = prevYaw[i] = yawRad;
			trailSpread[i] = prevTrailSpread[i] = 0.60f;
			stage[i] = STAGE_ATTACHED;
			detachSec[i] = -1.0;
			impactSec[i] = -1.0;
			settleStartSec[i] = -1.0;
			crawlStartSecPer[i] = -1.0;
			joinStartSec[i] = -1.0;
			floorSmooth[i] = (float) startY;
			muFriction[i] = lerp(cfg.groundFrictionMuMin, cfg.groundFrictionMuMax, grid.r3[i]);
			omegaVar[i] = 0.85f + 0.30f * grid.r1[i];

			// Slot gundukan tetap (kepala di tengah atas s_i~0, kaki di pinggir bawah s_i~1)
			float sOrder = clamp((H - grid.ly[i]) / H + 0.06f * (grid.r2[i] - 0.5f), 0.0f, 0.98f);
			float ri = this.pileRadius * (0.15f + 0.85f * (float) Math.pow(sOrder, 0.7));
			float normR = ri / Math.max(0.01f, this.pileRadius);
			float hi = this.pileHeight * Math.max(0.0f, 1.0f - normR * normR) * (0.7f + 0.3f * grid.r3[i]);
			this.pileR[i] = ri;
			this.pileH[i] = hi;
			this.pileAngle[i] = grid.angle[i];

			this.settleDelay[i] = cfg.crawlStartDelayBase
					+ cfg.crawlStartDelayHead * clamp(1.0f - grid.ly[i] / H, 0.0f, 1.0f)
					+ cfg.crawlStartDelayRand * grid.r2[i];
		}

		if (!startInAir) {
			float entrySpd = Math.max(12.0f, (float) Math.abs(startVy));
			FloorSampler flatFloor = new FloorSampler() {
				@Override
				public float findGroundBelow(double x1, double y1, double z1) {
					return (float) startY;
				}

				@Override
				public float findFloorAtColumn(double x1, double py1, double z1, double refY) {
					return (float) startY;
				}
			};
			triggerImpact(startX, startY, startZ, entrySpd, fatal, flatFloor);
			copyCurrToPrev();
		}
	}

	private void copyParams(AnimParams p) {
		if (p == null) {
			return;
		}
		cfg.impactGlowFade = Math.max(0.05f, p.impactGlowFade);
		cfg.particleGravity = Math.max(4.0f, p.particleGravity);
		cfg.impactSpeedRef = Math.max(2.0f, p.impactSpeedRef);
		cfg.maxHopApex = Math.max(0.05f, p.maxHopApex);
		cfg.scatterScale = Math.max(0.1f, p.scatterScale);
		cfg.groundFrictionMuMin = Math.max(0.5f, p.groundFrictionMuMin);
		cfg.groundFrictionMuMax = Math.max(cfg.groundFrictionMuMin, p.groundFrictionMuMax);
		cfg.settleJitter = Math.max(0.0f, p.settleJitter);
		cfg.crawlDuration = Math.max(0.3f, p.crawlDuration);
		cfg.crawlMaxSpeed = Math.max(0.2f, p.crawlMaxSpeed);
		cfg.crawlStartDelayBase = Math.max(0.0f, p.crawlStartDelayBase);
		cfg.crawlStartDelayHead = Math.max(0.0f, p.crawlStartDelayHead);
		cfg.crawlStartDelayRand = Math.max(0.0f, p.crawlStartDelayRand);
		cfg.pileRadiusMin = Math.max(0.2f, p.pileRadiusMin);
		cfg.pileRadiusMax = Math.max(cfg.pileRadiusMin, p.pileRadiusMax);
		cfg.pileHeightMin = Math.max(0.05f, p.pileHeightMin);
		cfg.pileHeightMax = Math.max(cfg.pileHeightMin, p.pileHeightMax);
		cfg.buildDuration = Math.max(0.4f, p.buildDuration);
		cfg.joinSpringOmega = Math.max(3.0f, p.joinSpringOmega);
		cfg.buildStartRatio = clamp(p.buildStartRatio, 0.5f, 1.0f);
		cfg.sizeScale = Math.max(0.25f, p.sizeScale);
	}

	public void updateConfig(AnimParams params) {
		copyParams(params);
		for (int i = 0; i < count; i++) {
			muFriction[i] = lerp(cfg.groundFrictionMuMin, cfg.groundFrictionMuMax, grid.r3[i]);
		}
	}

	public void setPlayerPose(
			double px, double py, double pz,
			float yawDeg,
			double velXPerSec, double velYPerSec, double velZPerSec,
			float headPitchRad, float headYawRelRad,
			float walkPos, float walkSpeed, boolean crouching
	) {
		this.targetPlayerX = px;
		this.targetPlayerY = py;
		this.targetPlayerZ = pz;
		this.targetPlayerYawDeg = yawDeg;
		this.headPitchRad = headPitchRad;
		this.headYawRelRad = headYawRelRad;
		this.walkPos = walkPos;
		this.walkSpeed = walkSpeed;
		this.crouching = crouching;

		if (!Double.isFinite(velXPerSec)) velXPerSec = 0.0;
		if (!Double.isFinite(velYPerSec)) velYPerSec = 0.0;
		if (!Double.isFinite(velZPerSec)) velZPerSec = 0.0;
		float blend = 0.35f;
		this.smoothVelX += ((float) velXPerSec - this.smoothVelX) * blend;
		this.smoothVelY += ((float) velYPerSec - this.smoothVelY) * blend;
		this.smoothVelZ += ((float) velZPerSec - this.smoothVelZ) * blend;
	}

	/**
	 * Memicu fase C impact natural secara kontinu (tanpa teleport/reset) saat badan utama menyentuh tanah.
	 */
	public void triggerImpact(
			double impactX, double impactY, double impactZ,
			float entrySpeedBlocksPerSec,
			boolean isFatal,
			FloorSampler floorSampler
	) {
		if (mainLanded) {
			return;
		}
		this.mainLanded = true;
		this.fatal = isFatal;
		this.impactStartSec = currSimSec;
		this.e = 1.0f;
		this.maxComputedE = 1.0f;

		this.pileCx = impactX;
		this.pileCz = impactZ;
		this.impactCenterY = impactY;
		float gAtCenter = floorSampler.findGroundBelow(impactX, impactY + 0.5, impactZ);
		this.pileCy = Float.isFinite(gAtCenter) ? gAtCenter : impactY;

		float k = grid.scaleK;
		float fallbackEntry = Math.max(8.0f, Math.abs(entrySpeedBlocksPerSec));
		for (int i = 0; i < count; i++) {
			if (stage[i] == STAGE_ATTACHED) {
				float pre = smoothstep(Math.max(0.0f, grid.thr[i] - 0.14f), grid.thr[i], e);
				float jitter = (float) (0.035f * k * pre * Math.sin(60.0 * currSimSec + i));
				grid.computePosedLocal(i, headPitchRad, headYawRelRad, walkPos, walkSpeed, crouching, 1.0f - 0.7f * pre, scratchLocal);
				float exp = 1.0f + 0.08f * pre;
				rotateYaw(scratchLocal[0] * exp + jitter, scratchLocal[1], scratchLocal[2] * exp, simPlayerYawDeg, scratchRot);
				x[i] = simPlayerX + scratchRot[0];
				y[i] = simPlayerY + scratchRot[1];
				z[i] = simPlayerZ + scratchRot[2];
				vx[i] = smoothVelX;
				vy[i] = Math.min(smoothVelY, -fallbackEntry * 0.85f);
				vz[i] = smoothVelZ;
				detachSec[i] = currSimSec;
				scaleAtDetach[i] = sx[i];
				preShakeAmp[i] = 0.0f;
			}
			stage[i] = STAGE_IMPACT;

			float rawFloor = floorSampler.findFloorAtColumn(x[i], y[i], z[i], impactY);
			floorSmooth[i] = rawFloor;
			float halfH = 0.5f * grid.vh[i] * sy[i];
			float floorOffsetY = rawFloor + halfH + 0.01f * k;
			// Partikel yang sudah menyentuh atau tepat di tanah langsung mengalami kontak pertama
			if (y[i] <= floorOffsetY + 0.25f * k && Math.abs(vy[i]) < 4.0f * k) {
				vx[i] = smoothVelX;
				vy[i] = -fallbackEntry;
				vz[i] = smoothVelZ;
				applyFirstFloorContact(i, rawFloor, floorOffsetY, impactX, impactZ, fallbackEntry);
			} else if (y[i] <= floorOffsetY) {
				applyFirstFloorContact(i, rawFloor, floorOffsetY, impactX, impactZ, Math.max(Math.abs(vy[i]), fallbackEntry * 0.6f));
			}
		}
	}

	/**
	 * Memajukan simulasi sejumlah {@code dtFrameSec} menggunakan fixed timestep 120 Hz + {@code renderAlpha}.
	 */
	public void stepFrame(double dtFrameSec, FloorSampler floorSampler) {
		double dt = Math.max(0.0, Math.min(0.05, dtFrameSec));
		if (dt <= 0.0) {
			return;
		}
		accumSec += dt;

		int steps = 0;
		double startPX = simPlayerX, startPY = simPlayerY, startPZ = simPlayerZ;
		float startYaw = simPlayerYawDeg;
		int expectedSteps = Math.min(MAX_SUBSTEPS_PER_FRAME, (int) Math.floor(accumSec / FIXED_DT));

		while (accumSec >= FIXED_DT && steps < MAX_SUBSTEPS_PER_FRAME) {
			accumSec -= FIXED_DT;
			steps++;

			copyCurrToPrev();
			prevSimSec = currSimSec;
			currSimSec += FIXED_DT;

			float frac = expectedSteps > 0 ? Math.min(1.0f, steps / (float) expectedSteps) : 1.0f;
			simPlayerX = startPX + (targetPlayerX - startPX) * frac;
			simPlayerY = startPY + (targetPlayerY - startPY) * frac;
			simPlayerZ = startPZ + (targetPlayerZ - startPZ) * frac;
			simPlayerYawDeg = rotLerpDeg(frac, startYaw, targetPlayerYawDeg);

			stepFixed((float) FIXED_DT, floorSampler);
		}
		if (steps == MAX_SUBSTEPS_PER_FRAME && accumSec > FIXED_DT) {
			accumSec = accumSec % FIXED_DT;
		}
		renderAlpha = (float) Math.max(0.0, Math.min(1.0, accumSec / FIXED_DT));
	}

	private void stepFixed(float dt, FloorSampler floorSampler) {
		if (!mainLanded) {
			updateErosionProgress(dt, floorSampler);
		} else if (!fatal) {
			// Smooth tracking titik kumpul C mengikuti posisi pemain di tanah saat ini
			float cHorizRate = 1.0f - (float) Math.exp(-6.0 * dt);
			pileCx += (simPlayerX - pileCx) * cHorizRate;
			pileCz += (simPlayerZ - pileCz) * cHorizRate;
			float gBelowC = floorSampler.findGroundBelow(pileCx, Math.max(pileCy, simPlayerY) + 0.8, pileCz);
			double targetCy = Float.isFinite(gBelowC) ? gBelowC : simPlayerY;
			pileCy += (targetCy - pileCy) * (1.0 - Math.exp(-10.0 * dt));
		}

		float k = grid.scaleK;
		float H = grid.height;
		float gEff = cfg.particleGravity * k;
		float attachedScale = 1.0f + 0.06f * smoothstep(0.0f, 0.08f, (float) currSimSec);
		float speedN = clamp(1.2f * (Math.abs(smoothVelY) / 20.0f), 0.25f, 1.9f);
		float yawRadNow = (float) Math.toRadians(-simPlayerYawDeg);

		// Evaluasi progres fase E -> F (CRAWL -> BUILD)
		if (mainLanded && !fatal && firstCrawlSec >= 0.0 && !buildStarted) {
			int readyInPile = 0;
			float pileGateRad = pileRadius + 0.15f * k;
			float slowGate = 0.15f * k;
			for (int i = 0; i < count; i++) {
				int s = stage[i];
				if (s == STAGE_PILED || s == STAGE_CRAWL || s == STAGE_JOINING) {
					double dx = x[i] - pileCx;
					double dz = z[i] - pileCz;
					double spdH = Math.hypot(vx[i], vz[i]);
					if (s == STAGE_PILED || (Math.hypot(dx, dz) <= pileGateRad && spdH < slowGate)) {
						readyInPile++;
					}
				}
			}
			int requiredCount = Math.max(1, (int) Math.ceil(count * cfg.buildStartRatio));
			if (readyInPile >= requiredCount || (currSimSec - firstCrawlSec) >= 3.5) {
				buildStarted = true;
				buildStartSec = currSimSec;
			}
		}

		float nextP = 0.0f;
		float futP = 0.0f;
		float prevPStep = buildProgress;
		if (buildStarted) {
			float bElapsed = (float) Math.max(0.0, currSimSec - buildStartSec);
			nextP = clamp(bElapsed / cfg.buildDuration, 0.0f, 1.0f);
			futP = clamp((bElapsed + 0.08f) / cfg.buildDuration, 0.0f, 1.0f);
			buildProgress = nextP;
		} else {
			buildProgress = 0.0f;
		}

		float cutL_prev = H * smoothstep(0.0f, 1.0f, prevPStep);
		float cutL_curr = H * smoothstep(0.0f, 1.0f, nextP);
		float cutL_fut = H * smoothstep(0.0f, 1.0f, futP);

		double anchorX = buildStarted ? lerpDouble(pileCx, simPlayerX, smoothstep(0.65f, 0.98f, nextP)) : pileCx;
		double anchorY = buildStarted ? lerpDouble(pileCy, simPlayerY, smoothstep(0.75f, 1.00f, nextP)) : pileCy;
		double anchorZ = buildStarted ? lerpDouble(pileCz, simPlayerZ, smoothstep(0.65f, 0.98f, nextP)) : pileCz;
		float poseWCurr = smoothstep(0.45f, 0.96f, nextP);
		float poseWPrev = smoothstep(0.45f, 0.96f, prevPStep);

		int lockedCount = 0;
		double maxJoinErr = 0.0;
		double maxJoinVel = 0.0;
		boolean allJoined = buildStarted;

		for (int i = 0; i < count; i++) {
			int st = stage[i];

			// ==================== FASE A/B (TETAP): PARTIKEL MENEMPEL ====================
			if (st == STAGE_ATTACHED) {
				if (!mainLanded && e >= grid.thr[i]) {
					float pre = smoothstep(Math.max(0.0f, grid.thr[i] - 0.14f), grid.thr[i], e);
					float jitter = (float) (0.035f * k * pre * Math.sin(60.0 * currSimSec + i));
					grid.computePosedLocal(i, headPitchRad, headYawRelRad, walkPos, walkSpeed, crouching, 1.0f - 0.7f * pre, scratchLocal);
					float exp = 1.0f + 0.08f * pre;
					rotateYaw(scratchLocal[0] * exp + jitter, scratchLocal[1], scratchLocal[2] * exp, simPlayerYawDeg, scratchRot);

					x[i] = simPlayerX + scratchRot[0];
					y[i] = simPlayerY + scratchRot[1];
					z[i] = simPlayerZ + scratchRot[2];
					vx[i] = smoothVelX;
					vy[i] = smoothVelY;
					vz[i] = smoothVelZ;
					prevEnvX[i] = x[i];
					prevEnvY[i] = y[i];
					prevEnvZ[i] = z[i];
					hasPrevEnv[i] = true;

					stage[i] = STAGE_DETACHED_AIR;
					detachSec[i] = currSimSec;
					scaleAtDetach[i] = sx[i];
					preShakeAmp[i] = 0.0f;
					st = STAGE_DETACHED_AIR;
				} else {
					float pre = smoothstep(Math.max(0.0f, grid.thr[i] - 0.14f), grid.thr[i], e);
					grid.computePosedLocal(i, headPitchRad, headYawRelRad, walkPos, walkSpeed, crouching, 1.0f - 0.7f * pre, scratchLocal);
					float exp = 1.0f + 0.08f * pre;
					rotateYaw(scratchLocal[0] * exp, scratchLocal[1], scratchLocal[2] * exp, simPlayerYawDeg, scratchRot);

					x[i] = simPlayerX + scratchRot[0];
					y[i] = simPlayerY + scratchRot[1];
					z[i] = simPlayerZ + scratchRot[2];
					vx[i] = smoothVelX;
					vy[i] = smoothVelY;
					vz[i] = smoothVelZ;
					sx[i] = sy[i] = sz[i] = attachedScale;
					roundness[i] = 0.0f;
					pitch[i] = 0.0f;
					yaw[i] = yawRadNow;
					roll[i] = 0.0f;
					preShakeAmp[i] = 0.035f * k * pre;
					settleJitterAmp[i] = 0.0f;
					auraAlpha[i] = 0.0f;
					auraRadius[i] = 0.0f;
					trailLen[i] = 0.0f;
					trailAlpha[i] = 0.0f;
					allJoined = false;
					continue;
				}
			}

			// ==================== FASE B (TETAP): PREVIEW 1 TERURAI DI UDARA ====================
			if (st == STAGE_DETACHED_AIR) {
				allJoined = false;
				float tDetach = (float) Math.max(0.0, currSimSec - detachSec[i]);
				float age = clamp((e - grid.thr[i]) / 0.35f, 0.0f, 1.8f);
				float detachEase = smoothstep(0.0f, 0.09f, tDetach);
				float lagUp = k * age * (0.85f + (1.2f - 0.4f * grid.mass[i]) * speedN * 1.4f);
				float spread = k * (0.18f * detachEase + age * (0.35f + 0.45f * grid.radial[i]));

				rotateYaw(grid.lx[i], grid.ly[i], grid.lz[i], simPlayerYawDeg, scratchRot);
				double envX = simPlayerX + scratchRot[0] + Math.cos(grid.angle[i]) * spread;
				double envY = simPlayerY + scratchRot[1] + lagUp;
				double envZ = simPlayerZ + scratchRot[2] + Math.sin(grid.angle[i]) * spread;

				float envVx, envVy, envVz;
				if (hasPrevEnv[i]) {
					envVx = clamp((float) ((envX - prevEnvX[i]) / dt), -60.0f, 60.0f);
					envVy = clamp((float) ((envY - prevEnvY[i]) / dt), -90.0f, 60.0f);
					envVz = clamp((float) ((envZ - prevEnvZ[i]) / dt), -60.0f, 60.0f);
					if (smoothVelY < -2.0f) {
						envVy = Math.min(envVy, smoothVelY * 0.22f);
					}
				} else {
					envVx = vx[i];
					envVy = vy[i];
					envVz = vz[i];
					hasPrevEnv[i] = true;
				}
				prevEnvX[i] = envX;
				prevEnvY[i] = envY;
				prevEnvZ[i] = envZ;

				float omega = 15.0f;
				float kSpr = omega * omega;
				float cDmp = 2.0f * omega;
				vx[i] += (kSpr * (float) (envX - x[i]) + cDmp * (envVx - vx[i])) * dt;
				vy[i] += (kSpr * (float) (envY - y[i]) + cDmp * (envVy - vy[i])) * dt;
				vz[i] += (kSpr * (float) (envZ - z[i]) + cDmp * (envVz - vz[i])) * dt;
				x[i] += vx[i] * dt;
				y[i] += vy[i] * dt;
				z[i] += vz[i] * dt;

				float s1 = lerp(scaleAtDetach[i], 0.92f, smoothstep(0.0f, 0.08f, tDetach));
				float s = lerp(s1, 0.72f, smoothstep(0.15f, 0.45f, age));
				float scScaled = s * lerp(1.0f, cfg.sizeScale, detachEase);
				sx[i] = sy[i] = sz[i] = scScaled;
				roundness[i] = 0.20f * smoothstep(0.0f, 0.08f, tDetach);

				float sp = grid.spin[i] * detachEase;
				yaw[i] += sp * 1.15f * dt;
				pitch[i] += sp * 0.45f * dt;
				roll[i] += sp * 0.65f * dt;

				float auraIn = smoothstep(0.0f, 0.10f, tDetach);
				float maxDim = Math.max(grid.vw[i] * sx[i], grid.vh[i] * sy[i]);
				auraRadius[i] = maxDim * (1.9f + 0.85f * speedN);
				auraAlpha[i] = 0.72f * auraIn;

				float tgtTrail = k * (0.24f + 0.32f * speedN) * auraIn;
				trailLen[i] += (tgtTrail - trailLen[i]) * (1.0f - (float) Math.exp(-18.0 * dt));
				trailAlpha[i] = 0.55f * auraIn;
				trailSpread[i] = 0.60f;
				preShakeAmp[i] = 0.0f;
				settleJitterAmp[i] = 0.0f;
				continue;
			}

			// Cek apakah Fase F menuntut partikel ini bergabung (termasuk jika terlambat merayap saat timeout)
			if (buildStarted && !fatal && st >= STAGE_IMPACT && st < STAGE_JOINING) {
				if (cutL_fut >= Math.max(0.0f, H - grid.ly[i])) {
					beginJoining(i, anchorX, anchorY, anchorZ, cutL_prev, cutL_curr, poseWPrev, poseWCurr, dt);
					st = STAGE_JOINING;
				}
			}

			// ==================== FASE C: IMPACT NATURAL DARI KECEPATAN JATUH ====================
			if (st == STAGE_IMPACT) {
				allJoined = false;
				float halfH = 0.5f * grid.vh[i] * sy[i];
				float rawFloor = floorSampler.findFloorAtColumn(x[i], y[i], z[i], impactCenterY);
				floorSmooth[i] += (rawFloor - floorSmooth[i]) * (1.0f - (float) Math.exp(-16.0 * dt));
				float floorY = floorSmooth[i] + halfH + 0.01f * k;

				if (!groundContacted[i]) {
					// Swarm masih turun di udara menuju lantai -> kontak bergelombang
					vy[i] -= gEff * dt;
					float airDrag = (float) Math.exp(-0.25 * dt);
					vx[i] *= airDrag;
					vz[i] *= airDrag;
					x[i] += vx[i] * dt;
					y[i] += vy[i] * dt;
					z[i] += vz[i] * dt;

					rawFloor = floorSampler.findFloorAtColumn(x[i], y[i], z[i], impactCenterY);
					floorSmooth[i] = rawFloor;
					floorY = rawFloor + halfH + 0.01f * k;
					if (y[i] <= floorY) {
						float vIn = (float) Math.hypot(vx[i], Math.hypot(vy[i], vz[i]));
						applyFirstFloorContact(i, rawFloor, floorY, pileCx, pileCz, vIn);
					}
				} else if (!onFloorSlide[i]) {
					// Pantulan vertikal kecil pasir (kinematika titik tengah eksak agar puncak <= apex1 persis)
					float yStep = (vy[i] - 0.5f * gEff * dt) * dt;
					vy[i] -= gEff * dt;
					x[i] += vx[i] * dt;
					y[i] += yStep;
					z[i] += vz[i] * dt;

					rawFloor = floorSampler.findFloorAtColumn(x[i], y[i], z[i], impactCenterY);
					floorSmooth[i] += (rawFloor - floorSmooth[i]) * (1.0f - (float) Math.exp(-16.0 * dt));
					floorY = floorSmooth[i] + halfH + 0.01f * k;
					if (y[i] <= floorY && vy[i] < 0.0f) {
						y[i] = floorY;
						float apex2 = firstApex[i] * 0.12f;
						if (bounceCount[i] < 2 && apex2 >= 0.03f * k) {
							bounceCount[i] = 2;
							vy[i] = (float) Math.sqrt(2.0 * gEff * apex2);
						} else {
							onFloorSlide[i] = true;
							vy[i] = 0.0f;
						}
					}
				} else {
					// Menempel & meluncur dengan gesekan lantai exp(-mu * dt)
					float damp = (float) Math.exp(-muFriction[i] * dt);
					vx[i] *= damp;
					vz[i] *= damp;
					vy[i] = 0.0f;
					x[i] += vx[i] * dt;
					z[i] += vz[i] * dt;
					y[i] += (floorY - y[i]) * (1.0f - (float) Math.exp(-22.0 * dt));
					if (y[i] < floorY) {
						y[i] = floorY;
					}
				}

				float targetS = 0.72f * cfg.sizeScale;
				if (fatal) {
					float tImp = (float) Math.max(0.0, currSimSec - impactStartSec);
					if (tImp > 2.2f) {
						targetS *= 1.0f - smoothstep(2.2f, 3.0f, tImp);
					}
				}
				float scaleRate = 1.0f - (float) Math.exp(-18.0 * dt);
				sx[i] += (targetS - sx[i]) * scaleRate;
				sy[i] += (targetS - sy[i]) * scaleRate;
				sz[i] += (targetS - sz[i]) * scaleRate;
				roundness[i] += (0.20f - roundness[i]) * scaleRate;

				// Berguling fisik mengikuti arah gerak di tanah + spin meluruh
				updateRollingOrientation(i, k, dt, !onFloorSlide[i]);

				// Peluruhan aura biru & trail Fase B: f(kecepatan) * exp(-dt / impactGlowFade) sejak kontak pertama
				updatePostImpactGlow(i, k, dt, 1.0f);
				preShakeAmp[i] = 0.0f;
				settleJitterAmp[i] = 0.0f;

				double spdH = Math.hypot(vx[i], vz[i]);
				if (onFloorSlide[i] && spdH < 0.05 * k) {
					stage[i] = STAGE_SETTLE;
					settleStartSec[i] = currSimSec;
					if (firstSettleSec < 0.0) {
						firstSettleSec = currSimSec;
					}
				}
				continue;
			}

			// ==================== FASE D: SETTLE + GETAR PASIR MIKRO ====================
			if (st == STAGE_SETTLE) {
				allJoined = false;
				float tSettle = (float) Math.max(0.0, currSimSec - settleStartSec[i]);
				float residualDamp = (float) Math.exp(-14.0 * dt);
				vx[i] *= residualDamp;
				vy[i] = 0.0f;
				vz[i] *= residualDamp;
				x[i] += vx[i] * dt;
				z[i] += vz[i] * dt;

				float halfH = 0.5f * grid.vh[i] * sy[i];
				float rawFloor = floorSampler.findFloorAtColumn(x[i], y[i], z[i], pileCy);
				floorSmooth[i] += (rawFloor - floorSmooth[i]) * (1.0f - (float) Math.exp(-16.0 * dt));
				float floorY = floorSmooth[i] + halfH + 0.01f * k;
				y[i] += (floorY - y[i]) * (1.0f - (float) Math.exp(-20.0 * dt));

				float targetS = 0.72f * cfg.sizeScale;
				if (fatal) {
					float tImp = (float) Math.max(0.0, currSimSec - impactStartSec);
					if (tImp > 2.2f) {
						targetS *= 1.0f - smoothstep(2.2f, 3.0f, tImp);
					}
					float scaleRate = 1.0f - (float) Math.exp(-14.0 * dt);
					sx[i] += (targetS - sx[i]) * scaleRate;
					sy[i] += (targetS - sy[i]) * scaleRate;
					sz[i] += (targetS - sz[i]) * scaleRate;
				}

				// Getar mikro pasir 3-5 Hz (fade-in 0.06s, fade-out 0.06s sebelum merayap; habis 0 saat akhir settle)
				float jitWin = smoothstep(0.0f, 0.06f, tSettle)
						* (fatal ? 1.0f - smoothstep(0.4f, 0.8f, tSettle) : (1.0f - smoothstep(Math.max(0.02f, settleDelay[i] - 0.06f), settleDelay[i], tSettle)));
				settleJitterAmp[i] = cfg.settleJitter * k * jitWin;

				// Peluruhan akhir cahaya Fase B agar tepat 0 pada akhir settle
				float settleFade = 1.0f - smoothstep(0.0f, Math.min(0.09f, settleDelay[i] * 0.85f), tSettle);
				updatePostImpactGlow(i, k, dt, settleFade);

				if (!fatal && tSettle >= settleDelay[i]) {
					clearOverlayArrays(i);
					settleJitterAmp[i] = 0.0f;
					stage[i] = STAGE_CRAWL;
					crawlStartSecPer[i] = currSimSec;
					if (firstCrawlSec < 0.0) {
						firstCrawlSec = currSimSec;
					}
					double dxC = x[i] - pileCx;
					double dzC = z[i] - pileCz;
					float baseAng = (dxC * dxC + dzC * dzC > 1.0E-5)
							? (float) Math.atan2(dzC, dxC)
							: grid.angle[i];
					pileAngle[i] = baseAng + 0.25f * (grid.r1[i] - 0.5f);
					crawlOriginX[i] = x[i];
					crawlOriginZ[i] = z[i];

					double slotX = pileCx + Math.cos(pileAngle[i]) * pileR[i];
					double slotZ = pileCz + Math.sin(pileAngle[i]) * pileR[i];
					double dTravel = Math.hypot(slotX - crawlOriginX[i], slotZ - crawlOriginZ[i]);
					float baseT = cfg.crawlDuration * (0.85f + 0.30f * grid.r3[i]);
					float speedLimitT = (float) ((1.96 * dTravel) / Math.max(0.25, cfg.crawlMaxSpeed * k * 0.86));
					crawlDurationPer[i] = Math.max(baseT, speedLimitT);

					// Jaga C1 awal merayap jika ada sisa kecepatan kecil
					relOffX[i] = 0.0;
					relOffY[i] = 0.0;
					relOffZ[i] = 0.0;
					relOffVx[i] = vx[i];
					relOffVy[i] = vy[i];
					relOffVz[i] = vz[i];
					prevCrawlTgtX[i] = x[i];
					prevCrawlTgtY[i] = y[i];
					prevCrawlTgtZ[i] = z[i];
					hasPrevCrawlTgt[i] = true;
				}
				continue;
			}

			// ==================== FASE E: MERAYAP DI TANAH MEMBENTUK GUNDUKAN ====================
			if (st == STAGE_CRAWL) {
				allJoined = false;
				clearOverlayArrays(i);
				settleJitterAmp[i] = 0.0f;

				double tCrawl = Math.max(0.0, currSimSec - crawlStartSecPer[i]);
				float rawU = clamp((float) (tCrawl / Math.max(0.05f, crawlDurationPer[i])), 0.0f, 1.0f);
				float u = smootherstep01(rawU);

				double slotX = pileCx + Math.cos(pileAngle[i]) * pileR[i];
				double slotZ = pileCz + Math.sin(pileAngle[i]) * pileR[i];
				double dxSeg = slotX - crawlOriginX[i];
				double dzSeg = slotZ - crawlOriginZ[i];
				double segLen = Math.hypot(dxSeg, dzSeg);

				double tgtX = lerpDouble(crawlOriginX[i], slotX, u);
				double tgtZ = lerpDouble(crawlOriginZ[i], slotZ, u);
				if (segLen > 1.0E-4) {
					double pxDir = -dzSeg / segLen;
					double pzDir = dxSeg / segLen;
					double curl = k * 0.055 * Math.sin(Math.PI * u)
							* Math.sin(2.0 * Math.PI * 0.70 * tCrawl + grid.angle[i] * 2.1);
					tgtX += pxDir * curl;
					tgtZ += pzDir * curl;
				}

				float halfH = 0.5f * grid.vh[i] * sy[i];
				float rawFloor = floorSampler.findFloorAtColumn(tgtX, y[i], tgtZ, pileCy);
				floorSmooth[i] += (rawFloor - floorSmooth[i]) * (1.0f - (float) Math.exp(-16.0 * dt));
				float groundSurfY = floorSmooth[i] + halfH + 0.01f * k;

				double distFromC = Math.hypot(tgtX - pileCx, tgtZ - pileCz);
				float inPileMask = (distFromC <= pileRadius)
						? 1.0f
						: (1.0f - smoothstep(pileRadius, pileRadius + 0.14f * k, (float) distFromC));
				float climbBlend = smoothstep(0.62f, 1.00f, u) * inPileMask;
				double tgtY = groundSurfY + pileH[i] * climbBlend;

				float tgtVx = clamp((float) ((tgtX - prevCrawlTgtX[i]) / dt), -cfg.crawlMaxSpeed * k, cfg.crawlMaxSpeed * k);
				float tgtVy = clamp((float) ((tgtY - prevCrawlTgtY[i]) / dt), -15.0f * k, 15.0f * k);
				float tgtVz = clamp((float) ((tgtZ - prevCrawlTgtZ[i]) / dt), -cfg.crawlMaxSpeed * k, cfg.crawlMaxSpeed * k);
				prevCrawlTgtX[i] = tgtX;
				prevCrawlTgtY[i] = tgtY;
				prevCrawlTgtZ[i] = tgtZ;

				// Offset spring meredam sisa kecepatan awal agar transisi SETTLE -> CRAWL tepat C1
				stepCriticalSpringOffset(i, 12.0f, dt);

				x[i] = tgtX + relOffX[i];
				y[i] = Math.max(groundSurfY - 0.005 * k, tgtY + relOffY[i]);
				z[i] = tgtZ + relOffZ[i];
				vx[i] = tgtVx + relOffVx[i];
				vy[i] = tgtVy + relOffVy[i];
				vz[i] = tgtVz + relOffVz[i];

				updateRollingOrientation(i, k, dt, false);

				if (rawU >= 1.0f) {
					stage[i] = STAGE_PILED;
					hasPrevCrawlTgt[i] = false;
				}
				continue;
			}

			// ==================== FASE E (SELESAI MERAYAP): DI SLOT GUNDUKAN ====================
			if (st == STAGE_PILED) {
				allJoined = false;
				clearOverlayArrays(i);
				settleJitterAmp[i] = 0.0f;

				double slotX = pileCx + Math.cos(pileAngle[i]) * pileR[i];
				double slotZ = pileCz + Math.sin(pileAngle[i]) * pileR[i];
				float halfH = 0.5f * grid.vh[i] * sy[i];
				float rawFloor = floorSampler.findFloorAtColumn(slotX, y[i], slotZ, pileCy);
				floorSmooth[i] += (rawFloor - floorSmooth[i]) * (1.0f - (float) Math.exp(-14.0 * dt));
				double slotY = floorSmooth[i] + halfH + 0.01f * k + pileH[i];

				float follow = 1.0f - (float) Math.exp(-12.0 * dt);
				double nx = x[i] + (slotX - x[i]) * follow;
				double ny = y[i] + (slotY - y[i]) * follow;
				double nz = z[i] + (slotZ - z[i]) * follow;
				vx[i] = (float) ((nx - x[i]) / dt);
				vy[i] = (float) ((ny - y[i]) / dt);
				vz[i] = (float) ((nz - z[i]) / dt);
				x[i] = nx;
				y[i] = ny;
				z[i] = nz;
				continue;
			}

			// ==================== FASE F: TUMBUH KEPALA-DULU DI TANAH ====================
			if (st == STAGE_JOINING) {
				clearOverlayArrays(i);
				settleJitterAmp[i] = 0.0f;

				computeBuildTarget(i, anchorX, anchorY, anchorZ, cutL_curr, poseWCurr, scratchCurrTgt);
				double tgtX = scratchCurrTgt[0];
				double tgtY = scratchCurrTgt[1];
				double tgtZ = scratchCurrTgt[2];

				float tgtVx, tgtVy, tgtVz;
				if (hasPrevJoinTgt[i]) {
					tgtVx = clamp((float) ((tgtX - prevJoinTgtX[i]) / dt), -35.0f, 35.0f);
					tgtVy = clamp((float) ((tgtY - prevJoinTgtY[i]) / dt), -35.0f, 35.0f);
					tgtVz = clamp((float) ((tgtZ - prevJoinTgtZ[i]) / dt), -35.0f, 35.0f);
				} else {
					tgtVx = 0.0f;
					tgtVy = 0.0f;
					tgtVz = 0.0f;
					hasPrevJoinTgt[i] = true;
				}
				prevJoinTgtX[i] = tgtX;
				prevJoinTgtY[i] = tgtY;
				prevJoinTgtZ[i] = tgtZ;

				// Offset spring critically-damped ke 0 -> mewarisi posisi & kecepatan relatif saat gabung -> nol lag permanen!
				float tSinceJoin = (float) Math.max(0.0, currSimSec - joinStartSec[i]);
				float tailTime = nextP >= 1.0f
						? (float) Math.max(0.0, currSimSec - (buildStartSec + cfg.buildDuration))
						: 0.0f;
				float omega = cfg.joinSpringOmega * omegaVar[i]
						* (1.0f + 0.65f * smoothstep(0.25f, 0.85f, tailTime));
				stepCriticalSpringOffset(i, omega, dt);

				x[i] = tgtX + relOffX[i];
				y[i] = tgtY + relOffY[i];
				z[i] = tgtZ + relOffZ[i];
				vx[i] = tgtVx + relOffVx[i];
				vy[i] = tgtVy + relOffVy[i];
				vz[i] = tgtVz + relOffVz[i];

				// Ukuran 0.72 -> 1.0 dan roundness 0.2 -> 0 (~0.3s setelah gabung), final tepat 1.0
				float uScale = smoothstep(0.0f, 0.30f, tSinceJoin);
				float sNow = lerp(joinStartScale[i], 1.0f, uScale);
				sx[i] = sy[i] = sz[i] = sNow;
				roundness[i] = lerp(joinStartRound[i], 0.0f, uScale);

				float rotDecay = 1.0f - (float) Math.exp(-lerp(12.0f, 26.0f, uScale) * dt);
				pitch[i] = pitch[i] + (0.0f - pitch[i]) * rotDecay;
				roll[i] = roll[i] + (0.0f - roll[i]) * rotDecay;
				yaw[i] = angleLerpRad(rotDecay, yaw[i], yawRadNow);

				double errDist = Math.max(Math.abs(relOffX[i]), Math.max(Math.abs(relOffY[i]), Math.abs(relOffZ[i])));
				double errSpd = Math.hypot(relOffVx[i], Math.hypot(relOffVy[i], relOffVz[i]));
				maxJoinErr = Math.max(maxJoinErr, errDist);
				maxJoinVel = Math.max(maxJoinVel, errSpd);
				continue;
			}

			// ==================== FASE G: LOCK (SLOT EKSAK SEBELUM SWAP) ====================
			clearOverlayArrays(i);
			settleJitterAmp[i] = 0.0f;
			computeExactFinalSlot(i, simPlayerX, simPlayerY, simPlayerZ, simPlayerYawDeg, scratchCurrTgt);
			x[i] = scratchCurrTgt[0];
			y[i] = scratchCurrTgt[1];
			z[i] = scratchCurrTgt[2];
			vx[i] = smoothVelX;
			vy[i] = smoothVelY;
			vz[i] = smoothVelZ;
			sx[i] = sy[i] = sz[i] = 1.0f;
			roundness[i] = 0.0f;
			pitch[i] = 0.0f;
			roll[i] = 0.0f;
			yaw[i] = yawRadNow;
			lockedCount++;
		}

		// Transisi Fase F -> Fase G (LOCK) ketika p=1 dan semua |offset| < 0.002 & |v| kecil
		if (buildStarted && !fatal && !lockReached && allJoined && nextP >= 1.0f) {
			float minJoinTimeDone = 0.30f;
			boolean readyVisuals = true;
			for (int i = 0; i < count; i++) {
				if ((currSimSec - joinStartSec[i]) < minJoinTimeDone) {
					readyVisuals = false;
					break;
				}
			}
			double postEndSec = Math.max(0.0, currSimSec - (buildStartSec + cfg.buildDuration));
			boolean converged = maxJoinErr < 0.002 * k && maxJoinVel < 0.05 * k;
			if (readyVisuals && (converged || postEndSec >= 1.6)) {
				lockReached = true;
				lockEnteredSec = currSimSec;
				for (int i = 0; i < count; i++) {
					stage[i] = STAGE_LOCKED;
					computeExactFinalSlot(i, simPlayerX, simPlayerY, simPlayerZ, simPlayerYawDeg, scratchCurrTgt);
					x[i] = scratchCurrTgt[0];
					y[i] = scratchCurrTgt[1];
					z[i] = scratchCurrTgt[2];
					vx[i] = smoothVelX;
					vy[i] = smoothVelY;
					vz[i] = smoothVelZ;
					sx[i] = sy[i] = sz[i] = 1.0f;
					roundness[i] = 0.0f;
					pitch[i] = 0.0f;
					roll[i] = 0.0f;
					yaw[i] = yawRadNow;
				}
			}
		} else if (lockReached && lockedCount == count) {
			// Terkunci penuh -> siap swap pada frame yang sama
		}
	}

	private void beginJoining(
			int i,
			double anchorX, double anchorY, double anchorZ,
			float cutLPrev, float cutLCurr,
			float poseWPrev, float poseWCurr,
			float dt
	) {
		computeBuildTarget(i, anchorX, anchorY, anchorZ, cutLPrev, poseWPrev, scratchPrevTgt);
		computeBuildTarget(i, anchorX, anchorY, anchorZ, cutLCurr, poseWCurr, scratchCurrTgt);

		float tgtVx = clamp((float) ((scratchCurrTgt[0] - scratchPrevTgt[0]) / dt), -35.0f, 35.0f);
		float tgtVy = clamp((float) ((scratchCurrTgt[1] - scratchPrevTgt[1]) / dt), -35.0f, 35.0f);
		float tgtVz = clamp((float) ((scratchCurrTgt[2] - scratchPrevTgt[2]) / dt), -35.0f, 35.0f);

		// Warisi posisi & kecepatan relatif secara persis (C1 tanpa lompatan!)
		relOffX[i] = x[i] - scratchCurrTgt[0];
		relOffY[i] = y[i] - scratchCurrTgt[1];
		relOffZ[i] = z[i] - scratchCurrTgt[2];
		relOffVx[i] = vx[i] - tgtVx;
		relOffVy[i] = vy[i] - tgtVy;
		relOffVz[i] = vz[i] - tgtVz;

		prevJoinTgtX[i] = scratchCurrTgt[0];
		prevJoinTgtY[i] = scratchCurrTgt[1];
		prevJoinTgtZ[i] = scratchCurrTgt[2];
		hasPrevJoinTgt[i] = true;

		stage[i] = STAGE_JOINING;
		joinStartSec[i] = currSimSec;
		joinStartScale[i] = sx[i];
		joinStartRound[i] = roundness[i];
		clearOverlayArrays(i);
		settleJitterAmp[i] = 0.0f;
	}

	private void computeBuildTarget(
			int i,
			double baseX, double baseY, double baseZ,
			float cutL,
			float poseW,
			double[] outWorld
	) {
		grid.computePosedLocal(i, headPitchRad, headYawRelRad, walkPos, walkSpeed, crouching, poseW, scratchLocal);
		// Posisi struktur: kepala dimulai di tanah saat L = H - y_i dan didorong naik saat bagian bawah terbentuk
		float halfH = 0.5f * grid.vh[i];
		float rawLocalY = cutL - (grid.height - scratchLocal[1]);
		float yLocal = Math.max(halfH, rawLocalY);
		rotateYaw(scratchLocal[0], yLocal, scratchLocal[2], simPlayerYawDeg, scratchRot);
		outWorld[0] = baseX + scratchRot[0];
		outWorld[1] = baseY + scratchRot[1];
		outWorld[2] = baseZ + scratchRot[2];
	}

	private void computeExactFinalSlot(int i, double baseX, double baseY, double baseZ, float yawDeg, double[] outWorld) {
		grid.computePosedLocal(i, headPitchRad, headYawRelRad, walkPos, walkSpeed, crouching, 1.0f, scratchLocal);
		rotateYaw(scratchLocal[0], scratchLocal[1], scratchLocal[2], yawDeg, scratchRot);
		outWorld[0] = baseX + scratchRot[0];
		outWorld[1] = baseY + scratchRot[1];
		outWorld[2] = baseZ + scratchRot[2];
	}

	private void stepCriticalSpringOffset(int i, float omega, float dt) {
		float kSpr = omega * omega;
		float cDmp = 2.0f * omega;
		relOffVx[i] += (-kSpr * (float) relOffX[i] - cDmp * relOffVx[i]) * dt;
		relOffVy[i] += (-kSpr * (float) relOffY[i] - cDmp * relOffVy[i]) * dt;
		relOffVz[i] += (-kSpr * (float) relOffZ[i] - cDmp * relOffVz[i]) * dt;
		relOffX[i] += relOffVx[i] * dt;
		relOffY[i] += relOffVy[i] * dt;
		relOffZ[i] += relOffVz[i] * dt;
	}

	private void applyFirstFloorContact(
			int i,
			float rawFloor, float floorSurfaceY,
			double centerX, double centerZ,
			float vInMag
	) {
		groundContacted[i] = true;
		impactSec[i] = currSimSec;
		floorSmooth[i] = rawFloor;
		y[i] = floorSurfaceY;

		float k = grid.scaleK;
		float gEff = cfg.particleGravity * k;
		float s = 1.0f - (float) Math.exp(-Math.max(0.0f, vInMag) / Math.max(1.0f, cfg.impactSpeedRef));

		// Pantulan pasir vertikal: maks ~0.6 blok; ke-2 12%; < 0.03 langsung menempel
		float apexRange = Math.max(0.0f, cfg.maxHopApex - 0.10f);
		float apex1 = k * s * (0.10f + apexRange * (1.0f - grid.mass[i]) * (0.4f + 0.6f * grid.r2[i]));
		apex1 = Math.min(cfg.maxHopApex * k, apex1);
		firstApex[i] = apex1;

		float tAir = 0.0f;
		if (apex1 >= 0.03f * k) {
			bounceCount[i] = 1;
			float vyOut = (float) Math.sqrt(2.0 * gEff * apex1);
			vy[i] = vyOut;
			tAir = (2.0f * vyOut) / gEff;
			float apex2 = apex1 * 0.12f;
			if (apex2 >= 0.03f * k) {
				tAir += (float) (2.0 * Math.sqrt(2.0 * apex2 / gEff));
			}
			onFloorSlide[i] = false;
		} else {
			bounceCount[i] = 0;
			vy[i] = 0.0f;
			onFloorSlide[i] = true;
		}

		// Sebaran horizontal: 70% radial dari titik hantaman + 30% sudut acak partikel
		double rx = x[i] - centerX;
		double rz = z[i] - centerZ;
		double rLen = Math.hypot(rx, rz);
		float cAng = (float) Math.cos(grid.angle[i]);
		float sAng = (float) Math.sin(grid.angle[i]);
		float ux = rLen > 1.0E-4 ? (float) (rx / rLen) : cAng;
		float uz = rLen > 1.0E-4 ? (float) (rz / rLen) : sAng;

		float dirX = 0.70f * ux + 0.30f * cAng;
		float dirZ = 0.70f * uz + 0.30f * sAng;
		float dLen = (float) Math.hypot(dirX, dirZ);
		if (dLen > 1.0E-4f) {
			dirX /= dLen;
			dirZ /= dLen;
		} else {
			dirX = cAng;
			dirZ = sAng;
		}

		float rTarget = k * cfg.scatterScale * (0.72f + grid.radial[i] * 0.88f) * (0.45f + 0.55f * s);
		rTarget = Math.min(2.75f * k * cfg.scatterScale, rTarget);
		double rProj = Math.max(0.0, rx * dirX + rz * dirZ);
		float remDist = Math.max(0.15f * k, rTarget - (float) rProj * 0.82f);
		float maxBudget = Math.max(0.12f * k, 2.75f * k * cfg.scatterScale - (float) rLen);
		remDist = Math.min(remDist, maxBudget);

		float vh = remDist / Math.max(0.05f, tAir + 1.0f / Math.max(0.25f, muFriction[i]));
		vx[i] = dirX * vh;
		vz[i] = dirZ * vh;
	}

	private void updateRollingOrientation(int i, float k, float dt, boolean airborneSpin) {
		float spdH = (float) Math.hypot(vx[i], vz[i]);
		float size = Math.max(0.04f * k, grid.vh[i] * sy[i]);
		if (spdH > 0.03f * k) {
			float targetHeading = (float) Math.atan2(vx[i], vz[i]);
			float alignRate = 1.0f - (float) Math.exp(-14.0 * dt);
			yaw[i] = angleLerpRad(alignRate, yaw[i], targetHeading);
			float omegaRoll = clamp(spdH / (0.5f * size), 0.0f, 22.0f);
			pitch[i] += omegaRoll * dt;
			roll[i] *= (float) Math.exp(-8.0 * dt);
		} else if (airborneSpin) {
			float spinFade = grid.spin[i] * 0.45f;
			pitch[i] += spinFade * dt;
			yaw[i] += spinFade * 0.35f * dt;
		}
	}

	private void updatePostImpactGlow(int i, float k, float dt, float extraMask) {
		float tGlow = (float) Math.max(0.0, currSimSec - impactStartSec);
		float decay = (float) Math.exp(-tGlow / Math.max(0.02f, cfg.impactGlowFade)) * clamp(extraMask, 0.0f, 1.0f);
		float speed = (float) Math.sqrt(vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i]);
		float spdNorm = clamp(speed / (10.0f * k), 0.0f, 1.5f);

		float targetAura = 0.72f * clamp(0.18f + 0.82f * (speed / (12.0f * k)), 0.0f, 1.0f) * decay;
		if (targetAura < 0.008f) {
			auraAlpha[i] = 0.0f;
			auraRadius[i] = 0.0f;
		} else {
			float rate = 1.0f - (float) Math.exp(-22.0 * dt);
			auraAlpha[i] += (targetAura - auraAlpha[i]) * rate;
			float maxDim = Math.max(grid.vw[i] * sx[i], grid.vh[i] * sy[i]);
			auraRadius[i] = maxDim * (1.5f + 0.65f * spdNorm);
		}

		float tgtTrail = k * Math.min(0.45f, 0.040f * speed) * decay;
		trailLen[i] += (tgtTrail - trailLen[i]) * (1.0f - (float) Math.exp(-20.0 * dt));
		trailSpread[i] += (0.20f - trailSpread[i]) * (1.0f - (float) Math.exp(-12.0 * dt));
		float targetTrailA = 0.55f * decay * smoothstep(0.0f, 0.05f, trailLen[i]);
		if (targetTrailA < 0.008f) {
			trailAlpha[i] = 0.0f;
			trailLen[i] = 0.0f;
		} else {
			trailAlpha[i] = targetTrailA;
		}
	}

	private void clearOverlayArrays(int i) {
		auraAlpha[i] = 0.0f;
		auraRadius[i] = 0.0f;
		trailAlpha[i] = 0.0f;
		trailLen[i] = 0.0f;
	}

	private void updateErosionProgress(float dt, FloorSampler floorSampler) {
		float groundY = floorSampler.findGroundBelow(simPlayerX, simPlayerY, simPlayerZ);
		float targetE;
		if (Float.isFinite(groundY)) {
			double fallen = Math.max(0.0, triggerY - simPlayerY);
			double rem = Math.max(0.0, simPlayerY - groundY);
			double span = fallen + rem;
			double d = span > 0.25 ? (fallen / span) : 1.0;
			targetE = smoothstep(0.244f, 0.978f, (float) Math.sqrt(clamp((float) d, 0.0f, 1.0f)));
		} else {
			double d = Math.max(0.0, Math.min(1.0, currSimSec / 1.0));
			targetE = smoothstep(0.244f, 0.978f, (float) Math.sqrt(d));
		}
		maxComputedE = Math.max(maxComputedE, targetE);
		e += (maxComputedE - e) * (1.0f - (float) Math.exp(-24.0 * dt));
	}

	private void copyCurrToPrev() {
		System.arraycopy(x, 0, prevX, 0, count);
		System.arraycopy(y, 0, prevY, 0, count);
		System.arraycopy(z, 0, prevZ, 0, count);
		System.arraycopy(sx, 0, prevSx, 0, count);
		System.arraycopy(sy, 0, prevSy, 0, count);
		System.arraycopy(sz, 0, prevSz, 0, count);
		System.arraycopy(roundness, 0, prevRoundness, 0, count);
		System.arraycopy(pitch, 0, prevPitch, 0, count);
		System.arraycopy(yaw, 0, prevYaw, 0, count);
		System.arraycopy(roll, 0, prevRoll, 0, count);
		System.arraycopy(auraRadius, 0, prevAuraRadius, 0, count);
		System.arraycopy(auraAlpha, 0, prevAuraAlpha, 0, count);
		System.arraycopy(trailLen, 0, prevTrailLen, 0, count);
		System.arraycopy(trailAlpha, 0, prevTrailAlpha, 0, count);
		System.arraycopy(trailSpread, 0, prevTrailSpread, 0, count);
		System.arraycopy(preShakeAmp, 0, prevPreShakeAmp, 0, count);
		System.arraycopy(settleJitterAmp, 0, prevSettleJitterAmp, 0, count);
		prevPlayerX = simPlayerX;
		prevPlayerY = simPlayerY;
		prevPlayerZ = simPlayerZ;
		prevPlayerYawDeg = simPlayerYawDeg;
		prevE = e;
		prevBuildProgress = buildProgress;
	}

	public boolean hasActiveAura() {
		MacroPhase phase = currentMacroPhase();
		if (phase == MacroPhase.CRAWL || phase == MacroPhase.BUILD || phase == MacroPhase.LOCK) {
			return false;
		}
		for (int i = 0; i < count; i++) {
			if ((auraAlpha[i] > 0.008f || prevAuraAlpha[i] > 0.008f) && (auraRadius[i] > 0.005f || prevAuraRadius[i] > 0.005f)) {
				return true;
			}
		}
		return false;
	}

	public boolean hasActiveTrail() {
		MacroPhase phase = currentMacroPhase();
		if (phase == MacroPhase.CRAWL || phase == MacroPhase.BUILD || phase == MacroPhase.LOCK) {
			return false;
		}
		for (int i = 0; i < count; i++) {
			if ((trailAlpha[i] > 0.01f || prevTrailAlpha[i] > 0.01f) && (trailLen[i] > 0.012f || prevTrailLen[i] > 0.012f)) {
				return true;
			}
		}
		return false;
	}

	public boolean isFinished() {
		if (!mainLanded) {
			return false;
		}
		if (fatal) {
			return (currSimSec - impactStartSec) >= 3.0;
		}
		// Tahan fase LOCK 2 frame (~25ms) agar HUD & asersi lock sempat teramati, lalu swap mulus
		return lockReached && (currSimSec >= lockEnteredSec + 0.025);
	}

	public boolean isMainLanded() {
		return mainLanded;
	}

	public boolean isFatal() {
		return fatal;
	}

	public boolean isGroundContacted(int i) {
		return groundContacted[i];
	}

	public boolean isOnFloorSlide(int i) {
		return onFloorSlide[i];
	}

	public double particleImpactSec(int i) {
		return impactSec[i];
	}

	public double pileCenterX() {
		return pileCx;
	}

	public double pileCenterY() {
		return pileCy;
	}

	public double pileCenterZ() {
		return pileCz;
	}

	public float particlePileH(int i) {
		return pileH[i];
	}

	public boolean hasBuildStarted() {
		return buildStarted;
	}

	public MacroPhase currentMacroPhase() {
		if (lockReached) return MacroPhase.LOCK;
		if (buildStarted) return MacroPhase.BUILD;
		if (!mainLanded) return MacroPhase.FALL_ERODE;
		if (firstCrawlSec >= 0.0) return MacroPhase.CRAWL;
		if (firstSettleSec >= 0.0) return MacroPhase.SETTLE;
		return MacroPhase.IMPACT;
	}

	public float renderAlpha() {
		return renderAlpha;
	}

	public double renderTimeSec() {
		return prevSimSec + (currSimSec - prevSimSec) * renderAlpha;
	}

	public double renderPlayerX() {
		return prevPlayerX + (simPlayerX - prevPlayerX) * renderAlpha;
	}

	public double renderPlayerY() {
		return prevPlayerY + (simPlayerY - prevPlayerY) * renderAlpha;
	}

	public double renderPlayerZ() {
		return prevPlayerZ + (simPlayerZ - prevPlayerZ) * renderAlpha;
	}

	public float renderPlayerYawDeg() {
		return rotLerpDeg(renderAlpha, prevPlayerYawDeg, simPlayerYawDeg);
	}

	public float renderE() {
		return lerp(prevE, e, renderAlpha);
	}

	public float renderBuildProgress() {
		return lerp(prevBuildProgress, buildProgress, renderAlpha);
	}

	public float maxParticleHeightAboveGround() {
		float maxH = 0.0f;
		for (int i = 0; i < count; i++) {
			float py = (float) (prevY[i] + (y[i] - prevY[i]) * renderAlpha);
			float ps = prevSy[i] + (sy[i] - prevSy[i]) * renderAlpha;
			float halfH = 0.5f * grid.vh[i] * ps;
			float gY = mainLanded ? floorSmooth[i] : (float) simPlayerY;
			maxH = Math.max(maxH, (py - halfH) - gY);
		}
		return maxH;
	}

	public float maxCrawlExcessAboveGround() {
		float maxEx = 0.0f;
		for (int i = 0; i < count; i++) {
			if (stage[i] == STAGE_CRAWL) {
				double px = prevX[i] + (x[i] - prevX[i]) * renderAlpha;
				double py = prevY[i] + (y[i] - prevY[i]) * renderAlpha;
				double pz = prevZ[i] + (z[i] - prevZ[i]) * renderAlpha;
				float ps = prevSy[i] + (sy[i] - prevSy[i]) * renderAlpha;
				float halfH = 0.5f * grid.vh[i] * ps;
				double distC = Math.hypot(px - pileCx, pz - pileCz);
				float allowedPile = (distC <= pileRadius + 0.14 * grid.scaleK) ? pileH[i] : 0.0f;
				float excess = (float) (py - halfH - floorSmooth[i]) - allowedPile;
				maxEx = Math.max(maxEx, excess);
			}
		}
		return maxEx;
	}

	public float shadowScale() {
		if (!mainLanded) {
			return Math.max(0.0f, 1.0f - renderE());
		}
		if (fatal || !buildStarted) {
			return 0.0f;
		}
		if (lockReached) {
			return 1.0f;
		}
		return smoothstep(0.65f, 1.00f, renderBuildProgress());
	}

	public static void rotateYaw(float lx, float ly, float lz, float yawDeg, float[] out) {
		double yawRad = Math.toRadians(-yawDeg);
		float cos = (float) Math.cos(yawRad);
		float sin = (float) Math.sin(yawRad);
		out[0] = lx * cos + lz * sin;
		out[1] = ly;
		out[2] = -lx * sin + lz * cos;
	}

	public static float smoothstep(float e0, float e1, float x) {
		float t = clamp((x - e0) / Math.max(1.0E-5f, e1 - e0), 0.0f, 1.0f);
		return t * t * (3.0f - 2.0f * t);
	}

	public static float smootherstep01(float t) {
		float c = clamp(t, 0.0f, 1.0f);
		return c * c * c * (c * (c * 6.0f - 15.0f) + 10.0f);
	}

	public static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	private static double lerpDouble(double a, double b, float t) {
		return a + (b - a) * t;
	}

	public static float clamp(float v, float lo, float hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	public static float rotLerpDeg(float t, float a, float b) {
		float diff = ((b - a) % 360.0f + 540.0f) % 360.0f - 180.0f;
		return a + diff * t;
	}

	public static float angleLerpRad(float t, float a, float b) {
		double twoPi = Math.PI * 2.0;
		double diff = ((b - a) % twoPi + Math.PI * 3.0) % twoPi - Math.PI;
		return (float) (a + diff * t);
	}
}
