const assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs');
const T=require('./features/content/studio-transfer.cjs'),P=require('./features/workspace/project-model.cjs'),G=require('./features/workspace/canvas-engine.cjs'),seed=require('./studio-seed.json');
const current=structuredClone(seed),original=structuredClone(current);
const exported=T.exportConfig(current),incoming=T.parse(JSON.stringify(exported)),roundtrip=T.plan(current,incoming);
assert.deepEqual(roundtrip.changes,[]);assert.deepEqual(current,original);
assert.equal(incoming.objects.length,seed.objects.length);assert.equal(incoming.canvas.boards.length,seed.canvas.boards.length);
for(const board of roundtrip.next.canvas.boards)G.validate(board,roundtrip.next.variables,roundtrip.next.canvas.boards);
const legacy=structuredClone(exported);delete legacy.objects;delete legacy.rules;delete legacy.playerEffects;
const recovered=T.parse('\uFEFF'+JSON.stringify(legacy));assert.deepEqual(recovered.objects.map(o=>[o.id,o.name,o.kind]),seed.objects.map(o=>[o.id,o.name,o.kind]));
assert.equal(recovered.canvas.boards.find(b=>b.form==='ground').inheritBoardId,seed.canvas.boards.find(b=>b.form==='ground').inheritBoardId);
for(const backup of [{format:'reality-original-studio',studio:current},{format:1,revision:12,state:{privateContent:{studio:current}}}])assert.deepEqual(T.parse(JSON.stringify(backup)),incoming);
const imported=structuredClone(exported);imported.variables[0].name='导入后的理智';imported.variables[0].min=-10;imported.variables[0].max=100;imported.variables[0].playerVisible=false;
imported.canvas.boards[0].name='修改后的物品';imported.canvas.boards[0].triggerRuntime={pending:true};imported.canvas.boards[0].simObjectStages={root:'other'};
imported.canvas.folders=[{id:'import-folder',name:'导入文件夹'}];imported.canvas.folderAssignments={'object:fruit':'import-folder'};
const merged=T.plan(current,T.parse(JSON.stringify(imported)));
assert.ok(merged.changes.some(c=>c.label==='数值定义'));assert.ok(merged.changes.some(c=>c.label==='画板'));
assert.equal(merged.next.variables[0].playerVisible,false);assert.equal(merged.next.variables[0].max,100);
assert.equal(merged.next.canvas.boards[0].triggerRuntime,undefined);assert.equal(merged.next.canvas.boards[0].simObjectStages,undefined);assert.deepEqual(merged.next.values,current.values);assert.equal(merged.next.view,'library');
assert.equal(merged.next.canvas.folderAssignments['object:fruit'],'import-folder');assert.deepEqual(current,original);
const empty={...structuredClone(seed),objects:[],variables:[],rules:[],playerEffects:[],values:{},otherValues:{},canvas:P.canvas()};
const populated=T.plan(empty,incoming).next;assert.equal(populated.objects.length,3);assert.equal(populated.canvas.boards.length,seed.canvas.boards.length);assert.deepEqual(populated.values,{});
const subset=structuredClone(exported);subset.canvas.boards=subset.canvas.boards.filter(b=>b.ownerId==='fruit');subset.objects=subset.objects.filter(o=>o.id==='fruit');
assert.equal(T.plan(current,T.parse(JSON.stringify(subset))).next.canvas.boards.length,current.canvas.boards.length,'merging never removes unrelated content');
for(const transform of [x=>x.canvas.schemaVersion=99,x=>x.variables.push(x.variables[0]),x=>x.assets=[{id:'a'},{id:'a'}],x=>x.objects=[],x=>x.canvas.boards[1].inheritBoardId='missing',x=>x.canvas.folderAssignments={'object:missing':'gone'},x=>x.canvas.boards[0].nodes[0].props.textureAsset='missing',x=>x.canvas.boards[0].nodes[0].id='bad" onclick="bad',x=>x.canvas.boards[0].nodes[0].draftChildren=[{id:'<bad>'}]]){
  const bad=structuredClone(exported);transform(bad);assert.throws(()=>T.parse(JSON.stringify(bad)));
}
for(const text of ['{bad','{}','{"__proto__":{}}','{"n":1e999}',' '.repeat(T.MAX_FILE_BYTES+1)])assert.throws(()=>T.parse(text));
// Arbitrary source text is data; importing does not evaluate JavaScript or rewrite IDs in it.
const code=structuredClone(exported);code.canvas.boards[0].nodes.push({id:'code',type:'script',name:'代码',x:0,y:0,source:'throw Error("never execute");',published:'throw Error("never execute");',enabled:true});
assert.equal(T.parse(JSON.stringify(code)).canvas.boards[0].nodes.at(-1).source,code.canvas.boards[0].nodes.at(-1).source);
const environment={root:{addEventListener(){}},window:{addEventListener(){}},RFProject:P,RFBuildingModel:require('./features/building/building-model.cjs'),RFVariableBounds:require('./features/variables/variable-bounds.cjs'),domains:{player:1,world:1,item:1,block:1,entity:1},kinds:{item:1,block:1,entity:1},cValidateAssets(){},validateCanvas(canvas,defs){for(const b of canvas.boards)G.validate(b,defs,canvas.boards);}};
vm.createContext(environment);vm.runInContext(fs.readFileSync(__dirname+'/features/workspace/studio-persistence.js','utf8'),environment);environment.validate(populated);environment.validate(merged.next);
const building=structuredClone(current),sceneId='9d47ac99-f3e2-4ba2-aeee-1a3a8eb7f1ac';
building.buildingScenes=[{id:sceneId,name:'三套年代',dimension:'minecraft:overworld',box:{min:{x:0,y:64,z:0},max:{x:15,y:70,z:15}},priority:-2147483648,phases:[1000,1200,1300].map((year,i)=>({id:`9d47ac99-f3e2-4ba2-aeee-1a3a8eb7f1a${i}`,name:String(year),priority:i,mode:'all',conditions:[{source:'player',variable:building.variables.find(v=>v.domain==='player').id,op:'==',value:year}]}))}];
building.buildingScenes[0].editor={camera:{x:-45,y:80,zoom:.6},cards:{root:{x:70,y:100,collapsed:false},[building.buildingScenes[0].phases[0].id]:{x:400,y:200,collapsed:true}}};
(building.canvas.folders??=[]).push({id:'architecture',name:'建筑文件夹'});(building.canvas.folderAssignments??={})['building:'+sceneId]='architecture';
const buildings=T.parse(JSON.stringify(T.exportConfig(building)));assert.deepEqual(buildings.buildingScenes,building.buildingScenes);assert.equal(buildings.canvas.folderAssignments['building:'+sceneId],'architecture');environment.validate(T.plan(current,buildings).next);
const withBuildings=T.plan(building,incoming).next;assert.deepEqual(withBuildings.buildingScenes,building.buildingScenes,'unrelated import preserves buildings');
const changedBuilding=structuredClone(buildings);changedBuilding.buildingScenes[0].name='新名称';assert.ok(T.plan(building,changedBuilding).changes.some(c=>c.label==='建筑状态'));
const invalid=structuredClone(T.exportConfig(building));invalid.buildingScenes[0].phases[0].conditions[0].source='world';assert.throws(()=>T.parse(JSON.stringify(invalid)),/建筑条件引用/);
for(const alter of [e=>e.camera.zoom=0,e=>e.camera.x=1e20,e=>e.cards.unknown={x:0,y:0,collapsed:false},e=>e.cards.root.collapsed='yes',e=>e.cards=[],e=>delete e.camera]){
 const bad=structuredClone(T.exportConfig(building));alter(bad.buildingScenes[0].editor);assert.throws(()=>T.parse(JSON.stringify(bad)),/建筑(画板视图格式|卡片位置)无效/);
}
const graph=structuredClone(building),B=require('./features/building/building-model.cjs'),uuid=()=>require('node:crypto').randomUUID();B.upgrade(graph.buildingScenes[0],uuid);const g=graph.buildingScenes[0];
g.empty=true;g.phases[0].box={min:{x:100,y:64,z:100},max:{x:110,y:65,z:110}};g.phases[0].empty=true;
g.pendingCopy={id:uuid(),copies:[{sceneId:g.id,revision:12,from:g.phases[0].id,to:g.phases[1].id}]};
assert.deepEqual(T.parse(JSON.stringify(T.exportConfig(graph))).buildingScenes,graph.buildingScenes,'flow, per-card range, blank semantics and copy guard survive roundtrip');
for(const alter of [s=>s.flow.links.push({id:uuid(),from:s.phases[0].id,to:s.flow.checks[0].id}),s=>s.flow.links.push({id:uuid(),from:s.flow.checks[0].id,to:s.flow.checks[0].id}),s=>s.flow.links[0].to='missing',s=>s.pendingCopy.copies[0].to=uuid(),s=>s.pendingCopy.copies[0].revision=-1,s=>s.phases[0].box.min.x=Infinity]){const bad=structuredClone(graph);alter(bad.buildingScenes[0]);assert.throws(()=>B.validate(bad));}
console.log('STUDIO_TRANSFER_PASS export roundtrip, old canvas ownership, backups, merge conflicts, bounds/visibility, links/folders, bad files, inert code, no source mutation, building graph/ranges/copy guard, merge and references');

const appearanceProject=structuredClone(exported),appearanceBoard=appearanceProject.canvas.boards[0];
appearanceProject.assets=[{id:'unified-mesh',kind:'model'},{id:'unified-skin',kind:'texture'}];
const appearanceCard={id:'unified-look',type:'function',ability:'appearance',parentId:appearanceBoard.nodes[0].id,params:{modelInventory:'unified-mesh',textureInventory:'unified-skin',modelHeld:'$inherit',textureHeld:'',modelGround:'',textureGround:'$inherit'}};
appearanceBoard.nodes.push(appearanceCard);
assert.deepEqual(T.parse(JSON.stringify(appearanceProject)).canvas.boards[0].nodes.at(-1),appearanceCard,'unified slots survive export/import with empty vs inherit');
for(const [field,bad] of [['modelInventory','missing'],['textureInventory','unified-mesh'],['modelHeld','unified-skin'],['textureGround','missing']]){
 const broken=structuredClone(appearanceProject);broken.canvas.boards[0].nodes.at(-1).params[field]=bad;assert.throws(()=>T.parse(JSON.stringify(broken)),/缺少.*素材/,'unified appearance validates slot kind and reference');
}
console.log('STUDIO_TRANSFER_UNIFIED_APPEARANCE_PASS');
