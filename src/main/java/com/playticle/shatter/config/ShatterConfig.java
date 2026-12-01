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

	// Opsi render kubus voxel 3D ber-shading (jatuh ke billboard jika false)
	public boolean cube3D = true;

	// Dispersi voxel di udara saat jatuh tinggi sebelum menyentuh tanah
	public boolean midAirDisperse = true;
	public int midAirDisperseTicks = 20;
	public float midAirDriftStrength = 0.035f;

	// --- Fase C: Impact natural dari kecepatan jatuh ---
	/** Durasi peluruhan eksponensial cahaya aura/trail Fase B sejak kontak pertama (detik). */
	public float impactGlowFade = 0.25f;
	/** Percepatan gravitasi visual partikel pasca-impact (blok/s^2). */
	public float particleGravity = 28.0f;
	/** Kecepatan referensi untuk penjenuhan skala impact s = 1 - exp(-|vIn| / impactSpeedRef) (blok/s). */
	public float impactSpeedRef = 18.0f;
	/** Tinggi pantulan vertikal maksimum pada impact penuh untuk tinggi referensi 1.88 (blok). */
	public float maxHopApex = 0.6f;
	/** Pengali jangkauan sebaran horizontal partikel pasca-impact. */
	public float scatterScale = 1.0f;
	/** Batas bawah koefisien gesekan lantai per detik saat meluncur di tanah. */
	public float groundFrictionMuMin = 3.5f;
	/** Batas atas koefisien gesekan lantai per detik saat meluncur di tanah. */
	public float groundFrictionMuMax = 5.0f;

	// --- Fase D-E: Settle lalu merayap di tanah ke gundukan ---
	/** Amplitudo getar mikro pasir selama jeda settle di tanah (blok). */
	public float settleJitter = 0.015f;
	/** Durasi tempuh merayap dari posisi diam menuju slot gundukan (detik). */
	public float crawlDuration = 1.8f;
	/** Batas kecepatan puncak partikel saat merayap di tanah (blok/s). */
	public float crawlMaxSpeed = 1.3f;
	/** Jeda dasar sebelum mulai merayap setelah diam (detik). */
	public float crawlStartDelayBase = 0.10f;
	/** Tambahan jeda merayap proporsional terhadap jarak dari kepala agar kepala berangkat duluan (detik). */
	public float crawlStartDelayHead = 0.30f;
	/** Variasi acak jeda awal merayap per partikel (detik). */
	public float crawlStartDelayRand = 0.10f;
	/** Jari-jari minimum kubah gundukan pasir di tanah (blok). */
	public float pileRadiusMin = 0.55f;
	/** Jari-jari maksimum kubah gundukan pasir di tanah (blok). */
	public float pileRadiusMax = 0.80f;
	/** Tinggi puncak minimum kubah gundukan pasir (blok). */
	public float pileHeightMin = 0.35f;
	/** Tinggi puncak maksimum kubah gundukan pasir (blok). */
	public float pileHeightMax = 0.50f;

	// --- Fase F-G: Tumbuh kepala-dulu dari bawah lalu kunci ke model asli ---
	/** Durasi dorongan tumbuh kepala-dulu dari gundukan hingga tubuh utuh (detik). */
	public float buildDuration = 2.2f;
	/** Frekuensi alami spring critically-damped saat partikel bergabung ke struktur tubuh (rad/s). */
	public float joinSpringOmega = 10.0f;
	/** Rasio partikel yang sudah berada di radius gundukan sebelum Fase Tumbuh dimulai. */
	public float buildStartRatio = 0.90f;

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
		midAirDisperseTicks = Math.max(6, Math.min(60, midAirDisperseTicks));
		midAirDriftStrength = Math.max(0.0f, Math.min(0.12f, midAirDriftStrength));

		impactGlowFade = Math.max(0.05f, Math.min(1.5f, impactGlowFade));
		particleGravity = Math.max(8.0f, Math.min(80.0f, particleGravity));
		impactSpeedRef = Math.max(4.0f, Math.min(60.0f, impactSpeedRef));
		maxHopApex = Math.max(0.05f, Math.min(1.5f, maxHopApex));
		scatterScale = Math.max(0.25f, Math.min(2.0f, scatterScale));
		groundFrictionMuMin = Math.max(0.5f, Math.min(15.0f, groundFrictionMuMin));
		groundFrictionMuMax = Math.max(groundFrictionMuMin, Math.min(20.0f, groundFrictionMuMax));

		settleJitter = Math.max(0.0f, Math.min(0.05f, settleJitter));
		crawlDuration = Math.max(0.4f, Math.min(6.0f, crawlDuration));
		crawlMaxSpeed = Math.max(0.25f, Math.min(5.0f, crawlMaxSpeed));
		crawlStartDelayBase = Math.max(0.0f, Math.min(1.5f, crawlStartDelayBase));
		crawlStartDelayHead = Math.max(0.0f, Math.min(1.5f, crawlStartDelayHead));
		crawlStartDelayRand = Math.max(0.0f, Math.min(1.0f, crawlStartDelayRand));
		pileRadiusMin = Math.max(0.25f, Math.min(1.5f, pileRadiusMin));
		pileRadiusMax = Math.max(pileRadiusMin, Math.min(2.0f, pileRadiusMax));
		pileHeightMin = Math.max(0.10f, Math.min(1.0f, pileHeightMin));
		pileHeightMax = Math.max(pileHeightMin, Math.min(1.2f, pileHeightMax));

		buildDuration = Math.max(0.5f, Math.min(8.0f, buildDuration));
		joinSpringOmega = Math.max(4.0f, Math.min(30.0f, joinSpringOmega));
		buildStartRatio = Math.max(0.50f, Math.min(1.00f, buildStartRatio));
	}

	public int effectiveGatherTicks() {
		return gatherEnabled ? 20 : 0;
	}
}
