package com.playticle.skin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic perceptual skin palette extractor using OKLab k-means clustering (k=6).
 * Pure Java — zero Minecraft dependencies.
 */
public final class SkinPaletteExtractor {
	private static final int K = 6;
	private static final int KMEANS_ITERATIONS = 14;
	private static final float MERGE_DISTANCE = 0.045f;
	private static final float MIN_RAMP_STEP_L = 0.085f;
	private static final float DISTINCT_ACCENT_DIST = 0.09f;

	private SkinPaletteExtractor() {}

	private record Sample(OklabColor lab, float weight, SkinRegion region) {}

	private record Cluster(OklabColor center, float totalWeight) {}

	public static SkinPalette extract(SkinImage skin, SkinModelType modelType, SkinLayers layers) {
		String hash = skin.computeContentHash(modelType, layers);
		List<Sample> samples = collectSamples(skin, modelType, layers);

		EnumMap<SkinRegion, Integer> regionAverages = computeRegionAverages(samples);

		int[] face8 = skin.extractFace8x8(layers.hat());
		int[] face16 = SkinImage.upscaleFace16x16(face8);

		if (samples.isEmpty()) {
			return createFallbackPalette(hash, modelType, layers, face8, face16, regionAverages);
		}

		List<Cluster> clusters = runDeterministicKMeans(samples);
		clusters = mergeNearDuplicates(clusters);

		// Compute average color across all samples to detect monochrome / all-black edge cases
		OklabColor globalMean = weightedMean(samples);
		boolean monochrome = isMonochrome(clusters);
		boolean allBlack = isAllBlack(clusters);

		int[] ramp = buildRamp(clusters, globalMean, monochrome, allBlack);
		int outline = deriveOutline(ramp, globalMean, allBlack);
		int highlight = deriveHighlight(ramp, globalMean, allBlack);

		// Rank clusters by total weight descending for primary / secondary
		List<Cluster> byWeight = new ArrayList<>(clusters);
		byWeight.sort(Comparator.comparingDouble((Cluster c) -> c.totalWeight()).reversed());

		int primary = choosePrimary(byWeight, ramp);
		OklabColor primaryLab = OklabColor.fromArgb(primary);
		int secondary = chooseSecondary(byWeight, primaryLab, ramp);
		int accent = chooseAccent(clusters, primaryLab, secondary);

		int skinTone = extractSkinTone(skin, layers.hat(), regionAverages.getOrDefault(SkinRegion.HEAD, primary));
		int hair = extractHairColor(skin, layers.hat(), OklabColor.fromArgb(skinTone), regionAverages.getOrDefault(SkinRegion.HEAD, primary));

		return new SkinPalette(
				hash,
				modelType,
				layers,
				ramp,
				primary,
				secondary,
				accent,
				outline,
				highlight,
				regionAverages,
				skinTone,
				hair,
				face8,
				face16
		);
	}

	private static List<Sample> collectSamples(SkinImage skin, SkinModelType modelType, SkinLayers layers) {
		List<Sample> out = new ArrayList<>(1024);
		collectRegionPairs(skin, SkinRegion.HEAD, SkinRegion.headPairs(), layers.hat(), out);
		collectRegionPairs(skin, SkinRegion.TORSO, SkinRegion.torsoPairs(), layers.jacket(), out);
		collectRegionPairs(skin, SkinRegion.ARMS, SkinRegion.rightArmPairs(modelType), layers.rightSleeve(), out);
		collectRegionPairs(skin, SkinRegion.ARMS, SkinRegion.leftArmPairs(modelType), layers.leftSleeve(), out);
		collectRegionPairs(skin, SkinRegion.LEGS, SkinRegion.rightLegPairs(), layers.rightPants(), out);
		collectRegionPairs(skin, SkinRegion.LEGS, SkinRegion.leftLegPairs(), layers.leftPants(), out);
		return out;
	}

