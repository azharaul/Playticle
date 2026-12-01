package com.playticle.shatter.client.anim;

import com.playticle.client.PlayticleClientMod;
import com.playticle.client.render.ClientSkinResolver;
import com.playticle.config.PlayticleConfig;
import com.playticle.morph.MorphForm;
import com.playticle.morph.MorphFormRegistry;
import com.playticle.shatter.client.ShatterDebugManager;
import com.playticle.shatter.client.particle.ShatterParticleManager;
import com.playticle.shatter.config.ShatterConfig;
import com.playticle.shatter.gen.FragmentGenerator;
import com.playticle.shatter.gen.SkinSampler;
import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPalette;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mengatur siklus hidup {@link ShatterSimulation} per pemain: menjalankan 120 Hz fixed-timestep
 * berbasis waktu frame ekstraksi (dengan proteksi pause/tickrate, teleport, dan cache raycast lantai).
 */
public final class ShatterAnimManager {
	public static final class ActiveInstance {
		public final UUID playerUuid;
		public final int entityId;
		public final ShatterSimulation sim;
		public final CachedFloorSampler floorSampler;
		public final float visualHeight;
		public final float centerY;

		public double livePlayerX;
		public double livePlayerY;
		public double livePlayerZ;
		public float livePlayerYawDeg;
		double prevTrackPx;
		double prevTrackPy;
		double prevTrackPz;
		boolean hasPrevTrack = false;
		float peakAirVyPerSec = 0.0f;

		ActiveInstance(UUID playerUuid, int entityId, ShatterSimulation sim, CachedFloorSampler floorSampler,
					   double px, double py, double pz, float yawDeg, float visualHeight) {
			this.playerUuid = playerUuid;
			this.entityId = entityId;
			this.sim = sim;
			this.floorSampler = floorSampler;
			this.visualHeight = visualHeight;
			this.centerY = visualHeight * 0.5f;
			this.livePlayerX = px;
			this.livePlayerY = py;
			this.livePlayerZ = pz;
			this.livePlayerYawDeg = yawDeg;
		}
	}

	private static final class CachedFloorSampler implements ShatterSimulation.FloorSampler {
		private ClientLevel level;
		private final @Nullable Entity raycastEntity;
		private final Long2FloatOpenHashMap columnCache = new Long2FloatOpenHashMap(64);
		private double lastGroundQueryX = Double.NaN;
		private double lastGroundQueryZ = Double.NaN;
		private long lastGroundQueryTick = Long.MIN_VALUE;
		private float cachedGroundBelow = Float.NaN;

		CachedFloorSampler(ClientLevel level, @Nullable Entity raycastEntity) {
			this.level = level;
			this.raycastEntity = raycastEntity;
			this.columnCache.defaultReturnValue(Float.NaN);
		}

		void updateLevel(ClientLevel level) {
			if (this.level != level) {
				this.level = level;
				this.columnCache.clear();
				this.lastGroundQueryX = Double.NaN;
			}
		}

