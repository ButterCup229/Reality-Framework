const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const P=require('./features/workspace/project-model.cjs'),G=require('./features/workspace/canvas-engine.cjs'),seed=require('./studio-seed.json');
assert.equal(P.VERSION,4);assert.equal(P.CANVAS_SCHEMA,1);
const fresh=P.seed(seed);assert.notEqual(fresh,seed);assert.deepEqual(fresh,seed);
for(const b of fresh.canvas.boards)assert.equal(G.validate(b,fresh.variables),true);
const empty={...fresh,objects:[],canvas:P.canvas()};P.requireCurrent(empty);assert.equal(empty.canvas.boardId,null);
for(const edit of [p=>delete p.version,p=>p.version=3,p=>p.version='4',p=>p.canvas.schemaVersion=0,p=>delete p.canvas]){
  const old=structuredClone(fresh);edit(old);const before=JSON.stringify(old);
  assert.throws(()=>P.requireCurrent(old),/不自动转换或覆盖/);assert.equal(JSON.stringify(old),before);
}
assert.deepEqual(['player','world','item','block','entity'].map(d=>P.source(d,'target')),['target','world','self','self','self']);
// Only the retired object-subcard switch is normalized. Runtime activation and
// effect actions keep their authored values, and normalizing twice is stable.
const mounted=structuredClone(fresh);
mounted.canvas=P.canvas([{id:'switches',enabled:false,nodes:[
  {id:'food',type:'function',ability:'eat',enabled:false,params:{food:6}},
  {id:'clear',type:'effect',effect:'status',enabled:false},
  {id:'script',type:'script',enabled:false}
],edges:[]}]);
P.normalizeObjectSubcards(mounted);
assert.equal(mounted.canvas.boards[0].nodes[0].enabled,true);
assert.deepEqual(mounted.canvas.boards[0].nodes[0].params,{food:6});
assert.equal(mounted.canvas.boards[0].nodes[1].enabled,false);
assert.equal(mounted.canvas.boards[0].nodes[2].enabled,false);
assert.equal(mounted.canvas.boards[0].enabled,false);
const normalized=structuredClone(mounted);
assert.equal(P.normalizeObjectSubcards(mounted),mounted);
assert.deepEqual(mounted,normalized);
const obsolete={...mounted,version:3},unchanged=structuredClone(obsolete);
assert.throws(()=>P.normalizeObjectSubcards(obsolete),/不自动转换或覆盖/);
assert.deepEqual(obsolete,unchanged);
// Rejected remote drafts must leave the current model intact and block accidental overwrite.
const context={root:{addEventListener(){}},window:{addEventListener(){}},RFProject:P,model:fresh,clone:structuredClone,domains:{player:1,world:1,item:1,block:1,entity:1},kinds:{item:1,block:1,entity:1},
  cValidateAssets(){},validateCanvas(){},safeSelection(){},design:{},loadBlocked:false,cMigrationError:null};
context.RFVariableBounds=require('./features/variables/variable-bounds.cjs');context.RFBuildingModel=require('./features/building/building-model.cjs');vm.createContext(context);vm.runInContext(fs.readFileSync(__dirname+'/features/workspace/studio-persistence.js','utf8'),context);
const old={...fresh,version:3};assert.equal(context.restore({privateContent:{studio:old}}),false);
assert.equal(context.model,fresh);assert.equal(context.loadBlocked,true);
assert.equal(context.restore({privateContent:{studio:fresh}}),true);assert.equal(context.loadBlocked,false);
// Visibility is an authoring/display flag, not deletion of a variable or its simulation value.
const hidden=structuredClone(fresh),playerVariable=hidden.variables.find(v=>v.domain==='player');
playerVariable.playerVisible=false;const valueBefore=hidden.values[playerVariable.id];
assert.equal(context.restore({privateContent:{studio:hidden}}),true);
assert.equal(context.model.variables.find(v=>v.id===playerVariable.id).playerVisible,false);
assert.equal(context.model.values[playerVariable.id],valueBefore);
for(const invalid of ['false',0,null]){
  const malformed=structuredClone(hidden);malformed.variables.find(v=>v.id===playerVariable.id).playerVisible=invalid;
  const previous=context.model;assert.equal(context.restore({privateContent:{studio:malformed}}),false);assert.equal(context.model,previous);
}
assert.equal(context.restore({privateContent:{studio:fresh}}),true);
const host=fs.readFileSync(__dirname+'/editor-host-template.html','utf8');assert.ok(host.includes('reality:studio-v4:'));
assert.ok(!host.includes('storage.clear('),'current editor does not clear historical drafts');
const java=fs.readFileSync(__dirname+'/../reality-framework-next/common/src/main/java/com/reality/common/creator/editor/EditorDocumentFormat.java','utf8');
assert.ok(java.includes(`VERSION = ${P.VERSION};`));assert.ok(java.includes(`CANVAS_SCHEMA = ${P.CANVAS_SCHEMA};`));
console.log('PASS current document: seed graphs, independent clone, empty library, strict version, no migrations/overwrites and Java contract');
