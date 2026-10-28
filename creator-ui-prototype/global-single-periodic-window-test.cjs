const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
const windowMount={window:{enabled:true,startTick:22000,endTick:2000}};
const interval=(unit,ticks)=>({enabled:true,mode:'interval',unit,ticks,exit:'cancel'});
const input=(now,worldDayTime=1000)=>({event:'tick',baseEvent:'tick',now,worldDayTime,globalSinglePeriodic:true});
assert.doesNotThrow(()=>M.validateEvent('tick',windowMount,{globalSinglePeriodic:true}));
assert.throws(()=>M.validateEvent('tick',windowMount),/单周期/);
for(const event of ['change','sustain'])assert.throws(()=>M.validateEvent(event,windowMount,{globalSinglePeriodic:true}));
assert.throws(()=>M.validateEvent('tick',{timer:{...interval('tick',20),mode:'window',windowStart:0,windowEnd:23999}},{globalSinglePeriodic:true}));
const delayMount={...windowMount,timer:{...interval('tick',5),mode:'delay'}};
assert.doesNotThrow(()=>M.validateEvent('tick',delayMount,{globalSinglePeriodic:true}));
assert.doesNotThrow(()=>M.validateEvent('tick',delayMount,{objectSinglePeriodic:true}));
assert.equal(M.step(delayMount,{...input(5),intervalTicks:7}).next.due,undefined,'waiting length is not the periodic input');
let waiting=M.step(delayMount,{...input(7),intervalTicks:7});assert.equal(waiting.next.due,12);
waiting=M.step(delayMount,{...input(8,12000),intervalTicks:7},waiting.next);assert.equal(waiting.next.due,12);
waiting=M.step(delayMount,{...input(12,12000),intervalTicks:7},waiting.next);assert.equal(waiting.fire,true);assert.equal(waiting.next.due,undefined);
assert.equal(M.step(delayMount,{...input(12),intervalTicks:7},waiting.next).fire,false);
assert.equal(M.step(windowMount,input(0)).fire,false);
const closed=M.step(windowMount,input(20,21999));assert.equal(closed.fire,false);assert.equal(closed.next.due,undefined);
assert.equal(M.step(windowMount,input(21,22000),closed.next).fire,false,'opening is not a missed pulse');
let fired=M.step(windowMount,input(40,22000),closed.next);assert.equal(fired.fire,true);
assert.equal(M.step(windowMount,input(40,0),fired.next).fire,false,'changing daily time cannot duplicate one game tick');
assert.equal(M.step(windowMount,input(100,2000),fired.next).fire,true);
assert.equal(M.step(windowMount,input(120,2001),fired.next).fire,false);
const rewound=M.step(windowMount,input(61,12000),fired.next);assert.equal(M.step(windowMount,input(40),rewound.next).fire,true);
assert.equal(M.step(windowMount,{...input(7),intervalTicks:7}).fire,true);
for(const value of [0,-1,.5,2147483648])assert.throws(()=>M.step(windowMount,{...input(20),intervalTicks:value}));
for(const unit of ['tick','second','day']){
  const mounts={...windowMount,timer:interval(unit,3)},due=3*({tick:1,second:20,day:24000}[unit]);
  assert.equal(M.step(mounts,input(due-1)).fire,false);fired=M.step(mounts,input(due));assert.equal(fired.fire,true);
  assert.equal(M.step(mounts,input(due),fired.next).fire,false);
}
assert.equal(M.step({...windowMount,timer:{...interval('day',3),enabled:false}},input(20)).fire,true);
const action=M.step(windowMount,{...input(20),event:'eat',baseEvent:'eat',globalSinglePeriodic:false});
assert.equal(M.step(windowMount,{...input(20),event:'eat',baseEvent:'eat',globalSinglePeriodic:false},action.next).fire,true,'real same-tick actions remain distinct');

