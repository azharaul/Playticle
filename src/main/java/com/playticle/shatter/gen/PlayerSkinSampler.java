package com.playticle.shatter.gen;

import com.playticle.skin.SkinImage;
import com.playticle.skin.SkinLayers;
import com.playticle.skin.SkinModelType;
import com.playticle.skin.SkinPalette;
import com.playticle.skin.SkinRegion;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Samples true pixel colors from each {@link BodyPart}'s actual 64x64 Minecraft UV layout,
 * respecting classic (4px) vs. slim (3px) arms, {@link SkinLayers} overlay visibility,
 * transparent-pixel skipping (up to 8 retries + fallback), 2x2 big-chunk averaging, and face bits.
 */
public final class PlayerSkinSampler implements SkinSampler {
	private static final int MAX_SAMPLE_RETRIES = 8;

	private record UvCell(int baseX, int baseY, int overlayX, int overlayY, boolean overlayAllowed, SkinRegion.LayerPair pair) {}

	private final SkinImage skin;
	private final SkinPalette palette;
	private final SkinLayers layers;
	private final Map<BodyPart, List<UvCell>> allCellsByPart = new EnumMap<>(BodyPart.class);
	private final Map<BodyPart, int[]> opaqueFallbacks = new EnumMap<>(BodyPart.class);
	private final int[] faceDetailColors;
	private final int[] skinOpaqueFallback;

	public PlayerSkinSampler(SkinImage skin, SkinPalette palette, SkinModelType modelType, SkinLayers layers) {
		this.skin = skin;
		this.palette = palette;
		this.layers = layers;
		for (BodyPart part : BodyPart.values()) {
			List<SkinRegion.LayerPair> pairs = pairsFor(part, modelType);
			boolean overlayOn = isOverlayEnabled(part, layers);
			List<UvCell> cells = new ArrayList<>();
			List<Integer> opaque = new ArrayList<>();
			for (SkinRegion.LayerPair pair : pairs) {
				SkinRegion.Rect b = pair.base();
				SkinRegion.Rect o = pair.overlay();
				int w = b.w();
				int h = b.h();
				for (int dy = 0; dy < h; dy++) {
					for (int dx = 0; dx < w; dx++) {
						int bx = b.x() + dx;
						int by = b.y() + dy;
						int ox = o.x() + Math.min(dx, o.w() - 1);
						int oy = o.y() + Math.min(dy, o.h() - 1);
						cells.add(new UvCell(bx, by, ox, oy, overlayOn, pair));
						int basePx = skin.getPixel(bx, by);
						if ((basePx >>> 24) > 0) {
							opaque.add(basePx | 0xFF000000);
						}
						if (overlayOn) {
							int overPx = skin.getPixel(ox, oy);
							if ((overPx >>> 24) > 0) {
								opaque.add(overPx | 0xFF000000);
							}
						}
					}
				}
			}
			allCellsByPart.put(part, List.copyOf(cells));
			opaqueFallbacks.put(part, opaque.stream().mapToInt(Integer::intValue).toArray());
		}

		// Collect entire skin opaque fallback pixels in case an individual limb is completely blank
		List<Integer> whole = new ArrayList<>();
		for (int y = 0; y < SkinImage.HEIGHT; y++) {
			for (int x = 0; x < SkinImage.WIDTH; x++) {
				int px = skin.getPixel(x, y);
				if ((px >>> 24) > 0) {
					whole.add(px | 0xFF000000);
				}
			}
		}
		this.skinOpaqueFallback = whole.stream().mapToInt(Integer::intValue).toArray();
		this.faceDetailColors = extractFaceDetailPixels(palette);
	}

	@Override
	public int sample(BodyPart part, Random rng) {
		List<UvCell> cells = allCellsByPart.get(part);
		if (cells != null && !cells.isEmpty()) {
			for (int attempt = 0; attempt < MAX_SAMPLE_RETRIES; attempt++) {
				UvCell cell = cells.get(rng.nextInt(cells.size()));
				int sampled = sampleCellOpaqueOrZero(cell, rng);
				if (sampled != 0) {
					return sampled;
				}
			}
		}
		return fallbackOpaque(part, rng);
	}

