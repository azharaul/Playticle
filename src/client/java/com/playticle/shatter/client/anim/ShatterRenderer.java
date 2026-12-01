package com.playticle.shatter.client.anim;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.playticle.PlayticleMod;
import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.config.ShatterConfig;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Collection;

/**
 * Merender seluruh {@link ShatterSimulation} aktif dengan geometri camera-relative (nol alokasi per frame):
 * 1. Kubus voxel skin / kuboid bulat 100% opaque ({@code RenderTypes.entitySolid})
 * 2. Aura biru aditif & V-wake khusus Fase B dan peluruhan singkat awal Fase C;
 *    nol draw call overlay sama sekali selama Fase E (CRAWL), Fase F (BUILD), dan Fase G (LOCK).
 */
public final class ShatterRenderer {
	private static final Identifier WHITE_TEX = PlayticleMod.id("shatter_proc/white");
	private static final Identifier WIND_AURA_TEX = PlayticleMod.id("shatter_proc/aura_wind");
	private static final Identifier STREAK_TEX = PlayticleMod.id("shatter_proc/streak");

	private static RenderPipeline additivePipeline;
	private static OitPipelineSet additiveOitSet;
	private static RenderType solidVoxelRenderType;
	private static RenderType windAuraRenderType;
	private static RenderType streakRenderType;

	private static boolean initialized = false;
	private static boolean texturesRegistered = false;

	private static volatile int lastAuraDraws = 0;
	private static volatile int lastTrailDraws = 0;

	private static final float[][] FACE_NORMALS = {
			{0f, 0f, 1f},   // +Z front
			{0f, 0f, -1f},  // -Z back
			{1f, 0f, 0f},   // +X left
			{-1f, 0f, 0f},  // -X right
			{0f, 1f, 0f},   // +Y top
			{0f, -1f, 0f}   // -Y bottom
	};

	private static final float[][] FACE_U_AXES = {
			{1f, 0f, 0f},
			{-1f, 0f, 0f},
			{0f, 0f, -1f},
			{0f, 0f, 1f},
			{1f, 0f, 0f},
			{1f, 0f, 0f}
	};
	private static final float[][] FACE_V_AXES = {
			{0f, 1f, 0f},
			{0f, 1f, 0f},
			{0f, 1f, 0f},
			{0f, 1f, 0f},
			{0f, 0f, -1f},
			{0f, 0f, 1f}
	};

	private static final float[][][] GRID_POS_U = new float[6][9][3];
	private static final float[][][] GRID_NORM_BASE = new float[6][9][3];

	static {
		for (int f = 0; f < 6; f++) {
			float[] fn = FACE_NORMALS[f];
			float[] fu = FACE_U_AXES[f];
			float[] fv = FACE_V_AXES[f];
			int idx = 0;
			for (int r = 0; r < 3; r++) {
				float sv = -1.0f + r;
				for (int c = 0; c < 3; c++) {
					float su = -1.0f + c;
					float cx = fn[0] + fu[0] * su + fv[0] * sv;
					float cy = fn[1] + fu[1] * su + fv[1] * sv;
					float cz = fn[2] + fu[2] * su + fv[2] * sv;
					GRID_POS_U[f][idx][0] = cx;
					GRID_POS_U[f][idx][1] = cy;
					GRID_POS_U[f][idx][2] = cz;
					float len = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
					GRID_NORM_BASE[f][idx][0] = cx / len;
					GRID_NORM_BASE[f][idx][1] = cy / len;
					GRID_NORM_BASE[f][idx][2] = cz / len;
					idx++;
				}
			}
		}
	}

	// Scratch math objects untuk menjamin zero allocations per frame
	private static final Quaternionf SCRATCH_QUAT = new Quaternionf();
	private static final Vector3f SCRATCH_N = new Vector3f();
	private static final Vector3f SCRATCH_P0 = new Vector3f();
	private static final Vector3f SCRATCH_P1 = new Vector3f();
	private static final Vector3f SCRATCH_P2 = new Vector3f();
	private static final Vector3f SCRATCH_P3 = new Vector3f();
	private static final Vector3f SCRATCH_CAM_RIGHT = new Vector3f();
	private static final Vector3f SCRATCH_CAM_UP = new Vector3f();
	private static final Vector3f SCRATCH_SIDE = new Vector3f();
	private static final Vector3f SCRATCH_BACK = new Vector3f();
	private static final Vector3f SCRATCH_TO_CAM = new Vector3f();
	private static final float[] SCRATCH_ROT = new float[3];
	private static final double[] SCRATCH_WPOS = new double[3];
	private static final float[] SCRATCH_GRID_X = new float[9];
	private static final float[] SCRATCH_GRID_Y = new float[9];
	private static final float[] SCRATCH_GRID_Z = new float[9];
	private static final float[] SCRATCH_GRID_NX = new float[9];
	private static final float[] SCRATCH_GRID_NY = new float[9];
	private static final float[] SCRATCH_GRID_NZ = new float[9];
	private static final BlockPos.MutableBlockPos SCRATCH_BP = new BlockPos.MutableBlockPos();

