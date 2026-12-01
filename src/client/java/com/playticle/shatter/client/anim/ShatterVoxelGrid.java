package com.playticle.shatter.client.anim;

import com.playticle.shatter.gen.BodyPart;
import com.playticle.shatter.gen.SkinSampler;
import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinRegion;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

/**
 * Builds the deterministic, 100%-conserved 3D voxel skeleton of a human or morphed player,
 * sampling true skin colors spatially per face with zero tint/jitter.
 */
public final class ShatterVoxelGrid {
	public static final float REF_HEIGHT = 1.88f;

	// Cube face indices: +Z (front), -Z (back), +X (left), -X (right), +Y (top), -Y (bottom)
	public static final int FACE_FRONT = 0;
	public static final int FACE_BACK = 1;
	public static final int FACE_LEFT = 2;
	public static final int FACE_RIGHT = 3;
	public static final int FACE_TOP = 4;
	public static final int FACE_BOTTOM = 5;

	public final int count;
	public final float height;
	public final float scaleK;
	public final boolean humanoid;

	public final float[] lx;
	public final float[] ly;
	public final float[] lz;
	public final float[] vw;
	public final float[] vh;
	public final float[] vd;
	public final float[] jx;
	public final float[] jy;
	public final float[] jz;
	public final BodyPart[] part;
	public final float[] shellR;
	public final float[] thr;
	public final float[] angle;
	public final float[] radial;
	public final float[] mass;
	public final float[] r1;
	public final float[] r2;
	public final float[] r3;
	public final float[] spin;
	public final int[] primaryColor;
	public final int[] faceColors; // 6 * count ARGB opaque

	private ShatterVoxelGrid(int count, float height, boolean humanoid) {
		this.count = count;
		this.height = Math.max(0.35f, height);
		this.scaleK = this.height / REF_HEIGHT;
		this.humanoid = humanoid;
		this.lx = new float[count];
		this.ly = new float[count];
		this.lz = new float[count];
		this.vw = new float[count];
		this.vh = new float[count];
		this.vd = new float[count];
		this.jx = new float[count];
		this.jy = new float[count];
		this.jz = new float[count];
		this.part = new BodyPart[count];
		this.shellR = new float[count];
		this.thr = new float[count];
		this.angle = new float[count];
		this.radial = new float[count];
		this.mass = new float[count];
		this.r1 = new float[count];
		this.r2 = new float[count];
		this.r3 = new float[count];
		this.spin = new float[count];
		this.primaryColor = new int[count];
		this.faceColors = new int[count * 6];
	}

