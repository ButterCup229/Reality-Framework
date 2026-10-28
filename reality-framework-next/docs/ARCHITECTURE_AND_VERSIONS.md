# Reality Framework — Architecture & Version Specifications

2026-10-29: feature packages and UI feature directories are implemented. See [feature modules and enforced boundaries](feature-modules-20261029.md) for current paths, shared APIs, and verification scope.

## 1. Modular Hierarchy

```text
reality-framework-next/
├─ core/                         # Pure Java: graph, conditions, effects, holders and immutable domain contracts
├─ common/                       # Loader-agnostic compilers, storage, asset validation and script host
├─ script-worker/                # Isolated JavaScript process; no core/common/platform dependency
├─ versions/
│  └─ neoforge-1.21.1/           # NeoForge 1.21.1 platform adapter: Mod entrypoint, registry, lifecycle hooks
├─ compat/neoforge-1.21.1/       # Optional Mod bridges; source/resource/test roots of the platform adapter
├─ build-logic/                  # Architecture checks, development runs and release layout
├─ archive/                      # Retired sources; never compiled or packaged
└─ docs/                         # Project architecture, versions, and specifications
```

## 2. Version Specifications

| Runtime metadata | Authoritative property in gradle.properties | Purpose |
|---|---|---|
| `programVersion` | `program_version` | Semantic program release version |
| `dataVersion` | `data_version` | World persistence schema version |
| `protocolVersion` | `protocol_version` | Client/server network compatibility |
| `resourceFormatVersion` | `resource_format_version` | Asset manifest and format version |
| `mcAdapterVersion` | `mc_adapter_version` | Minecraft platform adapter target |

The five runtime values come from `gradle.properties`; Java metadata and the Mod manifest are generated from it. JarJar verification reads project coordinates and embedded metadata instead of hard-coded nested filenames.

## Authoring and execution boundaries

The sibling `../creator-ui-prototype` is the external editor source. `ui-modules.json` defines the ordered build inputs; `build-ui.cjs` produces the standalone page, and `bundleExternalEditor` embeds the authenticated variant in the Mod. NeoForge `processResources` depends on this chain. Do not edit generated HTML directly.

- Draft model: `project-model.cjs` (version 4, canvas schema 1), `studio-seed.json`, `studio-persistence.js` and `studio-database.js`.
- Browser graph domains: `graph/world.cjs`, `conditions.cjs`, `events.cjs`, `player-rules.cjs`; `canvas-engine.cjs` exposes the shared API. UI/preview remains an authoring aid, not server authority.
- Inventory selection: `graph/player-inventory.cjs`, `ExternalPlayerInventoryCompiler` and `CanvasPlayerInventory` share conditional profile/death-policy semantics; `PlayerInventoryRules` resolves per-player dependencies and `PlayerInventoryBanks` moves the 41 native inventory slots at a safe menu/use boundary. External rule storage format 29 adds inventories while retaining the existing reader for earlier rule catalogs without that field.
- Game compilation: `common.creator.External*Compiler` converts a draft into immutable core programs and checks server-supported semantics before publication.
- Shared preparation: `ExternalDraftNormalizer` owns one private draft copy and the ordered lowering passes used by content, world and player compiler entry points. `ExternalContentPreparation` prepares assets, plans their addresses, validates bindings and compiles a content product for publication/generation/instance editing. It does not authorize or commit. See `unified-authoring-pipeline-20261029.md`.
- Core evaluation: `CanvasEventProgram` owns the validated program; `CanvasEventEvaluator` traverses it without changing holders or invoking guest code.
- Platform: authorized external editor requests enter `ExternalEditorService`; Minecraft actions and lifecycle remain in NeoForge. `CreatorRequest` / `CreatorResult` are process-local operations, not network packets. `RealityPayloadRegistration` owns channel registration; `NeoForgeNetworkHandler` owns dispatch helpers.
- Commands: `RealityServerCommands` composes eight domain trees under the same creator permission gate; each domain owns its handlers.
- JavaScript: `WorkerSession` validates connection generation, ordered request IDs, source hashes and reply identity; `GuestExecutor` owns guest execution. The engine is a private archive, not Minecraft's classpath or JarJar.

