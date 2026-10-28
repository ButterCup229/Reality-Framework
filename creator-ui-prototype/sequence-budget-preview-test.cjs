const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),T=require('./features/triggers/trigger-mount-engine.cjs'),B=require('./features/triggers/time-budget-engine.cjs');
function harness(kind='item'){
  const binding=(id,initial,interval)=>({enabled:true,id:'test:'+id,name:id,value:{mode:'pause_ready',scope:'player',unit:'tick',interval,increment:1,threshold:1,capacity:1,cost:1,initial}});
  const trigger=(id,initial,interval)=>({id,type:'trigger',event:['item','world'].includes(kind)?'use_air':'interact',mounts:{budget:binding(id,initial,interval)},...(['item','world'].includes(kind)?{}:{players:{mode:'user'}})});
  const b={id:'budget-chain',form:'held',event:'use_air',timerElapsed:0,simulationSerial:0,nodes:[
    {id:'root',type:'object',kind,props:{appearance:'minecraft:stick'}},trigger('first',1,1000),trigger('last',0,8),
    {id:'out',type:'effect',effect:'add',target:'world',ref:'result',value:1},{id:'early',type:'effect',effect:'add',target:'world',ref:'early',value:1}],
    edges:[['root','first'],['first','last'],['last','out'],['first','early']].map(([from,to])=>({from,to,port:'next'}))};
  const env={model:{actor:'a',observer:'a'},cBoard:()=>b,cCurrent:()=>b.nodes[2],RFGraph:G,RFTriggerMounts:T,RFTimeBudget:B,cTargetPlayer:()=>env.model.actor,document:{addEventListener(){}},clone:structuredClone,esc:String,opts:()=>'',cRefOptions:()=>'',variable:()=>null,uid:()=>Math.random().toString(36).slice(2)};
  const read=(source,ref)=>ref.startsWith('timer:')?vm.runInContext(`cBudgetRead(${JSON.stringify(source)},${JSON.stringify(ref)})`,env):0;read.acceptTrigger=()=>true;env.cRead=read;
  vm.createContext(env);for(const f of ['features/triggers/canvas-trigger-mounts.js','features/triggers/canvas-time-budget.js'])vm.runInContext(fs.readFileSync(__dirname+'/'+f,'utf8'),env);
  return {b,read,env,run(now,actor='a',event=['item','world'].includes(kind)?'use_air':'interact'){
    b.timerElapsed=now;b.event=event;b.simulationSerial++;env.model.actor=actor;
    vm.runInContext('cTriggerTransitions=new Map()',env);const result=G.evaluate(b,read,event);assert.equal(result.error,undefined);b.triggerRuntime??={};for(const [k,v]of vm.runInContext('cTriggerTransitions',env))b.triggerRuntime[k]=v;vm.runInContext('cTriggerTransitions=null',env);return result.chosen.map(x=>x.node.id).sort();
  }};
}
for(const kind of ['item','block','entity','world']){
  const h=harness(kind);assert.deepEqual(G.triggerChainIssues(h.b),[]);
  assert.deepEqual(h.run(0),['early']);assert.equal(h.read('actor','timer:test:first'),0,'shared branch spends once');
  assert.deepEqual(h.run(2),[],'insufficient last click is not retained');
  assert.deepEqual(h.run(4,'b'),['early'],'new holder has separate sequence and personal account');
  assert.deepEqual(h.run(8,'a','tick'),[],'refill is not another action');
  assert.deepEqual(h.run(9),['out']);assert.equal(h.read('actor','timer:test:first'),0,'later success does not refund prior spend');assert.equal(h.read('actor','timer:test:last'),0);
  assert.deepEqual(h.run(10,'b'),['out']);assert.deepEqual(h.run(11),[],'complete flow is consumed');
  const before=JSON.stringify(h.b);G.evaluate(h.b,h.read,h.b.event);assert.equal(JSON.stringify(h.b),before,'preview never spends');
}
console.log('PASS sequence budgets: per-step payment, branch sharing, insufficient actions, personal progress, no refund and read-only preview');