	/**
	 * Builds the 208-voxel humanoid grid (4x4x4 head, 4x6x2 torso, 2x6x2 arms & legs)
	 * matching Minecraft's PlayerModel proportions and 64x64 UV layout.
	 */
	public static ShatterVoxelGrid buildHuman(
			SkinImage skin,
			SkinPalette palette,
			SkinModelType modelType,
			SkinLayers layers,
			long seed,
			float height
	) {
		float h = Math.max(0.35f, height);
		float px = h / 32.0f;
		boolean slim = modelType == SkinModelType.SLIM;
		float armW = (slim ? 3.0f : 4.0f) * px;
		int armTexW = slim ? 3 : 4;

		// 64 + 48 + 24 + 24 + 24 + 24 = 208 voxels
		int total = 208;
		ShatterVoxelGrid grid = new ShatterVoxelGrid(total, h, true);
		Map<BodyPart, Integer> partFallbacks = buildPartFallbacks(skin, palette, modelType, layers);
		int wholeFallback = findWholeSkinFallback(skin, palette);

		int idx = 0;
		idx = addHumanBox(grid, idx, BodyPart.HEAD,
				-4.0f * px, 24.0f * px, -4.0f * px, 4.0f * px, 32.0f * px, 4.0f * px,
				0.0f, 24.0f * px, 0.0f,
				4, 4, 4, 8, 8, 8, 0, 0, 32, 0, layers.hat(),
				skin, partFallbacks.get(BodyPart.HEAD), wholeFallback);

		idx = addHumanBox(grid, idx, BodyPart.TORSO,
				-4.0f * px, 12.0f * px, -2.0f * px, 4.0f * px, 24.0f * px, 2.0f * px,
				0.0f, 12.0f * px, 0.0f,
				4, 6, 2, 8, 12, 4, 16, 16, 16, 32, layers.jacket(),
				skin, partFallbacks.get(BodyPart.TORSO), wholeFallback);

		idx = addHumanBox(grid, idx, BodyPart.RIGHT_ARM,
				-4.0f * px - armW, 12.0f * px, -2.0f * px, -4.0f * px, 24.0f * px, 2.0f * px,
				-4.0f * px - armW * 0.5f, 22.0f * px, 0.0f,
				2, 6, 2, armTexW, 12, 4, 40, 16, 40, 32, layers.rightSleeve(),
				skin, partFallbacks.get(BodyPart.RIGHT_ARM), wholeFallback);

		idx = addHumanBox(grid, idx, BodyPart.LEFT_ARM,
				4.0f * px, 12.0f * px, -2.0f * px, 4.0f * px + armW, 24.0f * px, 2.0f * px,
				4.0f * px + armW * 0.5f, 22.0f * px, 0.0f,
				2, 6, 2, armTexW, 12, 4, 32, 48, 48, 48, layers.leftSleeve(),
				skin, partFallbacks.get(BodyPart.LEFT_ARM), wholeFallback);

		idx = addHumanBox(grid, idx, BodyPart.RIGHT_LEG,
				-4.0f * px, 0.0f, -2.0f * px, 0.0f, 12.0f * px, 2.0f * px,
				-2.0f * px, 12.0f * px, 0.0f,
				2, 6, 2, 4, 12, 4, 0, 16, 0, 32, layers.rightPants(),
				skin, partFallbacks.get(BodyPart.RIGHT_LEG), wholeFallback);

		idx = addHumanBox(grid, idx, BodyPart.LEFT_LEG,
				0.0f, 0.0f, -2.0f * px, 4.0f * px, 12.0f * px, 2.0f * px,
				2.0f * px, 12.0f * px, 0.0f,
				2, 6, 2, 4, 12, 4, 16, 48, 0, 48, layers.leftPants(),
				skin, partFallbacks.get(BodyPart.LEFT_LEG), wholeFallback);

		if (idx != total) {
			throw new IllegalStateException("Voxel count mismatch: " + idx + " vs " + total);
		}
		grid.populateRandomParams(seed);
		return grid;
	}

	/**
	 * Builds a morphed-form ellipsoid/box voxel grid (~120-160 voxels) scaled to {@code width x height}.
	 */
	public static ShatterVoxelGrid buildMorphed(
			SkinSampler sampler,
			float width,
			float height,
			long seed
	) {
		float w = Math.max(0.35f, width);
		float h = Math.max(0.35f, height);
		int nx = 5;
		int ny = 6;
		int nz = 5;
		float dx = w / nx;
		float dy = h / ny;
		float dz = w / nz;

		boolean[] keep = new boolean[nx * ny * nz];
		int kept = 0;
		float rx = w * 0.5f;
		float ry = h * 0.5f;
		for (int ix = 0; ix < nx; ix++) {
			float x = -rx + (ix + 0.5f) * dx;
			for (int iy = 0; iy < ny; iy++) {
				float y = (iy + 0.5f) * dy;
				for (int iz = 0; iz < nz; iz++) {
					float z = -rx + (iz + 0.5f) * dz;
					float eDist = (x / rx) * (x / rx) + ((y - ry) / ry) * ((y - ry) / ry) + (z / rx) * (z / rx);
					if (eDist <= 1.25f) {
						keep[(ix * ny + iy) * nz + iz] = true;
						kept++;
					}
				}
			}
		}
		if (kept == 0) {
			Arrays.fill(keep, true);
			kept = keep.length;
		}

		ShatterVoxelGrid grid = new ShatterVoxelGrid(kept, h, false);
		Random colRng = new Random(seed ^ 0x517CC1B727220A95L);
		int idx = 0;
		for (int ix = 0; ix < nx; ix++) {
			float x = -rx + (ix + 0.5f) * dx;
			for (int iy = 0; iy < ny; iy++) {
				float y = (iy + 0.5f) * dy;
				for (int iz = 0; iz < nz; iz++) {
					if (!keep[(ix * ny + iy) * nz + iz]) {
						continue;
					}
					grid.lx[idx] = x;
					grid.ly[idx] = y;
					grid.lz[idx] = -rx + (iz + 0.5f) * dz;
					grid.vw[idx] = dx;
					grid.vh[idx] = dy;
					grid.vd[idx] = dz;
					grid.jx[idx] = 0.0f;
					grid.jy[idx] = ry;
					grid.jz[idx] = 0.0f;
					grid.part[idx] = BodyPart.TORSO;
					int col = sampler.sample(BodyPart.TORSO, colRng) | 0xFF000000;
					grid.primaryColor[idx] = col;
					for (int f = 0; f < 6; f++) {
						grid.faceColors[idx * 6 + f] = col;
					}
					idx++;
				}
			}
		}
		grid.populateRandomParams(seed);
		return grid;
	}

