# Fall & Break Effect (Skin-Colored Shatter) Tuning Guide (`SHATTER_TUNING.md`)

Playticle's `shatter/` module adds a self-contained **Fall & Break Effect**: while falling from high places, pixel-art skin fragments peel from the body (**Crumble**), and upon heavy impact the player's body disintegrates into an adaptive skin-colored voxel cloud that tumbles, bounces, lingers, and optionally swirls back together (**Break → Linger → Gather → Reform**).

All settings live in `config/playticle.json` under the `"shatter"` object, are editable in-game via **Config... → Page 3: Fall & Break (Shatter)**, and hot-reload automatically while debug preview loops are active (or via `/playticle reload`).

---

## 1. Two-Stage Timeline & Defaults

| Phase | Default Window | Visual Behavior |
|---|---|---|
| **Stage 1: Crumble** | `fallDistance > 10.0` blocks while falling | `1–4` surface fragments/tick peel off body part faces, inheriting `~40%` downward velocity + outward drift. Stops immediately upon landing or slowing. |
| **Stage 2.1: Disintegrate** | `T+0` to `T+4` ticks (`0.2s`) | Player / morph model scales ease-in to `0` around body center as the voxel burst spawns in the exact same frame (`no pop`). |
| **Stage 2.2: Burst & Linger** | `T+4` to `T+4 + lingerTicks` (`~20` ticks) | Fragment cloud (small `0.05–0.14` shards + `8%` larger `2x2`-averaged `0.15–0.25` chunks + `1–3` recognizable eye/mouth face bits) tumbles under gravity, bounces off walls/ground, and settles. Player model, armor, held items, cape, shadow, and optional name tag stay hidden. |
| **Stage 2.3: Gather** | `20` ticks (skipped if `fatal` or `!gatherEnabled`) | `gatherFraction` (`85%`) of fragments home toward the player's current chest position with an accelerating ease + perpendicular swirl, despawning within `0.25` blocks. |
| **Stage 2.4: Reform** | `reformTicks` (`8` ticks, skipped if `fatal`) | Player/morph model scales back in with an elastic ease-out-back overshoot and soft amethyst chime. |

**Total non-fatal duration (defaults):** `4 + 20 + 20 + 8 = 52 ticks` (`2.6 s`; lowering `lingerTicks` to `16` gives `2.4 s`).

---

## 2. Live Debug & Tuning Workflow

1. Join a world (`./gradlew.bat runClient`).
2. Run any of these debug commands (available to players with `playticle.command.debug`):
   - `/playticle debug shatter [player] [fallDistance] [fatal]` — Triggers a full Break impact on demand without falling (e.g. `/playticle debug shatter @s 30 true` previews a fatal shatter).
   - `/playticle debug shatter loop` — Repeats a Break burst every `4s` (`80` ticks) at your position, opens an HUD telemetry overlay (**Active Fragments / Budget**, **Current Phase**, **FPS**, **Mode / 3D**), and hot-reloads `config/playticle.json` edits automatically. Stop with `/playticle debug shatter loop stop`.
   - `/playticle debug crumble` — Previews Stage 1 surface Crumble on yourself for `5` seconds (`100` ticks).

---

## 3. Adaptive Sampling & Physics Details

- **Human Layout & UV Mapping (`PlayerSkinSampler`)**: Samples actual opaque pixels from each body part's 64x64 (or upgraded 64x32) UV faces — Head `8x8x8`, Torso `8x12x4`, Legs `4x12x4`, Arms `4x12x4` (or `3x12x4` slim) — with a `50%` overlay chance where enabled in Skin Customization, up to `8` transparent-pixel retries, `±12%` OKLab `L` shading jitter (hue preserved), `2x2` averages for chunks, and `1–3` face pixels.
- **Morphed Layout (`TextureSkinSampler`)**: Uses the active morph form's dimensions for ellipsoid distribution and samples the form's generated texture (`Skin Block`, `Body Wings`, recolored `Boat`/`Mob`) when uploaded, falling back to `SkinPalette.ramp` weighted toward `primary`/`secondary`.
- **Vanilla Settings & Performance Guards**:
  - Manually scales spawn count by Video Settings → **Particles**: `All = 100%`, `Decreased = 50%`, `Minimal = 15%`.
  - **Distance LOD**: beyond `48` blocks spawns `25%`; beyond `96` blocks skips completely.
  - **Global Pool (`maxActiveFragments`)**: oldest-first eviction so burst storms never exceed FPS budgets.

---

