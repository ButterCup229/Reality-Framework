#!/usr/bin/env node
'use strict';

// Isolated sizing experiment, NOT the live protocol or a Minecraft heap benchmark.
// Mirrors BuildingUploadGameTests' 180x45x80 five-card hollow fixture.
// No game, world, server, browser or cache files are read or modified.
const assert = require('node:assert/strict');
const { createHash } = require('node:crypto');
const { deflateRawSync, inflateRawSync } = require('node:zlib');

const SIZE = [180, 45, 80], CARDS = 5, CELLS = 4096;
const MATERIALS = ['minecraft:stone', 'minecraft:white_concrete',
  'minecraft:gray_concrete', 'minecraft:glass', 'minecraft:iron_block'];
const SYNTHETIC = Array.from({ length: 256 }, (_, i) =>
  `fixture:material_${String(i).padStart(3, '0')}[facing=north,waterlogged=false]`);
const STATE_NAMES = [null, 'minecraft:air', ...MATERIALS, ...SYNTHETIC];
const mib = bytes => Number((bytes / 1048576).toFixed(4));

function mix(x, y, z, card) {
  let v = (Math.imul(x + 1, 73856093) ^ Math.imul(y + 1, 19349663)
    ^ Math.imul(z + 1, 83492791) ^ Math.imul(card + 1, 2654435761)) >>> 0;
  v = Math.imul(v ^ (v >>> 16), 0x7feb352d);
  v = Math.imul(v ^ (v >>> 15), 0x846ca68b);
  return (v ^ (v >>> 16)) >>> 0;
}

function sample(mode, x, y, z, card) {
  // Absent cells outside the box MUST differ from explicit air inside it.
  if (x >= SIZE[0] || y >= SIZE[1] || z >= SIZE[2]) return 0;
  const wall = x === 0 || x === 179 || z === 0 || z === 79 || y % 8 === 0
    || y === 44 || (x % 30 === 0 && z % 16 > 2);
  if (mode === 'hollow-five-materials') return wall ? 2 + card : 1;
  if (mode === 'hollow-256-varied-states') return wall ? 7 + mix(x, y, z, card) % 256 : 1;
  // Deliberately dense/high-entropy comparison, not an actual ship or an upper bound.
  return 7 + mix(x, y, z, card) % 256;
}

function encode(source) {
  const palette = [], indexByState = new Map(), indices = Buffer.alloc(CELLS * 2);
  for (let i = 0; i < CELLS; i++) {
    const state = source[i];
    if (!indexByState.has(state)) {
      indexByState.set(state, palette.length);
      palette.push(STATE_NAMES[state]);
    }
    indices.writeUInt16LE(indexByState.get(state), i * 2);
  }
  const names = Buffer.from(JSON.stringify(palette), 'utf8');
  const header = Buffer.alloc(4);
  header.writeUInt32LE(names.length);
  const raw = Buffer.concat([header, names, indices]);
  return { raw, compressed: deflateRawSync(raw, { level: 6 }),
    hash: createHash('sha256').update(raw).digest('hex') };
}

function decode(compressed) {
  const raw = inflateRawSync(compressed, { maxOutputLength: 1024 * 1024 });
  assert.ok(raw.length >= 4 + CELLS * 2);
  const nameBytes = raw.readUInt32LE(0);
  assert.equal(4 + nameBytes + CELLS * 2, raw.length);
  const palette = JSON.parse(raw.toString('utf8', 4, 4 + nameBytes));
  assert.ok(palette.length > 0 && palette.length <= CELLS);
  const states = new Array(CELLS);
  for (let i = 0; i < CELLS; i++) {
    const index = raw.readUInt16LE(4 + nameBytes + i * 2);
    assert.ok(index < palette.length);
    states[i] = palette[index];
  }
  return states;
}

