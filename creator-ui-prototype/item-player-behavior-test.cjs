const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const G=require('./features/workspace/canvas-engine.cjs');
const board=JSON.parse(fs.readFileSync(path.join(__dirname,'../reality-framework-next/common/src/test/resources/creator/item-eat-behavior.json'),'utf8'));
const before=structuredClone(board),behavior=board.nodes.find(n=>n.effect==='behavior');
assert.equal(behavior.enabled,false,'real draft has a stale disabled field');
assert.equal(G.playerBehaviorApplies(board),false,'physical meal must not select the player-rule compiler');
assert.equal(G.playerDisplayApplies(board),false);
G.validate(board,[]);
const read=Object.assign(()=>0,{resolveTarget:role=>role==='actor'?'player:eater':role});
const simulated={...board,enabled:true};
const result=G.evaluate(simulated,read,'eat');
assert.equal(result.error,undefined);
assert.ok(result.chosen.some(p=>p.node.id===behavior.id),'food completion reaches timed behavior alongside health and speed');
assert.ok(!G.evaluate(simulated,read,'use').chosen.some(p=>p.node.id===behavior.id),'starting use is not completion');
assert.deepEqual(board,before);
for(const mode of ['condition','bad']){const b=structuredClone(board);b.nodes.find(n=>n.effect==='behavior').behaviorMode=mode;assert.throws(()=>G.validate(b,[]));}
console.log('PASS actual two-meal board: item routing, food completion, no false enabled gate, unchanged draft, strict behavior mode');

for(const kind of ['inventory','glow','appearance','screen','voice']){
  const b=structuredClone(board),n=b.nodes.find(n=>n.id===behavior.id);
  Object.assign(n,{effect:kind,inventoryProfile:'qa:event',color:'#ff2233',skinSource:'fixed_player',skinPlayer:'Alice',displayTicks:40,screenMode:'timed',screenType:'vignette',voiceMode:'timed',voiceSend:'deny'});
  assert.equal(G.playerDisplayApplies(b),false);assert.equal(G.playerBehaviorApplies(b),false);
  G.validate(b,[]);const result=G.evaluate({...b,enabled:true},read,'eat');assert.equal(result.error,undefined);assert.ok(result.chosen.some(p=>p.node.id===n.id),kind+' reached');
}
console.log('PASS item player inventory/display/screen/voice routing and food completion');