		@Override
		public float findGroundBelow(double x, double y, double z) {
			long nowTick = level.getGameTime();
			boolean moved = Double.isNaN(lastGroundQueryX)
					|| Math.abs(x - lastGroundQueryX) > 0.5
					|| Math.abs(z - lastGroundQueryZ) > 0.5;
			if (!moved && (nowTick - lastGroundQueryTick) < 3L) {
				return cachedGroundBelow;
			}
			lastGroundQueryX = x;
			lastGroundQueryZ = z;
			lastGroundQueryTick = nowTick;

			Vec3 start = new Vec3(x, y + 0.15, z);
			Vec3 end = new Vec3(x, y - 128.0, z);
			ClipContext ctx = raycastEntity != null
					? new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, raycastEntity)
					: new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty());
			BlockHitResult hit = level.clip(ctx);
			if (hit.getType() == HitResult.Type.BLOCK) {
				cachedGroundBelow = (float) hit.getLocation().y;
			} else {
				cachedGroundBelow = Float.NaN;
			}
			return cachedGroundBelow;
		}

		@Override
		public float findFloorAtColumn(double x, double particleY, double z, double referenceY) {
			int bx = Mth.floor(x);
			int bz = Mth.floor(z);
			long key = BlockPos.asLong(bx, 0, bz);
			float cached = columnCache.get(key);
			if (!Float.isNaN(cached)) {
				return cached;
			}
			if (columnCache.size() > 256) {
				columnCache.clear();
			}
			double topY = Math.max(referenceY + 2.4, particleY + 0.6);
			Vec3 start = new Vec3(bx + 0.5, topY, bz + 0.5);
			Vec3 end = new Vec3(bx + 0.5, referenceY - 24.0, bz + 0.5);
			ClipContext ctx = raycastEntity != null
					? new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, raycastEntity)
					: new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty());
			BlockHitResult hit = level.clip(ctx);
			float result = hit.getType() == HitResult.Type.BLOCK
					? (float) hit.getLocation().y
					: (float) (referenceY - 24.0);
			columnCache.put(key, result);
			return result;
		}
	}

	private static final Map<UUID, ActiveInstance> ACTIVE = new ConcurrentHashMap<>();
	private static final ShatterSimulation.AnimParams SCRATCH_PARAMS = new ShatterSimulation.AnimParams();
	private static boolean initialized = false;
	private static long lastWallNs = 0L;

	private ShatterAnimManager() {}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		LevelExtractionEvents.END_EXTRACTION.register(ShatterAnimManager::onEndExtraction);
	}

	private static ShatterSimulation.AnimParams syncParams(ShatterConfig sc) {
		SCRATCH_PARAMS.impactGlowFade = sc.impactGlowFade;
		SCRATCH_PARAMS.particleGravity = sc.particleGravity;
		SCRATCH_PARAMS.impactSpeedRef = sc.impactSpeedRef;
		SCRATCH_PARAMS.maxHopApex = sc.maxHopApex;
		SCRATCH_PARAMS.scatterScale = sc.scatterScale;
		SCRATCH_PARAMS.groundFrictionMuMin = sc.groundFrictionMuMin;
		SCRATCH_PARAMS.groundFrictionMuMax = sc.groundFrictionMuMax;
		SCRATCH_PARAMS.settleJitter = sc.settleJitter;
		SCRATCH_PARAMS.crawlDuration = sc.crawlDuration;
		SCRATCH_PARAMS.crawlMaxSpeed = sc.crawlMaxSpeed;
		SCRATCH_PARAMS.crawlStartDelayBase = sc.crawlStartDelayBase;
		SCRATCH_PARAMS.crawlStartDelayHead = sc.crawlStartDelayHead;
		SCRATCH_PARAMS.crawlStartDelayRand = sc.crawlStartDelayRand;
		SCRATCH_PARAMS.pileRadiusMin = sc.pileRadiusMin;
		SCRATCH_PARAMS.pileRadiusMax = sc.pileRadiusMax;
		SCRATCH_PARAMS.pileHeightMin = sc.pileHeightMin;
		SCRATCH_PARAMS.pileHeightMax = sc.pileHeightMax;
		SCRATCH_PARAMS.buildDuration = sc.buildDuration;
		SCRATCH_PARAMS.joinSpringOmega = sc.joinSpringOmega;
		SCRATCH_PARAMS.buildStartRatio = sc.buildStartRatio;
		SCRATCH_PARAMS.sizeScale = sc.sizeScale;
		return SCRATCH_PARAMS;
	}

	public static float estimateFallEntrySpeed(float fallDistance) {
		return (float) Math.min(78.4, Math.sqrt(Math.max(2.0, fallDistance) * 48.0));
	}

	public static void startMidAirDisperse(
			Minecraft mc,
			UUID playerUuid,
			int entityId,
			double x, double y, double z,
			double vx, double vy, double vz,
			float bodyYaw,
			float fallDistance,
			long seed,
			Optional<Identifier> formIdOpt,
			Optional<String> variantOpt
	) {
		ClientLevel level = mc.level;
		if (level == null) {
			return;
		}
		ShatterConfig sc = PlayticleConfig.get().shatter;
		ShatterVoxelGrid grid = buildVoxelGrid(mc, playerUuid, seed, formIdOpt, variantOpt);
		Entity owner = level.getEntity(entityId);
		if (!(owner instanceof Player)) {
			owner = level.getPlayerByUUID(playerUuid);
		}
		double vxSec = vx * 20.0;
		double vySec = vy * 20.0;
		double vzSec = vz * 20.0;
		if (Math.abs(vySec) < 8.0) {
			vySec = -estimateFallEntrySpeed(fallDistance);
		}

		ShatterSimulation sim = new ShatterSimulation(
				grid, x, y, z, vxSec, vySec, vzSec, bodyYaw,
				true, false, syncParams(sc)
		);
		ActiveInstance inst = new ActiveInstance(
				playerUuid, entityId, sim, new CachedFloorSampler(level, owner),
				x, y, z, bodyYaw, grid.height
		);
		inst.peakAirVyPerSec = (float) Math.abs(vySec);
		ACTIVE.put(playerUuid, inst);
	}

	public static void onImpactBurst(
			Minecraft mc,
			UUID playerUuid,
			int entityId,
			double x, double y, double z,
			double vx, double vy, double vz,
			float bodyYaw,
			float fallDistance,
			long seed,
			Optional<Identifier> formIdOpt,
			Optional<String> variantOpt
	) {
		ClientLevel level = mc.level;
		if (level == null) {
			return;
		}
		ShatterConfig sc = PlayticleConfig.get().shatter;
		ActiveInstance existing = ACTIVE.get(playerUuid);
		if (existing != null && existing.entityId == entityId && !existing.sim.isMainLanded()) {
			float estFallSpd = estimateFallEntrySpeed(fallDistance);
			float entrySpd = Math.max(existing.peakAirVyPerSec, Math.max((float) Math.abs(vy * 20.0), estFallSpd));
			existing.sim.triggerImpact(x, y, z, entrySpd, false, existing.floorSampler);
			playBreakSounds(level, x, y, z, fallDistance, sc);
			return;
		}

		startGroundBreak(mc, playerUuid, entityId, x, y, z, bodyYaw, fallDistance, seed, false, formIdOpt, variantOpt);
	}

	public static void onReformComplete(UUID playerUuid) {
		ActiveInstance inst = ACTIVE.get(playerUuid);
		// Batalkan hanya jika masih melayang (mis. masuk air/creative sebelum mendarat);
		// setelah mendarat biarkan siklus merayap & tumbuh selesai hingga LOCK agar tidak pop.
		if (inst != null && !inst.sim.isMainLanded()) {
			ACTIVE.remove(playerUuid);
		}
	}

	public static void startGroundBreak(
			Minecraft mc,
			UUID playerUuid,
			int entityId,
			double x, double y, double z,
			float bodyYaw,
			float fallDistance,
			long seed,
			boolean fatal,
			Optional<Identifier> formIdOpt,
			Optional<String> variantOpt
	) {
		ClientLevel level = mc.level;
		if (level == null) {
			return;
		}
		ShatterConfig sc = PlayticleConfig.get().shatter;
		ShatterVoxelGrid grid = buildVoxelGrid(mc, playerUuid, seed, formIdOpt, variantOpt);
		Entity owner = level.getEntity(entityId);
		if (!(owner instanceof Player)) {
			owner = level.getPlayerByUUID(playerUuid);
		}
		double estEntryVy = -estimateFallEntrySpeed(fallDistance);

		ShatterSimulation sim = new ShatterSimulation(
				grid, x, y, z, 0.0, estEntryVy, 0.0, bodyYaw,
				false, fatal, syncParams(sc)
		);
		ActiveInstance inst = new ActiveInstance(
				playerUuid, entityId, sim, new CachedFloorSampler(level, owner),
				x, y, z, bodyYaw, grid.height
		);
		ACTIVE.put(playerUuid, inst);
		playBreakSounds(level, x, y, z, fallDistance, sc);
	}

	private static void onEndExtraction(LevelExtractionContext ctx) {
		if (ACTIVE.isEmpty()) {
			lastWallNs = System.nanoTime();
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		ClientLevel level = ctx.level();
		ShatterConfig sc = PlayticleConfig.get().shatter;
		if (level == null || !sc.enabled) {
			ACTIVE.clear();
			lastWallNs = System.nanoTime();
			return;
		}

		long nowNs = System.nanoTime();
		double dtSec;
		if (lastWallNs == 0L || mc.isPaused() || level.tickRateManager().isFrozen()) {
			dtSec = 0.0;
		} else {
			double raw = (nowNs - lastWallNs) * 1.0E-9;
			double rateScale = level.tickRateManager().tickrate() / 20.0;
			dtSec = Math.max(0.0, Math.min(0.05, raw * rateScale));
		}
		lastWallNs = nowNs;

		float pt = ctx.deltaTracker().getGameTimeDeltaPartialTick(false);
		ShatterSimulation.AnimParams syncedParams = syncParams(sc);
		Iterator<Map.Entry<UUID, ActiveInstance>> it = ACTIVE.entrySet().iterator();
		while (it.hasNext()) {
			ActiveInstance inst = it.next().getValue();
			inst.floorSampler.updateLevel(level);

			Entity target = level.getEntity(inst.entityId);
			if (!(target instanceof Player)) {
				target = level.getPlayerByUUID(inst.playerUuid);
			}
			if (target instanceof Player p && p.getId() == inst.entityId) {
				if (!inst.sim.isMainLanded()
						&& (p.isSpectator() || p.getAbilities().flying || p.isInWater() || p.isInLava() || p.isFallFlying())) {
					it.remove();
					continue;
				}
				if (inst.sim.isFatal() && !p.isDeadOrDying() && inst.sim.isMainLanded() && inst.sim.renderTimeSec() > 0.25) {
					it.remove();
					continue;
				}
				if (!inst.sim.isFatal() && (p.isDeadOrDying() || !p.isAlive())) {
					it.remove();
					continue;
				}

				double px = Mth.lerp(pt, p.xo, p.getX());
				double py = Mth.lerp(pt, p.yo, p.getY());
				double pz = Mth.lerp(pt, p.zo, p.getZ());
				float yawDeg = Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot);

				// Cleanup bersih saat player melakukan teleport jauh dalam 1 frame
				double tdx = px - inst.livePlayerX;
				double tdy = py - inst.livePlayerY;
				double tdz = pz - inst.livePlayerZ;
				if (inst.hasPrevTrack && (tdx * tdx + tdy * tdy + tdz * tdz) > 24.0 * 24.0) {
					it.remove();
					continue;
				}

				double velXSec, velYSec, velZSec;
				if (p == mc.player) {
					Vec3 dm = p.getDeltaMovement();
					velXSec = dm.x * 20.0;
					velYSec = dm.y * 20.0;
					velZSec = dm.z * 20.0;
				} else if (inst.hasPrevTrack && dtSec > 1.0E-4) {
					velXSec = (px - inst.prevTrackPx) / dtSec;
					velYSec = (py - inst.prevTrackPy) / dtSec;
					velZSec = (pz - inst.prevTrackPz) / dtSec;
				} else {
					velXSec = 0.0;
					velYSec = 0.0;
					velZSec = 0.0;
				}
				inst.prevTrackPx = px;
				inst.prevTrackPy = py;
				inst.prevTrackPz = pz;
				inst.hasPrevTrack = true;

				if (!inst.sim.isMainLanded()) {
					inst.peakAirVyPerSec = Math.max(inst.peakAirVyPerSec, Math.abs((float) velYSec));
				}

				inst.livePlayerX = px;
				inst.livePlayerY = py;
				inst.livePlayerZ = pz;
				inst.livePlayerYawDeg = yawDeg;

				float headPitchRad = (float) Math.toRadians(p.getXRot(pt));
				float headYawRelDeg = Mth.rotLerp(pt, p.yHeadRotO, p.yHeadRot) - yawDeg;
				float headYawRelRad = (float) Math.toRadians(-headYawRelDeg);
				float walkPos = p.walkAnimation.position(pt);
				float walkSpeed = p.walkAnimation.speed(pt);

				inst.sim.setPlayerPose(
						px, py, pz, yawDeg,
						velXSec, velYSec, velZSec,
						headPitchRad, headYawRelRad,
						walkPos, walkSpeed, p.isCrouching()
				);
			} else if (target == null) {
				// Entity hilang / berubah dimensi
				it.remove();
				continue;
			}

			inst.sim.updateConfig(syncedParams);
			inst.sim.stepFrame(dtSec, inst.floorSampler);
			ShatterDebugManager.recordRuntimeFrameChecks(inst.sim);

			if (inst.sim.isFinished()) {
				it.remove();
			}
		}
	}

	private static ShatterVoxelGrid buildVoxelGrid(
			Minecraft mc,
			UUID playerUuid,
			long seed,
			Optional<Identifier> formIdOpt,
			Optional<String> variantOpt
	) {
		ClientSkinResolver resolver = PlayticleClientMod.skinResolver();
		ClientSkinResolver.ResolvedSkin resolvedSkin = resolver.resolveByUuid(playerUuid);
		SkinPalette palette = resolvedSkin.palette();

		MorphForm form = formIdOpt.map(MorphFormRegistry::get).orElse(null);
		if (form != null && form.type() != MorphForm.FormType.ELYTRA) {
			float w = Math.max(0.35f, form.dimensions().width());
			float h = Math.max(0.35f, form.dimensions().height());
			SkinSampler sampler = ShatterParticleManager.buildMorphSampler(mc, form, variantOpt.orElse(null), palette);
			return ShatterVoxelGrid.buildMorphed(sampler, w, h, seed);
		}

		SkinImage skinImage = resolver.loadSkinImage(playerUuid, resolvedSkin.skinTextureId());
		SkinModelType modelType = palette.modelType();
		SkinLayers layers = palette.layers();
		Entity e = mc.level != null ? mc.level.getPlayerByUUID(playerUuid) : null;
		if (e instanceof AbstractClientPlayer acp) {
			modelType = acp.getSkin().model() == PlayerModelType.SLIM ? SkinModelType.SLIM : SkinModelType.WIDE;
			layers = new SkinLayers(
					acp.isModelPartShown(PlayerModelPart.HAT),
					acp.isModelPartShown(PlayerModelPart.JACKET),
					acp.isModelPartShown(PlayerModelPart.LEFT_SLEEVE),
					acp.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE),
					acp.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG),
					acp.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG)
			);
		}
		return ShatterVoxelGrid.buildHuman(skinImage, palette, modelType, layers, seed, ShatterVoxelGrid.REF_HEIGHT);
	}

	private static void playBreakSounds(ClientLevel level, double x, double y, double z, float fallDistance, ShatterConfig sc) {
		if (!sc.sounds) {
			return;
		}
		float intensity = FragmentGenerator.computeIntensity(fallDistance, sc.breakFallDistance);
		float pitch = Math.max(0.65f, 1.15f - 0.14f * (intensity - 1.0f));
		level.playLocalSound(x, y + 0.5, z, SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS, 0.90f, pitch, false);
		level.playLocalSound(x, y + 0.5, z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.45f, pitch * 1.15f, false);
		level.playLocalSound(x, y + 0.2, z, SoundEvents.PLAYER_BIG_FALL, SoundSource.PLAYERS, 0.70f, 0.92f, false);
	}

	public static Collection<ActiveInstance> activeInstances() {
		return ACTIVE.values();
	}

	public static @Nullable ActiveInstance get(UUID uuid) {
		return ACTIVE.get(uuid);
	}

	public static boolean hasActive(UUID uuid) {
		ActiveInstance inst = ACTIVE.get(uuid);
		return inst != null && !inst.sim.isFinished();
	}

	public static int activeVoxelCount() {
		int total = 0;
		for (ActiveInstance inst : ACTIVE.values()) {
			total += inst.sim.count;
		}
		return total;
	}

	public static void removePlayer(UUID uuid) {
		ACTIVE.remove(uuid);
	}

	public static void clear() {
		ACTIVE.clear();
		lastWallNs = 0L;
	}
}