function experiment(mode) {
  const blobs = new Map(), references = [];
  let rawNoDedup = 0, compressedNoDedup = 0, nonAir = 0, explicitAir = 0, absent = 0;
  let oneSource, oneEncoded;
  for (let card = 0; card < CARDS; card++) {
    for (let sx = 0; sx < Math.ceil(SIZE[0] / 16); sx++) {
      for (let sy = 0; sy < Math.ceil(SIZE[1] / 16); sy++) {
        for (let sz = 0; sz < Math.ceil(SIZE[2] / 16); sz++) {
          const source = new Uint16Array(CELLS);
          for (let i = 0; i < CELLS; i++) {
            const state = sample(mode, sx * 16 + (i >>> 8), sy * 16 + ((i >>> 4) & 15),
              sz * 16 + (i & 15), card);
            source[i] = state;
            if (state === 0) absent++;
            else if (state === 1) explicitAir++;
            else nonAir++;
          }
          const encoded = encode(source), decoded = decode(encoded.compressed);
          for (let i = 0; i < CELLS; i++) assert.equal(decoded[i], STATE_NAMES[source[i]]);
          if (!oneSource) { oneSource = source; oneEncoded = encoded; }
          rawNoDedup += encoded.raw.length;
          compressedNoDedup += encoded.compressed.length;
          blobs.set(encoded.hash, encoded);
          references.push([card, sx, sy, sz, encoded.hash]);
        }
      }
    }
  }
  assert.equal(nonAir + explicitAir, SIZE.reduce((a, b) => a * b) * CARDS);
  if (mode === 'hollow-five-materials') assert.equal(nonAir / CARDS, 132568);
  const manifest = Buffer.from(JSON.stringify({ format: 'feasibility-only-v1', size: SIZE,
    cards: CARDS, references }));
  const packedManifest = deflateRawSync(manifest, { level: 6 });
  let uniqueCompressed = 0, uniqueRaw = 0;
  for (const blob of blobs.values()) {
    uniqueCompressed += blob.compressed.length;
    uniqueRaw += blob.raw.length;
  }
  // Cache identity changes for an edit; untouched content keeps its hash.
  const edited = oneSource.slice();
  edited[0] = edited[0] === 1 ? 2 : 1;
  const changed = encode(edited);
  assert.notEqual(changed.hash, oneEncoded.hash);
  assert.equal(encode(oneSource).hash, oneEncoded.hash);
  const changedDecoded = decode(changed.compressed);
  for (let i = 0; i < CELLS; i++) assert.equal(changedDecoded[i], STATE_NAMES[edited[i]]);
  return { mode, cards: CARDS, cellsPerCard: SIZE.reduce((a, b) => a * b),
    nonAirPerCard: nonAir / CARDS, absentPaddedCells: absent,
    sliceReferences: references.length, uniqueSlices: blobs.size,
    decodedUint16ArraysNoSharingMiB: mib(references.length * CELLS * 2),
    decodedUint16ArraysSharedMiB: mib(blobs.size * CELLS * 2),
    serializedUncompressedWithManifestNoSharingMiB: mib(rawNoDedup + manifest.length),
    serializedUncompressedWithManifestSharedMiB: mib(uniqueRaw + manifest.length),
    compressedWithManifestNoSharingMiB: mib(compressedNoDedup + packedManifest.length),
    compressedWithManifestSharedMiB: mib(uniqueCompressed + packedManifest.length),
    singleEditBlobBytes: changed.compressed.length,
    validated: 'all cells round-tripped; explicit air distinct from absence; one edit changes hash' };
}

const scenarios = ['hollow-five-materials', 'hollow-256-varied-states', 'dense-256-varied-states'];
console.log(JSON.stringify({
  scope: 'Synthetic sizing trial ONLY. Not the actual five ship cards, a deployed cache, or a runtime heap/VRAM/timing benchmark.',
  exclusions: ['Minecraft chunk data, meshes, light arrays and renderer', 'Java/JS object overhead and cache bookkeeping',
    'Peak compression/decompression allocations', 'Block-entity contents and private inventories',
    'Actual network framing/encryption and on-disk filesystem allocation'],
  encoding: '16^3 local slices, symbolic local palette, uint16 per padded cell, deflate level 6, content hashes',
  scenarios: scenarios.map(experiment),
}, null, 2));
