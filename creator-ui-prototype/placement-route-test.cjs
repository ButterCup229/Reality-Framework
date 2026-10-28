const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const o=(id,kind='item',entry=false)=>({id,name:id,type:'object',kind,entry,props:{appearance:'minecraft:dirt'},values:{},slots:[],groupId:kind==='item'?'held':id});
const f=(id,parent)=>({id,name:id,type:'function',ability:'place',enabled:true,parentId:parent});
const edge=(from,to,port='next')=>({from,to,port});
const root=o('root','item',true),place=f('place','root'),effect={id:'effect',type:'effect',effect:'add',target:'world',ref:'x',value:-1};
let board={nodes:[root,place,effect],edges:[edge('root','place'),edge('place','effect')]};
const read=()=>0;
assert.equal(G.evaluate(board,read,'place').chosen.length,0,'Unconnected placement must not run success effects');
assert.ok(!G.evaluate(board,read,'place').active.includes('place'));
const block=o('block','block');board.nodes.push(block);board.edges.push(edge('place','block'));
assert.ok(G.evaluate(board,read,'place').active.includes('block'));
assert.equal(G.evaluate(board,read,'place').chosen.length,1);
place.routeChoice='removed';assert.equal(G.evaluate(board,read,'place').chosen.length,0,'Stale destination must not emit success');delete place.routeChoice;
const block2=o('block2','block');board.nodes.push(block2);board.edges.push(edge('place','block2'));
assert.equal(G.evaluate(board,read,'place').chosen.length,0,'Ambiguous destinations are not silently selected');
place.routeChoice='block2';assert.ok(G.evaluate(board,read,'place').active.includes('block2'));assert.ok(!G.evaluate(board,read,'place').active.includes('block'));
const state=o('state'),gate={id:'gate',type:'check',priority:10,mode:'all',conditions:[]},alternate=f('alternate','state');
board={nodes:[root,place,state,gate,alternate,block,block2],edges:[edge('root','place'),edge('place','block2'),edge('root','gate'),edge('gate','state','yes'),edge('state','alternate'),edge('alternate','block')]};
place.routeChoice='block2';
const result=G.evaluate(board,read,'place');assert.ok(result.active.includes('block'));assert.ok(!result.active.includes('block2'),'Inactive held stage must not also place its own block');
console.log('PASS placement: missing/stale/ambiguous links do not emit success; active held stage selects its block');

// A selected placement destination must not filter out sibling success effects.
board={nodes:[root,place,block,block2,effect],edges:[edge('root','place'),edge('place','block'),edge('place','block2'),edge('place','effect')]};
place.routeChoice='block2';
assert.equal(G.evaluate(board,read,'place').chosen.length,1,'Choosing destination preserves success outputs');
// The entry and currently resolved block state are different concepts.
const changed=o('changed','block');changed.groupId=block2.id;
const blockGate={id:'blockGate',type:'check',priority:20,mode:'all',conditions:[]};
board.nodes.push(blockGate,changed);board.edges.push(edge('block2','blockGate'),edge('blockGate','changed','yes'));
const changedResult=G.evaluate(board,read,'place');
assert.ok(!changedResult.objects.some(p=>p.node.id==='block2'));
assert.deepEqual(G.placementStarts(board,changedResult).map(n=>n.id),['block2'],'Lock entry even if a different block state wins immediately');
const placedRead=()=>0;placedRead.isRoot=n=>n.id==='block2';
assert.deepEqual(G.evaluate(board,placedRead,'change').objects.map(p=>p.node.id),['changed'],'Placed changes continue from locked block entry only');
console.log('PASS destination selection retains effects; placement entry remains stable across immediate block state changes');

// Exercise the real simulation transaction with two different actor-selected destinations.
(async()=>{
 const vm=require('node:vm'),fs=require('node:fs');
 const b={event:'place',scope:'all',nodes:[place,alternate,block,block2],edges:[edge('place','block2'),edge('alternate','block')]};
 const model={actor:'a',canvas:{}};let feedback='',componentCalls=0;
 const env={model,clone:structuredClone,cBoard:()=>b,cScriptBusy:false,root:{inert:false},snapshot(){},cTriggerTransitions:null,RFGraph:G,
 cScriptEvaluation:async(_,who)=>({who,result:{active:who==='a'?['place','block2']:['alternate','block'],objects:[],chosen:[]}}),
 cSimulateComponents(){componentCalls++;},render(){},persist(){}};
 vm.createContext(env);
 // The real simulation now prepares shared world outputs before placements.
 // Load that production helper rather than stubbing out its conflict checks.
 const world=fs.readFileSync('features/world/canvas-time-world.js','utf8');vm.runInContext(world.slice(world.indexOf('  function cWorldPreviewPlan'),world.indexOf('  function cApplyWorldPreview')),env);
 let source=fs.readFileSync('features/workspace/canvas-project.js','utf8');source=source.slice(source.indexOf('  async function cRunProject'),source.indexOf('  function cStartWire'));vm.runInContext(source,env);
 await vm.runInContext('cRunProject()',env);feedback=vm.runInContext('cLastResult',env);
 assert.match(feedback,/分别模拟/);assert.equal(componentCalls,0);assert.equal(b.placedRootId,undefined);assert.equal(env.root.inert,false);
 console.log('PASS conflicting actor placement rejects before components or effects change');
})().catch(e=>{console.error(e);process.exitCode=1;});