	private void populateRandomParams(long seed) {
		Mulberry32 rng = new Mulberry32(seed);
		for (int i = 0; i < count; i++) {
			float sr = (float) Math.hypot(lx[i] / (0.44f * scaleK), lz[i] / (0.24f * scaleK));
			shellR[i] = sr;
			angle[i] = (float) (rng.nextFloat() * Math.PI * 2.0);
			radial[i] = 0.45f + rng.nextFloat() * 1.85f;
			mass[i] = rng.nextFloat();
			r1[i] = rng.nextFloat();
			r2[i] = rng.nextFloat();
			r3[i] = rng.nextFloat();
			spin[i] = (rng.nextFloat() - 0.5f) * 10.0f;
			thr[i] = clamp(
					0.45f * (ly[i] / height)
							+ 0.34f * (1.0f - clamp(sr, 0.0f, 1.2f))
							+ 0.16f * (r1[i] - 0.5f),
					0.02f, 0.88f
			);
		}
	}

	/**
	 * Computes the voxel's local body-frame coordinate at {@code poseWeight in [0, 1]}
	 * where {@code 0} is the neutral T-pose slot and {@code 1} matches the player's live limb/head pose.
	 */
	public void computePosedLocal(
			int i,
			float headPitchRad,
			float headYawRelRad,
			float walkPos,
			float walkSpeed,
			boolean crouching,
			float poseWeight,
			float[] outXyz
	) {
		float x = lx[i];
		float y = ly[i];
		float z = lz[i];
		if (!humanoid || poseWeight <= 1.0E-4f) {
			outXyz[0] = x;
			outXyz[1] = y;
			outXyz[2] = z;
			return;
		}

		float px = x;
		float py = y;
		float pz = z;
		BodyPart p = part[i];
		float swing = (float) (Math.cos(walkPos * 0.6662f) * 1.4f * Math.min(1.0f, walkSpeed));

		if (p == BodyPart.HEAD) {
			float ox = x - jx[i];
			float oy = y - jy[i];
			float oz = z - jz[i];
			// Pitch around +X (positive headPitch tilts top +Y forward toward +Z)
			float cp = (float) Math.cos(headPitchRad);
			float sp = (float) Math.sin(headPitchRad);
			float y1 = oy * cp - oz * sp;
			float z1 = oy * sp + oz * cp;
			// Relative head yaw around +Y
			float cy = (float) Math.cos(headYawRelRad);
			float sy = (float) Math.sin(headYawRelRad);
			float x2 = ox * cy + z1 * sy;
			float z2 = -ox * sy + z1 * cy;
			px = jx[i] + x2;
			py = jy[i] + y1;
			pz = jz[i] + z2;
		} else if (p == BodyPart.RIGHT_LEG || p == BodyPart.LEFT_LEG) {
			float limbPitch = (p == BodyPart.RIGHT_LEG ? swing : -swing);
			float ox = x - jx[i];
			float oy = y - jy[i];
			float oz = z - jz[i];
			float c = (float) Math.cos(limbPitch);
			float s = (float) Math.sin(limbPitch);
			px = jx[i] + ox;
			py = jy[i] + (oy * c - oz * s);
			pz = jz[i] + (oy * s + oz * c);
		} else if (p == BodyPart.RIGHT_ARM || p == BodyPart.LEFT_ARM) {
			float limbPitch = (p == BodyPart.RIGHT_ARM ? -swing : swing) * 0.72f;
			if (crouching) {
				limbPitch += 0.4f;
			}
			float ox = x - jx[i];
			float oy = y - jy[i];
			float oz = z - jz[i];
			float c = (float) Math.cos(limbPitch);
			float s = (float) Math.sin(limbPitch);
			px = jx[i] + ox;
			py = jy[i] + (oy * c - oz * s);
			pz = jz[i] + (oy * s + oz * c);
		}

		if (crouching) {
			if (p == BodyPart.TORSO) {
				float oy = py - jy[i];
				float oz = pz - jz[i];
				float c = (float) Math.cos(0.5f);
				float s = (float) Math.sin(0.5f);
				py = jy[i] + (oy * c - oz * s) - 0.125f * scaleK;
				pz = jz[i] + (oy * s + oz * c);
			} else if (p == BodyPart.HEAD || p == BodyPart.LEFT_ARM || p == BodyPart.RIGHT_ARM) {
				py -= 0.16f * scaleK;
				pz += 0.08f * scaleK;
			} else {
				pz += 0.12f * scaleK;
			}
		}

		outXyz[0] = x + (px - x) * poseWeight;
		outXyz[1] = y + (py - y) * poseWeight;
		outXyz[2] = z + (pz - z) * poseWeight;
	}