	@Override
	public int sample2x2Average(BodyPart part, Random rng) {
		List<UvCell> cells = allCellsByPart.get(part);
		if (cells == null || cells.isEmpty()) {
			return fallbackOpaque(part, rng);
		}
		UvCell anchor = null;
		for (int attempt = 0; attempt < MAX_SAMPLE_RETRIES; attempt++) {
			UvCell candidate = cells.get(rng.nextInt(cells.size()));
			if (sampleCellOpaqueOrZero(candidate, rng) != 0) {
				anchor = candidate;
				break;
			}
		}
		if (anchor == null) {
			return fallbackOpaque(part, rng);
		}

		SkinRegion.Rect b = anchor.pair().base();
		SkinRegion.Rect o = anchor.pair().overlay();
		int dx0 = anchor.baseX() - b.x();
		int dy0 = anchor.baseY() - b.y();
		boolean preferOverlay = anchor.overlayAllowed() && rng.nextBoolean();

		int rSum = 0, gSum = 0, bSum = 0, count = 0;
		for (int oy = 0; oy <= 1; oy++) {
			int cy = Math.min(b.h() - 1, dy0 + oy);
			for (int ox = 0; ox <= 1; ox++) {
				int cx = Math.min(b.w() - 1, dx0 + ox);
				int basePx = skin.getPixel(b.x() + cx, b.y() + cy);
				int chosen = 0;
				if (anchor.overlayAllowed()) {
					int overPx = skin.getPixel(o.x() + Math.min(cx, o.w() - 1), o.y() + Math.min(cy, o.h() - 1));
					if (preferOverlay && (overPx >>> 24) > 0) {
						chosen = overPx | 0xFF000000;
					} else if ((basePx >>> 24) > 0) {
						chosen = ((overPx >>> 24) > 0 && rng.nextBoolean()) ? (overPx | 0xFF000000) : (basePx | 0xFF000000);
					} else if ((overPx >>> 24) > 0) {
						chosen = overPx | 0xFF000000;
					}
				} else if ((basePx >>> 24) > 0) {
					chosen = basePx | 0xFF000000;
				}
				if (chosen != 0) {
					rSum += (chosen >>> 16) & 0xFF;
					gSum += (chosen >>> 8) & 0xFF;
					bSum += chosen & 0xFF;
					count++;
				}
			}
		}
		if (count == 0) {
			return fallbackOpaque(part, rng);
		}
		return 0xFF000000 | ((rSum / count) << 16) | ((gSum / count) << 8) | (bSum / count);
	}

	@Override
	public int sampleFacePixel(Random rng) {
		if (faceDetailColors.length > 0) {
			return faceDetailColors[rng.nextInt(faceDetailColors.length)];
		}
		return sample(BodyPart.HEAD, rng);
	}

	@Override
	public boolean hasHumanFace() {
		return faceDetailColors.length > 0;
	}

	private int sampleCellOpaqueOrZero(UvCell cell, Random rng) {
		int basePx = skin.getPixel(cell.baseX(), cell.baseY());
		int baseAlpha = basePx >>> 24;
		if (cell.overlayAllowed()) {
			int overPx = skin.getPixel(cell.overlayX(), cell.overlayY());
			int overAlpha = overPx >>> 24;
			if (overAlpha > 0 && rng.nextBoolean()) {
				return overPx | 0xFF000000;
			}
			if (baseAlpha > 0) {
				return basePx | 0xFF000000;
			}
			if (overAlpha > 0) {
				return overPx | 0xFF000000;
			}
			return 0;
		}
		return baseAlpha > 0 ? (basePx | 0xFF000000) : 0;
	}

	private int fallbackOpaque(BodyPart part, Random rng) {
		int[] partOpaque = opaqueFallbacks.get(part);
		if (partOpaque != null && partOpaque.length > 0) {
			return partOpaque[rng.nextInt(partOpaque.length)];
		}
		if (skinOpaqueFallback.length > 0) {
			return skinOpaqueFallback[rng.nextInt(skinOpaqueFallback.length)];
		}
		return palette.regionAverage(regionFor(part)) | 0xFF000000;
	}

	private static int[] extractFaceDetailPixels(SkinPalette palette) {
		int[] face = palette.face8x8();
		List<Integer> preferred = new ArrayList<>();
		List<Integer> allFace = new ArrayList<>();
		for (int y = 0; y < 8; y++) {
			for (int x = 0; x < 8; x++) {
				int px = face[x + y * 8];
				if ((px >>> 24) == 0) {
					continue;
				}
				int opaque = px | 0xFF000000;
				allFace.add(opaque);
				// Eye & mouth bands in standard 8x8 Minecraft faces sit around y=2..6, x=1..6
				if (y >= 2 && y <= 6 && x >= 1 && x <= 6) {
					preferred.add(opaque);
				}
			}
		}
		List<Integer> src = preferred.isEmpty() ? allFace : preferred;
		return src.stream().mapToInt(Integer::intValue).toArray();
	}

	private static List<SkinRegion.LayerPair> pairsFor(BodyPart part, SkinModelType modelType) {
		return switch (part) {
			case HEAD -> SkinRegion.headPairs();
			case TORSO -> SkinRegion.torsoPairs();
			case LEFT_ARM -> SkinRegion.leftArmPairs(modelType);
			case RIGHT_ARM -> SkinRegion.rightArmPairs(modelType);
			case LEFT_LEG -> SkinRegion.leftLegPairs();
			case RIGHT_LEG -> SkinRegion.rightLegPairs();
		};
	}

	private static boolean isOverlayEnabled(BodyPart part, SkinLayers layers) {
		return switch (part) {
			case HEAD -> layers.hat();
			case TORSO -> layers.jacket();
			case LEFT_ARM -> layers.leftSleeve();
			case RIGHT_ARM -> layers.rightSleeve();
			case LEFT_LEG -> layers.leftPants();
			case RIGHT_LEG -> layers.rightPants();
		};
	}

	private static SkinRegion regionFor(BodyPart part) {
		return switch (part) {
			case HEAD -> SkinRegion.HEAD;
			case TORSO -> SkinRegion.TORSO;
			case LEFT_ARM, RIGHT_ARM -> SkinRegion.ARMS;
			case LEFT_LEG, RIGHT_LEG -> SkinRegion.LEGS;
		};
	}
}
