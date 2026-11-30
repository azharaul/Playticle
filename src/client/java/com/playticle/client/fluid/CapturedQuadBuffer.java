package com.playticle.client.fluid;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Zero-per-frame-allocation quad collector & NxN fluid tessellator.
 * Stores captured 4-vertex model quads in flat primitive arrays and submits
 * deformed NxN subdivided meshes through {@link SubmitNodeCollector#submitCustomGeometry}.
 */
public final class CapturedQuadBuffer {
	private static final int INITIAL_QUADS = 128;
	public static final int MAX_TESSELLATION = 6;

	// Per-quad storage (12 pos floats, 8 uv floats, 3 normal floats, 1 color int, 1 overlay, 1 light)
	private float[] pos = new float[INITIAL_QUADS * 12];
	private float[] uv = new float[INITIAL_QUADS * 8];
	private float[] norm = new float[INITIAL_QUADS * 3];
	private int[] colors = new int[INITIAL_QUADS];
	private int[] overlays = new int[INITIAL_QUADS];
	private int[] lights = new int[INITIAL_QUADS];
	private int quadCount = 0;

	// Pending single-quad assembly (4 vertices)
	private int vertIndex = 0;
	private final float[] curPos = new float[12];
	private final float[] curUv = new float[8];
	private float curNx = 0.0f;
	private float curNy = 1.0f;
	private float curNz = 0.0f;
	private int curColor = -1;
	private int curOverlay = 0;
	private int curLight = 0;

	// RenderType batch slices within this frame
	public record Batch(RenderType renderType, int startQuad, int quadCount) {}

	private final List<Batch> batches = new ArrayList<>(16);
	private int currentBatchStart = 0;
	private RenderType currentRenderType;

	// Reusable scratch grid on render thread for NxN tessellation (zero allocation)
	private static final class TessellationScratch {
		static final int MAX_DIM = MAX_TESSELLATION + 1;
		final float[] gx = new float[MAX_DIM * MAX_DIM];
		final float[] gy = new float[MAX_DIM * MAX_DIM];
		final float[] gz = new float[MAX_DIM * MAX_DIM];
		final float[] gu = new float[MAX_DIM * MAX_DIM];
		final float[] gv = new float[MAX_DIM * MAX_DIM];
		final float[] tmp3 = new float[3];
		final Vector3f vPos = new Vector3f();
		final Vector3f vNorm = new Vector3f();
	}

	private static final TessellationScratch RENDER_SCRATCH = new TessellationScratch();

	private final VertexConsumer consumerView = new VertexConsumer() {
		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			if (vertIndex >= 4) {
				commitQuad();
			}
			int base = vertIndex * 3;
			curPos[base] = x;
			curPos[base + 1] = y;
			curPos[base + 2] = z;
			vertIndex++;
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			curColor = ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			curColor = color;
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			int idx = Math.max(0, vertIndex - 1) * 2;
			curUv[idx] = u;
			curUv[idx + 1] = v;
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			curOverlay = (u & 0xFFFF) | ((v & 0xFFFF) << 16);
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			curLight = (u & 0xFFFF) | ((v & 0xFFFF) << 16);
			return this;
		}

		@Override
		public VertexConsumer setUv3(float u, float v) {
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			curNx = x;
			curNy = y;
			curNz = z;
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			return this;
		}
	};

	public void reset() {
		quadCount = 0;
		vertIndex = 0;
		batches.clear();
		currentBatchStart = 0;
		currentRenderType = null;
	}

	public VertexConsumer beginBatch(RenderType renderType) {
		finishPendingBatch();
		currentRenderType = renderType;
		currentBatchStart = quadCount;
		return consumerView;
	}

	public void endBatch() {
		finishPendingBatch();
	}

	private void finishPendingBatch() {
		if (vertIndex == 4) {
			commitQuad();
		} else {
			vertIndex = 0;
		}
		if (currentRenderType != null && quadCount > currentBatchStart) {
			batches.add(new Batch(currentRenderType, currentBatchStart, quadCount - currentBatchStart));
		}
		currentRenderType = null;
		currentBatchStart = quadCount;
	}

	private void commitQuad() {
		if (vertIndex < 4) {
			vertIndex = 0;
			return;
		}
		ensureCapacity(quadCount + 1);
		int pOff = quadCount * 12;
		int uOff = quadCount * 8;
		int nOff = quadCount * 3;
		System.arraycopy(curPos, 0, pos, pOff, 12);
		System.arraycopy(curUv, 0, uv, uOff, 8);
		norm[nOff] = curNx;
		norm[nOff + 1] = curNy;
		norm[nOff + 2] = curNz;
		colors[quadCount] = curColor;
		overlays[quadCount] = curOverlay;
		lights[quadCount] = curLight;
		quadCount++;
		vertIndex = 0;
	}

	private void ensureCapacity(int needed) {
		if (needed <= colors.length) {
			return;
		}
		int newCap = Math.max(needed, colors.length * 2);
		pos = Arrays.copyOf(pos, newCap * 12);
		uv = Arrays.copyOf(uv, newCap * 8);
		norm = Arrays.copyOf(norm, newCap * 3);
		colors = Arrays.copyOf(colors, newCap);
		overlays = Arrays.copyOf(overlays, newCap);
		lights = Arrays.copyOf(lights, newCap);
	}

	public int quadCount() {
		return quadCount;
	}

	/**
	 * Submits all recorded batches through {@link SubmitNodeCollector#submitCustomGeometry},
	 * applying NxN tessellation and {@link FluidDeformer} during flush.
	 */
	public void submitDeformed(
			PoseStack poseStack,
			SubmitNodeCollector collector,
			FluidSpringSolver.FluidFrame frame,
			FluidDeformer.EllipsoidBounds bounds,
			int tessellationN,
			int palettePrimaryArgb,
			float alphaOverride,
			int lightOverride,
			int overlayOverride
	) {
		finishPendingBatch();
		if (batches.isEmpty() || alphaOverride <= 0.01f) {
			return;
		}
		final int n = Math.max(1, Math.min(MAX_TESSELLATION, tessellationN));
		final float effectiveAlpha = Math.max(0.0f, Math.min(1.0f, alphaOverride));

		// Capture a snapshot of batch descriptors (usually 1-4 objects) so batches can be flushed later in the frame
		for (int b = 0; b < batches.size(); b++) {
			Batch batch = batches.get(b);
			final RenderType rt = batch.renderType();
			final int start = batch.startQuad();
			final int count = batch.quadCount();
			collector.submitCustomGeometry(poseStack, rt, (pose, consumer) ->
					emitDeformedRange(pose, consumer, start, count, n, frame, bounds,
							palettePrimaryArgb, effectiveAlpha, lightOverride, overlayOverride));
		}
	}

	private void emitDeformedRange(
			PoseStack.Pose pose,
			VertexConsumer consumer,
			int startQuad,
			int count,
			int n,
			FluidSpringSolver.FluidFrame frame,
			FluidDeformer.EllipsoidBounds bounds,
			int palettePrimaryArgb,
			float alphaOverride,
			int lightOverride,
			int overlayOverride
	) {
		TessellationScratch s = RENDER_SCRATCH;
		Matrix4f mat = pose.pose();
		int stride = n + 1;
		float invN = 1.0f / n;
		float normalBlend = frame.blob() * 0.70f;

		for (int q = 0; q < count; q++) {
			int qi = startQuad + q;
			int pOff = qi * 12;
			int uOff = qi * 8;
			int nOff = qi * 3;

			float x0 = pos[pOff], y0 = pos[pOff + 1], z0 = pos[pOff + 2];
			float x1 = pos[pOff + 3], y1 = pos[pOff + 4], z1 = pos[pOff + 5];
			float x2 = pos[pOff + 6], y2 = pos[pOff + 7], z2 = pos[pOff + 8];
			float x3 = pos[pOff + 9], y3 = pos[pOff + 10], z3 = pos[pOff + 11];

			float u0 = uv[uOff], v0 = uv[uOff + 1];
			float u1 = uv[uOff + 2], v1 = uv[uOff + 3];
			float u2 = uv[uOff + 4], v2 = uv[uOff + 5];
			float u3 = uv[uOff + 6], v3 = uv[uOff + 7];

			float origNx = norm[nOff], origNy = norm[nOff + 1], origNz = norm[nOff + 2];
			int vertexColor = FluidDeformer.computeVertexColor(colors[qi], palettePrimaryArgb, frame.tintFactor(), alphaOverride);
			int light = lightOverride != 0 ? lightOverride : lights[qi];
			int overlay = overlayOverride != 0 ? overlayOverride : overlays[qi];

			// Populate (N+1)x(N+1) deformed grid via bilinear interpolation across quad corners (0->1 top/bot edge, 3->2)
			for (int j = 0; j <= n; j++) {
				float ty = j * invN;
				float oneMinusTy = 1.0f - ty;
				for (int i = 0; i <= n; i++) {
					float tx = i * invN;
					float oneMinusTx = 1.0f - tx;

					float w0 = oneMinusTx * oneMinusTy;
					float w1 = tx * oneMinusTy;
					float w2 = tx * ty;
					float w3 = oneMinusTx * ty;

					float bx = x0 * w0 + x1 * w1 + x2 * w2 + x3 * w3;
					float by = y0 * w0 + y1 * w1 + y2 * w2 + y3 * w3;
					float bz = z0 * w0 + z1 * w1 + z2 * w2 + z3 * w3;

					FluidDeformer.deformPoint(bx, by, bz, frame, bounds, s.tmp3);
					int idx = j * stride + i;
					s.gx[idx] = s.tmp3[0];
					s.gy[idx] = s.tmp3[1];
					s.gz[idx] = s.tmp3[2];
					s.gu[idx] = u0 * w0 + u1 * w1 + u2 * w2 + u3 * w3;
					s.gv[idx] = v0 * w0 + v1 * w1 + v2 * w2 + v3 * w3;
				}
			}

			// Emit N*N deformed sub-quads with blended surface normals
			for (int j = 0; j < n; j++) {
				for (int i = 0; i < n; i++) {
					int i00 = j * stride + i;
					int i10 = i00 + 1;
					int i11 = i00 + stride + 1;
					int i01 = i00 + stride;

					// Compute local deformed face normal via diagonal cross product (p11 - p00) x (p01 - p10) or (p10-p00) x (p01-p00)
					float e1x = s.gx[i10] - s.gx[i00];
					float e1y = s.gy[i10] - s.gy[i00];
					float e1z = s.gz[i10] - s.gz[i00];
					float e2x = s.gx[i01] - s.gx[i00];
					float e2y = s.gy[i01] - s.gy[i00];
					float e2z = s.gz[i01] - s.gz[i00];

					float dnx = e1y * e2z - e1z * e2y;
					float dny = e1z * e2x - e1x * e2z;
					float dnz = e1x * e2y - e1y * e2x;
					float dLen = (float) Math.sqrt(dnx * dnx + dny * dny + dnz * dnz);

					float bnx = origNx;
					float bny = origNy;
					float bnz = origNz;
					if (dLen > 1.0E-5f && normalBlend > 0.01f) {
						dnx /= dLen;
						dny /= dLen;
						dnz /= dLen;
						// Ensure deformed normal matches hemisphere of original normal
						if (dnx * origNx + dny * origNy + dnz * origNz < 0.0f) {
							dnx = -dnx;
							dny = -dny;
							dnz = -dnz;
						}
						bnx = origNx + (dnx - origNx) * normalBlend;
						bny = origNy + (dny - origNy) * normalBlend;
						bnz = origNz + (dnz - origNz) * normalBlend;
						float bLen = (float) Math.sqrt(bnx * bnx + bny * bny + bnz * bnz);
						if (bLen > 1.0E-5f) {
							bnx /= bLen;
							bny /= bLen;
							bnz /= bLen;
						}
					}

					Vector3f tNorm = pose.transformNormal(bnx, bny, bnz, s.vNorm);
					float tnx = tNorm.x();
					float tny = tNorm.y();
					float tnz = tNorm.z();

					emitTransformed(consumer, mat, s, i00, vertexColor, overlay, light, tnx, tny, tnz);
					emitTransformed(consumer, mat, s, i10, vertexColor, overlay, light, tnx, tny, tnz);
					emitTransformed(consumer, mat, s, i11, vertexColor, overlay, light, tnx, tny, tnz);
					emitTransformed(consumer, mat, s, i01, vertexColor, overlay, light, tnx, tny, tnz);
				}
			}
		}
	}

	private static void emitTransformed(
			VertexConsumer consumer,
			Matrix4f mat,
			TessellationScratch s,
			int idx,
			int color,
			int overlay,
			int light,
			float nx, float ny, float nz
	) {
		Vector3f p = mat.transformPosition(s.gx[idx], s.gy[idx], s.gz[idx], s.vPos);
		consumer.addVertex(p.x(), p.y(), p.z(), color, s.gu[idx], s.gv[idx], overlay, light, nx, ny, nz);
	}
}