	private static int addHumanBox(
			ShatterVoxelGrid grid, int startIdx, BodyPart bodyPart,
			float x0, float y0, float z0, float x1, float y1, float z1,
			float pivotX, float pivotY, float pivotZ,
			int nx, int ny, int nz,
			int texW, int texH, int texD,
			int uBase, int vBase, int uOver, int vOver, boolean overlayOn,
			SkinImage skin, int partFallback, int wholeFallback
	) {
		float dx = (x1 - x0) / nx;
		float dy = (y1 - y0) / ny;
		float dz = (z1 - z0) / nz;
		int idx = startIdx;

		for (int ix = 0; ix < nx; ix++) {
			float u0X = ix / (float) nx;
			float u1X = (ix + 1) / (float) nx;
			for (int iy = 0; iy < ny; iy++) {
				float v0Y = 1.0f - (iy + 1) / (float) ny;
				float v1Y = 1.0f - iy / (float) ny;
				for (int iz = 0; iz < nz; iz++) {
					float u0Z = iz / (float) nz;
					float u1Z = (iz + 1) / (float) nz;

					grid.lx[idx] = x0 + (ix + 0.5f) * dx;
					grid.ly[idx] = y0 + (iy + 0.5f) * dy;
					grid.lz[idx] = z0 + (iz + 0.5f) * dz;
					grid.vw[idx] = dx;
					grid.vh[idx] = dy;
					grid.vd[idx] = dz;
					grid.jx[idx] = pivotX;
					grid.jy[idx] = pivotY;
					grid.jz[idx] = pivotZ;
					grid.part[idx] = bodyPart;

					boolean favorDetail = (bodyPart == BodyPart.HEAD);

					// +Z FRONT: rect (u+D, v+D, W, H), u = u0X..u1X, v = v0Y..v1Y
					int cFront = sampleCell(skin, uBase + texD, vBase + texD, texW, texH,
							uOver + texD, vOver + texD, overlayOn, u0X, u1X, v0Y, v1Y, favorDetail, partFallback, wholeFallback);
					// -Z BACK: rect (u+D+W+D, v+D, W, H), u = (1-u1X)..(1-u0X), v = v0Y..v1Y
					int cBack = sampleCell(skin, uBase + texD + texW + texD, vBase + texD, texW, texH,
							uOver + texD + texW + texD, vOver + texD, overlayOn, 1.0f - u1X, 1.0f - u0X, v0Y, v1Y, false, partFallback, wholeFallback);
					// -X RIGHT: rect (u, v+D, D, H), u = u0Z..u1Z, v = v0Y..v1Y
					int cRight = sampleCell(skin, uBase, vBase + texD, texD, texH,
							uOver, vOver + texD, overlayOn, u0Z, u1Z, v0Y, v1Y, false, partFallback, wholeFallback);
					// +X LEFT: rect (u+D+W, v+D, D, H), u = (1-u1Z)..(1-u0Z), v = v0Y..v1Y
					int cLeft = sampleCell(skin, uBase + texD + texW, vBase + texD, texD, texH,
							uOver + texD + texW, vOver + texD, overlayOn, 1.0f - u1Z, 1.0f - u0Z, v0Y, v1Y, false, partFallback, wholeFallback);
					// +Y TOP: rect (u+D, v, W, D), u = u0X..u1X, v = u0Z..u1Z
					int cTop = sampleCell(skin, uBase + texD, vBase, texW, texD,
							uOver + texD, vOver, overlayOn, u0X, u1X, u0Z, u1Z, false, partFallback, wholeFallback);
					// -Y BOTTOM: rect (u+D+W, v, W, D), u = u0X..u1X, v = (1-u1Z)..(1-u0Z)
					int cBot = sampleCell(skin, uBase + texD + texW, vBase, texW, texD,
							uOver + texD + texW, vOver, overlayOn, u0X, u1X, 1.0f - u1Z, 1.0f - u0Z, false, partFallback, wholeFallback);

					int base = idx * 6;
					grid.faceColors[base + FACE_FRONT] = cFront;
					grid.faceColors[base + FACE_BACK] = cBack;
					grid.faceColors[base + FACE_LEFT] = cLeft;
					grid.faceColors[base + FACE_RIGHT] = cRight;
					grid.faceColors[base + FACE_TOP] = cTop;
					grid.faceColors[base + FACE_BOTTOM] = cBot;

					// Pick primary color from the voxel's nearest true exterior face
					int primary;
					if (iz == nz - 1) primary = cFront;
					else if (iz == 0) primary = cBack;
					else if (ix == 0) primary = cRight;
					else if (ix == nx - 1) primary = cLeft;
					else if (iy == ny - 1) primary = cTop;
					else if (iy == 0) primary = cBot;
					else primary = cFront;
					grid.primaryColor[idx] = primary;

					idx++;
				}
			}
		}
		return idx;
	}

