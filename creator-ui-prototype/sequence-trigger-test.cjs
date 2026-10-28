const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
function harness(kind='item',first='eat',last='attack'){
  const root={id:'root',type:'object',kind,props:{appearance:'minecraft:stick'},slots:[]};
  const trigger=(id,event)=>({id,type:'trigger',event,...(kind!=='item'?{players:{mode:'user'}}:{})});
  const output=id=>({id,type:'effect',effect:'add',target:'world',ref:'energy',value:1});
  const guard={id:'guard',type:'check',mode:'all',priority:5,conditions:[{source:'self',ref:'energy',op:'<=',right:'number',value:20}]};
  const b={id:'chain',form:'held',event:first,timerElapsed:0,worldDayTime:0,simulationSerial:0,nodes:[root,trigger('first',first),guard,trigger('last',last),output('out'),output('early')],edges:[['root','first'],['first','guard'],['guard','last','yes'],['last','out'],['first','early']].map(([from,to,port='next'])=>({from,to,port}))};
  let value=10;const read=()=>value;read.acceptTrigger=()=>true;read.position=()=>({x:0,y:0,z:0,dimension:'minecraft:overworld'});
  const env={model:{actor:'a',observer:'a'},cBoard:()=>b,cCurrent:()=>b.nodes[3],cRead:read,RFGraph:G,RFTriggerMounts:M,cTargetPlayer:()=>env.model.actor,document:{addEventListener(){}},clone:structuredClone,esc:String};
  vm.createContext(env);vm.runInContext(fs.readFileSync(__dirname+'/features/triggers/canvas-trigger-mounts.js','utf8'),env);
  return {b,read,env,setValue:v=>value=v,run(event,now,day=0){b.event=event;b.timerElapsed=now;b.worldDayTime=day;b.simulationSerial++;vm.runInContext('cTriggerTransitions=new Map()',env);const r=G.evaluate(b,read,event);assert.equal(r.error,undefined);b.triggerRuntime??={};for(const [k,v]of vm.runInContext('cTriggerTransitions',env))b.triggerRuntime[k]=v;vm.runInContext('cTriggerTransitions=null',env);return r.chosen.map(p=>p.node.id).sort();}};
}
const h=harness();assert.deepEqual(G.triggerChainIssues(h.b),[]);assert.deepEqual(h.run('attack',1),[]);assert.deepEqual(h.run('eat',2),['early']);
h.setValue(50);assert.deepEqual(h.run('attack',3),[],'past eligibility cannot survive a failing live guard');
h.setValue(10);assert.deepEqual(h.run('change',4),[],'changing a value does not manufacture an attack');assert.deepEqual(h.run('attack',5),['out']);assert.deepEqual(h.run('attack',6),[],'completion consumes the ordered sequence');
assert.deepEqual(h.run('eat',7),['early']);const saved=JSON.stringify(h.b);G.evaluate(h.b,h.read,'attack');assert.equal(JSON.stringify(h.b),saved,'preview never saves event progress');
assert.deepEqual(h.run('attack',8),['out']);
const same=harness('item','eat','eat');assert.deepEqual(same.run('eat',1),['early']);assert.deepEqual(same.run('eat',2),['early','out'],'one real event advances just one step');
const early=harness();early.setValue(50);assert.deepEqual(early.run('eat',1),['early']);early.setValue(10);assert.deepEqual(early.run('attack',2),['out'],'future guards are not required for the first step');
for(const kind of ['block','entity']){const p=harness(kind,'interact','interact');assert.deepEqual(p.run('interact',1),['early']);p.env.model.actor='b';assert.deepEqual(p.run('interact',2),['early']);p.env.model.actor='a';p.setValue(50);assert.deepEqual(p.run('interact',3),['early']);p.setValue(10);assert.deepEqual(p.run('interact',4),['early','out'],kind+' progress stays with participant A');}
const delay=harness();delay.b.nodes[3].mounts={timer:{enabled:true,mode:'delay',ticks:3,unit:'tick',exit:'continue'}};
assert.deepEqual(delay.run('eat',1),['early']);assert.deepEqual(delay.run('attack',2),[]);delay.setValue(50);assert.deepEqual(delay.run('tick',5),['out'],'only explicit accepted delay retains its prefix');assert.deepEqual(delay.run('tick',6),[]);
for(const multi of [false,true]){
  const cancel=harness();cancel.b.nodes=cancel.b.nodes.filter(n=>n.id!=='early');cancel.b.edges=cancel.b.edges.filter(e=>e.to!=='early');
  cancel.b.nodes[1].mounts={range:{enabled:true,mode:'inside',region:{subject:'actor',shape:'box',origin:'fixed',dimension:'minecraft:overworld',minX:-2,minY:-2,minZ:-2,maxX:2,maxY:2,maxZ:2,centerX:0,centerY:0,centerZ:0,radius:2}},timer:{enabled:true,mode:'delay',ticks:3,unit:'tick',exit:'cancel'}};
  if(multi)Object.assign(cancel.b.nodes[1],{events:['eat'],eventMode:'all'});
  assert.deepEqual(G.triggerChainIssues(cancel.b),[]);assert.deepEqual(cancel.run('eat',1),[]);
  cancel.read.position=()=>({x:10,y:0,z:0,dimension:'minecraft:overworld'});assert.deepEqual(cancel.run('tick',2),[]);
  cancel.read.position=()=>({x:0,y:0,z:0,dimension:'minecraft:overworld'});assert.deepEqual(cancel.run('attack',5),[],'returning cannot resurrect a cancelled wait');
  assert.deepEqual(cancel.run('eat',6),[]);assert.deepEqual(cancel.run('tick',9),[],'ready is not an attack');assert.deepEqual(cancel.run('attack',10),['out']);
}
const windows=harness();windows.b.nodes[1].mounts={window:{enabled:true,startTick:100,endTick:200}};windows.b.nodes[3].mounts={window:{enabled:true,startTick:300,endTick:400}};
assert.deepEqual(windows.run('eat',1,150),['early']);assert.deepEqual(windows.run('attack',2,150),[]);assert.deepEqual(windows.run('attack',3,350),['out'],'each step checks its own time window, earlier windows are not frozen numerical guards');
const periodic=harness('item','eat','tick');periodic.b.nodes[3].ticks=7;assert.deepEqual(periodic.run('eat',1),['early']);assert.deepEqual(periodic.run('tick',6),[]);assert.deepEqual(periodic.run('tick',7),['out']);assert.deepEqual(periodic.run('tick',14),[]);
const separate=harness('item','tick','tick');separate.b.nodes[1].ticks=5;separate.b.nodes[3].ticks=7;
assert.deepEqual(separate.run('tick',5),['early']);assert.deepEqual(separate.run('tick',6),[]);assert.deepEqual(separate.run('tick',7),['out'],'second clock keeps its own cadence');
assert.deepEqual(separate.run('tick',10),['early']);assert.deepEqual(separate.run('tick',15),['early'],'first source cannot impersonate the second');assert.deepEqual(separate.run('tick',21),['out']);
const regions=harness('item','enter_range','enter_range');regions.b.nodes=regions.b.nodes.filter(n=>n.id!=='early');regions.b.edges=regions.b.edges.filter(e=>e.to!=='early');
for(const n of regions.b.nodes.filter(n=>n.type==='trigger'))n.mounts={range:{enabled:true,mode:'enter',region:{subject:'actor',shape:'box',origin:'fixed',dimension:'minecraft:overworld',minX:n.id==='first'?-2:8,maxX:n.id==='first'?2:12,minY:-2,maxY:2,minZ:-2,maxZ:2,centerX:0,centerY:0,centerZ:0,radius:2}}};
assert.deepEqual(regions.run('enter_range',1),[],'multiple regions require an explicit simulated source');regions.b.simRangeSource='first';assert.deepEqual(regions.run('enter_range',2),[]);assert.deepEqual(regions.run('enter_range',3),[],'entering A cannot complete B');
regions.b.simRangeSource='last';assert.deepEqual(regions.run('enter_range',4),[],'selected source still checks its region');regions.read.position=()=>({x:10,y:0,z:0,dimension:'minecraft:overworld'});assert.deepEqual(regions.run('enter_range',5),['out']);
const nested=harness();Object.assign(nested.b.nodes[1],{events:['eat','use_air'],eventMode:'all'});Object.assign(nested.b.nodes[3],{events:['attack','attack'],eventMode:'ordered',eventWindow:5});
assert.deepEqual(nested.run('use_air',1),[]);assert.deepEqual(nested.run('eat',2),['early']);nested.setValue(50);assert.deepEqual(nested.run('attack',3),[]);nested.setValue(10);assert.deepEqual(nested.run('attack',4),[]);assert.deepEqual(nested.run('attack',11),[]);assert.deepEqual(nested.run('attack',12),['out'],'nested expiry resets this card rather than earlier completed events');assert.deepEqual(nested.run('attack',13),[]);
for(const multi of [false,true]){
  const waiting=harness();waiting.b.nodes[1].mounts={timer:{enabled:true,mode:'delay',ticks:5,unit:'tick',exit:'continue'}};
  if(multi)Object.assign(waiting.b.nodes[1],{events:['eat'],eventMode:'all'});
  assert.deepEqual(waiting.run('eat',1),[]);assert.deepEqual(waiting.run('attack',2),[]);
  assert.deepEqual(waiting.run('tick',6),['early'],'deadline fires only the earlier branch, not a new attack');
  waiting.setValue(50);assert.deepEqual(waiting.run('attack',7),[]);waiting.setValue(10);assert.deepEqual(waiting.run('attack',8),['out']);assert.deepEqual(waiting.run('attack',9),[]);
}
console.log('PASS consecutive triggers: live guards, no stored eligibility, no automatic replay, same-event isolation, current prefix, actor isolation and accepted terminal delay');
const changes=harness('item','change','change');
Object.assign(changes.b.nodes[1],{watchMode:'selected',watches:[{source:'actor',ref:'san'}]});
Object.assign(changes.b.nodes[3],{watchMode:'selected',watches:[{source:'world',ref:'energy'}]});
let changed={source:'actor',ref:'san'};
changes.read.acceptTrigger=n=>n.event!=='change'||(n.watches||[]).some(w=>w.source===changed.source&&w.ref===changed.ref);
assert.deepEqual(changes.run('change',1),['early']);assert.deepEqual(changes.run('change',2),['early'],'first watch cannot impersonate the second watch');
changed={source:'world',ref:'energy'};assert.deepEqual(changes.run('change',3),['out']);assert.deepEqual(changes.run('change',4),[]);
changed={source:'actor',ref:'san'};assert.deepEqual(changes.run('change',5),['early']);
changes.env.model.actor='b';changed={source:'world',ref:'energy'};assert.deepEqual(changes.run('change',6),[],'different holder does not inherit A change progress');
changes.env.model.actor='a';changes.setValue(30);assert.deepEqual(changes.run('change',7),[],'current guard still required');changes.setValue(10);assert.deepEqual(changes.run('change',8),['out']);
changed={source:'actor',ref:'san'};assert.deepEqual(changes.run('change',9),['early']);changes.b.nodes[3].watches=[{source:'world',ref:'other'}];
changed={source:'world',ref:'other'};assert.deepEqual(changes.run('change',10),[],'editing a watch invalidates the old sequence signature');
for(const kind of ['item','block','entity']){
  const mixed=harness(kind,kind==='item'?'eat':'interact',kind==='item'?'attack':'interact');
  mixed.b.nodes=mixed.b.nodes.filter(n=>!['guard','last','early'].includes(n.id));mixed.b.edges=[{from:'root',to:'first',port:'next'},{from:'first',to:'out',port:'next'}];
  Object.assign(mixed.b.nodes[1],{events:[mixed.b.nodes[1].event,'change'],eventMode:'all',watchMode:'all'});
  assert.deepEqual(mixed.run(mixed.b.nodes[1].event,1),[]);assert.deepEqual(mixed.run('change',2),['out'],kind+' action and change combo');assert.deepEqual(mixed.run('change',3),[]);
}
console.log('CHANGE_SEQUENCE_PREVIEW_PASS per-card watches, current guards, player isolation and changed-watch invalidation');
