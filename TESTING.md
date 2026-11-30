# Playticle Testing & Verification Matrix (`TESTING.md`)

Covers automated JUnit verification and manual in-game verification across Milestones M0–M8.

---

## 1. Automated Verification (`./gradlew.bat build --console=plain`)

| Suite | File | What It Verifies |
|---|---|---|
| **Adaptive Skin System** | `src/test/java/com/playticle/skin/SkinPaletteTest.java` | Legacy `64x32` -> `64x64` upgrade; monochrome & all-black skin ramp synthesis; slim (`3px`) vs wide (`4px`) region separation; overlay layer compositing; deterministic OKLab k-means (`k=6`); `SkinPaletteCache` LRU eviction & callback firing; procedural `16x16`/`32x32` block textures & luminance gradient mapping. |
| **Fluid Engine** | `src/test/java/com/playticle/fluid/FluidSpringAndDeformerTest.java` | Fixed-20Hz spring determinism; all 5 phases (Anticipation squash, Collapse blobifying, Swap crossfade sum `~1.0`, Expand overshoot `>1.12`, Settle/Rest at end); `reducedMotion` wobble suppression; volume preservation (`x,z = 1/sqrt(s)`), ground sag `y >= 0`, vertex tinting; F5 Jelly Landing threshold cutoff, normalization clamping (`[0.15, 1.0]`), compression & rebound. |
| **Forms, State & Mimic** | `src/test/java/com/playticle/morph/MorphStateAndFormTest.java` | Data-driven JSON parsing for animals, `boat`, and `mimic_block`; `MorphState` swap tick offset timing; `MimicBlockHelper.snapYawToGrid` 90° quadrant snapping (`[-180, 180)`); `MorphUiHelper.FavoriteSpec` encode/parse; `PlayticleConfig.clamp()` bounds. |
| **Hardening & Stress** | `src/test/java/com/playticle/hardening/PlayticleHardeningTest.java` | Simulated two-client skewed-clock synchronization (`serverTick` alignment yields bit-identical `FluidFrame`s); 500x morph/unmorph + 500 skin cache cycles + eviction count (`436` evicted on `cap=64`) + bounded `CapturedQuadBuffer` reuse; 10 concurrent fluid-deforming players across 88 sub-frames (`NxN = 4`) staying well within interactive CPU frame budgets. |
| **Fall & Break (Shatter)** | `src/test/java/com/playticle/shatter/ShatterGeneratorTest.java` | Seed determinism; fall-intensity count scaling & `maxFragmentsPerEvent` cap; exact body-part UV sampling (slim `3px` & classic `4px`, overlay 50%, zero transparent pixels); OKLab `±12%` lightness jitter & hue invariance; burst velocity bounds; black/monochrome/legacy `64x32`/morphed skins; Stage 1 Crumble surface/velocity inheritance; 200x pooled reuse leak check + `ShatterConfig.clamp()`. |

Run all automated suites:
```powershell
.\gradlew.bat build --console=plain
```

Static invariants verified:
- Zero particle calls outside the self-contained `shatter/` module.
- Zero raw OpenGL calls (`GL11`/`GlStateManager`) and zero custom core shaders.

---

## 2. Manual & In-Game Test Scenarios (Sections 9 & 10)

### 2.1 Adaptive Skin System (`M1`)
- Run `/playticle debug palette` with:
  - Standard colorful skin -> verify 6-stop OKLab dark-to-light ramp, primary/secondary/accent/outline/highlight swatches, region averages, crisp 8x8 & 16x16 face, Skin Block faces (`16x16` and toggled `32x32`), and gradient-mapped cow preview.
  - All-black or monochrome skin -> verify readable synthetic ramp steps instead of collapsed pure-black output.
  - Classic `4px` vs Slim `3px` skin & toggled skin layers (hat/jacket/sleeves/pants) -> verify hash changes and textures regenerate without leaks.
  - Fallback check: verify UUIDs whose skin fails/lags resolve default skin cleanly, then update once texture arrives.

### 2.2 Server State, Sync & Skin Block (`M2`)
- Run `/playticle morph playticle:skin_block` -> verify third-person 1x1x1 skin-themed block with front face, darkened borders, and matching `1.0 x 1.0` hitbox (squeeze cleanly into 1-block gaps).
- Relog with `persistOnRelog: true` -> verify player remains Skin Block in settled pose (zero stuck transition).
- Test unmorph in 1-high tunnel -> verify fit check cleanly blocks unmorphing into ceiling (`Not enough space to unmorph here`), and `fitFailureMode: "nudge"` slides cleanly out when near an opening.

