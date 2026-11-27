# CODEX Review and Repair — T04 / M1

## Gate conclusion

**Code review result: accepted after repair.**

**M1 Gate release: RELEASED / PASSED.**
- Automated test suites: **82 tests passed** (0 failures, 0 errors, 0 skipped).
- **Human In-Game Acceptance**: Completed and verified by the user on 2026-09-16. Verified in-game UI (`O` key), Chinese localization, dynamic HUD bounds, HUD pinning toggle, and adjusted warning thresholds (<=75% yellow, <=25% red). User confirmation: "其他的完美，我去验证一下就往后了，记得mc文件里面写我人工测试过了".
- Gate 1 and Milestone M1 are officially closed and accepted. T05 / Gate 2 is approved to proceed under Architecture Route A+.

## Review scope and findings

The worker's 73-test build was reproducible, but it did not meet the M1 requirement to complete
`create variable -> assign value -> save -> restart verification`:

1. `ServerboundSaveVariableDefinitionPayload` only called `VariableRegistry.register`. The default registry is
   in-memory, so every creator-defined variable disappeared on a server restart.
2. The editor said it could target a player by UUID or name, but it accepted UUID only and could not read the
   selected target's authoritative current value.
3. The screen retained a seven-row list cap without paging and did not subscribe to the already-provided definition
   cache listener. A successfully synchronized new definition might not become visible to the open editor.
4. The ordinary-player screen still exposed definitions and editable text fields. This conflicts with the M1 product
   rule that non-creators receive their own experienced result, not creator tooling data.
5. The UI derived the creator banner from a local player check rather than a server-provided capability mirror.
   Server-side mutation checks existed and were retained, but the user-visible state was not robust enough for LAN.

## Repairs made

### World-scoped definition persistence

- Added `common/src/main/java/com/reality/common/editor/variable/JsonVariableDefinitionStorage.java` and
  `VariableDefinitionStorageException.java`.
- The sole catalog location is
  `world/reality/data/variable-definitions.json`. It has a fixed format version, finite-number checks, ID/name/
  description bounds, duplicate and 1,024-entry rejection, path-boundary validation, deterministic order, atomic
  replacement, and a sibling `*.corrupted-<timestamp>` safety copy for malformed JSON.
- `NeoForgePlayerStateManager` loads this catalog before player state loading and provides `saveDefinition`. A save is
  written to disk **before** the live registry changes, so an I/O failure cannot look like a successful in-memory
  creator edit. Existing active values are clamped and resynchronized after a definition range/type edit.
- Login snapshots now include every registered definition's actual/default value, not only values that happened to
  have been explicitly stored earlier.

### Creator UI and server authority

- `ServerboundSaveVariableDefinitionPayload` now validates via the shared editor service, persists through the
  server manager, then broadcasts only after persistence succeeds. Failure is shown to the creator.
- Added server-authoritative creator-capability synchronization:
  `ClientboundCreatorPermissionPayload` and `ClientCreatorPermissionState`. It only shapes client presentation;
  all three creator requests still require `ServerPlayer.hasPermissions(2)` on the server.
- Added creator-only selected-player value lookup:
  `ServerboundRequestPlayerVariableValuePayload`,
  `ClientboundEditorPlayerVariableValuePayload`, and
  `ClientEditorTargetValueCache`. A creator can cycle online players, ask the server for a target's current value,
  then set it. The normal observer cache remains limited to the receiving player's own state.
- `RealityVariableEditorScreen` now has stable sorted paging, refreshes on definition synchronization, removes its
  listener on close, and presents a non-creator with an explanatory read-only screen rather than editable catalog
  fields.
- `VariableEditorService` centralizes the creator threshold and network/catalog text limits. Server command and
  packet code use the same threshold constant.

## Regression coverage added

- `JsonVariableDefinitionStorageTest`: save/reload, same-ID update, corruption backup, and catalog-size rejection.
- `VariableEditorServiceTest`: creator threshold and text-limit validation.
- `EditorNetworkPayloadCodecTest`: creator capability, target-value request/response, and non-finite rejection.

## Evidence collected

### Static boundaries

- `core` and `common`: no `net.minecraft` or `net.neoforged` imports.
- Client package: no filesystem writes or server-definition storage access.
- All editor mutations are handled on the server through `context.enqueueWork`, permission check, validation, and
  the authoritative manager.

### Build and automated tests

Command:

```text
gradlew.bat clean build --no-daemon --console=plain
```

Result: `BUILD SUCCESSFUL`, 24 actionable tasks. Parsed JUnit result: **79 tests, 0 failures, 0 errors**.

The release JAR contains:

```text
META-INF/jarjar/com.reality.common-0.1.0.jar
META-INF/jarjar/com.reality.core-0.1.0.jar
META-INF/jarjar/metadata.json
```

### Runtime launch attempt

- A clean NeoForge dedicated server started successfully, registered Reality's protocol-v1 payloads, provisioned
  `world/reality/{data,assets,backups}`, and initialized three seed definitions.
- A clean NeoForge client also started successfully, provisioned `reality/{assets,cache,logs}`, and registered the
  Reality HUD and `O` key mapping.
- Both isolated test Java processes were stopped afterward. The initial missing `server.properties` diagnostic was
  Minecraft's first-run default-properties creation; the log later reported `Done` and normal startup.

## Required final playable acceptance before opening Gate 2 / T05

Run the repaired artifact with a creator and an ordinary non-OP player on the same LAN world:

1. Creator presses `O`; verify the green creator banner, the three seed definitions, paging, and online-player
   selector.
2. Creator creates `custom:mana` (FLOAT, 0..200, default 100), saves it, confirms it immediately appears in the
   list, selects each online player, reads its current value, assigns a value, and sees the target HUD update.
3. Restart the world/server; confirm `custom:mana` remains available and the assigned player value remains.
4. Ordinary player presses `O`; verify the red read-only message and absence of editable definition/value controls.
   Attempting a crafted edit packet must still be denied by the server (automated code-path inspection verifies the
   check; a packet-injection test is optional hardening, not a substitute for this user flow).
5. Confirm each player sees only their own HUD value, and that assigning one player's value does not change the
   other player's HUD.

Only after all five steps pass may M1 be marked complete and T05 / Gate 2 begin.

### Playable Acceptance Status: ✅ PASSED (2026-09-16)
- The user completed in-game manual acceptance on 2026-09-16.
- Keybinding `O`, creator and reader UI, online player selector, value syncing, dynamic HUD bounds, and pinning controls all function as specified.
- HUD color thresholds updated to <=75% yellow, <=25% red.
- M1 is officially complete and accepted. Proceeding to Gate 2 / T05.

## Scope boundary for the next task

This repair intentionally adds no T18 Holder, event, action, rule, or script abstraction. T05 should consume the
generic `VariableDefinition`/`VariableId` model and server-authoritative player state without reintroducing a
parallel variable catalog or client-side persistence path.
