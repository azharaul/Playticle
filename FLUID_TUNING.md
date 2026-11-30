# Fluid Morph Engine Tuning Guide (`FLUID_TUNING.md`)

Playticle's signature fluid/rubber transformation runs **100% geometrically + vertex color tinting**, with **zero particles** and **zero custom shaders**.

Every parameter below lives in `config/playticle.json` and can also be adjusted live via the Config UI (`G` -> `Config...`) or hot-reloaded in real time while `/playticle debug fluid` is active.

---

## 1. Live Tuning Workflow

1. Launch Minecraft and join a world (`./gradlew.bat runClient`).
2. Run:
   ```
   /playticle debug fluid
   ```
   or preview two specific forms:
   ```
   /playticle debug fluid playticle:cow playticle:boat
   ```
3. This automatically:
   - Switches to third-person if you were in first-person
   - Spawns a local client-side dummy player next to you
   - Loops morph -> hold (10 ticks) -> reverse morph on both you and the dummy
   - Displays live HUD telemetry (current Phase, `u`, `scaleY`, `blob`, `wobbleAmp`, `oldAlpha` / `newAlpha`, `tintFactor`)
   - Watches `config/playticle.json` every ~0.5s for instant hot-reload
4. Edit `config/playticle.json` and save — the active loop updates immediately. Run `/playticle debug fluid stop` when finished.

---

## 2. Solver Architecture (`FluidSpringSolver` & `FluidDeformer`)

1. **Deterministic 20 Hz Spring Solver**:
   - Steps a semi-implicit Euler damped harmonic oscillator (`k = (2*pi*frequencyHz)^2`, `c = 2*dampingRatio*sqrt(k)`) on fixed `0.05s` ticks (`20 Hz`), then linearly interpolates adjacent tick samples by `partialTick`.
   - Because simulation runs strictly against `(serverSyncedStartTick -> localClientTick) + partialTick`, frame rate (30–240+ FPS) never alters physics timing and remote clients stay frame-accurate.
2. **Five Phases**:
   - **1. Anticipation** (`0%..14%`): Target scale dips downward (`1.0 - 0.24 * squashiness`) while base volume flares horizontally (`x, z *= 1 / sqrt(scaleY)`).
   - **2. Collapse** (`14%..swapFraction`): Silhouette continuously morphs toward a volume-equivalent ellipsoid (`blob` ramps `0 -> 1`), vertices flare into ground sag near `y = 0`, and tint shifts toward the player's `SkinPalette.primary`.
   - **3. Swap at Peak Blob** (centered around `swapFraction`, overlap `~2–3` ticks): Old and new forms are both near-identical blobs; server swaps hitbox at `round(transitionTicks * swapFraction)` and client crossfades (`oldAlpha -> 0`, `newAlpha -> 1`).
   - **4. Expand** (`swapFraction..68%`): Vertical velocity impulse injects rubber overshoot (`overshoot`), stretching taller than `1.0` as `blob` recedes.
   - **5. Jelly Settle** (`68%..100%`): Traveling vertical wave (`sin(1.65*pi*yNorm - 14.5*t)`) damps exponentially and smoothsteps to exact `FluidFrame.REST` at `100%`.

---

## 3. Configuration Parameters

| Key | Default | Clamped Range | Visual Effect |
|---|---|---|---|
| `fluidEnabled` | `true` | `true / false` | Master switch for fluid deformation transitions (when `false`, swaps cleanly in place). |
| `reducedMotion` | `false` | `true / false` | Accessibility mode: removes lateral jelly wobble (`wobbleAmp = 0`), reduces blob/tint intensity, dampens scale amplitude (`45%`). |
| `transitionTicks` | `22` | `4..80` | Total morph duration in 20 Hz game ticks (`22` = `1.1s`). Shorter feels snappier; `26–32` feels heavy/gooey. |
| `swapFraction` | `0.40` | `0.20..0.65` | Normalized peak-blob / hitbox swap instant (`0.40` = tick `9` out of `22`). |
| `springFrequencyHz` | `2.5` | `0.5..8.0` | Natural bounce frequency of the spring (`Hz`). Higher = tighter snappy rubber; lower = slow slime. |
| `dampingRatio` | `0.30` | `0.08..1.50` | Spring damping. `< 0.25` bounces more times during settle; `> 0.65` settles with minimal rebound. |
| `overshoot` | `0.30` | `0.0..0.80` | Upward stretch impulse injected at swap (`0.30` ~ +25–35% overshoot). |
| `squashiness` | `1.0` | `0.0..2.0` | Multiplier on volume-preserving squash & stretch depth (`x/z` scales by `1 / sqrt(scaleY)`). |
| `wobbleAmplitude` | `1.0` | `0.0..2.0` | Lateral traveling wave amplitude and pulse during collapse & settle. |
| `blobness` | `1.0` | `0.0..1.0` | Strength of ellipsoid projection and bottom `groundSag` at peak swap (`0.0` keeps crisp edges; `1.0` hides form swap seamlessly). |
| `tintAmount` | `0.35` | `0.0..1.0` | Peak vertex blend toward `SkinPalette.primary` at `blob = 1.0`. |
| `tessellation` | `4` | `2..6` | Per-quad `NxN` grid subdivision (`4` = `16` sub-quads per model quad). Higher makes rounded silhouettes smoother at slightly higher vertex cost. |
| `maxDeformedPlayers` | `16` | `1..64` | Hard per-frame cap on fully tessellated deformed players (players past cap fall back to LOD volume-preserving scale). |
| `lodDistance` | `32.0` | `8.0..128.0` | Max distance in blocks for full NxN tessellation before switching to lightweight scale-spring LOD. |
| `landingSquash` | `true` | `true / false` | Enables crisp 14-tick rubber squash & rebound on drops exceeding `landingVelocityThreshold`. |
| `slimeLandingNoFallDamage` | `true` | `true / false` | Grants Survival/Adventure fall damage immunity for landing impacts below `shatter.breakFallDistance`. |
| `landingVelocityThreshold` | `0.50` | `0.10..2.0` | Minimum downward speed (`blocks/tick`) required to trigger landing bounce (skips 1-block steps/normal jumps, activates ~2.5+ block drops). |

---

## 4. Recommended Presets

### Default Rubber (Balanced)
- `transitionTicks: 22`, `springFrequencyHz: 2.5`, `dampingRatio: 0.30`, `overshoot: 0.30`, `blobness: 1.0`, `wobbleAmplitude: 1.0`, `tessellation: 4`.

### Snappy Cartoon Morph
- `transitionTicks: 16`, `springFrequencyHz: 3.6`, `dampingRatio: 0.24`, `overshoot: 0.42`, `squashiness: 1.2`, `blobness: 0.90`.

### Heavy Liquid Gel
- `transitionTicks: 30`, `springFrequencyHz: 1.7`, `dampingRatio: 0.22`, `overshoot: 0.25`, `blobness: 1.0`, `wobbleAmplitude: 1.35`, `tintAmount: 0.55`, `tessellation: 5`.

### Accessibility / Competitive Minimal
- `reducedMotion: true`, `wobbleAmplitude: 0.0`, `blobness: 0.65`, `tintAmount: 0.15`, `firstPersonFovPulse: false`, `tessellation: 3`.
