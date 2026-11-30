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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * Adaptive skin-colored fragment particle simulating physical bounce, 3D tumbling cube
 * (with camera billboard card-flip fallback), end-of-life shrink fade, and Gather homing.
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
	private final int ownerEntityId;
	private boolean gatherEligible;
	private final int gatherStartAge;
	private final int gatherTotalTicks;
	private final float gatherSwirlSign;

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
			int gatherTotalTicks,
			TextureAtlasSprite sprite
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

		this.ownerEntityId = ownerEntityId;
		this.gatherEligible = gatherEligible;
		this.gatherStartAge = gatherStartAge;
		this.gatherTotalTicks = Math.max(1, gatherTotalTicks);
		this.gatherSwirlSign = this.random.nextBoolean() ? 1.0f : -1.0f;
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

		if (this.gatherEligible && this.age >= this.gatherStartAge) {
			if (tickGatherHoming()) {
				return;
			}
			// Owner vanished/died or died of dimension switch -> fall back to physical fade
			this.gatherEligible = false;
			this.bouncePhysics = true;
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

	private boolean tickGatherHoming() {
		Entity target = this.ownerEntityId >= 0 ? this.level.getEntity(this.ownerEntityId) : null;
		if (target == null || target.isRemoved() || !target.isAlive()
				|| (target instanceof LivingEntity le && le.isDeadOrDying())
				|| target.level() != this.level) {
			return false;
		}
		if (this.age >= this.gatherStartAge + this.gatherTotalTicks + 6) {
			this.remove();
			return true;
		}

		double tx = target.getX();
		double ty = target.getY() + target.getBbHeight() * 0.5;
		double tz = target.getZ();
		double dx = tx - this.x;
		double dy = ty - this.y;
		double dz = tz - this.z;
		double distSq = dx * dx + dy * dy + dz * dz;
		if (distSq < 0.0625) { // < 0.25 blocks arrival threshold
			this.remove();
			return true;
		}

		float progress = Mth.clamp((this.age - this.gatherStartAge) / (float) this.gatherTotalTicks, 0.0f, 1.0f);
		float ease = progress * progress;
		double dist = Math.sqrt(distSq);
		double nx = dx / dist;
		double ny = dy / dist;
		double nz = dz / dist;

		double pullSpeed = 0.09 + 0.42 * ease;
		double swirl = 0.08 * (1.0 - ease) * this.gatherSwirlSign;
		double desiredVx = nx * pullSpeed - nz * swirl;
		double desiredVy = ny * pullSpeed + 0.015 * (1.0 - progress);
		double desiredVz = nz * pullSpeed + nx * swirl;

		float blend = 0.22f + 0.55f * ease;
		this.xd = Mth.lerp(blend, this.xd, desiredVx);
		this.yd = Mth.lerp(blend, this.yd, desiredVy);
		this.zd = Mth.lerp(blend, this.zd, desiredVz);

		this.bouncePhysics = false;
		this.setPos(this.x + this.xd, this.y + this.yd, this.z + this.zd);
		this.pitch += this.angVx * 1.3f;
		this.yawAngle += this.angVy * 1.3f;
		this.roll += this.angVz * 1.3f;
		return true;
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
				// View vector from face center toward camera is (-fx, -fy, -fz); cull back-facing faces cleanly
				if ((this.scratchNormal.x() * -fx + this.scratchNormal.y() * -fy + this.scratchNormal.z() * -fz) <= 0.0f) {
					continue;
				}
				this.scratchFaceQuat.set(qCube).mul(face.localRot());
				int color = ARGB.colorFromFloat(
						this.alpha,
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
			// Billboard card-flip fallback: apparent width squashes as |cos(flip)| while keeping front facing camera
			float squash = Math.max(0.14f, Math.abs(Mth.cos(iPitch)));
			float tiltAngle = (float) Math.acos(squash);
			Quaternionf qFace = this.scratchFaceQuat.set(camera.rotation()).rotateZ(iRoll).rotateY(tiltAngle);
			int color = ARGB.colorFromFloat(this.alpha, this.rCol, this.gCol, this.bCol);
			state.add(layer, rx, ry, rz, qFace.x, qFace.y, qFace.z, qFace.w, half, u0, u1, v0, v1, color, light);
		}
	}

	@Override
	protected Layer getLayer() {
		return Layer.OPAQUE;
	}
}
