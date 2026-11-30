package com.playticle.skin;

import java.util.List;

/**
 * Region UV rectangles for the standard 64x64 Minecraft player skin layout.
 * All coordinates are pixel coordinates [x, y, width, height].
 */
public enum SkinRegion {
	HEAD,
	TORSO,
	ARMS,
	LEGS;

	public record Rect(int x, int y, int w, int h) {}

	public record LayerPair(Rect base, Rect overlay) {}

	// Head: base (8x8x8 cube) and hat overlay
	private static final List<LayerPair> HEAD_PAIRS = List.of(
			new LayerPair(new Rect(8, 0, 16, 8), new Rect(40, 0, 16, 8)),
			new LayerPair(new Rect(0, 8, 32, 8), new Rect(32, 8, 32, 8))
	);

	// Torso: base (8x12x4 cube) and jacket overlay
	private static final List<LayerPair> TORSO_PAIRS = List.of(
			new LayerPair(new Rect(20, 16, 16, 4), new Rect(20, 32, 16, 4)),
			new LayerPair(new Rect(16, 20, 24, 12), new Rect(16, 36, 24, 12))
	);

	// Right leg: base and right pants overlay
	private static final LayerPair RIGHT_LEG_TOP = new LayerPair(new Rect(4, 16, 8, 4), new Rect(4, 32, 8, 4));
	private static final LayerPair RIGHT_LEG_SIDES = new LayerPair(new Rect(0, 20, 16, 12), new Rect(0, 36, 16, 12));

	// Left leg: base and left pants overlay
	private static final LayerPair LEFT_LEG_TOP = new LayerPair(new Rect(20, 48, 8, 4), new Rect(4, 48, 8, 4));
	private static final LayerPair LEFT_LEG_SIDES = new LayerPair(new Rect(16, 52, 16, 12), new Rect(0, 52, 16, 12));

	// Right arm (classic 4px vs slim 3px)
	private static final LayerPair RIGHT_ARM_TOP_WIDE = new LayerPair(new Rect(44, 16, 8, 4), new Rect(44, 32, 8, 4));
	private static final LayerPair RIGHT_ARM_SIDES_WIDE = new LayerPair(new Rect(40, 20, 16, 12), new Rect(40, 36, 16, 12));
	private static final LayerPair RIGHT_ARM_TOP_SLIM = new LayerPair(new Rect(44, 16, 6, 4), new Rect(44, 32, 6, 4));
	private static final LayerPair RIGHT_ARM_SIDES_SLIM = new LayerPair(new Rect(40, 20, 14, 12), new Rect(40, 36, 14, 12));

	// Left arm (classic 4px vs slim 3px)
	private static final LayerPair LEFT_ARM_TOP_WIDE = new LayerPair(new Rect(36, 48, 8, 4), new Rect(52, 48, 8, 4));
	private static final LayerPair LEFT_ARM_SIDES_WIDE = new LayerPair(new Rect(32, 52, 16, 12), new Rect(48, 52, 16, 12));
	private static final LayerPair LEFT_ARM_TOP_SLIM = new LayerPair(new Rect(36, 48, 6, 4), new Rect(52, 48, 6, 4));
	private static final LayerPair LEFT_ARM_SIDES_SLIM = new LayerPair(new Rect(32, 52, 14, 12), new Rect(48, 52, 14, 12));

	// Face front rect (8x8) and hair crown/back/top rects
	public static final Rect FACE_BASE = new Rect(8, 8, 8, 8);
	public static final Rect FACE_HAT = new Rect(40, 8, 8, 8);
	public static final List<Rect> HAIR_BASE_RECTS = List.of(
			new Rect(8, 0, 8, 8),   // top of head
			new Rect(24, 8, 8, 8),  // back of head
			new Rect(8, 8, 8, 2)    // hairline/forehead top 2 rows
	);
	public static final List<Rect> HAIR_HAT_RECTS = List.of(
			new Rect(40, 0, 8, 8),  // top of hat
			new Rect(56, 8, 8, 8),  // back of hat
			new Rect(40, 8, 8, 3)   // hat bangs
	);

	public static List<LayerPair> headPairs() {
		return HEAD_PAIRS;
	}

	public static List<LayerPair> torsoPairs() {
		return TORSO_PAIRS;
	}

	public static List<LayerPair> rightLegPairs() {
		return List.of(RIGHT_LEG_TOP, RIGHT_LEG_SIDES);
	}

	public static List<LayerPair> leftLegPairs() {
		return List.of(LEFT_LEG_TOP, LEFT_LEG_SIDES);
	}

	public static List<LayerPair> rightArmPairs(SkinModelType modelType) {
		return modelType == SkinModelType.SLIM
				? List.of(RIGHT_ARM_TOP_SLIM, RIGHT_ARM_SIDES_SLIM)
				: List.of(RIGHT_ARM_TOP_WIDE, RIGHT_ARM_SIDES_WIDE);
	}

	public static List<LayerPair> leftArmPairs(SkinModelType modelType) {
		return modelType == SkinModelType.SLIM
				? List.of(LEFT_ARM_TOP_SLIM, LEFT_ARM_SIDES_SLIM)
				: List.of(LEFT_ARM_TOP_WIDE, LEFT_ARM_SIDES_WIDE);
	}

	/**
	 * Relative surface-area weight for k-means sampling so large body parts carry proportional influence.
	 */
	public float areaWeight() {
		return switch (this) {
			case HEAD -> 1.15f;
			case TORSO -> 1.25f;
			case ARMS -> 0.90f;
			case LEGS -> 0.90f;
		};
	}
}
