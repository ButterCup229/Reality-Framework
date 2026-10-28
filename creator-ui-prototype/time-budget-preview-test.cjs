const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs'),B=require('./features/triggers/time-budget-engine.cjs');
function harness(scope='player',global=false){
  const binding={enabled:true,id:'test:charge',name:'储量',value:{mode:'pause_ready',scope,unit:'tick',interval:10,increment:1,threshold:1,capacity:2,cost:1,initial:0}};
  const board={id:'board',name:'test',event:'interact',timerElapsed:0,nodes:[{id:'root',type:'object',kind:'block',props:{}},{id:'t',type:'trigger',event:'interact',players:{mode:'user'},mounts:{budget:binding}},{id:'out',type:'effect',effect:'add',target:'world',ref:'world:result',value:1}],edges:[{from:'root',to:'t',port:'next'},{from:'t',to:'out',port:'next'}]};
  if(global){board.nodes[0].kind='world';board.scope='event';delete board.nodes[1].players;}
  const env={RFGraph:G,RFTriggerMounts:M,RFTimeBudget:B,model:{actor:'a',observer:'a',view:'canvas'},cBoard:()=>board,cCurrent:()=>board.nodes[1],cTargetPlayer:()=>env.model.actor,cRefOptions:()=>'',variable:()=>null,clone:structuredClone,uid:()=>Math.random().toString(36).slice(2),document:{addEventListener(){}},esc:String,opts:()=>''};
  const read=(source,id)=>id.startsWith('timer:')?vm.runInContext(`cBudgetRead('${source}','${id}')`,env):0;read.acceptTrigger=()=>true;env.cRead=read;
  vm.createContext(env);for(const file of ['features/triggers/canvas-trigger-mounts.js','features/triggers/canvas-time-budget.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,file),'utf8'),env);
  function run(event,now,actor='a'){board.event=event;board.timerElapsed=now;board.simulationSerial=(board.simulationSerial||0)+1;env.model.actor=actor;vm.runInContext('cTriggerTransitions=new Map()',env);let result=G.evaluate(board,read,event);for(const [key,value]of vm.runInContext('cTriggerTransitions',env)){board.triggerRuntime??={};board.triggerRuntime[key]=value;}vm.runInContext('cTriggerTransitions=null',env);if(result.error)throw Error(result.error);return result.chosen.length;}
  return {run,board,env,read};
}
let h=harness();assert.equal(h.run('interact',1),0);assert.equal(h.run('tick',10),0);assert.equal(h.run('interact',10),1);assert.equal(h.run('tick',10),0);assert.equal(h.run('interact',11,'b'),1,'B has independent credit');assert.equal(h.run('interact',12,'a'),0);assert.equal(h.run('tick',20,'a'),0);assert.equal(h.run('interact',20,'a'),1);
h=harness('shared');assert.equal(h.run('interact',10,'a'),1);assert.equal(h.run('interact',11,'b'),0);assert.equal(h.run('tick',20,'b'),0);assert.equal(h.run('interact',20,'b'),1);
h=harness();h.run('interact',10);h.board.timerElapsed=10;vm.runInContext('cTriggerTransitions=new Map();cBudgetEffect({ref:"timer:test:charge",target:"actor",effect:"add",value:.5,name:"补充"},[])',h.env);assert.equal(vm.runInContext('cBudgetRead("actor","timer:test:charge")',h.env),.5);
console.log('TIME_BUDGET_PREVIEW_INSUFFICIENT_CLICK_IGNORED_REAL_INPUT_REQUIRED_PASS');
for(const kind of ['block','entity']){
  const scripted=harness();scripted.board.nodes[0].kind=kind;
  scripted.board.nodes.push({id:'code',type:'script',permissions:{world:{}}});
  assert.doesNotThrow(()=>vm.runInContext('cValidateTriggerMounts(cBoard().nodes[1])',scripted.env),kind+' funded action permits a code terminal; script role validation remains separate');
}
for(const scope of ['player','shared']){
  h=harness(scope,true);assert.equal(h.run('interact',1),0);assert.equal(h.run('tick',10,'b'),0,'timer cannot manufacture either player input');assert.equal(h.run('tick',10,'a'),0);assert.equal(h.run('interact',10,'a'),1);
  assert.equal(h.run('interact',11,'b'),scope==='player'?1:0);assert.equal(h.run('tick',20,'b'),0);if(scope==='shared')assert.equal(h.run('interact',20,'b'),1);
  assert.equal(h.read('self','timer:test:charge'),undefined,'world rule has no item self');
  if(scope==='shared')assert.equal(h.read('world','timer:test:charge'),0);
}
h=harness('shared',true);h.board.nodes[1].mounts.budget.value.initial=2;assert.equal(h.run('interact',0),1);assert.equal(h.run('interact',0),1,'two distinct global actions in same tick remain real inputs');
h=harness('player',true);h.board.nodes[1].events=['interact','attack'];h.board.nodes[1].eventMode='all';assert.equal(h.run('interact',1,'a'),0);assert.equal(h.run('attack',10,'b'),0);assert.equal(h.run('attack',10,'a'),0,'insufficient old click was not stored');assert.equal(h.run('interact',11,'a'),1,'fresh funded click completes only A progress');
h=harness();h.run('interact',10);const legacyKey=Object.keys(h.board.triggerRuntime).find(k=>k.startsWith('budget:action:'));delete h.board.triggerRuntime[legacyKey].budgetGate;h.board.triggerRuntime[legacyKey].waiting=true;
assert.equal(h.run('tick',100),0,'old click-first preview never silently replays');assert.throws(()=>h.run('interact',100),/重置模拟/);
console.log('GLOBAL_TIME_BUDGET_PREVIEW_PASS');
for(const scope of ['player','shared']){
  h=harness(scope);h.board.nodes[0].kind='item';delete h.board.nodes[1].players;h.board.nodes[1].event='use_air';
  assert.equal(h.run('use_air',1,'a'),0);assert.equal(h.run('tick',10,'a'),0);assert.equal(h.run('use_air',10,'a'),1);
  assert.equal(h.run('use_air',11,'b'),scope==='player'?1:0);assert.equal(h.run('tick',20,'a'),0);assert.equal(h.run('use_air',20,'a'),1);
  if(scope==='player')assert.equal(h.read('target','timer:test:charge'),undefined,'item personal credit never borrows hit target');
  assert.equal(vm.runInContext('variable("timer:test:charge").domain',h.env),scope==='player'?'player':'item');
  h.board.nodes[1].events=['use_air','attack'];h.board.nodes[1].eventMode='all';assert.equal(h.run('use_air',30,'a'),0);assert.equal(h.run('attack',30,'b'),0,'different players cannot pool item action steps');assert.equal(h.run('attack',30,'a'),1);
  delete h.board.nodes[1].events;h.board.form='ground';assert.throws(()=>h.run('use_air',40),/实际动作入口/);
}
console.log('ITEM_TIME_BUDGET_PREVIEW_PASS personal/shared, no click queue, transfer, strict roles and unsupported forms');
// A ground tab reads the held clock; it never creates another player's automatic action.
h=harness('player');h.board.nodes[0].kind='item';h.board.form='held';h.board.ownerId='physical';delete h.board.nodes[1].players;h.board.nodes[1].event='use_air';
h.run('use_air',10,'a');h.env.model.observer='b';assert.equal(h.read('observer','timer:test:charge'),1);h.env.model.observer='a';assert.equal(h.read('observer','timer:test:charge'),0);
const ground={id:'ground',name:'ground',ownerId:'physical',form:'ground',timerElapsed:10,nodes:[],edges:[]};h.env.model.canvas={boards:[h.board,ground]};h.env.cBoard=()=>ground;
h.env.model.observer='b';assert.equal(h.read('observer','timer:test:charge'),1,'ground borrows same physical held binding');h.env.model.observer='a';assert.equal(h.read('observer','timer:test:charge'),0,'ground retains A debit');
vm.runInContext('cTriggerTransitions=new Map()',h.env);assert.equal(h.read('observer','timer:test:charge'),undefined,'ground automatic rules do not invent a player');
assert.throws(()=>vm.runInContext('cBudgetEffect({ref:"timer:test:charge",target:"actor",effect:"add",value:1},[])',h.env),/只读/);
vm.runInContext('cTriggerTransitions=null',h.env);assert.equal(vm.runInContext('cBudgetTimeline().length',h.env),2);
ground.ownerId='unrelated';assert.equal(h.read('observer','timer:test:charge'),undefined,'no foreign board fallback');
console.log('ITEM_BUDGET_VISUAL_PREVIEW_PASS viewer separation, held-ground identity, read-only ground and shared timeline');
