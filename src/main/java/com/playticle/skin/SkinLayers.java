package com.playticle.skin;

/**
 * Visible overlay layer toggles for a player skin (mirrors vanilla skin customization flags).
 */
public record SkinLayers(
		boolean hat,
		boolean jacket,
		boolean leftSleeve,
		boolean rightSleeve,
		boolean leftPants,
		boolean rightPants
) {
	public static final SkinLayers ALL = new SkinLayers(true, true, true, true, true, true);
	public static final SkinLayers BASE_ONLY = new SkinLayers(false, false, false, false, false, false);

	public int mask() {
		int m = 0;
		if (hat) m |= 1;
		if (jacket) m |= 1 << 1;
		if (leftSleeve) m |= 1 << 2;
		if (rightSleeve) m |= 1 << 3;
		if (leftPants) m |= 1 << 4;
		if (rightPants) m |= 1 << 5;
		return m;
	}
}