### 2.3 Fluid Morph Transitions (`M3`)
- Run `/playticle debug fluid` -> confirm smooth Anticipation squash -> wobble + ellipsoid blob + palette tint -> invisible peak swap -> spring overshoot -> damped settle, both on you and the dummy.
- Edit `config/playticle.json` (e.g. `overshoot`, `blobness`, `reducedMotion`) while active and verify live reload & telemetry HUD match.

### 2.4 Animals, Generic Mobs & Crosshair Morph (`M4` + Crosshair Rule)
- Aim crosshair directly at a cow (`[V] Morph: Cow` HUD indicator appears below crosshair) and press **`V`**: confirm cow renders cleanly with baked/decal skin-toned appearance, adult proportions, and walk/idle animation. Press **`V`** while looking at empty air/blocks -> confirm keybind stays inactive and does not morph.
- Aim at any other mob (`pig`, `sheep`, `horse`, `allay`, `zombie`, `bee`, etc.) -> verify generic entity rendering works cleanly without dummy entity ID crashes.
- Confirm menus (`G` Radial Menu & Form Browser) show **only** `Skin Block`, `Body Wings (Elytra)`, `Boat`, and `Mimic Block` — no animals/mobs appear in menus.
- Verify denied entities (`minecraft:ender_dragon`, `minecraft:wither`, `minecraft:warden`, `minecraft:player`) cannot be morphed.

### 2.5 Boat, Body Wings (Elytra) & Mimic Block (`M5` + Wings)
- `/playticle morph playticle:boat`: enter water -> verify boat floats near surface without nose-dive swim pose, moves at vanilla boat speed (`~8 m/s`), paddles animate, bow face decal shows, and `boatWaterSpeedBoost` adds extra speed if enabled.
- Select **Body Wings (Elytra)** from `G` menu -> confirm stretched skin wings emerge fluidly from shoulders, jump mid-air + press Space to glide cleanly, boost with Firework Rockets, test crouching/1-high gap fit while gliding, and verify no chestplate Elytra item is needed.
- `/playticle mimic nearby` or pick blocks from the Form Browser `Mimic Block` tab -> verify block match, 90° grid-snap solidify after ~1s, and zero real blocks placed.

### 2.6 Slime Landing & Fall & Break (Shatter, `S0–S6`)
- Drop `3–13` blocks in **Survival mode** as human or morphed -> verify crisp `14`-tick rubber bounce (while stepping off `1`-block ledges or normal jumping does not trigger an exaggerated squash), plus `slimeLandingNoFallDamage: true` fall immunity.
- Run `/playticle debug crumble` -> verify 5s Stage 1 surface fragments match your body parts & skin palette.
- Run `/playticle debug shatter` and `/playticle debug shatter loop` -> verify third-person ease-in Disintegrate (T+0..4), complete hide of model + armor + held items + cape + shadow + name tag, tumbling 3D voxel burst + big `2x2` chunks + face bits, Linger, swirling Gather homing, and ease-out-back Reform with amethyst chime + live HUD telemetry (fragments / budget / phase / FPS). Notice first-person arms remain visible.
- Drop `20+` blocks onto stone in Survival -> verify Stage 1 Crumble mid-air after 10 blocks, Stage 2 Break on impact (both faller and remote clients in sync), and vanilla fall damage; drop from `30+` blocks for fatal fall (`fatal=true`) -> verify Break plays without Gather/Reform and vanilla 90° death tilt is suppressed until respawn.
- Morph into `cow`, `boat`, or `skin_block` and trigger `/playticle debug shatter` or fall `15+` blocks -> verify morph-matched fragment volume & colors.
- Edit `config/playticle.json` (`shatter.*`), change **Options → Video Settings → Particles** (`All`/`Decreased`/`Minimal`), switch dimension, toggle skin layers / change skin, relog -> confirm clean hot-reload and zero crashes/leaks.
- Morph between small (`rabbit`) and tall (`horse`) forms -> check smoothed camera eye height.
- Mount/dismount a boat/minecart/horse while morphed cleanly.

### 2.7 UI, Favorites & Mod Menu (`M7`)
- Hold `G` -> sweep to `Skin Block`, `Body Wings (Elytra)`, `Boat`, or `Mimic Nearby` -> release `G` -> morphs immediately; release in center deadzone -> cancels safely.
- Open Form Browser -> search across `Forms`, `Favorites`, `Mimic Block`; star/unstar non-entity forms; press `J` to cycle favorites.
- Open Config screen (`Config...` or Mod Menu if installed) -> verify `Slime No Fall Dmg` and fluid parameters save cleanly to `config/playticle.json`.
