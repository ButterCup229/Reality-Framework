const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
function harness(events=['potion_pulse','potion_pulse'],mode='ordered',delay=3){
  const b={id:'potion-flow',form:'held',event:'potion_pulse',timerElapsed:0,worldDayTime:0,simulationSerial:0,targetPlayer:'b',nodes:[
    {id:'root',type:'object',kind:'item',props:{appearance:'minecraft:lingering_potion'},slots:[]},
    {id:'brew',type:'function',ability:'potion',parentId:'root',enabled:true,params:{delivery:'lingering',radius:4,duration:200,pulseTicks:5}},
    {id:'gate',type:'trigger',event:events[0],events,eventMode:mode,ticks:5,...(delay?{mounts:{timer:{enabled:true,mode:'delay',ticks:delay,unit:'tick',exit:'continue'}}}:{})},
    {id:'out',type:'effect',effect:'add',target:'target',ref:'p:x',value:-1}],edges:[{from:'root',to:'brew',port:'next',mount:true},{from:'root',to:'gate',port:'next'},{from:'gate',to:'out',port:'next'}]};
  const read=()=>20;read.acceptTrigger=()=>true;read.position=()=>({x:0,y:0,z:0,dimension:'minecraft:overworld'});read.acceptFunction=(n,e)=>G.functionEvent(n)===e;
  const env={model:{actor:'a',observer:'a'},cBoard:()=>b,cRead:read,cCurrent:()=>b.nodes[2],cTargetPlayer:()=>b.event==='potion_drink'?env.model.actor:b.targetPlayer,RFGraph:G,RFTriggerMounts:M,document:{addEventListener(){}},clone:structuredClone,esc:String};vm.createContext(env);vm.runInContext(fs.readFileSync(__dirname+'/features/triggers/canvas-trigger-mounts.js','utf8'),env);
  return {b,read,env,run(event,time,target=b.targetPlayer){b.event=event;b.timerElapsed=time;b.targetPlayer=target;b.simulationSerial++;vm.runInContext('cTriggerTransitions=new Map()',env);const result=G.evaluate(b,read,event);assert.equal(result.error,undefined);b.triggerRuntime??={};for(const [key,state]of vm.runInContext('cTriggerTransitions',env))b.triggerRuntime[key]=state;vm.runInContext('cTriggerTransitions=null',env);return result.chosen.map(x=>x.node.id);}};
}
const pair=harness();assert.deepEqual(G.triggerChainIssues(pair.b),[]);
assert.deepEqual(pair.run('potion_pulse',1,'b'),[]);assert.deepEqual(pair.run('potion_pulse',2,'a'),[],'another target cannot complete B progress');
assert.deepEqual(pair.run('potion_pulse',3,'b'),[]);assert.deepEqual(pair.run('tick',6,'a'),[],'B wait does not retarget to A');assert.deepEqual(pair.run('tick',6,'b'),['out']);assert.deepEqual(pair.run('tick',7,'b'),[]);
assert.deepEqual(pair.run('potion_pulse',8,'a'),[]);assert.deepEqual(pair.run('tick',11,'a'),['out'],'A keeps its own earlier pulse');
const clock=harness(['potion_pulse','tick'],'all',0);assert.equal(G.periodicCombinationError(clock.b),null);assert.deepEqual(clock.run('tick',5),[]);assert.deepEqual(clock.run('potion_pulse',6,'b'),['out'],'pre-delivery clock can seed a real target, never a stranger hit');assert.deepEqual(clock.run('potion_pulse',7,'a'),['out'],'each target has an independent accepted prefix');
const flow=harness(['tick'],'any',0);delete flow.b.nodes[2].events;delete flow.b.nodes[2].eventMode;flow.b.edges[1].from='brew';assert.deepEqual(G.triggerChainIssues(flow.b),[]);assert.deepEqual(flow.run('potion_pulse',1,'b'),[]);assert.deepEqual(flow.run('tick',5,'b'),['out'],'potion function source uses actual pulse event, not synthetic potion event');
const delayed=harness(['potion_pulse'],'any',3);delete delayed.b.nodes[2].events;delete delayed.b.nodes[2].eventMode;delayed.b.edges[1].from='brew';assert.deepEqual(G.triggerChainIssues(delayed.b),[]);assert.deepEqual(delayed.run('potion_pulse',1,'b'),[]);assert.deepEqual(delayed.run('tick',4,'b'),['out'],'same input function and trigger accepts one pulse then waits');
console.log('PASS potion preview: per-target combinations and waits, accepted prefix seeding, real function event and no cross-target completion');
const changed=harness(['potion_pulse','change'],'all',0);Object.assign(changed.b.nodes[2],{watchMode:'selected',watches:[{source:'target',ref:'p:x'}]});
assert.deepEqual(changed.run('potion_pulse',1,'b'),[]);assert.deepEqual(changed.run('change',2,'b'),['out']);assert.deepEqual(changed.run('change',3,'a'),[],'a nearby unhit recipient does not acquire B progress');
assert.deepEqual(changed.run('change',4,'b'),[],'completed input does not indefinitely qualify later changes');