## 4. Configuration Reference (`config/playticle.json` → `"shatter"`)

| Key | Default | Clamped Range | Visual / Behavioral Effect |
|---|---|---|---|
| `enabled` | `true` | `true / false` | Master switch for the entire Fall & Break module. |
| `mode` | `"CRUMBLE_AND_BREAK"` | `BREAK_ONLY` \| `CRUMBLE_AND_BREAK` | Whether Stage 1 mid-fall surface Crumble plays before impact Break. |
| `crumbleStartFallDistance` | `10.0` | `2.0 .. 256.0` | Minimum fall distance (blocks) before Stage 1 Crumble peels fragments mid-air. |
| `breakFallDistance` | `14.0` | `crumbleStart .. 256.0` | Minimum landing fall distance (blocks) to trigger Stage 2 Break. Falls below this still use vanilla / slime landing behavior. |
| `onFallDeath` | `"BREAK"` | `BREAK` \| `VANILLA` | `BREAK` shatters the player with `fatal=true` (no Gather/Reform, death tilt suppressed). `VANILLA` skips Break on lethal falls. |
| `breakOnCushions` | `false` | `true / false` | Allows Break when landing on Slime Blocks, Hay Bales, Beds, Honey Blocks, or Powder Snow. Water, cobwebs, and climbables always skip. |
| `baseFragments` | `90` | `8 .. 400` | Base Break fragment count at `intensity = 1.0`. |
| `maxFragmentsPerEvent` | `400` | `16 .. 1200` | Hard per-event fragment cap even at max `2.5x` fall intensity. |
| `maxActiveFragments` | `1500` | `64 .. 8000` | Global active shatter fragment pool cap with oldest-first eviction. |
| `sizeScale` | `1.0` | `0.25 .. 4.0` | Multiplier on small (`0.05–0.14`) and big-chunk (`0.15–0.25`) fragment sizes. |
| `gravity` | `0.04` | `0.0 .. 0.25` | Downward acceleration in blocks/tick². |
| `lifetimeTicks` | `60` | `20 .. 240` | Mean fragment lifetime (`[life - 20, life + 20]`, default `40–80` ticks); fragments shrink to 0 over their final `10` ticks. |
| `lingerTicks` | `20` | `0 .. 120` | Ticks between Disintegrate end and Gather start (hidden cloud hang time). |
| `gatherEnabled` | `true` | `true / false` | Enables the swirling homing phase before Reform (ignored on fatal falls and `reducedMotion`). |
| `gatherFraction` | `0.85` | `0.0 .. 1.0` | Fraction of Break fragments that home back to the player (`15%` settle naturally as debris). |
| `reformTicks` | `8` | `1 .. 40` | Duration of the ease-out-back model Reform animation. |
| `hideNameTag` | `true` | `true / false` | Hides the player's floating name tag during Linger & Gather. |
| `fullbright` | `false` | `true / false` | Renders fragments at full emissive world light (`15/15`) instead of world block/sky light. |
| `sounds` | `true` | `true / false` | Plays layered amethyst/glass/fall impact audio on Break and soft chime on Reform. |
| `reducedMotion` | `false` | `true / false` | Disables Stage 1 Crumble and Gather swirl, cuts Break count/speed (`50%`/`55%`), and uses billboard mode. |
| `cooldownTicks` | `60` | `0 .. 600` | Server-enforced per-player cooldown between natural Break impacts (`60` = `3 s`). |
| `visualOnly` | `true` | `true / false` | Leaves vanilla fall damage, hitbox, and movement unmodified (logs a one-time warning if `false`; extra damage hooks are intentionally left unimplemented). |
| `cube3D` | `true` | `true / false` | Renders directional-shaded 3D voxel cubes (max 3 front-facing quads/particle via `QuadParticleRenderState`); set `false` for 1-quad card-flip billboards. |

---

## 5. Sodium & Iris Notes

- `ShatterFragmentParticle` uses only Minecraft 26.3's `SingleQuadParticle`, `QuadParticleRenderState`, `SingleQuadParticle.Layer.OPAQUE`, and `RenderPipelines.OPAQUE_PARTICLE` with a stitched atlas sprite (`assets/playticle/textures/particle/shatter_fragment.png`) — **zero raw OpenGL** and **zero custom core shaders**.
- Under Iris shader packs or Sodium entity/particle optimizations, disabling `cube3D` switches fragments to standard 1-quad camera billboards (`|cos(flip)|` width squash) while preserving color, physics, Gather homing, and lightmap sampling.