Current drafts are deliberately isolated from old drafts. Browser storage uses `reality:studio-v4`; the world draft is `world/reality/data/external-editor-v4-draft.json`. `EditorDocumentFormat` rejects mismatched uploads. Old browser keys and `external-editor-draft.json` are not read, converted or deleted. This is a fresh-project release, not an upgrade guarantee.

Player variable definitions expose `playerVisible` (default true) solely for the in-game player panel and pinned HUD. Values continue to synchronize and drive conditions, effects and rendering. Explicit database/content/rule publication can update this flag without overwriting existing numeric definitions or holder balances; additive instance imports cannot override it. Variable-catalog format 3 persists the flag, and formats 1/2 retain their previous visible behavior when loaded. This is UI visibility, not a data-secrecy boundary. Explicit author-authored player-value display effects are unaffected.

`SafeFileWriter` centralizes complete UTF-8 writes, path checks before directory creation and replacement, unique temporary files, and cleanup. Domain stores keep their schema/revision logic and injected path policies. Ledgers that require strictly atomic commits retain their own stricter implementation.

`check/build` enforce architecture imports/qualified-reference boundaries, source-level editor regressions and JarJar/private-worker layout. Headless browser integration and real-game/renderer acceptance remain separate checks.

Local release deployment follows `PLAYTEST_CLIENT_DEPLOYMENT.md`: the user-designated Deep-Space-Drifter client receives completed releases for manual playtesting; automated/game QA stays in isolated instances and must not modify that live client or its worlds.

Optional Mod dependencies stay outside JarJar. Compatibility sources live in `compat/neoforge-1.21.1` and compile into the platform adapter; this is not a separate Gradle module. Jade request protection is server-side as well as client tooltip filtering. Simple Voice Chat now has policy, range and pitch processing under `compat/voice`; the older coexistence-only description is historical. YSM adapters target independently inspected official NeoForge versions 2.4.1 and 2.6.5 (`2.6.5-neoforge+mc1.21.1`). Original player attachments, model selection and synchronization are not rewritten by observer-local overrides. See the corresponding source and per-change evidence for current support; `INVENTORY_AND_OPTIONAL_COMPAT_20261013.md` records the original integration scope rather than certifying all later features.

## 3. Runtime Directory Boundaries

Data persistence is strictly separated from program files and JAR distributions:

### World Runtime Boundary
```text
<world_dir>/reality/
  ├── data/    (variable states, rules, reality objects)
  ├── assets/  (world-scoped textures, models, audio)
  └── backups/ (snapshots created before migration)
```

### Client Runtime Boundary
```text
<game_dir>/reality/
  ├── assets/ (client-local user assets)
  ├── cache/  (downloaded or generated cache, safe to delete)
  └── logs/   (reality debug and migration logs)
```

### Native player inventory transaction boundary

Inactive inventory profiles are the deliberate exception to custom world JSON storage: they are saved as `ForgeData.reality:inventory_banks` in the same native player save as `Inventory`. The active profile exists only in the actual 41-slot inventory, never as a second withdrawable snapshot. This avoids cross-file half-commit duplication. Back up the whole world/player save, not only `world/reality/data`. Ender chests, cursor/crafting menu slots, experience and third-party accessory inventories are outside this profile domain.

An uncertain foreign death-drop callback retains `uncertainDrops` and sets `ForgeData.reality:inventory_death_hold`. The adapter stops automated replay/switching and keeps the evidence for manual recovery; clearing this hold blindly can duplicate already-emitted items. Missing mod items or invalid saved data also fail closed before installing the destination inventory.