	private ShatterRenderer() {}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		additivePipeline = RenderPipelines.register(
				RenderPipeline.builder(RenderPipelines.ENTITY_NO_LIGHTMAP_SNIPPET, RenderPipelines.EYES_SNIPPET)
						.withLocation(PlayticleMod.id("pipeline/shatter_additive"))
						.withCull(false)
						.withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
						.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
						.build()
		);
		additiveOitSet = RenderPipelines.register(
				OitPipelineSet.builder(
						"playticle_shatter_additive",
						RenderPipeline.builder(RenderPipelines.OIT_ENTITY_SNIPPET, RenderPipelines.EYES_SNIPPET)
								.withCull(false)
								.withShaderDefine("OIT_ADDITIVE")
				).build()
		);

		solidVoxelRenderType = RenderTypes.entitySolid(WHITE_TEX);
		windAuraRenderType = createAdditiveRenderType("playticle_shatter_wind_aura", WIND_AURA_TEX);
		streakRenderType = createAdditiveRenderType("playticle_shatter_streak", STREAK_TEX);

		LevelRenderEvents.COLLECT_SUBMITS.register(ShatterRenderer::onCollectSubmits);
	}

	private static RenderType createAdditiveRenderType(String name, Identifier tex) {
		RenderSetup setup = RenderSetup.builder(additivePipeline)
				.setOitPipelines(additiveOitSet)
				.withTexture("Sampler0", tex)
				.createRenderSetup();
		return RenderType.create(name, setup);
	}

	public static void invalidateTextures() {
		texturesRegistered = false;
	}

	public static int lastAuraDraws() {
		return lastAuraDraws;
	}

	public static int lastTrailDraws() {
		return lastTrailDraws;
	}

	public static int lastOverlayDraws() {
		return lastAuraDraws + lastTrailDraws;
	}

	private static void ensureTexturesRegistered(Minecraft mc) {
		if (texturesRegistered) {
			return;
		}
		TextureManager tm = mc.getTextureManager();
		registerWhiteTexture(tm);
		registerRadialGlowTexture(tm, WIND_AURA_TEX,
				224, 247, 255, 0.88f,
				56, 189, 248, 0.34f);
		registerStreakTexture(tm);
		texturesRegistered = true;
	}

	private static void registerWhiteTexture(TextureManager tm) {
		NativeImage img = new NativeImage(4, 4, false);
		for (int y = 0; y < 4; y++) {
			for (int x = 0; x < 4; x++) {
				img.setPixel(x, y, 0xFFFFFFFF);
			}
		}
		tm.register(WHITE_TEX, new DynamicTexture(WHITE_TEX::toString, img));
	}

	private static void registerRadialGlowTexture(
			TextureManager tm, Identifier id,
			int r0, int g0, int b0, float a0,
			int r1, int g1, int b1, float a1
	) {
		final int size = 64;
		final float half = (size - 1) * 0.5f;
		NativeImage img = new NativeImage(size, size, false);
		for (int py = 0; py < size; py++) {
			for (int px = 0; px < size; px++) {
				float dx = (px - half) / half;
				float dy = (py - half) / half;
				float dist = Math.min(1.0f, (float) Math.hypot(dx, dy));
				float r, g, b, a;
				if (dist <= 0.35f) {
					float t = dist / 0.35f;
					r = Mth.lerp(t, r0, r1);
					g = Mth.lerp(t, g0, g1);
					b = Mth.lerp(t, b0, b1);
					a = Mth.lerp(t, a0, a1);
				} else {
					float t = (dist - 0.35f) / 0.65f;
					r = r1;
					g = g1;
					b = b1;
					a = a1 * (1.0f - t) * (1.0f - t * 0.35f);
				}
				if (dist >= 0.99f) {
					a = 0.0f;
				}
				int ai = Mth.clamp(Math.round(a * 255.0f), 0, 255);
				int ri = Mth.clamp(Math.round(r), 0, 255);
				int gi = Mth.clamp(Math.round(g), 0, 255);
				int bi = Mth.clamp(Math.round(b), 0, 255);
				img.setPixel(px, py, (ai << 24) | (ri << 16) | (gi << 8) | bi);
			}
		}
		tm.register(id, new DynamicTexture(id::toString, img));
	}

	private static void registerStreakTexture(TextureManager tm) {
		final int size = 32;
		NativeImage img = new NativeImage(size, size, false);
		for (int py = 0; py < size; py++) {
			float v = (py + 0.5f) / size;
			float endCap = smoothstep(0.0f, 0.14f, v) * (1.0f - smoothstep(0.86f, 1.0f, v));
			for (int px = 0; px < size; px++) {
				float u = (px + 0.5f) / size;
				float du = Math.abs(u - 0.5f) * 2.0f;
				float widthProf = (float) Math.sqrt(Math.max(0.0, 1.0 - du * du));
				float a = endCap * widthProf;
				int ai = Mth.clamp(Math.round(a * 255.0f), 0, 255);
				img.setPixel(px, py, (ai << 24) | 0x00FFFFFF);
			}
		}
		tm.register(STREAK_TEX, new DynamicTexture(STREAK_TEX::toString, img));
	}

	private static void onCollectSubmits(LevelRenderContext context) {
		lastAuraDraws = 0;
		lastTrailDraws = 0;
		Collection<ShatterAnimManager.ActiveInstance> active = ShatterAnimManager.activeInstances();
		if (active.isEmpty()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		ClientLevel level = mc.level;
		if (level == null) {
			return;
		}
		ShatterConfig sc = PlayticleConfig.get().shatter;
		if (!sc.enabled) {
			return;
		}
		ensureTexturesRegistered(mc);

		CameraRenderState camState = context.levelState().cameraRenderState;
		Vec3 camPos = camState.pos;
		Quaternionf camRot = camState.orientation;
		PoseStack poseStack = context.poseStack();
		SubmitNodeCollector collector = context.submitNodeCollector();
		boolean reduced = sc.reducedMotion || PlayticleConfig.get().reducedMotion;
		boolean fullbright = sc.fullbright;
		boolean cube3D = sc.cube3D && !reduced;
		boolean isFirstPerson = camState.isFirstPerson;
		var localPlayerUuid = mc.player != null ? mc.player.getUUID() : null;

		for (ShatterAnimManager.ActiveInstance inst : active) {
			double dx = inst.livePlayerX - camPos.x;
			double dy = inst.livePlayerY - camPos.y;
			double dz = inst.livePlayerZ - camPos.z;
			if (dx * dx + dy * dy + dz * dz > 96.0 * 96.0) {
				continue;
			}
			boolean skipNearEye = isFirstPerson && inst.playerUuid.equals(localPlayerUuid);
			submitInstance(inst, level, camPos, camRot, poseStack, collector, fullbright, cube3D, reduced, skipNearEye);
		}
	}

	private static void submitInstance(
			ShatterAnimManager.ActiveInstance inst,
			ClientLevel level,
			Vec3 camPos,
			Quaternionf camRot,
			PoseStack poseStack,
			SubmitNodeCollector collector,
			boolean fullbright,
			boolean cube3D,
			boolean reduced,
			boolean skipNearEye
	) {
		ShatterSimulation sim = inst.sim;
		float alpha = sim.renderAlpha();
		double renderTime = sim.renderTimeSec();
		double errX = inst.livePlayerX - sim.renderPlayerX();
		double errY = inst.livePlayerY - sim.renderPlayerY();
		double errZ = inst.livePlayerZ - sim.renderPlayerZ();
		float liveYawDeg = inst.livePlayerYawDeg;
		float buildP = sim.renderBuildProgress();

		// 1. Voxel tubuh 100% opaque
		collector.submitCustomGeometry(poseStack, solidVoxelRenderType, (pose, consumer) ->
				emitVoxels(pose, consumer, sim, level, camPos, camRot, alpha, renderTime,
						errX, errY, errZ, liveYawDeg, buildP, fullbright, cube3D, skipNearEye));

		if (!reduced) {
			// 2. Aura biru (hanya Fase B dan peluruhan singkat awal Fase C; 0 draw call selama CRAWL/BUILD/LOCK)
			if (sim.hasActiveAura()) {
				lastAuraDraws++;
				collector.submitCustomGeometry(poseStack, windAuraRenderType, (pose, consumer) ->
						emitAuras(pose, consumer, sim, camPos, camRot, alpha, renderTime,
								errX, errY, errZ, liveYawDeg, buildP, skipNearEye));
			}

			// 3. V-wake Fase B & peluruhan trail singkat Fase C (0 draw call selama CRAWL/BUILD/LOCK)
			if (sim.hasActiveTrail()) {
				lastTrailDraws++;
				collector.submitCustomGeometry(poseStack, streakRenderType, (pose, consumer) ->
						emitTrails(pose, consumer, sim, camPos, camRot, alpha, renderTime,
								errX, errY, errZ, liveYawDeg, buildP, skipNearEye));
			}
		}
	}

	private static void computeVoxelRenderPos(
			ShatterSimulation sim, int i, float alpha, double renderTime,
			double errX, double errY, double errZ, float liveYawDeg, float buildP,
			double[] outPos
	) {
		double px = sim.prevX[i] + (sim.x[i] - sim.prevX[i]) * alpha;
		double py = sim.prevY[i] + (sim.y[i] - sim.prevY[i]) * alpha;
		double pz = sim.prevZ[i] + (sim.z[i] - sim.prevZ[i]) * alpha;

		int st = sim.stage[i];
		double trackWeight = 0.0;
		if (st == ShatterSimulation.STAGE_ATTACHED || st == ShatterSimulation.STAGE_LOCKED) {
			trackWeight = 1.0;
		} else if (st == ShatterSimulation.STAGE_JOINING) {
			trackWeight = smoothstep(0.75f, 1.00f, buildP);
		}
		px += errX * trackWeight;
		py += errY * trackWeight;
		pz += errZ * trackWeight;

		float preShake = sim.prevPreShakeAmp[i] + (sim.preShakeAmp[i] - sim.prevPreShakeAmp[i]) * alpha;
		if (preShake > 1.0E-5f) {
			float jit = (float) (preShake * Math.sin(60.0 * renderTime + i));
			ShatterSimulation.rotateYaw(jit, 0.0f, 0.0f, liveYawDeg, SCRATCH_ROT);
			px += SCRATCH_ROT[0];
			pz += SCRATCH_ROT[2];
		}

		float microAmp = sim.prevSettleJitterAmp[i] + (sim.settleJitterAmp[i] - sim.prevSettleJitterAmp[i]) * alpha;
		if (microAmp > 1.0E-5f) {
			double w = (3.0 + 2.0 * sim.grid.r1[i]) * Math.PI * 2.0;
			px += microAmp * Math.sin(w * renderTime + sim.grid.angle[i]);
			pz += microAmp * Math.cos(w * renderTime + sim.grid.angle[i] * 1.7);
		}

		outPos[0] = px;
		outPos[1] = py;
		outPos[2] = pz;
	}

	private static void emitVoxels(
			PoseStack.Pose pose,
			VertexConsumer consumer,
			ShatterSimulation sim,
			ClientLevel level,
			Vec3 camPos,
			Quaternionf camRot,
			float alpha,
			double renderTime,
			double errX, double errY, double errZ,
			float liveYawDeg,
			float buildP,
			boolean fullbright,
			boolean cube3D,
			boolean skipNearEye
	) {
		Matrix4f mat = pose.pose();
		ShatterVoxelGrid grid = sim.grid;

		SCRATCH_CAM_RIGHT.set(1f, 0f, 0f).rotate(camRot);
		SCRATCH_CAM_UP.set(0f, 1f, 0f).rotate(camRot);
		SCRATCH_N.set(0f, 0f, 1f).rotate(camRot);

		for (int i = 0; i < sim.count; i++) {
			float sxi = sim.prevSx[i] + (sim.sx[i] - sim.prevSx[i]) * alpha;
			float syi = sim.prevSy[i] + (sim.sy[i] - sim.prevSy[i]) * alpha;
			float szi = sim.prevSz[i] + (sim.sz[i] - sim.prevSz[i]) * alpha;
			if (sxi <= 0.002f || syi <= 0.002f || szi <= 0.002f) {
				continue;
			}

			computeVoxelRenderPos(sim, i, alpha, renderTime, errX, errY, errZ, liveYawDeg, buildP, SCRATCH_WPOS);
			float rx = (float) (SCRATCH_WPOS[0] - camPos.x);
			float ry = (float) (SCRATCH_WPOS[1] - camPos.y);
			float rz = (float) (SCRATCH_WPOS[2] - camPos.z);

			if (skipNearEye && (rx * rx + ry * ry + rz * rz) < 0.09f) {
				continue;
			}

			int light;
			if (fullbright) {
				light = LightCoordsUtil.FULL_BRIGHT;
			} else {
				SCRATCH_BP.set(Mth.floor(SCRATCH_WPOS[0]), Mth.floor(SCRATCH_WPOS[1]), Mth.floor(SCRATCH_WPOS[2]));
				light = LightCoordsUtil.getLightCoords(level, SCRATCH_BP);
			}

			float hx = 0.5f * grid.vw[i] * sxi;
			float hy = 0.5f * grid.vh[i] * syi;
			float hz = 0.5f * grid.vd[i] * szi;

			if (!cube3D) {
				float hr = Math.max(hx, hy);
				int col = grid.primaryColor[i] | 0xFF000000;
				emitBillboardQuad(consumer, mat, rx, ry, rz,
						SCRATCH_CAM_RIGHT, SCRATCH_CAM_UP, SCRATCH_N,
						hr, hr, col, OverlayTexture.NO_OVERLAY, light);
				continue;
			}

			float iPitch = sim.prevPitch[i] + (sim.pitch[i] - sim.prevPitch[i]) * alpha;
			float iYaw = sim.prevYaw[i] + (sim.yaw[i] - sim.prevYaw[i]) * alpha;
			float iRoll = sim.prevRoll[i] + (sim.roll[i] - sim.prevRoll[i]) * alpha;
			float rnd = sim.prevRoundness[i] + (sim.roundness[i] - sim.prevRoundness[i]) * alpha;

			SCRATCH_QUAT.identity().rotateYXZ(iYaw, iPitch, iRoll);
			int faceBase = i * 6;

			if (rnd <= 0.04f) {
				for (int f = 0; f < 6; f++) {
					float[] fn = FACE_NORMALS[f];
					SCRATCH_N.set(fn[0], fn[1], fn[2]).rotate(SCRATCH_QUAT);
					float cx = rx + SCRATCH_N.x * (f < 2 ? hz : (f < 4 ? hx : hy));
					float cy = ry + SCRATCH_N.y * (f < 2 ? hz : (f < 4 ? hx : hy));
					float cz = rz + SCRATCH_N.z * (f < 2 ? hz : (f < 4 ? hx : hy));
					if (SCRATCH_N.x * -cx + SCRATCH_N.y * -cy + SCRATCH_N.z * -cz <= 0.0f) {
						continue;
					}
					float[] fu = FACE_U_AXES[f];
					float[] fv = FACE_V_AXES[f];
					SCRATCH_P0.set((fn[0] - fu[0] - fv[0]) * hx, (fn[1] - fu[1] - fv[1]) * hy, (fn[2] - fu[2] - fv[2]) * hz).rotate(SCRATCH_QUAT).add(rx, ry, rz);
					SCRATCH_P1.set((fn[0] + fu[0] - fv[0]) * hx, (fn[1] + fu[1] - fv[1]) * hy, (fn[2] + fu[2] - fv[2]) * hz).rotate(SCRATCH_QUAT).add(rx, ry, rz);
					SCRATCH_P2.set((fn[0] + fu[0] + fv[0]) * hx, (fn[1] + fu[1] + fv[1]) * hy, (fn[2] + fu[2] + fv[2]) * hz).rotate(SCRATCH_QUAT).add(rx, ry, rz);
					SCRATCH_P3.set((fn[0] - fu[0] + fv[0]) * hx, (fn[1] - fu[1] + fv[1]) * hy, (fn[2] - fu[2] + fv[2]) * hz).rotate(SCRATCH_QUAT).add(rx, ry, rz);

					int color = grid.faceColors[faceBase + f] | 0xFF000000;
					addEntityQuad(consumer, mat, SCRATCH_P0, SCRATCH_P1, SCRATCH_P2, SCRATCH_P3,
							SCRATCH_N.x, SCRATCH_N.y, SCRATCH_N.z, color, OverlayTexture.NO_OVERLAY, light);
				}
			} else {
				float maxH = Math.max(hx, Math.max(hy, hz));
				for (int f = 0; f < 6; f++) {
					float[] fn = FACE_NORMALS[f];
					SCRATCH_N.set(fn[0], fn[1], fn[2]).rotate(SCRATCH_QUAT);
					if (SCRATCH_N.x * -rx + SCRATCH_N.y * -ry + SCRATCH_N.z * -rz < -1.8f * maxH) {
						continue;
					}
					int color = grid.faceColors[faceBase + f] | 0xFF000000;
					for (int k = 0; k < 9; k++) {
						float[] pu = GRID_POS_U[f][k];
						float[] nb = GRID_NORM_BASE[f][k];
						float lx = Mth.lerp(rnd, pu[0], nb[0] * 1.12f) * hx;
						float ly = Mth.lerp(rnd, pu[1], nb[1] * 1.12f) * hy;
						float lz = Mth.lerp(rnd, pu[2], nb[2] * 1.12f) * hz;
						SCRATCH_P0.set(lx, ly, lz).rotate(SCRATCH_QUAT);
						SCRATCH_GRID_X[k] = rx + SCRATCH_P0.x;
						SCRATCH_GRID_Y[k] = ry + SCRATCH_P0.y;
						SCRATCH_GRID_Z[k] = rz + SCRATCH_P0.z;

						float nbx = Mth.lerp(rnd * 0.85f, fn[0], nb[0]);
						float nby = Mth.lerp(rnd * 0.85f, fn[1], nb[1]);
						float nbz = Mth.lerp(rnd * 0.85f, fn[2], nb[2]);
						SCRATCH_P1.set(nbx, nby, nbz).normalize().rotate(SCRATCH_QUAT);
						SCRATCH_GRID_NX[k] = SCRATCH_P1.x;
						SCRATCH_GRID_NY[k] = SCRATCH_P1.y;
						SCRATCH_GRID_NZ[k] = SCRATCH_P1.z;
					}
					for (int r = 0; r < 2; r++) {
						for (int c = 0; c < 2; c++) {
							int i00 = r * 3 + c;
							int i10 = i00 + 1;
							int i11 = i00 + 4;
							int i01 = i00 + 3;
							emitRoundedQuad(consumer, mat, i00, i10, i11, i01, color, OverlayTexture.NO_OVERLAY, light);
						}
					}
				}
			}
		}
	}

	private static void emitAuras(
			PoseStack.Pose pose,
			VertexConsumer consumer,
			ShatterSimulation sim,
			Vec3 camPos,
			Quaternionf camRot,
			float alpha,
			double renderTime,
			double errX, double errY, double errZ,
			float liveYawDeg,
			float buildP,
			boolean skipNearEye
	) {
		Matrix4f mat = pose.pose();
		SCRATCH_CAM_RIGHT.set(1f, 0f, 0f).rotate(camRot);
		SCRATCH_CAM_UP.set(0f, 1f, 0f).rotate(camRot);
		SCRATCH_N.set(0f, 0f, 1f).rotate(camRot);

		for (int i = 0; i < sim.count; i++) {
			float finalA = sim.prevAuraAlpha[i] + (sim.auraAlpha[i] - sim.prevAuraAlpha[i]) * alpha;
			if (finalA <= 0.008f) {
				continue;
			}
			float rad = sim.prevAuraRadius[i] + (sim.auraRadius[i] - sim.prevAuraRadius[i]) * alpha;
			if (rad <= 0.005f) {
				continue;
			}

			computeVoxelRenderPos(sim, i, alpha, renderTime, errX, errY, errZ, liveYawDeg, buildP, SCRATCH_WPOS);
			float rx = (float) (SCRATCH_WPOS[0] - camPos.x);
			float ry = (float) (SCRATCH_WPOS[1] - camPos.y);
			float rz = (float) (SCRATCH_WPOS[2] - camPos.z);
			if (skipNearEye && (rx * rx + ry * ry + rz * rz) < 0.09f) {
				continue;
			}

			int col = ARGB.colorFromFloat(finalA, 1.0f, 1.0f, 1.0f);
			emitBillboardQuad(consumer, mat, rx, ry, rz,
					SCRATCH_CAM_RIGHT, SCRATCH_CAM_UP, SCRATCH_N,
					rad, rad, col, OverlayTexture.NO_OVERLAY, LightCoordsUtil.FULL_BRIGHT);
		}
	}

	private static void emitTrails(
			PoseStack.Pose pose,
			VertexConsumer consumer,
			ShatterSimulation sim,
			Vec3 camPos,
			Quaternionf camRot,
			float alpha,
			double renderTime,
			double errX, double errY, double errZ,
			float liveYawDeg,
			float buildP,
			boolean skipNearEye
	) {
		Matrix4f mat = pose.pose();
		ShatterVoxelGrid grid = sim.grid;
		SCRATCH_CAM_RIGHT.set(1f, 0f, 0f).rotate(camRot);

		for (int i = 0; i < sim.count; i++) {
			float tAlpha = sim.prevTrailAlpha[i] + (sim.trailAlpha[i] - sim.prevTrailAlpha[i]) * alpha;
			float tLen = sim.prevTrailLen[i] + (sim.trailLen[i] - sim.prevTrailLen[i]) * alpha;
			if (tAlpha <= 0.01f || tLen <= 0.012f) {
				continue;
			}

			float vx = sim.vx[i], vy = sim.vy[i], vz = sim.vz[i];
			float spdSq = vx * vx + vy * vy + vz * vz;
			if (spdSq < 0.04f) {
				continue;
			}

			computeVoxelRenderPos(sim, i, alpha, renderTime, errX, errY, errZ, liveYawDeg, buildP, SCRATCH_WPOS);
			float rx = (float) (SCRATCH_WPOS[0] - camPos.x);
			float ry = (float) (SCRATCH_WPOS[1] - camPos.y);
			float rz = (float) (SCRATCH_WPOS[2] - camPos.z);
			if (skipNearEye && (rx * rx + ry * ry + rz * rz) < 0.09f) {
				continue;
			}

			float invSpd = 1.0f / (float) Math.sqrt(spdSq);
			SCRATCH_BACK.set(-vx * invSpd, -vy * invSpd, -vz * invSpd);
			SCRATCH_TO_CAM.set(-rx, -ry, -rz);
			if (SCRATCH_TO_CAM.lengthSquared() < 1.0E-4f) {
				continue;
			}
			SCRATCH_TO_CAM.normalize();
			SCRATCH_SIDE.set(SCRATCH_BACK).cross(SCRATCH_TO_CAM);
			if (SCRATCH_SIDE.lengthSquared() < 1.0E-4f) {
				SCRATCH_SIDE.set(SCRATCH_CAM_RIGHT);
			} else {
				SCRATCH_SIDE.normalize();
			}

			float sxi = sim.prevSx[i] + (sim.sx[i] - sim.prevSx[i]) * alpha;
			float syi = sim.prevSy[i] + (sim.sy[i] - sim.prevSy[i]) * alpha;
			float w = grid.vw[i] * sxi;
			float h = grid.vh[i] * syi;
			float spread = sim.prevTrailSpread[i] + (sim.trailSpread[i] - sim.prevTrailSpread[i]) * alpha;
			float halfThick = Math.max(0.008f * grid.scaleK, w * 0.21f);

			// #BAE6FD (186, 230, 253) — hanya biru angin (tanpa crossfade ungu)
			int col = ARGB.colorFromFloat(tAlpha, 186f / 255f, 230f / 255f, 253f / 255f);

			float ax = rx - SCRATCH_BACK.x * (h * 0.15f);
			float ay = ry - SCRATCH_BACK.y * (h * 0.15f);
			float az = rz - SCRATCH_BACK.z * (h * 0.15f);

			float bx = rx + SCRATCH_BACK.x * (tLen * 0.85f);
			float by = ry + SCRATCH_BACK.y * (tLen * 0.85f);
			float bz = rz + SCRATCH_BACK.z * (tLen * 0.85f);

			float armOffset = w * spread;
			emitRibbonSegment(consumer, mat,
					ax, ay, az,
					bx - SCRATCH_SIDE.x * armOffset, by - SCRATCH_SIDE.y * armOffset, bz - SCRATCH_SIDE.z * armOffset,
					SCRATCH_TO_CAM, halfThick, col);
			emitRibbonSegment(consumer, mat,
					ax, ay, az,
					bx + SCRATCH_SIDE.x * armOffset, by + SCRATCH_SIDE.y * armOffset, bz + SCRATCH_SIDE.z * armOffset,
					SCRATCH_TO_CAM, halfThick, col);
		}
	}

	private static void emitRibbonSegment(
			VertexConsumer consumer, Matrix4f mat,
			float x0, float y0, float z0,
			float x1, float y1, float z1,
			Vector3f toCam, float halfThick, int col
	) {
		float dx = x1 - x0;
		float dy = y1 - y0;
		float dz = z1 - z0;
		float lenSq = dx * dx + dy * dy + dz * dz;
		if (lenSq < 1.0E-6f) {
			return;
		}
		float sx = dy * toCam.z - dz * toCam.y;
		float sy = dz * toCam.x - dx * toCam.z;
		float sz = dx * toCam.y - dy * toCam.x;
		float sLen = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
		if (sLen < 1.0E-5f) {
			return;
		}
		float inv = halfThick / sLen;
		sx *= inv;
		sy *= inv;
		sz *= inv;

		addEntityVertex(consumer, mat, x0 - sx, y0 - sy, z0 - sz, 0f, 0f, col, LightCoordsUtil.FULL_BRIGHT, toCam.x, toCam.y, toCam.z);
		addEntityVertex(consumer, mat, x0 + sx, y0 + sy, z0 + sz, 1f, 0f, col, LightCoordsUtil.FULL_BRIGHT, toCam.x, toCam.y, toCam.z);
		addEntityVertex(consumer, mat, x1 + sx, y1 + sy, z1 + sz, 1f, 1f, col, LightCoordsUtil.FULL_BRIGHT, toCam.x, toCam.y, toCam.z);
		addEntityVertex(consumer, mat, x1 - sx, y1 - sy, z1 - sz, 0f, 1f, col, LightCoordsUtil.FULL_BRIGHT, toCam.x, toCam.y, toCam.z);
	}

	private static void emitBillboardQuad(
			VertexConsumer consumer, Matrix4f mat,
			float cx, float cy, float cz,
			Vector3f right, Vector3f up, Vector3f normal,
			float hw, float hh,
			int color, int overlay, int light
	) {
		float rx = right.x * hw, ry = right.y * hw, rz = right.z * hw;
		float ux = up.x * hh, uy = up.y * hh, uz = up.z * hh;
		addEntityVertex(consumer, mat, cx - rx - ux, cy - ry - uy, cz - rz - uz, 0f, 1f, color, overlay, light, normal.x, normal.y, normal.z);
		addEntityVertex(consumer, mat, cx + rx - ux, cy + ry - uy, cz + rz - uz, 1f, 1f, color, overlay, light, normal.x, normal.y, normal.z);
		addEntityVertex(consumer, mat, cx + rx + ux, cy + ry + uy, cz + rz + uz, 1f, 0f, color, overlay, light, normal.x, normal.y, normal.z);
		addEntityVertex(consumer, mat, cx - rx + ux, cy - ry + uy, cz - rz + uz, 0f, 0f, color, overlay, light, normal.x, normal.y, normal.z);
	}

	private static void addEntityQuad(
			VertexConsumer consumer, Matrix4f mat,
			Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3,
			float nx, float ny, float nz,
			int color, int overlay, int light
	) {
		addEntityVertex(consumer, mat, p0.x, p0.y, p0.z, 0.25f, 0.75f, color, overlay, light, nx, ny, nz);
		addEntityVertex(consumer, mat, p1.x, p1.y, p1.z, 0.75f, 0.75f, color, overlay, light, nx, ny, nz);
		addEntityVertex(consumer, mat, p2.x, p2.y, p2.z, 0.75f, 0.25f, color, overlay, light, nx, ny, nz);
		addEntityVertex(consumer, mat, p3.x, p3.y, p3.z, 0.25f, 0.25f, color, overlay, light, nx, ny, nz);
	}

	private static void emitRoundedQuad(
			VertexConsumer consumer, Matrix4f mat,
			int i0, int i1, int i2, int i3,
			int color, int overlay, int light
	) {
		addEntityVertex(consumer, mat, SCRATCH_GRID_X[i0], SCRATCH_GRID_Y[i0], SCRATCH_GRID_Z[i0], 0.25f, 0.75f, color, overlay, light, SCRATCH_GRID_NX[i0], SCRATCH_GRID_NY[i0], SCRATCH_GRID_NZ[i0]);
		addEntityVertex(consumer, mat, SCRATCH_GRID_X[i1], SCRATCH_GRID_Y[i1], SCRATCH_GRID_Z[i1], 0.75f, 0.75f, color, overlay, light, SCRATCH_GRID_NX[i1], SCRATCH_GRID_NY[i1], SCRATCH_GRID_NZ[i1]);
		addEntityVertex(consumer, mat, SCRATCH_GRID_X[i2], SCRATCH_GRID_Y[i2], SCRATCH_GRID_Z[i2], 0.75f, 0.25f, color, overlay, light, SCRATCH_GRID_NX[i2], SCRATCH_GRID_NY[i2], SCRATCH_GRID_NZ[i2]);
		addEntityVertex(consumer, mat, SCRATCH_GRID_X[i3], SCRATCH_GRID_Y[i3], SCRATCH_GRID_Z[i3], 0.25f, 0.25f, color, overlay, light, SCRATCH_GRID_NX[i3], SCRATCH_GRID_NY[i3], SCRATCH_GRID_NZ[i3]);
	}

	private static void addEntityVertex(
			VertexConsumer consumer, Matrix4f mat,
			float x, float y, float z,
			float u, float v, int color, int light,
			float nx, float ny, float nz
	) {
		addEntityVertex(consumer, mat, x, y, z, u, v, color, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
	}

	private static void addEntityVertex(
			VertexConsumer consumer, Matrix4f mat,
			float x, float y, float z,
			float u, float v, int color, int overlay, int light,
			float nx, float ny, float nz
	) {
		float tx = mat.m00() * x + mat.m10() * y + mat.m20() * z + mat.m30();
		float ty = mat.m01() * x + mat.m11() * y + mat.m21() * z + mat.m31();
		float tz = mat.m02() * x + mat.m12() * y + mat.m22() * z + mat.m32();
		consumer.addVertex(tx, ty, tz, color, u, v, overlay, light, nx, ny, nz);
	}

	private static float smoothstep(float e0, float e1, float x) {
		float t = Mth.clamp((x - e0) / Math.max(1.0E-5f, e1 - e0), 0.0f, 1.0f);
		return t * t * (3.0f - 2.0f * t);
	}
}