	private static void collectRegionPairs(SkinImage skin, SkinRegion region, List<SkinRegion.LayerPair> pairs,
										   boolean overlayEnabled, List<Sample> out) {
		float regionWeight = region.areaWeight();
		for (SkinRegion.LayerPair pair : pairs) {
			SkinRegion.Rect base = pair.base();
			SkinRegion.Rect overlay = pair.overlay();
			int w = Math.min(base.w(), overlay.w());
			int h = Math.min(base.h(), overlay.h());
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int basePx = skin.getPixel(base.x() + x, base.y() + y);
					int visible = overlayEnabled
							? SkinImage.compositeOver(basePx, skin.getPixel(overlay.x() + x, overlay.y() + y))
							: basePx;
					int alpha = (visible >>> 24) & 0xFF;
					if (alpha == 0) {
						continue;
					}
					float weight = regionWeight * (alpha / 255.0f);
					out.add(new Sample(OklabColor.fromArgb(visible), weight, region));
				}
			}
		}
	}

	private static EnumMap<SkinRegion, Integer> computeRegionAverages(List<Sample> samples) {
		EnumMap<SkinRegion, Integer> map = new EnumMap<>(SkinRegion.class);
		for (SkinRegion region : SkinRegion.values()) {
			double sumL = 0, sumA = 0, sumB = 0, sumW = 0;
			for (Sample s : samples) {
				if (s.region() == region) {
					sumL += s.lab().l() * s.weight();
					sumA += s.lab().a() * s.weight();
					sumB += s.lab().b() * s.weight();
					sumW += s.weight();
				}
			}
			if (sumW > 0.0) {
				map.put(region, new OklabColor((float) (sumL / sumW), (float) (sumA / sumW), (float) (sumB / sumW)).toOpaqueArgb());
			}
		}
		return map;
	}

	private static List<Cluster> runDeterministicKMeans(List<Sample> samples) {
		// Sort samples deterministically by OKLab coordinates for reproducible initialization
		List<Sample> sorted = new ArrayList<>(samples);
		sorted.sort(Comparator
				.comparingDouble((Sample s) -> s.lab().l())
				.thenComparingDouble(s -> s.lab().a())
				.thenComparingDouble(s -> s.lab().b()));

		// Deterministic farthest-point seeding (seeded from the median-weighted sample)
		OklabColor[] centroids = new OklabColor[K];
		centroids[0] = sorted.get(sorted.size() / 2).lab();
		float[] minDist = new float[sorted.size()];
		for (int i = 0; i < sorted.size(); i++) {
			minDist[i] = sorted.get(i).lab().distanceSq(centroids[0]);
		}

		for (int c = 1; c < K; c++) {
			int bestIdx = 0;
			float bestScore = -1.0f;
			for (int i = 0; i < sorted.size(); i++) {
				float score = minDist[i] * sorted.get(i).weight();
				if (score > bestScore) {
					bestScore = score;
					bestIdx = i;
				}
			}
			centroids[c] = sorted.get(bestIdx).lab();
			for (int i = 0; i < sorted.size(); i++) {
				float d = sorted.get(i).lab().distanceSq(centroids[c]);
				if (d < minDist[i]) {
					minDist[i] = d;
				}
			}
		}

		float[] weights = new float[K];
		for (int iter = 0; iter < KMEANS_ITERATIONS; iter++) {
			double[] sumL = new double[K];
			double[] sumA = new double[K];
			double[] sumB = new double[K];
			float[] sumW = new float[K];

			for (Sample s : sorted) {
				int nearest = 0;
				float nearestD = s.lab().distanceSq(centroids[0]);
				for (int c = 1; c < K; c++) {
					float d = s.lab().distanceSq(centroids[c]);
					if (d < nearestD) {
						nearestD = d;
						nearest = c;
					}
				}
				sumL[nearest] += s.lab().l() * s.weight();
				sumA[nearest] += s.lab().a() * s.weight();
				sumB[nearest] += s.lab().b() * s.weight();
				sumW[nearest] += s.weight();
			}

			for (int c = 0; c < K; c++) {
				weights[c] = sumW[c];
				if (sumW[c] > 0.0f) {
					centroids[c] = new OklabColor(
							(float) (sumL[c] / sumW[c]),
							(float) (sumA[c] / sumW[c]),
							(float) (sumB[c] / sumW[c])
					);
				}
			}
		}

		List<Cluster> result = new ArrayList<>(K);
		for (int c = 0; c < K; c++) {
			if (weights[c] > 0.0f) {
				result.add(new Cluster(centroids[c], weights[c]));
			}
		}
		return result;
	}

	private static List<Cluster> mergeNearDuplicates(List<Cluster> clusters) {
		List<Cluster> working = new ArrayList<>(clusters);
		working.sort(Comparator.comparingDouble((Cluster c) -> c.totalWeight()).reversed());
		float mergeSq = MERGE_DISTANCE * MERGE_DISTANCE;

		List<Cluster> merged = new ArrayList<>(working.size());
		for (Cluster candidate : working) {
			int matchIdx = -1;
			float bestDist = Float.MAX_VALUE;
			for (int i = 0; i < merged.size(); i++) {
				float d = candidate.center().distanceSq(merged.get(i).center());
				if (d < mergeSq && d < bestDist) {
					bestDist = d;
					matchIdx = i;
				}
			}
			if (matchIdx >= 0) {
				Cluster existing = merged.get(matchIdx);
				float totalW = existing.totalWeight() + candidate.totalWeight();
				float t = candidate.totalWeight() / totalW;
				merged.set(matchIdx, new Cluster(existing.center().lerp(candidate.center(), t), totalW));
			} else {
				merged.add(candidate);
			}
		}
		return merged;
	}

	private static OklabColor weightedMean(List<Sample> samples) {
		double l = 0, a = 0, b = 0, w = 0;
		for (Sample s : samples) {
			l += s.lab().l() * s.weight();
			a += s.lab().a() * s.weight();
			b += s.lab().b() * s.weight();
			w += s.weight();
		}
		if (w <= 0.0) {
			return new OklabColor(0.5f, 0.0f, 0.0f);
		}
		return new OklabColor((float) (l / w), (float) (a / w), (float) (b / w));
	}

	private static boolean isMonochrome(List<Cluster> clusters) {
		if (clusters.size() <= 1) {
			return true;
		}
		float minL = 1.0f, maxL = 0.0f;
		float maxColorSpread = 0.0f;
		OklabColor ref = clusters.getFirst().center();
		for (Cluster c : clusters) {
			minL = Math.min(minL, c.center().l());
			maxL = Math.max(maxL, c.center().l());
			float da = c.center().a() - ref.a();
			float db = c.center().b() - ref.b();
			maxColorSpread = Math.max(maxColorSpread, (float) Math.hypot(da, db));
		}
		return (maxL - minL) < 0.14f && maxColorSpread < 0.04f;
	}

	private static boolean isAllBlack(List<Cluster> clusters) {
		for (Cluster c : clusters) {
			if (c.center().l() > 0.16f) {
				return false;
			}
		}
		return true;
	}

	private static int[] buildRamp(List<Cluster> clusters, OklabColor globalMean, boolean monochrome, boolean allBlack) {
		if (allBlack) {
			// Synthesize a readable dark charcoal ramp preserving any subtle hue tint
			float chromaScale = globalMean.chroma() < 0.015f ? 0.0f : 0.6f;
			float[] stops = {0.14f, 0.23f, 0.33f, 0.44f, 0.57f, 0.72f};
			int[] ramp = new int[K];
			for (int i = 0; i < K; i++) {
				ramp[i] = new OklabColor(stops[i], globalMean.a() * chromaScale, globalMean.b() * chromaScale).toOpaqueArgb();
			}
			return ramp;
		}

		if (monochrome || clusters.size() < 3) {
			// Synthesize lightness ramp around the base hue
			float midL = Math.max(0.32f, Math.min(0.70f, globalMean.l()));
			float minL = Math.max(0.18f, midL - 0.28f);
			float maxL = Math.min(0.92f, minL + 5 * Math.max(MIN_RAMP_STEP_L, (0.90f - minL) / 5.0f));
			int[] ramp = new int[K];
			for (int i = 0; i < K; i++) {
				float t = i / 5.0f;
				float l = minL + (maxL - minL) * t;
				// Slightly reduce chroma at extreme highlight/shadow for natural shading
				float chromaAtten = 1.0f - 0.35f * Math.abs(t - 0.5f) * 2.0f;
				ramp[i] = new OklabColor(l, globalMean.a() * chromaAtten, globalMean.b() * chromaAtten).toOpaqueArgb();
			}
			return enforceMinLightnessGap(ramp);
		}

		// Multi-color skin: sort clusters by L ascending and resample/expand to 6 evenly spaced stops
		List<Cluster> byL = new ArrayList<>(clusters);
		byL.sort(Comparator.comparingDouble(c -> c.center().l()));

		OklabColor[] stops = new OklabColor[K];
		if (byL.size() == K) {
			for (int i = 0; i < K; i++) {
				stops[i] = byL.get(i).center();
			}
		} else {
			for (int i = 0; i < K; i++) {
				float pos = (i / (float) (K - 1)) * (byL.size() - 1);
				int idx0 = Math.min(byL.size() - 2, (int) Math.floor(pos));
				float frac = pos - idx0;
				stops[i] = byL.get(idx0).center().lerp(byL.get(idx0 + 1).center(), frac);
			}
		}

		int[] ramp = new int[K];
		for (int i = 0; i < K; i++) {
			ramp[i] = stops[i].toOpaqueArgb();
		}
		return enforceMinLightnessGap(ramp);
	}

	/**
	 * Spreads ramp stops so adjacent colors maintain at least MIN_RAMP_STEP_L in OKLab L,
	 * preserving the color's hue and relative ordering.
	 */
	private static int[] enforceMinLightnessGap(int[] inputRamp) {
		OklabColor[] labs = new OklabColor[K];
		float[] ls = new float[K];
		for (int i = 0; i < K; i++) {
			labs[i] = OklabColor.fromArgb(inputRamp[i]);
			ls[i] = labs[i].l();
		}

		float requiredSpan = (K - 1) * MIN_RAMP_STEP_L;
		float low = Math.max(0.14f, Math.min(ls[0], 0.94f - requiredSpan));
		float high = Math.min(0.95f, Math.max(ls[K - 1], low + requiredSpan));
		if (high - low < requiredSpan) {
			low = Math.max(0.12f, high - requiredSpan);
		}

		// Forward pass: push up any stop closer than MIN_RAMP_STEP_L
		ls[0] = low;
		for (int i = 1; i < K; i++) {
			ls[i] = Math.max(ls[i], ls[i - 1] + MIN_RAMP_STEP_L);
		}
		// Backward pass: clamp to max 0.96 and pull down predecessors if needed
		if (ls[K - 1] > 0.96f) {
			ls[K - 1] = 0.96f;
			for (int i = K - 2; i >= 0; i--) {
				ls[i] = Math.min(ls[i], ls[i + 1] - MIN_RAMP_STEP_L);
			}
		}

		int[] out = new int[K];
		for (int i = 0; i < K; i++) {
			out[i] = labs[i].withLightness(ls[i]).toOpaqueArgb();
		}
		return out;
	}

	private static int deriveOutline(int[] ramp, OklabColor globalMean, boolean allBlack) {
		OklabColor darkest = OklabColor.fromArgb(ramp[0]);
		float targetL = allBlack ? 0.11f : Math.min(darkest.l(), 0.24f);
		targetL = Math.max(0.10f, targetL);
		OklabColor base = darkest.chroma() > 0.01f ? darkest : globalMean;
		return new OklabColor(targetL, base.a() * 0.7f, base.b() * 0.7f).toOpaqueArgb();
	}

	private static int deriveHighlight(int[] ramp, OklabColor globalMean, boolean allBlack) {
		OklabColor lightest = OklabColor.fromArgb(ramp[5]);
		float targetL = allBlack ? 0.76f : Math.max(lightest.l(), 0.80f);
		targetL = Math.min(0.96f, targetL);
		OklabColor base = lightest.chroma() > 0.01f ? lightest : globalMean;
		return new OklabColor(targetL, base.a() * 0.75f, base.b() * 0.75f).toOpaqueArgb();
	}

	private static int choosePrimary(List<Cluster> byWeight, int[] ramp) {
		for (Cluster c : byWeight) {
			if (c.center().l() >= 0.18f && c.center().l() <= 0.88f) {
				return c.center().toOpaqueArgb();
			}
		}
		return byWeight.isEmpty() ? ramp[3] : byWeight.getFirst().center().toOpaqueArgb();
	}

	private static int chooseSecondary(List<Cluster> byWeight, OklabColor primaryLab, int[] ramp) {
		for (Cluster c : byWeight) {
			if (c.center().distance(primaryLab) > 0.07f) {
				return c.center().toOpaqueArgb();
			}
		}
		return ramp[2];
	}

	private static int chooseAccent(List<Cluster> clusters, OklabColor primaryLab, int secondary) {
		Cluster best = null;
		float bestChroma = -1.0f;
		for (Cluster c : clusters) {
			if (c.center().distance(primaryLab) >= DISTINCT_ACCENT_DIST && c.center().chroma() > bestChroma) {
				bestChroma = c.center().chroma();
				best = c;
			}
		}
		if (best != null) {
			return best.center().toOpaqueArgb();
		}
		for (Cluster c : clusters) {
			if (c.center().chroma() > bestChroma) {
				bestChroma = c.center().chroma();
				best = c;
			}
		}
		return best != null ? best.center().toOpaqueArgb() : secondary;
	}

	private static int extractSkinTone(SkinImage skin, boolean includeHat, int fallback) {
		// Sample center-lower face rows (avoiding top hair rows and dark pupil outliers)
		List<OklabColor> candidates = new ArrayList<>(36);
		for (int y = 10; y < 16; y++) {
			for (int x = 9; x < 15; x++) {
				int base = skin.getPixel(x, y);
				int visible = includeHat
						? SkinImage.compositeOver(base, skin.getPixel(x + 32, y))
						: base;
				if (((visible >>> 24) & 0xFF) < 32) {
					continue;
				}
				OklabColor lab = OklabColor.fromArgb(visible);
				if (lab.l() > 0.25f) {
					candidates.add(lab);
				}
			}
		}
		if (candidates.isEmpty()) {
			return fallback;
		}
		// Pick the most frequent cluster / median lightness among skin candidates
		candidates.sort(Comparator.comparingDouble(OklabColor::l));
		return candidates.get(candidates.size() / 2).toOpaqueArgb();
	}

	private static int extractHairColor(SkinImage skin, boolean includeHat, OklabColor skinLab, int fallback) {
		double sumL = 0, sumA = 0, sumB = 0;
		int count = 0;
		double allL = 0, allA = 0, allB = 0;
		int allCount = 0;

		for (int i = 0; i < SkinRegion.HAIR_BASE_RECTS.size(); i++) {
			SkinRegion.Rect baseRect = SkinRegion.HAIR_BASE_RECTS.get(i);
			SkinRegion.Rect hatRect = SkinRegion.HAIR_HAT_RECTS.get(i);
			for (int dy = 0; dy < baseRect.h(); dy++) {
				for (int dx = 0; dx < baseRect.w(); dx++) {
					int base = skin.getPixel(baseRect.x() + dx, baseRect.y() + dy);
					int visible = includeHat
							? SkinImage.compositeOver(base, skin.getPixel(hatRect.x() + dx, hatRect.y() + dy))
							: base;
					if (((visible >>> 24) & 0xFF) < 32) {
						continue;
					}
					OklabColor lab = OklabColor.fromArgb(visible);
					allL += lab.l();
					allA += lab.a();
					allB += lab.b();
					allCount++;
					if (lab.distance(skinLab) > 0.08f) {
						sumL += lab.l();
						sumA += lab.a();
						sumB += lab.b();
						count++;
					}
				}
			}
		}

		if (count > 0) {
			return new OklabColor((float) (sumL / count), (float) (sumA / count), (float) (sumB / count)).toOpaqueArgb();
		}
		if (allCount > 0) {
			return new OklabColor((float) (allL / allCount), (float) (allA / allCount), (float) (allB / allCount)).toOpaqueArgb();
		}
		return fallback;
	}

	private static SkinPalette createFallbackPalette(String hash, SkinModelType modelType, SkinLayers layers,
													 int[] face8, int[] face16,
													 Map<SkinRegion, Integer> regionAverages) {
		int[] ramp = {0xFF232832, 0xFF394354, 0xFF53637A, 0xFF778BA6, 0xFFA2B6D1, 0xFFD5E3F5};
		return new SkinPalette(
				hash,
				modelType,
				layers,
				ramp,
				ramp[3],
				ramp[2],
				ramp[4],
				ramp[0],
				ramp[5],
				regionAverages,
				ramp[4],
				ramp[1],
				face8,
				face16
		);
	}
}
