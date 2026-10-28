const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
function harness(kind,events=['interact','tick']){
  const trigger={id:'t',type:'trigger',event:events[0],events,eventMode:'any',ticks:20};
  const board={id:'b',nodes:[{id:'root',type:'object',kind,props:{}},trigger,{id:'out',type:'effect',effect:'add',target:'world',ref:'test:score',value:1}],edges:[{from:'root',to:'t',port:'next'},{from:'t',to:'out',port:'next'}]};
  const env={RFGraph:G,RFTriggerMounts:M,cEvents:{interact:'互动',tick:'周期'},model:{actor:'a',observer:'a',view:'canvas'},cBoard:()=>board,cCurrent:()=>trigger,cTargetPlayer:()=>env.target||env.model.actor,clone:structuredClone,document:{addEventListener(){}},esc:String,opts:()=>'',cField:()=>''};
  const read=()=>0;read.acceptTrigger=()=>true;read.position=()=>({x:0,y:0,z:0,dimension:'minecraft:overworld'});env.cRead=read;
  vm.createContext(env);vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-trigger-mounts.js'),'utf8'),env);const execute=code=>vm.runInContext(code,env);require('./test-trigger-ui.cjs')(env);
  function run(event,now,actor='a'){
    env.model.actor=actor;board.event=event;board.timerElapsed=now;board.simulationSerial=(board.simulationSerial||0)+1;execute('cTriggerTransitions=new Map();cPhysicalExecutions=new Map()');
    const result=G.evaluate(board,read,event);if(result.error)throw Error(result.error);
    for(const [key,state]of execute('cTriggerTransitions')){board.triggerRuntime??={};board.triggerRuntime[key]=state;}
    const sources=[...execute('cPhysicalExecutions').values()];execute('cTriggerTransitions=null;cPhysicalExecutions=null');
    if(event==='tick')board.objectPeriodicSimulationTick=now;
    return {count:result.chosen.length,sources};
  }
  return {trigger,board,env,read,execute,run};
}
const region={subject:'target',shape:'sphere',origin:'self',dimension:'*',radius:8,minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0};
for(const kind of ['block','entity'])for(const order of [['interact','tick'],['tick','interact']]){
  const h=harness(kind,order),t=h.trigger;
  assert.equal(G.periodicCombinationContext(h.board,t),kind);assert.doesNotThrow(()=>h.execute('cValidateTriggerMounts(cCurrent())'));
  assert.equal(h.execute(kind==='block'?'cBlockPlayers(cCurrent()).mode':'cEntityPlayers(cCurrent()).mode'),'none','periodic default must not depend on first event');
  assert.equal(h.run('interact',3).count,1);assert.equal(h.run('tick',19).count,0);
  const periodic=h.run('tick',20);assert.equal(periodic.count,1);assert.equal(periodic.sources[0].actor,null);assert.equal(periodic.sources[0].participant,null);assert.equal(periodic.sources[0].target,null);
  assert.equal(h.run('tick',20).count,0);assert.equal(h.run('interact',20).count,1,'real input does not consume periodic input');assert.equal(h.run('tick',20,'b').count,0,'action or actor changes cannot replay sampled clock');
  t.mounts={window:{enabled:true,startTick:22000,endTick:2000}};h.board.worldDayTime=12000;assert.equal(h.run('tick',40).count,0);assert.equal(h.run('interact',41).count,0);
  h.board.worldDayTime=1000;assert.equal(h.run('tick',40).count,0,'opening a window cannot replay the skipped clock');assert.equal(h.run('tick',60).count,1);
  t.players={mode:'range',region};h.env.target='b';h.board.nodes[2].target='target';const ranged=h.run('tick',80);assert.equal(ranged.count,1);assert.equal(ranged.sources[0].target,'b');assert.equal(ranged.sources[0].actor,null);
  h.read.position=()=>({x:20,y:0,z:0,dimension:'minecraft:the_nether'});t.players.region={...region,dimension:'minecraft:overworld'};assert.equal(h.run('tick',100).count,0);
  const before=JSON.stringify(h.board),html=h.execute('cTriggerEventInspector(cCurrent())+cTriggerEventEditor(cCurrent(),Math.max(0,(cCurrent().events||[cCurrent().event]).indexOf("tick")))');assert.match(html,/不借用上次互动者/);assert.doesNotMatch(html,/页面的.*这一件模拟物品/);assert.equal(JSON.stringify(h.board),before);
}
for(const kind of ['block','entity']){
  const h=harness(kind),t=h.trigger;
  for(const mode of ['all','ordered']){t.eventMode=mode;assert.equal(G.periodicCombinationError(h.board),null);}t.eventMode='any';
  for(const mode of ['user','target']){t.players={mode};assert.match(G.periodicCombinationError(h.board),/范围玩家或不选择玩家/);}t.players={mode:'range',region};
  for(const role of ['actor','observer']){h.board.nodes[2].target=role;assert.match(G.periodicCombinationError(h.board),/没有固定玩家发起者/);}h.board.nodes[2].target='world';
  t.events=['eat','tick'];assert.match(G.periodicCombinationError(h.board),/真实动作/);t.events=['interact','tick'];
  t.mounts={timer:{enabled:true,mode:'delay',unit:'tick',ticks:3,exit:'cancel'},window:{enabled:true,startTick:0,endTick:100}};h.board.worldDayTime=0;
  assert.equal(h.run('interact',1).count,0);h.board.worldDayTime=200;assert.equal(h.run('tick',3).count,0);
  const delayed=h.run('tick',4);assert.equal(delayed.count,1);assert.equal(delayed.sources[0].actualEvent,'interact');assert.equal(delayed.sources[0].actor,'a');assert.equal(h.run('tick',4).count,0);
  h.env.target='a';h.board.worldDayTime=0;assert.equal(h.run('tick',20).count,0);h.board.worldDayTime=200;const clockDelay=h.run('tick',23,'b');assert.equal(clockDelay.count,1);assert.equal(clockDelay.sources[0].actor,null);assert.equal(clockDelay.sources[0].participant,null);
}
const item=harness('item');assert.equal(G.periodicCombinationContext(item.board,item.trigger),'item');item.trigger.eventMode='all';assert.equal(G.periodicCombinationContext(item.board,item.trigger),'item','held-item accumulation remains supported');item.board.form='ground';assert.match(G.periodicCombinationError(item.board),/地面流程/);item.trigger.events=['tick','tick'];item.trigger.event='tick';item.trigger.eventMode='ordered';assert.equal(G.periodicCombinationContext(item.board,item.trigger),'ground');assert.equal(G.periodicCombinationError(item.board),null);assert.equal(item.run('tick',20,'a').count,0);assert.equal(item.run('tick',40,'b').count,1,'ground progress belongs to the item, not a simulated player');
console.log('OBJECT_PERIODIC_ANY_PREVIEW_PASS block/entity event order, default no player, action and local clock, sampling, day window, range, delay roles, read-only inspector and unsupported boundaries');
for(const kind of ['block','entity']){
  const h=harness(kind),t=h.trigger;t.eventMode='all';t.players={mode:'user'};h.board.nodes[2].target='target';
  assert.equal(G.periodicCombinationError(h.board),null);
  assert.equal(h.run('interact',1,'a').count,0);assert.equal(h.run('interact',2,'b').count,0);
  const a=h.run('tick',20,'a');assert.equal(a.count,1);assert.equal(a.sources[0].participant,'a');assert.equal(a.sources[0].actor,null);assert.equal(a.sources[0].target,'a');
  const b=h.run('tick',20,'b');assert.equal(b.count,1);assert.equal(b.sources[0].participant,'b');assert.equal(h.run('tick',20,'a').count,0);
  assert.equal(h.run('interact',21,'a').count,0,'spent cycle cannot be reused');assert.equal(h.run('tick',40,'b').count,0,'B cannot borrow A input');assert.equal(h.run('tick',40,'a').count,1);
  assert.equal(h.run('interact',41,'b').count,1,'ALL permits clock then actual action');
  const ordered=harness(kind);ordered.trigger.eventMode='ordered';ordered.trigger.players={mode:'none'};
  assert.equal(ordered.run('tick',20).count,0);assert.equal(ordered.run('interact',21).count,0);assert.equal(ordered.run('tick',40).count,1);
}
console.log('OBJECT_PERIODIC_COMBINATION_PREVIEW_PASS ALL and ORDERED, participant vs recipient, no historical actor and no extra stored clock credit');
module.exports={harness};