	private static int sampleCell(
			SkinImage skin,
			int bx, int by, int bw, int bh,
			int ox, int oy, boolean overlayOn,
			float u0, float u1, float v0, float v1,
			boolean preserveDetailContrast,
			int partFallback, int wholeFallback
	) {
		int xMin = Math.max(0, Math.min(bw - 1, (int) Math.floor(u0 * bw)));
		int xMax = Math.max(xMin, Math.min(bw - 1, (int) Math.ceil(u1 * bw) - 1));
		int yMin = Math.max(0, Math.min(bh - 1, (int) Math.floor(v0 * bh)));
		int yMax = Math.max(yMin, Math.min(bh - 1, (int) Math.ceil(v1 * bh) - 1));

		int rSum = 0, gSum = 0, bSum = 0, n = 0;
		int[] samples = new int[(xMax - xMin + 1) * (yMax - yMin + 1)];
		for (int dy = yMin; dy <= yMax; dy++) {
			for (int dx = xMin; dx <= xMax; dx++) {
				int basePx = skin.getPixel(bx + dx, by + dy);
				int px = overlayOn
						? SkinImage.compositeOver(basePx, skin.getPixel(ox + dx, oy + dy))
						: basePx;
				if ((px >>> 24) > 16) {
					int op = px | 0xFF000000;
					samples[n++] = op;
					rSum += (op >>> 16) & 0xFF;
					gSum += (op >>> 8) & 0xFF;
					bSum += op & 0xFF;
				}
			}
		}
		if (n == 0) {
			return partFallback != 0 ? partFallback : wholeFallback;
		}
		int avgR = rSum / n;
		int avgG = gSum / n;
		int avgB = bSum / n;

		if (preserveDetailContrast && n > 1) {
			int bestPx = samples[0];
			int bestDist = -1;
			for (int i = 0; i < n; i++) {
				int c = samples[i];
				int dr = ((c >>> 16) & 0xFF) - avgR;
				int dg = ((c >>> 8) & 0xFF) - avgG;
				int db = (c & 0xFF) - avgB;
				int dist = dr * dr + dg * dg + db * db;
				if (dist > bestDist) {
					bestDist = dist;
					bestPx = c;
				}
			}
			// Preserve sharp 1px eyes/mouth features on the head face rather than muddying them
			if (bestDist > 2200) {
				return bestPx;
			}
		}
		return 0xFF000000 | (avgR << 16) | (avgG << 8) | avgB;
	}

