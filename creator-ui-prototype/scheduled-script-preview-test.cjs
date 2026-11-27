const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),G=require('./features/workspace/canvas-engine.cjs');
const board=()=>({id:'clock',scope:'all',nodes:[{id:'root',type:'object',kind:'world',props:{}},{id:'t',type:'trigger',event:'tick',ticks:7},{id:'code',type:'script',permissions:{actor:{},world:{}}}],edges:[{from:'root',to:'t',port:'next'},{from:'t',to:'code',port:'next'}]});
let b=board();assert.equal(G.scriptFlowError(b),null);b.scope='event';assert.match(G.scriptFlowError(b),/独立触发卡/);
b=board();b.scope='world';assert.match(G.scriptFlowError(b),/玩家权限/);delete b.nodes[2].permissions.actor;assert.equal(G.scriptFlowError(b),null);
b.nodes[1].mounts={timer:{enabled:true,mode:'delay'}};assert.equal(G.scriptFlowError(b),null,'global delay code now uses the ready-flow transaction');
for(const event of ['change','sustain','weather_change','world_load']){
 b=board();b.scope='world';b.nodes[1].event=event;assert.match(G.scriptFlowError(b),/玩家权限/,'world rights checked for every entry, not just clocks');
 delete b.nodes[2].permissions.actor;assert.equal(G.scriptFlowError(b),null);
 b.nodes[2].permissions.target={};assert.match(G.scriptFlowError(b),/实际事件玩家/);
}
b=board();b.scope='world';delete b.nodes[2].permissions.actor;b.nodes[1].event='eat';assert.match(G.scriptFlowError(b),/没有玩家/);
b=board();b.scope='all';b.nodes[1].events=['eat','attack'];b.nodes[1].eventMode='all';assert.match(G.scriptFlowError(b),/每名玩家/);
const env={RFGraph:G,model:{canvas:{grants:{}}},cRead:Object.assign(()=>0,{resolveTarget:()=> 'world'}),cBag:()=>({x:20}),cBoard:()=>board(),document:{addEventListener(){}},structuredClone};
env.RFVariableBounds=require('./features/variables/variable-bounds.cjs');env.RFNativeStatuses=require('./features/effects/native-statuses.cjs');vm.createContext(env);vm.runInContext(fs.readFileSync(__dirname+'/features/workspace/canvas-advanced.js','utf8'),env);
const output=(id,value,target='world')=>({node:{id,effect:'add',target,ref:'x',value}});
let values=[{result:{chosen:[output('one',3),output('p',2,'actor')]}},{result:{chosen:[output('different-card',3),output('p',2,'actor')]}}];
env.cScriptWorldBatch(values);assert.equal(values[0].result.chosen.length,2);assert.equal(values[1].result.chosen.length,1);assert.equal(values[1].result.chosen[0].node.target,'actor');
values=[{result:{chosen:[output('same-code:0',3)]}},{result:{chosen:[output('same-code:0',4)]}}];assert.throws(()=>env.cScriptWorldBatch(values),/冲突/);assert.equal(values[1].result.chosen.length,1,'conflict validation never applies half a batch');
values=[{result:{chosen:[output('a',1),output('b',2)]}},{result:{chosen:[output('c',3)]}}];env.cScriptWorldBatch(values);assert.equal(values[0].result.chosen.length,2);assert.equal(values[1].result.chosen.length,0,'equivalent combined world plans deduplicate');
values=[{result:{chosen:[output('noop',0)]}},{result:{chosen:[output('change',3)]}}];env.cScriptWorldBatch(values);assert.equal(values[0].result.chosen.length,0,'native no-op writes do not conflict with real changes');
const buff=(id,value,ref='x')=>({node:{id,effect:'buff',target:'world',text:'test:'+id,ref,value,duration:200,enabled:true}});
values=[{result:{chosen:[buff('one',3)]}},{result:{chosen:[buff('two',4)]}}];assert.throws(()=>env.cScriptWorldBatch(values),/冲突/,'world modifier snapshot is one atomic plan, not separate per-buff writes');
values=[{result:{chosen:[buff('one',3)]}},{result:{chosen:[buff('one',3)]}}];env.cScriptWorldBatch(values);assert.equal(values[1].result.chosen.length,0);
values=[{result:{chosen:[{node:{id:'remove',effect:'remove',ref:'x',target:'world'}},buff('one',3)]}}];assert.throws(()=>env.cScriptWorldBatch(values),/已绑定/,'a new status cannot survive removal in the same batch');
values=[{result:{chosen:[{node:{id:'remove',effect:'remove',ref:'x',target:'world'}}]}},{result:{chosen:[buff('one',3)]}}];assert.throws(()=>env.cScriptWorldBatch(values),/移除数值/,'sibling status snapshots cannot resurrect a removed binding');
function clockHarness(event='tick',scope='world'){
  const b=board();b.scope=scope;b.event=event;b.timerElapsed=7;b.worldDayTime=24000;b.nodes[1].event=event;delete b.nodes[2].permissions.actor;
  b.nodes.push({id:'out',type:'effect',effect:'add',target:'world',ref:'x',value:1});b.edges.push({from:'t',to:'out',port:'next'});
  const read=()=>20;read.acceptTrigger=()=>true;
  const e={model:{view:'canvas',actor:'a'},cBoard:()=>b,cRead:read,RFGraph:G,RFTriggerMounts:require('./features/triggers/trigger-mount-engine.cjs'),document:{addEventListener(){}},clone:structuredClone};
  vm.createContext(e);vm.runInContext(fs.readFileSync(__dirname+'/features/triggers/canvas-trigger-mounts.js','utf8'),e);
  return {b,e,run(){vm.runInContext('cTriggerTransitions=new Map()',e);const result=G.evaluate(b,read,event);b.triggerRuntime??={};for(const [key,state]of vm.runInContext('cTriggerTransitions',e))b.triggerRuntime[key]=state;vm.runInContext('cTriggerTransitions=null',e);return result.chosen.length;}};
}
for(const event of ['tick','day']){
  const h=clockHarness(event);assert.equal(h.run(),1);h.e.model.actor='b';assert.equal(h.run(),0,'world clock does not replay after selecting another preview player');h.b.timerElapsed=14;assert.equal(h.run(),1);
  const personal=clockHarness(event,'all');assert.equal(personal.run(),1);personal.e.model.actor='b';assert.equal(personal.run(),1);assert.equal(personal.run(),0);
}
console.log('PASS scheduled JS preview: explicit scopes, no borrowed actor, ready-flow delays, equivalent world plans, dynamic conflict before partial output');
