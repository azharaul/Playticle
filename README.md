# Playticle — Adaptive-Skin Fluid Morph Mod

*Shape. Transform. Survive.*

Playticle is a Minecraft Java Edition **26.3** (Java 25, Fabric) morph mod featuring a procedural **adaptive skin palette & texture system**, a real-time geometric **Fluid Morph Engine** (**zero raw OpenGL**, **zero custom core shaders**), built-in animals, generic *"morph into any mob"* support, a floating Boat morph, Skin & Mimic Block morphs, rubber **Jelly Landing** impacts, and the self-contained **Fall & Break (Skin-Colored Shatter)** module.

---

## Core Design Principles

1. **Everything Matches Your Skin**:
   - Every player's resolved skin (`64x64` or upgraded `64x32`, wide `4px` or slim `3px` arms, base + overlay layers) is sampled in perceptual **OKLab** color space via deterministic k-means (`k = 6`).
   - All block/boat/entity textures and transition tinting are derived locally on the client from that player's immutable `SkinPalette`. Nothing pixel-heavy is ever sent over the network.
2. **Fluid / Rubber Morph Transitions (F1, Zero Particles)**:
   - Every change (`human -> form`, `form -> form`, `form -> human`) animates through five deterministic phases driven by a fixed `20 Hz` semi-implicit Euler spring solver (`FluidSpringSolver`) interpolated by partial tick:
     1. **Anticipation** (quick downward squash & widening)
     2. **Collapse** (silhouette smoothly projects toward a wobbling ellipsoid blob + palette tint)
     3. **Swap at Peak Blob** (hitbox swaps cleanly around `40%`; old and new forms crossfade invisibly)
     4. **Expand** (springy rubber overshoot into the target form)
     5. **Jelly Settle** (damped traveling vertical wave settling smoothly to rest)
3. **Server-Authoritative State & Clean Isolation**:
   - Server stores/persists `MorphState` via Fabric data attachments (`MorphAttachments`) and syncs `CustomPacketPayload` packets.
   - Common logic (`src/main`) is cleanly separated from client presentation (`src/client`) for future portability.

---

## Implemented Features

- **F1 — Fluid Morph Engine**: Active-deformation LOD (`maxDeformedPlayers`, `lodDistance`), `reducedMotion` option, zero-allocation reusable quad tessellators (`CapturedQuadBuffer`), and live `/playticle debug fluid` tuning preview.
- **F2 — Boat**: Recolored vanilla oak boat (`ModelLayers.OAK_BOAT`), crisp bow face decal, paddle animation, water bobbing, water-surface buoyancy, boat hitbox (`1.375 x 0.5625`), vanilla-equivalent boat cruising speed on water (`~8.0 m/s`), and optional extra water speed boost toggle.
- **F3 — Animals & LivingEntity Crosshair Morph**:
  - Data-driven built-in animal forms (`cow`, `pig`, `chicken`, `sheep`, `wolf`, `cat`, `fox`, `horse`, `rabbit`) plus generic *"morph into any mob"* support via a **dedicated crosshair keybind (`V`)**: entities/animals do **not** appear in menus and can only be morphed by aiming your crosshair directly at the creature in-world.
  - Generic path drives a client-side dummy `LivingEntity` through `EntityRenderDispatcher` with palette-recolored textures, baked or head-bone face decals (`ModelPart.visit`), runtime crash blacklisting, allow/deny entity tags (`playticle:morph_allow` / `playticle:morph_deny`), and optional footstep/ambient sounds.
- **F4 — Blocks**:
  - **Skin Block**: Procedural `16x16` or `32x32` textured block derived from the player's `SkinPalette` with their face on the front.
  - **Mimic Block**: Disguise as any chosen vanilla block (`/playticle mimic <block>`) or auto-pick the block under/around you (`/playticle mimic nearby`). Optional visual-only **Solidify** snaps rotation to the 90° block grid after standing still (~1s) with a soft placement sound — never places real world blocks.
- **F5 — Rubber Landing Bounce & Shatter Fall & Break (`shatter/`)**:
  - Falls from `~2.5–13` blocks: Restored crisp 14-tick rubber squash & spring rebound (`landingVelocityThreshold: 0.50` so 1-block steps and normal jumps stay clean without exaggerated squashing), with optional Survival fall immunity (`slimeLandingNoFallDamage: true`).
  - Falls from great heights (`crumbleStartFallDistance = 10`, `breakFallDistance = 14`, visual-only / vanilla fall damage): Self-contained `shatter/` module triggers mid-air surface **Crumble** (`1–4` skin-matched voxels/tick) followed on landing by **Disintegrate → Burst → Linger → Gather (swirling return) → Reform**, plus `fatal=true` death-tilt suppression (`onFallDeath: BREAK`), morphed-form shattering, distance LOD, and `ParticleStatus` scaling. See [SHATTER_TUNING.md](SHATTER_TUNING.md) for all parameters.
- **F7 & F8 — Body Wings (Elytra), Controls & UI**:
  - **Body Wings (`playticle:elytra`)**: Stretchable skin-palette wings grown directly from your back/shoulders (`SkinWingsModel` + `SkinWingsLayer`) — deforming cleanly during transitions & slime landings — with full vanilla Elytra flight parity (jump mid-air to glide, firework rocket boost, `0.6x0.6` flight hitbox).
  - Hold `G` (configurable): Adaptive-skin **Radial Menu** featuring structural forms (`Skin Block`, `Body Wings (Elytra)`, `Boat`, `Mimic Nearby`), release over slice to morph, release in center to cancel, click center to unmorph.
  - **`V` (Crosshair Target Keybind)**: Morph into the `LivingEntity` directly under your crosshair (inactive when not aiming at a valid creature).
  - `H`: Instant **Unmorph** back to human.
  - `J`: **Cycle Favorites** (`PlayticleConfig.favorites`).
  - **Form Browser**: Searchable grid across `Forms`, `Favorites`, and `Mimic Block` (with favorite stars and **Mimic Nearby** — entities excluded by design).
  - **In-Game & Mod Menu Config**: Editable Fluid Engine, visual, sound, and gameplay rule toggles (Mod Menu is optional — never required).

