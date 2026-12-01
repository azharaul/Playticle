package com.playticle.shatter.client.particle;

import com.playticle.config.PlayticleConfig;
import com.playticle.shatter.config.ShatterConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Physical skin-colored crumble fragment particle with aerodynamic falling aura.
 */
public final class ShatterFragmentParticle extends SingleQuadParticle {
	private static final int FULLBRIGHT_LIGHT = 0x00F000F0;

	private record CubeFace(float nx, float ny, float nz, Quaternionf localRot, float shade) {}

	private static final CubeFace[] CUBE_FACES = {
			new CubeFace(0f, 0f, 1f, new Quaternionf(), 0.86f),
			new CubeFace(0f, 0f, -1f, new Quaternionf().rotateY((float) Math.PI), 0.82f),
			new CubeFace(1f, 0f, 0f, new Quaternionf().rotateY((float) (Math.PI * 0.5)), 0.74f),
			new CubeFace(-1f, 0f, 0f, new Quaternionf().rotateY((float) (-Math.PI * 0.5)), 0.74f),
			new CubeFace(0f, 1f, 0f, new Quaternionf().rotateX((float) (-Math.PI * 0.5)), 1.00f),
			new CubeFace(0f, -1f, 0f, new Quaternionf().rotateX((float) (Math.PI * 0.5)), 0.58f)
	};

	private final float baseHalfSize;
	private final @Nullable TextureAtlasSprite auraSprite;
	private final boolean windAuraEnabled;

	private float pitch;
	private float oPitch;
	private float yawAngle;
	private float oYawAngle;
	private float angVx;
	private float angVy;
	private float angVz;
	private boolean bouncePhysics = true;

	// Pre-allocated scratch math objects (zero allocations per tick/frame)
	private final Quaternionf scratchCubeQuat = new Quaternionf();
	private final Quaternionf scratchFaceQuat = new Quaternionf();
	private final Vector3f scratchNormal = new Vector3f();
	private final Vector3f scratchOffset = new Vector3f();

	public ShatterFragmentParticle(
			ClientLevel level,
			double x,
			double y,
			double z,
			double vx,
			double vy,
			double vz,
			int argbColor,
			float visualBlockSize,
			float spinSpeed,
			float gravityVal,
			int lifetime,
			int ownerEntityId,
			boolean gatherEligible,
			int gatherStartAge,
			int reassemblyTotalTicks,
			float homeLocalX,
			float homeLocalY,
			float homeLocalZ,
			float ownerVisualHeight,
			TextureAtlasSprite sprite,
			@Nullable TextureAtlasSprite auraSprite,
			boolean windAuraEnabled
	) {
		super(level, x, y, z, sprite);
		this.xd = vx;
		this.yd = vy;
		this.zd = vz;
		this.rCol = ((argbColor >>> 16) & 0xFF) / 255.0f;
		this.gCol = ((argbColor >>> 8) & 0xFF) / 255.0f;
		this.bCol = (argbColor & 0xFF) / 255.0f;
		this.alpha = 1.0f;

		this.baseHalfSize = Math.max(0.015f, visualBlockSize * 0.5f);
		this.quadSize = this.baseHalfSize;
		float boxExtent = Math.max(0.04f, Math.min(0.25f, visualBlockSize));
		this.setSize(boxExtent, boxExtent);
		this.setPos(x, y, z);

		// Convert our custom gravity (~0.04 blocks/tick^2) relative to Particle.tick's 0.04 * this.gravity
		this.gravity = gravityVal / 0.04f;
		this.friction = 0.98f;
		this.hasPhysics = true;
		this.lifetime = Math.max(12, lifetime);

		this.pitch = this.random.nextFloat() * (float) (Math.PI * 2.0);
		this.oPitch = this.pitch;
		this.yawAngle = this.random.nextFloat() * (float) (Math.PI * 2.0);
		this.oYawAngle = this.yawAngle;
		this.roll = this.random.nextFloat() * (float) (Math.PI * 2.0);
		this.oRoll = this.roll;
		this.angVx = spinSpeed;
		this.angVy = spinSpeed * 0.82f;
		this.angVz = spinSpeed * 1.15f;

		this.auraSprite = auraSprite;
		this.windAuraEnabled = windAuraEnabled;
	}