function harness(kind='world'){
  const root={id:'root',type:'object',kind,props:{},slots:[]},t={id:'trigger',type:'trigger',event:'tick',mounts:structuredClone(windowMount)};
  const check={id:'check',type:'check',mode:'all',priority:1,conditions:[{source:'actor',ref:'score',op:'>=',right:'number',value:5}]};
  const board={id:'b',name:'single clock',form:'held',scope:'all',timerElapsed:0,worldDayTime:1000,simulationSerial:0,nodes:[root,t,check,{id:'out',type:'effect',effect:'add',target:'world',ref:'score',value:1}],edges:[{from:'root',to:'trigger',port:'next'},{from:'trigger',to:'check',port:'next'},{from:'check',to:'out',port:'yes'}]};
  let value=8,position={x:0,y:64,z:0,dimension:'minecraft:overworld'};const read=()=>value;read.acceptTrigger=()=>true;read.position=()=>position;
  const env={model:{view:'canvas',actor:'a'},cBoard:()=>board,cCurrent:()=>t,cRead:read,RFGraph:G,RFTriggerMounts:M,document:{addEventListener(){}},clone:structuredClone,cCommit:fn=>fn(),cInspector(){},announce(){},esc:String,cEvents:{tick:'间隔 tick'},opts:(choices,selected)=>choices.map(([v,label])=>`<option value="${v}"${v===selected?' selected':''}>${label}</option>`).join('')};
  vm.createContext(env);vm.runInContext(fs.readFileSync(__dirname+'/features/triggers/canvas-trigger-mounts.js','utf8'),env);require('./test-trigger-ui.cjs')(env);
  return {board,t,root,env,read,setValue:v=>value=v,setPosition:p=>position=p,validate:()=>vm.runInContext('cValidateTriggerMounts(cCurrent())',env),run(now,day=1000,event='tick'){
    board.timerElapsed=now;board.worldDayTime=day;board.simulationSerial++;vm.runInContext('cTriggerTransitions=new Map()',env);
    const result=G.evaluate(board,read,event);board.triggerRuntime??={};for(const [key,state] of vm.runInContext('cTriggerTransitions',env))board.triggerRuntime[key]=state;
    vm.runInContext('cTriggerTransitions=null',env);return result.chosen.length;
  }};
}
for(const kind of ['world','player']){
  const h=harness(kind),draft=JSON.stringify(h.board.nodes);assert.doesNotThrow(h.validate);
  assert.equal(h.run(0),0);assert.equal(h.run(20,21999),0);assert.equal(h.run(21,22000),0);assert.equal(h.run(40,22000),1);assert.equal(h.run(40,22000),0);
  h.env.model.actor='b';assert.equal(h.run(40,22000),1,'online players get their own input');h.env.model.actor='a';assert.equal(h.run(40,22000),0);
  h.setValue(0);assert.equal(h.run(60),0);h.setValue(8);assert.equal(h.run(80),1);assert.equal(h.run(100,1000,'eat'),0);
  const runtime=JSON.stringify(h.board.triggerRuntime);for(let i=0;i<30;i++)G.evaluate(h.board,h.read,'tick');assert.equal(JSON.stringify(h.board.triggerRuntime),runtime);
  const html=vm.runInContext('cTriggerEventInspector(cCurrent())+cTriggerEventEditor(cCurrent(),Math.max(0,(cCurrent().events||[cCurrent().event]).indexOf("tick")))',h.env);assert.match(html,/不必改成事件组合/);assert.match(html,/data-c-combination="ticks"/);assert.match(html,/开窗不重置计时/);
  assert.equal(JSON.stringify(h.board.nodes),draft,'rendering, preview and simulation never convert the authored card to ANY');
}
const h=harness();h.t.ticks=7;assert.equal(h.run(7),1);assert.equal(h.run(20),0);
h.t.mounts.timer=interval('second',2);h.board.triggerRuntime={};assert.equal(h.run(20),0);assert.equal(h.run(40),1);assert.equal(h.run(40),0);
h.t.mounts.timer.enabled=false;h.board.triggerRuntime={};assert.equal(h.run(7),1);assert.equal(h.run(40),0);
h.t.mounts.range={enabled:true,mode:'inside',region:{subject:'actor',shape:'dimension',origin:'fixed',dimension:'minecraft:overworld',minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0,radius:0}};
h.board.triggerRuntime={};h.setPosition(null);assert.equal(h.run(7),0);h.setPosition({x:0,y:64,z:0,dimension:'minecraft:the_nether'});assert.equal(h.run(14),0);
h.setPosition({x:0,y:64,z:0,dimension:'minecraft:overworld'});assert.equal(h.run(21),1);
for(const kind of ['item','block','entity']){
  const physical=harness(kind);physical.board.nodes.find(n=>n.id==='check').conditions[0].source='self';const draft=JSON.stringify(physical.board.nodes);
  assert.doesNotThrow(physical.validate);assert.equal(G.directPeriodicContext(physical.board,physical.t),kind);
  assert.equal(physical.run(20,21999),0);assert.equal(physical.run(21,22000),0);assert.equal(physical.run(40,22000),1);assert.equal(physical.run(40),0);
  physical.t.mounts.timer=interval('second',2);physical.board.triggerRuntime={};assert.equal(physical.run(20),0);assert.equal(physical.run(40),1);assert.equal(physical.run(40),0);
  delete physical.t.mounts.timer;assert.equal(JSON.stringify(physical.board.nodes),draft,'no author source migration for physical clocks');
  const fn={id:'fn',type:'function',ability:'tick',enabled:true};physical.board.nodes.push(fn);physical.board.edges[0].from='fn';physical.board.edges.push({from:'root',to:'fn',port:'next'});
  assert.equal(G.directPeriodicContext(physical.board,physical.t),null);assert.doesNotThrow(physical.validate,'function outlets use their explicit inherited clock');assert.equal(G.functionOutletContext(physical.board,physical.t).source,fn);
}
const ground=harness('item');ground.board.form='ground';ground.board.nodes.find(n=>n.id==='check').conditions[0].source='self';
assert.equal(G.directPeriodicContext(ground.board,ground.t),'ground');assert.doesNotThrow(ground.validate);assert.equal(ground.run(20),1);assert.equal(ground.run(20),0);
ground.board.nodes.find(n=>n.id==='check').conditions[0].source='actor';assert.equal(ground.run(40),0,'ground automatic flow never borrows a player');
const delay=harness();delay.t.ticks=7;delay.t.mounts.timer={...interval('tick',5),mode:'delay'};assert.doesNotThrow(delay.validate);
assert.match(vm.runInContext('cTriggerEventInspector(cCurrent())+cTriggerEventEditor(cCurrent(),Math.max(0,(cCurrent().events||[cCurrent().event]).indexOf("tick")))',delay.env),/data-c-combination="ticks"/,'period stays editable beside the waiting duration');
assert.equal(delay.run(5),0);assert.equal(Object.values(delay.board.triggerRuntime).some(s=>s.due!==undefined),false);
assert.equal(delay.run(7),0);assert.equal(Object.values(delay.board.triggerRuntime)[0].due,12);
assert.equal(delay.run(8,12000),0);assert.equal(Object.values(delay.board.triggerRuntime)[0].due,12);
assert.equal(delay.run(12,12000),1);assert.equal(delay.run(12,12000),0);assert.equal(delay.run(13),0);
assert.equal(delay.run(14),0);assert.equal(delay.run(19,12000),1);
// Ordinary global waits recheck the whole graph, unlike combination waits with a frozen prefix.
function beforeTrigger(h){h.board.edges=[{from:'root',to:'check',port:'next'},{from:'check',to:'trigger',port:'yes'},{from:'trigger',to:'out',port:'next'}];}
for(const periodic of [true,false]){
  const h=harness();beforeTrigger(h);h.t.ticks=7;h.t.mounts.timer={...interval('tick',5),mode:'delay'};
  if(!periodic){h.t.event='eat';delete h.t.mounts.window;}
  const start=periodic?7:1;assert.equal(h.run(start,1000,periodic?'tick':'eat'),0);
  h.setValue(0);assert.equal(h.run(start+5,12000),0,'changed prefix blocks the due output');
  assert.equal(Object.values(h.board.triggerRuntime).some(s=>s.due!==undefined),false,'false prefix consumes this attempt instead of waiting forever');
  h.setValue(8);assert.equal(h.run(start+5),0,'restoring prefix does not replay the consumed attempt');
}
const combination=harness();beforeTrigger(combination);combination.t.event='eat';combination.t.events=['eat'];combination.t.eventMode='any';combination.t.mounts.timer={...interval('tick',5),mode:'delay'};
assert.equal(combination.run(1,1000,'eat'),0);combination.setValue(0);assert.equal(combination.run(6,12000),1,'explicit combinations keep accepted-prefix semantics');
for(const exit of ['cancel','continue']){
  const h=harness();h.t.ticks=7;h.t.mounts.timer={...interval('tick',5),mode:'delay',exit};h.t.mounts.range={enabled:true,mode:'inside',region:{subject:'actor',shape:'dimension',origin:'fixed',dimension:'minecraft:overworld',minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0,radius:0}};
  assert.equal(h.run(7),0);h.setPosition({x:0,y:64,z:0,dimension:'minecraft:the_nether'});assert.equal(h.run(8,12000),0);
  assert.equal(h.run(12,12000),exit==='continue'?1:0);assert.equal(Object.values(h.board.triggerRuntime).some(s=>s.due!==undefined),false);
}
for(const kind of ['item','block','entity'])for(const window of [true,false]){
  const h=harness(kind);h.board.nodes.find(n=>n.id==='check').conditions[0].source='self';h.t.ticks=7;h.t.mounts.timer={...interval('tick',11),mode:'delay',exit:'continue'};
  if(!window)delete h.t.mounts.window;
  assert.doesNotThrow(h.validate);assert.equal(h.run(3),0);assert.equal(h.run(7),0);assert.equal(h.run(14),0,'waiting ignores the next cycle');
  const pending=Object.values(h.board.triggerRuntime).find(s=>s.due!==undefined);assert.equal(pending.due,18);
  assert.equal(h.run(18,12000),1,'maturity runs between clock pulses and outside daily gate');assert.equal(h.run(18),0);
  assert.match(vm.runInContext('cTriggerEventInspector(cCurrent())+cTriggerEventEditor(cCurrent(),Math.max(0,(cCurrent().events||[cCurrent().event]).indexOf("tick")))',h.env),/本对象周期/);
}
const groundDelay=harness('item');groundDelay.board.form='ground';groundDelay.t.mounts.timer={...interval('tick',3),mode:'delay'};groundDelay.board.nodes.find(n=>n.id==='check').conditions[0].source='self';
assert.doesNotThrow(groundDelay.validate);assert.equal(groundDelay.run(20),0);groundDelay.env.model.actor='b';assert.equal(groundDelay.run(21),0);assert.equal(groundDelay.run(23,12000),1,'ground wait has no player identity and survives daily window closure');assert.equal(groundDelay.run(23),0);
for(const ticks of [0,1.5,2147483648]){const bad=harness();bad.t.ticks=ticks;assert.throws(bad.validate,/整数/);}
console.log('GLOBAL_SINGLE_PERIODIC_WINDOW_PASS cadence, separated delay, maturity, whole-graph recheck, combination preservation, no catch-up, dedup, range, A/B and source preservation');
