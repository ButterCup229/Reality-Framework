const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
const {harness}=require('./object-periodic-any-test.cjs');
const coordinates={minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0,radius:0};
for(const kind of ['item','block','entity','world','ground']){
  const h=harness(kind==='ground'?'item':kind),t=h.trigger;
  if(kind==='ground')h.board.form='ground';if(kind==='world')h.board.scope='event';
  const physical=['block','entity'].includes(kind),action=physical?'interact':'use_air';
  t.events=kind==='ground'?['enter_range','leave_range','tick']:[action,'enter_range','leave_range','tick'];t.event=t.events[0];t.eventMode='all';
  if(physical)t.players={mode:'user'};
  t.mounts={range:{enabled:true,mode:'events',region:{...coordinates,subject:physical?'target':kind==='ground'?'self':'actor',shape:'dimension',dimension:'minecraft:overworld',origin:'fixed'}}};
  let inside=false;h.read.position=()=>({x:0,y:0,z:0,dimension:inside?'minecraft:overworld':'minecraft:the_nether'});
  assert.equal(G.periodicCombinationError(h.board),null,kind);
  if(kind!=='ground')assert.equal(h.run(action,1).count,0,kind);
  assert.equal(h.run('enter_range',2).count,0,'wrong side cannot represent a crossing');
  inside=true;assert.equal(h.run('enter_range',3).count,0,kind);inside=false;assert.equal(h.run('leave_range',4).count,0,kind);
  assert.equal(h.run('tick',20).count,1,kind+' automatic clock is not blocked by having left the event range');
  assert.equal(h.run('tick',20).count,0,'no replay');
}
const mounts={range:{enabled:true,mode:'events',region:{...coordinates,subject:'self',shape:'dimension',origin:'fixed',dimension:'minecraft:overworld'}},timer:{enabled:true,mode:'delay',ticks:3,unit:'tick',exit:'cancel'}};
const accepted=M.step(mounts,{event:'leave_range',baseEvent:'leave_range',spatialCombination:true,baseAccepted:true,inside:false,now:4,worldDayTime:0});
assert.equal(accepted.next.due,7);assert.equal(accepted.next.acceptedInside,false);
assert.equal(M.step(mounts,{event:'tick',baseEvent:'leave_range',spatialCombination:true,baseAccepted:false,inside:false,now:7,worldDayTime:0},accepted.next).fire,true);
assert.equal(M.step(mounts,{event:'tick',baseEvent:'leave_range',spatialCombination:true,baseAccepted:false,inside:true,now:6,worldDayTime:0},accepted.next).next.due,undefined);
console.log('RANGE_COMBINATION_PREVIEW_PASS held, ground, physical, global, explicit crossing input, neutral clocks and accepted-side delay cancellation');
