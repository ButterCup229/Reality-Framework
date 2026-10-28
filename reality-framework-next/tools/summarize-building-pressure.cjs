'use strict';
// Read-only log summary: timing is reported in its measured scope, never converted into WAN latency.
const fs = require('node:fs');
for (const filename of process.argv.slice(2)) {
  const text = fs.readFileSync(filename, 'utf8');
  const metrics = text.split(/\r?\n/).filter(line => /BUILDING_PRESSURE_(METRIC|CACHE|HOST_PASS|GUEST_PASS|FAIL)|SHIP_FIXTURE_(CARD|READY)|MULTIVIEW_(PRESSURE|FIXTURE)|BUILDING_STRESS(_IO|_INITIAL)? /.test(line));
  console.log(JSON.stringify({ filename, complete: /BUILDING_PRESSURE_(HOST|GUEST)_PASS|MULTIVIEW_PRESSURE_PASS/.test(text), metrics }, null, 2));
}
