package com.playticle.shatter.config;

/**
 * Hot-reloadable configuration section for the Fall & Break (Skin-Colored Shatter) module.
 * Stored inside {@code config/playticle.json} under {@code "shatter"}.
 */
public final class ShatterConfig {
	public enum Mode {
		BREAK_ONLY,
		CRUMBLE_AND_BREAK
	}

	public enum OnFallDeath {
		BREAK,
		VANILLA
	}

	public boolean enabled = true;
	public Mode mode = Mode.CRUMBLE_AND_BREAK;
	public float crumbleStartFallDistance = 10.0f;
	public float breakFallDistance = 14.0f;
	public OnFallDeath onFallDeath = OnFallDeath.BREAK;
	public boolean breakOnCushions = false;
	public int baseFragments = 90;
	public int maxFragmentsPerEvent = 400;
	public int maxActiveFragments = 1500;
	public float sizeScale = 1.0f;
	public float gravity = 0.04f;
	public int lifetimeTicks = 60;
	public int lingerTicks = 20;
	public boolean gatherEnabled = true;
	public float gatherFraction = 0.85f;
	public int reformTicks = 8;
	public boolean hideNameTag = true;
	public boolean fullbright = false;
	public boolean sounds = true;
	public boolean reducedMotion = false;
	public int cooldownTicks = 60;
	public boolean visualOnly = true;

	// Optional 3D shaded voxel cube rendering via QuadParticleRenderState (falls back to card-flip billboard if false)
	public boolean cube3D = true;

	public void clamp() {
		if (mode == null) mode = Mode.CRUMBLE_AND_BREAK;
		if (onFallDeath == null) onFallDeath = OnFallDeath.BREAK;
		crumbleStartFallDistance = Math.max(2.0f, Math.min(256.0f, crumbleStartFallDistance));
		breakFallDistance = Math.max(crumbleStartFallDistance, Math.min(256.0f, breakFallDistance));
		baseFragments = Math.max(8, Math.min(400, baseFragments));
		maxFragmentsPerEvent = Math.max(16, Math.min(1200, maxFragmentsPerEvent));
		maxActiveFragments = Math.max(64, Math.min(8000, maxActiveFragments));
		sizeScale = Math.max(0.25f, Math.min(4.0f, sizeScale));
		gravity = Math.max(0.0f, Math.min(0.25f, gravity));
		lifetimeTicks = Math.max(20, Math.min(240, lifetimeTicks));
		lingerTicks = Math.max(0, Math.min(120, lingerTicks));
		gatherFraction = Math.max(0.0f, Math.min(1.0f, gatherFraction));
		reformTicks = Math.max(1, Math.min(40, reformTicks));
		cooldownTicks = Math.max(0, Math.min(600, cooldownTicks));
	}

	public int effectiveGatherTicks() {
		return gatherEnabled ? 20 : 0;
	}
}
