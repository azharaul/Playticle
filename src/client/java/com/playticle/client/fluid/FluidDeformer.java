package com.playticle.client.fluid;

/**
 * Pure-math geometric deformation field {@code D(p, t)} and vertex color tinting
 * operating in feet-at-origin Y-up model space.
 */
public final class FluidDeformer {
	public record EllipsoidBounds(float centerY, float rx, float ry, float rz, float height) {
		public static EllipsoidBounds fromDimensions(float width, float height) {
			float h = Math.max(0.25f, height);
			float w = Math.max(0.25f, width);
			float rHoriz = Math.max(0.26f, w * 0.56f);
			float rVert = Math.max(0.26f, h * 0.44f);
			return new EllipsoidBounds(rVert, rHoriz, rVert, rHoriz, h);
		}

		public static EllipsoidBounds lerp(EllipsoidBounds a, EllipsoidBounds b, float t) {
			float u = Math.max(0.0f, Math.min(1.0f, t));
			return new EllipsoidBounds(
					a.centerY + (b.centerY - a.centerY) * u,
					a.rx + (b.rx - a.rx) * u,
					a.ry + (b.ry - a.ry) * u,
					a.rz + (b.rz - a.rz) * u,
					a.height + (b.height - a.height) * u
			);
		}
	}

	private FluidDeformer() {}

	/**
	 * Applies {@code D(p, t)} to model-space position {@code (x, y, z)} and writes into {@code out[0..2]}.
	 */
	public static void deformPoint(
			float x, float y, float z,
			FluidSpringSolver.FluidFrame frame,
			EllipsoidBounds bounds,
			float[] out
	) {
		// 1. Volume-preserving squash & stretch about feet pivot (0, 0, 0)
		float s = Math.max(0.35f, frame.scaleY());
		float invSqrtS = 1.0f / (float) Math.sqrt(s);
		float px = x * invSqrtS;
		float py = y * s;
		float pz = z * invSqrtS;

		// 2. Blobify toward volume-equivalent ellipsoid around center c
		float blob = frame.blob();
		if (blob > 0.001f) {
			float dx = px;
			float dy = py - bounds.centerY();
			float dz = pz;
			float nx = dx / bounds.rx();
			float ny = dy / bounds.ry();
			float nz = dz / bounds.rz();
			float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (len > 1.0E-5f) {
				// Soften radial projection slightly (0.86) so interior features don't collapse to a degenerate shell
				float targetLen = len + (1.0f - len) * 0.86f;
				float scaleToEllipsoid = targetLen / len;
				float ex = (nx * scaleToEllipsoid) * bounds.rx();
				float ey = bounds.centerY() + (ny * scaleToEllipsoid) * bounds.ry();
				float ez = (nz * scaleToEllipsoid) * bounds.rz();
				px = px + (ex - px) * blob;
				py = py + (ey - py) * blob;
				pz = pz + (ez - pz) * blob;
			}
		}

		// 3. Traveling jelly wobble + subtle radial pulse
		float yNorm = Math.max(0.0f, Math.min(1.4f, py / Math.max(0.3f, bounds.height())));
		float amp = frame.wobbleAmp();
		if (amp > 0.001f || blob > 0.01f) {
			float wavePhase = (float) (Math.PI * 1.65 * yNorm - 14.5 * frame.wobblePhaseTime());
			float wobbleX = amp * 0.13f * (float) Math.sin(wavePhase) * yNorm;
			float wobbleZ = amp * 0.09f * (float) Math.cos(wavePhase * 0.87f) * yNorm;
			float pulse = 1.0f + 0.07f * blob * (float) Math.sin(frame.wobblePhaseTime() * 10.5f + yNorm * 2.4f);
			px = px * pulse + wobbleX;
			pz = pz * pulse + wobbleZ;
		}

		// 4. Ground sag: flatten and widen bottom slightly onto y=0 plane while blob is high
		float sag = frame.groundSag();
		if (sag > 0.01f) {
			float sagZone = 0.22f * sag;
			if (py < sagZone) {
				float dist = Math.max(0.0f, py);
				float factor = 1.0f - dist / Math.max(0.001f, sagZone);
				py = dist * (1.0f - 0.55f * sag * factor);
				float flare = 1.0f + 0.20f * sag * factor;
				px *= flare;
				pz *= flare;
			}
			if (py < 0.0f) {
				py = 0.0f;
			}
		}

		out[0] = px;
		out[1] = py;
		out[2] = pz;
	}

	public static int computeVertexColor(int baseArgb, int palettePrimaryArgb, float tintFactor, float alpha) {
		int baseA = (baseArgb >>> 24) & 0xFF;
		int finalA = Math.max(0, Math.min(255, Math.round(baseA * Math.max(0.0f, Math.min(1.0f, alpha)))));

		int br = (baseArgb >>> 16) & 0xFF;
		int bg = (baseArgb >>> 8) & 0xFF;
		int bb = baseArgb & 0xFF;

		if (tintFactor > 0.001f) {
			int pr = (palettePrimaryArgb >>> 16) & 0xFF;
			int pg = (palettePrimaryArgb >>> 8) & 0xFF;
			int pb = palettePrimaryArgb & 0xFF;
			float t = Math.max(0.0f, Math.min(1.0f, tintFactor));
			br = Math.round(br + (pr - br) * t);
			bg = Math.round(bg + (pg - bg) * t);
			bb = Math.round(bb + (pb - bb) * t);
		}

		return (finalA << 24) | (clampByte(br) << 16) | (clampByte(bg) << 8) | clampByte(bb);
	}

	private static int clampByte(int v) {
		return Math.max(0, Math.min(255, v));
	}
}