	@Override
	public void tick() {
		this.xo = this.x;
		this.yo = this.y;
		this.zo = this.z;
		this.oPitch = this.pitch;
		this.oYawAngle = this.yawAngle;
		this.oRoll = this.roll;

		if (this.age++ >= this.lifetime) {
			this.remove();
			return;
		}

		this.yd -= 0.04 * this.gravity;
		this.move(this.xd, this.yd, this.zd);
		this.xd *= this.friction;
		this.yd *= this.friction;
		this.zd *= this.friction;

		if (this.onGround) {
			this.xd *= 0.7;
			this.zd *= 0.7;
			this.angVx *= 0.72f;
			this.angVy *= 0.72f;
			this.angVz *= 0.72f;
		}

		this.pitch += this.angVx;
		this.yawAngle += this.angVy;
		this.roll += this.angVz;
	}

	@Override
	public void move(double xa, double ya, double za) {
		if (!this.bouncePhysics || !this.hasPhysics) {
			this.setBoundingBox(this.getBoundingBox().move(xa, ya, za));
			this.setLocationFromBoundingbox();
			return;
		}
		double origXa = xa;
		double origYa = ya;
		double origZa = za;
		if (xa != 0.0 || ya != 0.0 || za != 0.0) {
			Vec3 motion = Entity.collideBoundingBox(
					CollisionContext.positionContext(this.y),
					new Vec3(xa, ya, za),
					this.getBoundingBox(),
					this.level,
					List.of()
			);
			xa = motion.x;
			ya = motion.y;
			za = motion.z;
		}
		if (xa != 0.0 || ya != 0.0 || za != 0.0) {
			this.setBoundingBox(this.getBoundingBox().move(xa, ya, za));
			this.setLocationFromBoundingbox();
		}

		this.onGround = (origYa != ya && origYa < 0.0);
		if (origYa != ya) {
			if (Math.abs(origYa) > 0.045) {
				this.yd = -origYa * 0.35;
			} else {
				this.yd = 0.0;
			}
		}
		if (origXa != xa) {
			this.xd = -origXa * 0.35;
		}
		if (origZa != za) {
			this.zd = -origZa * 0.35;
		}
	}

	@Override
	public float getQuadSize(float partialTick) {
		float exactAge = this.age + partialTick;
		float shrinkWindow = Math.min(10.0f, this.lifetime * 0.4f);
		float remaining = this.lifetime - exactAge;
		float lifeScale = remaining < shrinkWindow ? Math.max(0.0f, remaining / shrinkWindow) : 1.0f;
		return this.baseHalfSize * lifeScale;
	}

	@Override
	public void extract(QuadParticleRenderState state, Camera camera, float partialTick) {
		float half = this.getQuadSize(partialTick);
		if (half <= 0.001f) {
			return;
		}

		Vec3 camPos = camera.position();
		float rx = (float) (Mth.lerp(partialTick, this.xo, this.x) - camPos.x());
		float ry = (float) (Mth.lerp(partialTick, this.yo, this.y) - camPos.y());
		float rz = (float) (Mth.lerp(partialTick, this.zo, this.z) - camPos.z());

		ShatterConfig sc = PlayticleConfig.get().shatter;
		int light = sc.fullbright ? FULLBRIGHT_LIGHT : this.getLightCoords(partialTick);
		float u0 = this.getU0();
		float u1 = this.getU1();
		float v0 = this.getV0();
		float v1 = this.getV1();
		Layer layer = this.getLayer();

		float iPitch = Mth.lerp(partialTick, this.oPitch, this.pitch);
		float iYaw = Mth.lerp(partialTick, this.oYawAngle, this.yawAngle);
		float iRoll = Mth.lerp(partialTick, this.oRoll, this.roll);

		if (sc.cube3D && !sc.reducedMotion) {
			Quaternionf qCube = this.scratchCubeQuat.identity().rotateYXZ(iYaw, iPitch, iRoll);
			for (int f = 0; f < CUBE_FACES.length; f++) {
				CubeFace face = CUBE_FACES[f];
				this.scratchNormal.set(face.nx(), face.ny(), face.nz()).rotate(qCube);
				this.scratchOffset.set(this.scratchNormal).mul(half);
				float fx = rx + this.scratchOffset.x();
				float fy = ry + this.scratchOffset.y();
				float fz = rz + this.scratchOffset.z();
				if ((this.scratchNormal.x() * -fx + this.scratchNormal.y() * -fy + this.scratchNormal.z() * -fz) <= 0.0f) {
					continue;
				}
				this.scratchFaceQuat.set(qCube).mul(face.localRot());
				int color = ARGB.colorFromFloat(
						1.0f,
						this.rCol * face.shade(),
						this.gCol * face.shade(),
						this.bCol * face.shade()
				);
				state.add(
						layer,
						fx, fy, fz,
						this.scratchFaceQuat.x, this.scratchFaceQuat.y, this.scratchFaceQuat.z, this.scratchFaceQuat.w,
						half,
						u0, u1, v0, v1,
						color,
						light
				);
			}
		} else {
			float squash = Math.max(0.14f, Math.abs(Mth.cos(iPitch)));
			float tiltAngle = (float) Math.acos(squash);
			Quaternionf qFace = this.scratchFaceQuat.set(camera.rotation()).rotateZ(iRoll).rotateY(tiltAngle);
			int color = ARGB.colorFromFloat(1.0f, this.rCol, this.gCol, this.bCol);
			state.add(layer, rx, ry, rz, qFace.x, qFace.y, qFace.z, qFace.w, half, u0, u1, v0, v1, color, light);
		}

		// Per-particle aerodynamic wind aura & trailing slipstream wisps when hurtling through air
		if (this.auraSprite != null && this.windAuraEnabled && !sc.reducedMotion) {
			extractPerParticleAura(state, camera, partialTick, rx, ry, rz, half, light);
		}
	}

