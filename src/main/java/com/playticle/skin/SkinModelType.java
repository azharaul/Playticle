package com.playticle.skin;

public enum SkinModelType {
	WIDE(4),
	SLIM(3);

	private final int armWidth;

	SkinModelType(int armWidth) {
		this.armWidth = armWidth;
	}

	public int armWidth() {
		return armWidth;
	}
}