	private static Map<BodyPart, Integer> buildPartFallbacks(
			SkinImage skin,
			SkinPalette palette,
			SkinModelType modelType,
			SkinLayers layers
	) {
		Map<BodyPart, Integer> map = new EnumMap<>(BodyPart.class);
		for (BodyPart p : BodyPart.values()) {
			var pairs = switch (p) {
				case HEAD -> SkinRegion.headPairs();
				case TORSO -> SkinRegion.torsoPairs();
				case LEFT_ARM -> SkinRegion.leftArmPairs(modelType);
				case RIGHT_ARM -> SkinRegion.rightArmPairs(modelType);
				case LEFT_LEG -> SkinRegion.leftLegPairs();
				case RIGHT_LEG -> SkinRegion.rightLegPairs();
			};
			boolean ov = switch (p) {
				case HEAD -> layers.hat();
				case TORSO -> layers.jacket();
				case LEFT_ARM -> layers.leftSleeve();
				case RIGHT_ARM -> layers.rightSleeve();
				case LEFT_LEG -> layers.leftPants();
				case RIGHT_LEG -> layers.rightPants();
			};
			long r = 0, g = 0, b = 0, c = 0;
			for (var pair : pairs) {
				SkinRegion.Rect rect = pair.base();
				SkinRegion.Rect over = pair.overlay();
				for (int dy = 0; dy < rect.h(); dy++) {
					for (int dx = 0; dx < rect.w(); dx++) {
						int bp = skin.getPixel(rect.x() + dx, rect.y() + dy);
						int px = ov ? SkinImage.compositeOver(bp, skin.getPixel(over.x() + Math.min(dx, over.w() - 1), over.y() + Math.min(dy, over.h() - 1))) : bp;
						if ((px >>> 24) > 16) {
							r += (px >>> 16) & 0xFF;
							g += (px >>> 8) & 0xFF;
							b += px & 0xFF;
							c++;
						}
					}
				}
			}
			if (c > 0) {
				map.put(p, 0xFF000000 | ((int) (r / c) << 16) | ((int) (g / c) << 8) | (int) (b / c));
			} else {
				SkinRegion sr = switch (p) {
					case HEAD -> SkinRegion.HEAD;
					case TORSO -> SkinRegion.TORSO;
					case LEFT_ARM, RIGHT_ARM -> SkinRegion.ARMS;
					case LEFT_LEG, RIGHT_LEG -> SkinRegion.LEGS;
				};
				map.put(p, palette.regionAverage(sr) | 0xFF000000);
			}
		}
		return map;
	}

	private static int findWholeSkinFallback(SkinImage skin, SkinPalette palette) {
		long r = 0, g = 0, b = 0, c = 0;
		for (int y = 0; y < SkinImage.HEIGHT; y++) {
			for (int x = 0; x < SkinImage.WIDTH; x++) {
				int px = skin.getPixel(x, y);
				if ((px >>> 24) > 16) {
					r += (px >>> 16) & 0xFF;
					g += (px >>> 8) & 0xFF;
					b += px & 0xFF;
					c++;
				}
			}
		}
		if (c > 0) {
			return 0xFF000000 | ((int) (r / c) << 16) | ((int) (g / c) << 8) | (int) (b / c);
		}
		return palette.primary() | 0xFF000000;
	}

	private static float clamp(float v, float lo, float hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}
