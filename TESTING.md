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

Run all automated suites:
```powershell
.\gradlew.bat build --console=plain
```

Static invariants verified:
- Zero particle spawn imports/calls anywhere in `src/` (`submitQuadParticleGroup` is only a required empty interface stub).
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

### 2.4 Animals, Generic Mobs & Face Decals (`M4`)
- Test built-in animals (`cow`, `pig`, `chicken`, `sheep`, `wolf`, `cat`, `fox`, `horse`, `rabbit`): check proportions, walk/swim legs, face visibility (`bake` / head `decal`), and deformation of both body and face decal during transitions.
- Test generic entity morphs (`/playticle morph minecraft:bee`, `minecraft:axolotl`, `minecraft:villager`, `minecraft:enderman`).
- Verify denied entities (`minecraft:ender_dragon`, `minecraft:wither`, `minecraft:warden`, `minecraft:player`) cannot be morphed.
- Verify optional footsteps (`footstepSounds`) and ambient sounds (`ambientSounds`).

### 2.5 Boat & Mimic Block (`M5`)
- `/playticle morph playticle:boat`: enter water -> verify boat floats near surface without nose-dive swim pose, gentle water bobbing & paddle motion, bow face decal (which also deforms during transitions), and optional `boatWaterSpeedBoost` toggle.
- `/playticle mimic nearby` on stone/grass/stairs -> verify block mimic matches surface/nearby block; `/playticle mimic minecraft:diamond_block` -> check exact block render + transition crossfade; stand still ~1s -> verify visual-only 90° snap solidify + soft placement sound + zero real blocks placed.

### 2.6 Jelly Landing & Real-Time Rules (`M6`)
- Drop `3+` blocks in `F5` as both human and morphed form -> verify single rubber squash & rebound (`landingSquash`) scaled by impact height without network packets.
- Morph between small (`rabbit`) and tall (`horse`) forms -> check smoothed camera eye height (and optional `firstPersonFovPulse: true`).
- Mount and dismount a boat / minecart / horse while morphed -> verify rider remains seated cleanly and never gets pushed off during hitbox swaps.

### 2.7 UI, Favorites & Mod Menu (`M7`)
- Hold `G` -> sweep to slice -> release `G` -> morphs immediately; release in center deadzone -> cancels safely; tap `G` -> click slice or `Browse Forms...`.
- Open Form Browser -> search across `All`, `Built-In`, `Favorites`, `Any Mob`, `Mimic Block`; star/unstar forms; press `J` to cycle favorites; click `Mimic Nearby`.
- Open Config screen (in-game `Config...` button or Mod Menu if installed) -> change parameters and verify `Save & Apply` persists to `config/playticle.json`.
- Verify client boots cleanly with **no** Mod Menu JAR present.