	private void extractPerParticleAura(
			QuadParticleRenderState state,
			Camera camera,
			float partialTick,
			float rx, float ry, float rz,
			float half,
			int light
	) {
		float au0 = this.auraSprite.getU0();
		float au1 = this.auraSprite.getU1();
		float av0 = this.auraSprite.getV0();
		float av1 = this.auraSprite.getV1();
		Quaternionf qCam = camera.rotation();

		if (this.onGround) {
			return;
		}
		float speedSq = (float) (this.xd * this.xd + this.yd * this.yd + this.zd * this.zd);
		if (speedSq < 0.004f) {
			return;
		}
		float speed = (float) Math.sqrt(speedSq);
		float windNorm = Mth.clamp((speed - 0.06f) / 0.85f, 0.15f, 1.0f);
		float lifeFade = Math.min(1.0f, Math.max(0.0f, (this.lifetime - (this.age + partialTick)) / 6.0f));
		float haloAlpha = (0.34f + 0.36f * windNorm) * lifeFade;
		float haloHalf = half * (2.15f + 1.35f * windNorm);

		int haloColor = ARGB.colorFromFloat(haloAlpha, 0.78f, 0.95f, 1.0f);
		state.add(Layer.TRANSLUCENT, rx, ry, rz, qCam.x, qCam.y, qCam.z, qCam.w, haloHalf, au0, au1, av0, av1, haloColor, FULLBRIGHT_LIGHT);

		// Aerodynamic V-wake / trailing slipstream wisps shooting opposite to motion behind each falling shard
		if (speed > 0.16f) {
			float invS = 1.0f / speed;
			float bx = (float) (-this.xd * invS);
			float by = (float) (-this.yd * invS);
			float bz = (float) (-this.zd * invS);
			float trailDist = half * (2.4f + 4.2f * windNorm);
			for (int step = 1; step <= 2; step++) {
				float f = step * 0.48f;
				float tAlpha = haloAlpha * (step == 1 ? 0.58f : 0.32f);
				float tSize = haloHalf * (step == 1 ? 0.72f : 0.48f);
				int tCol = ARGB.colorFromFloat(tAlpha, 0.85f, 0.97f, 1.0f);
				state.add(
						Layer.TRANSLUCENT,
						rx + bx * trailDist * f,
						ry + by * trailDist * f,
						rz + bz * trailDist * f,
						qCam.x, qCam.y, qCam.z, qCam.w,
						tSize, au0, au1, av0, av1, tCol, FULLBRIGHT_LIGHT
				);
			}
		}
	}

	@Override
	protected Layer getLayer() {
		return Layer.OPAQUE;
	}
}
