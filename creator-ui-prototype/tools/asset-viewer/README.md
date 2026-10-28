# Offline asset preview renderer

`viewer.js` uses Three.js 0.180.0 and its GLTFLoader. `npm ci --ignore-scripts` installs the pinned dependencies; `node build.cjs` builds `../../asset-viewer.bundle.js` using esbuild-wasm and copies the Three.js MIT license. Node modules are build inputs, not runtime distribution files. The generated standalone page embeds the bundle and works without a CDN. The Mod page bundler also copies the license into the JAR resources.

From this directory use `node ../../build-ui.cjs` and then `node ../../../../reality-framework-next/tools/bundle-external-editor.cjs` to regenerate both pages. The editor now owns `editor-host-template.html`; building pages uses Node only and retains the existing isolated iframe and save bridge.

`vanilla.js` resolves Minecraft model inheritance, texture references, cuboid faces, UVs, element rotations, static item layers and blockstate variants. `../extract-vanilla.py [client.jar]` extracts the local Minecraft 1.21.1 catalog to `../../vanilla-resources.json`. The catalog is bundled with the page, separate from user draft data. Original resources are Mojang/Microsoft assets, not Three.js assets. Special entity renderers, item animation overrides, generated sprite edge extrusion, connected multipart block rendering and exact biome/dynamic tinting are not reproduced. Animated textures use their first square frame. Blockstate choices affect preview only. The ordinary model view is not a first-person hand pose simulator.

This renderer previews static glTF 2.0/GLB meshes. Animation data is retained but not played. Custom texture override uses the mesh UVs; it does not generate UVs. Draco, Meshopt and KTX2 decoders are not bundled. Normal glTF companion files are embedded on import; external network requests and parent path references are rejected. An unambiguous basename can resolve a companion selected through the normal multi-file chooser.

Browser coverage: `reality-framework-next/tools/assets-browser-smoke.cjs` uses local generated assets and a mock world-draft backend. This does not test Minecraft model rendering or graph publication.
