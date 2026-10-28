const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),G=require('./features/workspace/canvas-engine.cjs');
let sequence=0;
const node=(id,type,fields={})=>({id,type,name:id,x:0,y:0,...fields});
const root=node('root','object',{kind:'item',props:{appearance:'minecraft:apple'},slots:[]});
const trigger=(id,event='eat')=>node(id,'trigger',{event});
const output=id=>node(id,'effect',{effect:'add',target:'self',ref:'energy',value:1,text:'',enabled:true,color:'#ffffff'});
const edge=(from,to,port='next')=>({id:'edge-'+ ++sequence,from,to,port});
const board=(nodes,edges)=>({id:'chain',name:'chain',camera:{x:0,y:0,zoom:1},event:'eat',nodes:[root,...nodes],edges});
const defs=[{id:'energy',domain:'item'}];
const direct=board([trigger('first'),trigger('second'),output('out')],[edge('root','first'),edge('first','second'),edge('second','out')]);
for(const secondEvent of ['eat','attack']){
  const b=structuredClone(direct);b.nodes[2].event=secondEvent;
  assert.equal(G.validate(b,defs),true,'consecutive gates remain saveable');
  assert.deepEqual(G.triggerChainIssues(b),[]);
  const read=()=>10;read.acceptTriggerEvent=()=>true;
  const before=JSON.stringify(b),result=G.evaluate(b,read,'eat');
  assert.equal(result.error,undefined);assert.deepEqual(result.chosen,[],'one input cannot pass two gates');assert.equal(JSON.stringify(b),before);
  assert.ok(!G.conflicts(b).some(i=>i.code==='trigger-chain'));
}
// Intermediate conditions, object cards and disabled functions cannot silently flatten waits.
for(const middle of [node('middle','check',{priority:1,mode:'all',conditions:[]}),node('middle','object',{kind:'block',props:{appearance:'minecraft:stone'},slots:[]}),node('middle','function',{ability:'eat',enabled:false})]){
  const b=structuredClone(direct);b.nodes.push(middle);b.edges=b.edges.filter(e=>e.from!=='first');b.edges.push(edge('first','middle'),edge('middle','second',middle.type==='check'?'no':'next'));
  assert.equal(G.triggerChainIssues(b).length,middle.type==='check'?0:1);assert.equal(G.evaluate(b,()=>10).chosen.length,0);
}
const delayed=structuredClone(direct);delayed.nodes[1].events=['eat','attack'];delayed.nodes[1].eventMode='all';delayed.nodes[1].mounts={timer:{enabled:true,mode:'delay',ticks:20,unit:'tick',exit:'continue'}};delayed.triggerRuntime={retained:{due:100,mask:1}};
const saved=JSON.stringify(delayed);assert.equal(G.evaluate(delayed,()=>10,'tick').chosen.length,0);assert.equal(JSON.stringify(delayed),saved);
const parallel=board([trigger('first'),trigger('second'),output('out')],[edge('root','first'),edge('root','second'),edge('first','out'),edge('second','out')]);
assert.deepEqual(G.triggerChainIssues(parallel),[]);assert.equal(G.evaluate(parallel,()=>10,'eat').chosen.length,1,'parallel listeners may share one output');
const combination=board([{...trigger('all'),events:['eat','attack'],eventMode:'all'},output('out')],[edge('root','all'),edge('all','out')]);
const read=()=>10;let state;read.acceptTriggerEvent=(n,event)=>{const step=G.combinationStep(n,event,++sequence,String(sequence),state);state=step.next;return step.fire;};
assert.equal(G.evaluate(combination,read,'eat').chosen.length,0);assert.equal(G.evaluate(combination,read,'attack').chosen.length,1);
const clip=G.copy(direct,['first','second','out']),pasted=G.paste(direct,clip,()=> 'copy-'+ ++sequence,defs);
assert.equal(pasted.nodes.length,3);assert.equal(pasted.edges.length,2);assert.equal(G.triggerChainIssues({...direct,nodes:pasted.nodes,edges:pasted.edges}).length,0);
// Traversal stops at the next trigger and handles graph cycles without expanding all paths.
const long=structuredClone(direct);long.nodes.push(trigger('third'));long.edges.push(edge('second','third'),edge('third','first'));
assert.equal(G.triggerChainIssues(long).length,3);
// Function event outputs cannot silently discard a second timer or daily input window.
for(const mounts of [{window:{enabled:true,startTick:22000,endTick:2000}},...['window','delay','interval'].map(mode=>({timer:{enabled:true,mode,ticks:20,unit:'tick',exit:'cancel',...(mode==='window'?{windowStart:0,windowEnd:12000}:{})}}))]){
  const b=board([node('eat','function',{ability:'eat',enabled:true}),node('guard','check',{priority:1,mode:'all',conditions:[]}),{...trigger('timed'),mounts},output('out')],[edge('root','eat'),edge('eat','guard'),edge('guard','timed','yes'),edge('timed','out')]);
  assert.equal(G.validate(b,defs),true);const saved=JSON.stringify(b);assert.deepEqual(G.triggerChainIssues(b),[]);assert.equal(G.functionOutletContext(b,b.nodes.find(n=>n.id==='timed')).source.id,'eat');assert.equal(JSON.stringify(b),saved);
  for(const m of Object.values(b.nodes.find(n=>n.id==='timed').mounts))m.enabled=false;assert.deepEqual(G.triggerChainIssues(b),[],'disabled time parameters stay stored without executing or blocking the ordinary path');
}
const placement=board([node('place','function',{ability:'place',enabled:true}),node('placed','object',{kind:'block',props:{appearance:'minecraft:stone'},slots:[]}),{...trigger('timed','interact'),mounts:{window:{enabled:true,startTick:0,endTick:12000}}},output('out')],[edge('root','place'),edge('place','placed'),edge('placed','timed'),edge('timed','out')]);assert.deepEqual(G.triggerChainIssues(placement),[],'the new placed object is a new event owner, not a clock on the placement function exit');
console.log('PASS trigger-chain engine: one input never crosses two stages, unsupported nested waits retained, parallel listeners, combinations and copy/paste');

(async()=>{
  const b=structuredClone(delayed),dom=new Map(),notices=[];
  b.nodes.push(node('invalid-owner','object',{kind:'block',props:{}}));b.edges.push(edge('first','invalid-owner'));
  const env={RFGraph:G,RFTriggerMounts:require('./features/triggers/trigger-mount-engine.cjs'),model:{view:'canvas',actor:'a',observer:'a',canvas:{boardId:b.id,boards:[b]},variables:defs},
    root:{addEventListener(){}},document:{addEventListener(){}},clone:structuredClone,announce:message=>notices.push(message),
    esc:value=>String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;'),$:id=>{if(!dom.has(id))dom.set(id,{});return dom.get(id);}};
  vm.createContext(env);for(const file of ['features/workspace/canvas-app.js','features/workspace/canvas-project.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,file),'utf8'),env);
  const before=JSON.stringify(env.model);vm.runInContext('cPreview()',env);assert.match(dom.get('c-output').innerHTML,/role="alert"/);assert.match(dom.get('c-output').innerHTML,/不能跨对象类型/);assert.doesNotMatch(dom.get('c-output').innerHTML,/调整检查优先级/);
  await vm.runInContext('cRunProject()',env);assert.equal(JSON.stringify(env.model),before,'run rejects before snapshot, serial or event state changes');assert.match(notices[0],/未执行.*不能跨对象类型/);
  console.log('PASS trigger-chain UI: actionable preview alert and execution entry preserves entire model');
})().catch(error=>{console.error(error);process.exitCode=1;});