---

## Commands & Permissions

| Command | Default Permission | Description |
|---|---|---|
| `/playticle morph <form> [<targets>]` | All (self) / OP 2 (others) | Fluid morph into any form or allowed `LivingEntity` ID |
| `/playticle mimic nearby [<targets>]` | All (self) / OP 2 (others) | Mimic the block beneath or most common block around you |
| `/playticle mimic <block> [<targets>]` | All (self) / OP 2 (others) | Mimic a specific vanilla `BlockState` |
| `/playticle unmorph [<targets>]` | All (self) / OP 2 (others) | Unmorph back to human |
| `/playticle list` | All | List loaded data-driven forms |
| `/playticle reload` | OP 2 | Reload `config/playticle.json` and re-sync forms |
| `/playticle debug palette [player]` | All | Open `PaletteDebugScreen` showing OKLab ramp, regions & generated textures |
| `/playticle debug fluid [from] [to]` / `stop` | All | Live looping fluid transition on you + dummy + HUD telemetry |
| `/playticle debug shatter [player] [fallDistance] [fatal]` | All | Trigger full Shatter Break preview without falling |
| `/playticle debug shatter loop` / `stop` | All | Loop Break every 4s at your feet with live HUD telemetry & hot-reload |
| `/playticle debug crumble` | All | Preview Stage 1 Crumble surface fragments for 5s |

---

## Data-Driven Forms

Add datapack forms under `data/<namespace>/playticle/forms/<name>.json`:

```json
{
  "type": "entity | block_skin | block_mimic | boat | elytra",
  "target": "minecraft:cow",
  "display_name": "Cow",
  "dimensions": { "width": 0.9, "height": 1.4, "eye_height": 1.3 },
  "face": { "mode": "bake | decal | none", "anchor": "head", "uv": [0, 0, 8, 8], "offset": [0, 0, 0] },
  "recolor": "gradient_map",
  "abilities": []
}
```

---

## Building & Testing

```powershell
.\gradlew.bat build --console=plain
```

Run client or server in dev:
```powershell
.\gradlew.bat runClient
.\gradlew.bat runServer
```

---

## Rendering & Mod Compatibility (Sodium / Iris)

- Playticle uses only Minecraft 26.3's standard rendering abstractions (`SubmitNodeCollector`, `RenderTypes.entityCutout`, `entityCutoutZOffset`, `entityTranslucent`, `MovingBlockRenderState`).
- **Zero raw OpenGL calls** (`GL11`/`GlStateManager`) and **zero custom core shaders**, keeping compatibility with Mojang's Vulkan migration path and Iris shader packs.
- **Sodium / Iris Notes**:
  - `RenderTypeTextureExtractor` inspects `RenderType`'s `Sampler0` binding via `RenderSetupAccessor`; if a third-party renderer wraps entity `RenderType`s differently, `EntityMorphRenderer` falls back to `LivingEntityRenderer.getTextureLocation(...)`.
  - Under shader packs with aggressive translucent entity sorting (OIT / deferred packs), the brief 2–3 tick crossfade window at peak blob (`entityTranslucent`) can render translucent overlap differently than vanilla depending on pack settings; disabling fluid transitions (`fluidEnabled: false`) or lowering `blobness` avoids translucent overlap if a pack exhibits sorting artifacts.
- **Mod Menu**: Optional (`clientCompileOnly`); Playticle's Mod Menu config entrypoint is only queried when Mod Menu is installed.

---

## Known Limitations & v2 Roadmap

### Known Limitations
- **Block-Entity-Only Blocks as Mimics**: Blocks whose visuals come purely from custom `BlockEntityRenderer`s (e.g. chests, beds, banners, signs) emit empty static `BlockStateModel` quads during fluid deformation and therefore fall back to a Skin-Block-shaped silhouette during the 22-tick fluid transition before rendering settled or using vanilla fallback.
- **Multipart / Armor-heavy Generic Mobs**: Custom vanilla entities with non-standard `ModelPart` hierarchies outside `"head"` fall back to the highest-scoring body box for `"decal"` face placement, or can be tuned per entity via JSON datapack overrides.
- **Fluid Tessellation Cost**: Enabling high `tessellation` (`5–6`) with many simultaneous deforming entities raises CPU vertex submission; `maxDeformedPlayers` (default `16`) and `lodDistance` (`32.0m`) bound per-frame work automatically.

### v2 Roadmap
- **F6 — Flexible Form (Freeform Polygon / Voxel Sculpting & Elastic Ragdoll)**: Stretchable limb/body capsules or multi-bone spring chains so elongated mobs (snakes, foxes, spiders, axolotls) bend smoothly around terrain corners.
- **NeoForge Multi-Loader Module**: Extract `common` (`com.playticle.skin`, `morph`, `config`, fluid math) vs thin `fabric` / `neoforge` adapters.
- **Per-Player Ability Packs**: Datapack-driven optional gameplay traits (climber spiders, water-breathing dolphins, glide chickens) strictly server-validated and off by default.
