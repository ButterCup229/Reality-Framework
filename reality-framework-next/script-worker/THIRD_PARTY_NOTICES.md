# Reality JavaScript worker third-party notices

The worker distribution preserves each original dependency JAR unchanged, including its embedded licenses and notices. Copies of embedded notices and original POMs are also included under `licenses/`.

Pinned versions and every artifact's SHA-256 and public Maven Central source are recorded in `dependencies.lock.json`; verify these before building. The host-side JNA artifact is not on the guest worker classpath.

- GraalJS Community, Polyglot, Truffle and related SDK libraries: 24.1.2. Individual POMs describe UPL-1.0 and, where applicable, MIT notices. Consult the preserved original notices rather than treating every transitive dependency as one license.
- Graal shadowed ICU4J: 24.1.2, Unicode/ICU terms; original notices are preserved.
- Gson: 2.10.1, Apache License 2.0.
- Host native bridge JNA: 5.14.0, offered under Apache License 2.0 or LGPL-2.1-or-later. Minecraft 1.21.1 supplies this exact version; common compiles against it without bundling a second JNA. Standalone service hosts must supply JNA 5.14.0. This project elects Apache-2.0 for its use; preserve the original notices in host distribution packaging too.

This file is a distribution inventory, not a replacement for the original licenses and not a claim that a security audit has been completed. No Minecraft, NeoForge, Node.js, or common/core game code is included in the helper classpath.
