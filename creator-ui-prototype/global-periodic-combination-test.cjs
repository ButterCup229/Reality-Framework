const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
const tickCombo={id:'trigger',type:'trigger',name:'动作和周期',x:250,y:0,event:'eat',events:['eat','tick'],eventMode:'all',eventWindow:0,ticks:7};
assert.equal(G.combinationConfig({...tickCombo,ticks:undefined}).ticks,20);
for(const ticks of [0,-1,1.5,NaN,Infinity,2147483648,4294967297,Number.MAX_SAFE_INTEGER+1])assert.throws(()=>G.combinationConfig({...tickCombo,ticks}),/1–2147483647/);
assert.equal(G.combinationConfig({...tickCombo,ticks:2147483647}).ticks,2147483647);assert.equal(G.combinationTickDue({...tickCombo,ticks:4294967297},4294967297),false);
assert.throws(()=>G.combinationConfig({...tickCombo,events:['eat','sustain']}),/有效事件/);
const delay={enabled:true,mode:'delay',unit:'tick',ticks:3,exit:'continue'};
const window={enabled:true,mode:'window',unit:'tick',ticks:20,exit:'cancel',windowStart:1000,windowEnd:12000};
assert.doesNotThrow(()=>G.combinationConfig({...tickCombo,mounts:{timer:window}}),'legacy periodic windows remain supported without rewriting their data');
assert.throws(()=>G.combinationConfig({...tickCombo,mounts:{timer:{...delay,mode:'interval'}}}),/间隔定时/);
assert.doesNotThrow(()=>G.combinationConfig({...tickCombo,mounts:{timer:delay}}));
assert.doesNotThrow(()=>G.combinationConfig({...tickCombo,mounts:{timer:{...window,enabled:false}}}));
assert.doesNotThrow(()=>G.combinationConfig({...tickCombo,mounts:{timer:{...delay,mode:'interval',enabled:false}}}));
assert.doesNotThrow(()=>G.combinationConfig({...tickCombo,events:['eat','attack'],mounts:{timer:window}}),'action-only windows keep their old meaning');
for(const now of [0,1,6,8,15])assert.equal(G.combinationTickDue(tickCombo,now),false);
for(const now of [7,14,21])assert.equal(G.combinationTickDue(tickCombo,now),true);
let state=G.combinationStep(tickCombo,'eat',1,'eat:1').next;
for(const now of [2,6])assert.deepEqual(G.combinationStep(tickCombo,'tick',now,'tick:'+now,state),{fire:false,next:state},'off-period input cannot advance or expire the collection');
let step=G.combinationStep(tickCombo,'tick',7,'tick:7',state);assert.equal(step.fire,true);state=step.next;
assert.equal(G.combinationStep(tickCombo,'tick',7,'tick:7',state).fire,false,'same scheduled input does not replay completion');
state=G.combinationStep(tickCombo,'tick',14,'tick:14',state).next;
state=G.combinationStep(tickCombo,'tick',21,'tick:21',state).next;
assert.equal(G.combinationStep(tickCombo,'eat',22,'eat:22',state).fire,true,'repeated periods in all mode still supply only the tick member');
const any={...tickCombo,eventMode:'any'};
assert.equal(G.combinationStep(any,'tick',7,'tick:7').fire,true);assert.equal(G.combinationStep(any,'tick',8,'tick:8').fire,false);
const ordered={...tickCombo,event:'tick',events:['tick','eat','tick'],eventMode:'ordered'};
state=G.combinationStep(ordered,'tick',7,'tick:7').next;assert.equal(state.cursor,1);
state=G.combinationStep(ordered,'tick',14,'tick:14',state).next;assert.equal(state.cursor,1,'wrong ordered member follows the existing restart rule');
state=G.combinationStep(ordered,'eat',15,'eat:15',state).next;assert.equal(G.combinationStep(ordered,'tick',21,'tick:21',state).fire,true);
const dailyOrdered={...tickCombo,event:'day',events:['day','tick'],eventMode:'ordered',ticks:20};state=G.combinationStep(dailyOrdered,'day',24000,'day:24000').next;assert.equal(G.combinationStep(dailyOrdered,'tick',24000,'tick:24000',state).fire,true,'same-time daily/period input follows the server day-then-tick ordering');
assert.notEqual(G.combinationStep({...tickCombo,ticks:14},'eat',1,'eat:1').next.signature,G.combinationStep(tickCombo,'eat',1,'eat:1').next.signature,'changing period invalidates old collection semantics');

const region={subject:'actor',shape:'dimension',origin:'fixed',dimension:'minecraft:overworld',minX:0,minY:0,minZ:0,maxX:16,maxY:256,maxZ:16,centerX:0,centerY:64,centerZ:0,radius:16};
const defs=[{id:'world.result',domain:'world'}];
function makeBoard(kind='world'){
  return {id:'global',name:'周期组合',camera:{x:0,y:0,zoom:1},form:'base',event:'eat',scope:'event',timerElapsed:0,simulationSerial:0,nodes:[
    {id:'root',type:'object',name:'全局规则',x:0,y:0,kind,props:{},slots:[]},structuredClone(tickCombo),
    {id:'out',type:'effect',name:'世界结果',x:500,y:0,effect:'add',target:'world',ref:'world.result',value:1,text:'',enabled:true,color:'#ffffff'}
  ],edges:[{id:'first',from:'root',to:'trigger',port:'next'},{id:'last',from:'trigger',to:'out',port:'next'}]};
}
for(const kind of ['world','player']){const b=makeBoard(kind);assert.equal(G.validate(b,defs),true);assert.equal(G.globalCombination(b),true);assert.equal(G.periodicCombinationError(b),null);}
for(const kind of ['block','entity']){
  const b=makeBoard(kind);assert.equal(G.validate(b,defs),true,'unsupported execution remains a saveable draft');
  assert.match(G.periodicCombinationError(b),/真实动作/);
  const read=()=>{throw Error('unsupported periodic flow must fail before reading values');};
  assert.equal(G.evaluate(b,read,'tick').chosen.length,0);assert.match(G.evaluate(b,read,'tick').error,/真实动作/);
  assert.ok(G.conflicts(b).some(i=>i.kind==='error'&&/真实动作/.test(i.message)));
}
const mixed=makeBoard();mixed.nodes.push({id:'item',type:'object',name:'物品',x:0,y:200,kind:'item',props:{},slots:[]});assert.equal(G.globalCombination(mixed),false);
const mergedPlayers=makeBoard();mergedPlayers.scope='all';assert.match(G.evaluate(mergedPlayers,()=>0,'tick').error,/按玩家分别累计/);
const multipleTriggers=makeBoard();multipleTriggers.nodes.push({...structuredClone(tickCombo),id:'second'});multipleTriggers.edges.push({id:'parallel',from:'root',to:'second',port:'next'});assert.equal(G.evaluate(multipleTriggers,()=>0,'tick').error,undefined,'parallel trigger entries are supported');
const scripted=makeBoard();scripted.nodes.push({id:'code',type:'script',name:'代码',x:500,y:200,source:'',published:'',enabled:true});scripted.edges.push({id:'script',from:'trigger',to:'code',port:'next'});assert.equal(G.evaluate(scripted,()=>0,'tick').error,undefined,'script proposal path is supported');
const legacyWindow=makeBoard();legacyWindow.nodes[1].mounts={timer:window};assert.equal(G.validate(legacyWindow,defs),true);
const clipboardBoard=makeBoard();let ids=0;const pasted=G.paste(clipboardBoard,G.copy(clipboardBoard,['trigger','out']),()=> 'copy-'+ ++ids,defs);assert.equal(pasted.nodes.length,2,'a detached global trigger can still be copied/pasted as a draft');
console.log('PASS global periodic contracts: positive gameTime multiples, action windows unchanged, any/all/ordered, draft validation, context restrictions and copy/paste');

function harness(){
  const board=makeBoard(),listeners={},read=()=>8,notices=[];
  const env={model:{view:'canvas',actor:'a',observer:'a',world:{'world.result':0},players:{a:{},b:{}},variables:defs,canvas:{boardId:board.id,boards:[board]}},
    cBoard:()=>env.model.canvas.boards[0],cCurrent:()=>env.cBoard().nodes[1],cRead:read,cTargetPlayer:()=>env.model.actor,
    RFNativeAttributes:require('./features/effects/native-attributes.cjs'),RFGraph:G,RFTriggerMounts:M,clone:structuredClone,structuredClone,document:{addEventListener(type,fn){(listeners[type]??=[]).push(fn);}},
    root:{inert:false,addEventListener(){}},cScriptBusy:false,cCommit:fn=>fn(),cInspector(){},cPreview(){},snapshot(){},render(){},persist(){},announce:message=>notices.push(message),
    cSimulateComponents(){},cBag:target=>target==='world'?env.model.world:env.model.players[env.model.actor],
    cScriptEvaluation:async(b,who)=>{env.model.actor=who;return {who,result:G.evaluate(b,read,b.event)};},
    cEvents:Object.fromEntries(G.combinationEvents.map(event=>[event,event])),cSources:{},esc:String,cRangeDefaults:()=>structuredClone(region),
    opts:rows=>rows.map(([value,label])=>`<option value="${value}">${label}</option>`).join(''),
    numberFrom(el,options={}){const value=Number(el.value);return Number.isFinite(value)&&(!options.integer||Number.isSafeInteger(value))&&(!options.positive||value>0)?value:null;}
  };
  read.position=()=>({x:0,y:64,z:0,dimension:env.dimension||'minecraft:overworld'});read.resolveTarget=target=>target==='world'?'world':env.model.actor;
  env.RFVariableBounds=require('./features/variables/variable-bounds.cjs');vm.createContext(env);for(const file of ['features/triggers/canvas-trigger-mounts.js','features/workspace/canvas-project.js','features/world/canvas-time-world.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,file),'utf8'),env);require('./test-trigger-ui.cjs')(env);require('./test-trigger-quota-ui.cjs')(env);
  return {env,listeners,notices,board:()=>env.cBoard(),trigger:()=>env.cCurrent(),run:async(event,time,actor='a')=>{env.model.actor=actor;env.cBoard().event=event;env.cBoard().timerElapsed=time;await vm.runInContext('cRunProject()',env);}};
}
(async()=>{
  const h=harness(),{env}=h;
  assert.ok(vm.runInContext('cCombinationChoices(cCurrent()).includes("tick")',env));
  let html=vm.runInContext('cTriggerEventInspector(cCurrent())+cTriggerEventEditor(cCurrent(),Math.max(0,(cCurrent().events||[cCurrent().event]).indexOf("tick")))',env);assert.match(html,/data-c-combination="ticks"/);assert.match(html,/max="2147483647"/);assert.match(html,/每次周期到点都会执行/);assert.match(html,/不是时间窗内连续通过/);assert.match(html,/先每天、后周期/);assert.match(html,/不会因经过 tick 自动发出/);assert.match(html,/不逐周期写组合进度/);
  assert.equal(env.cRead.acceptTrigger({...h.trigger(),event:'tick'}),false,'old simulation interval selector is deliberately not 7');
  await h.run('eat',1,'a');let before=JSON.stringify(h.board().triggerRuntime);
  await h.run('tick',6);assert.equal(JSON.stringify(h.board().triggerRuntime),before,'not due does not collect either player');assert.equal(env.model.world['world.result'],0);
  await h.run('tick',7);assert.equal(env.model.world['world.result'],1,'A completes, B only collects its own periodic member');
  await h.run('tick',7);assert.equal(env.model.world['world.result'],1,'repeated button press cannot resend the scheduled period');
  await h.run('eat',7,'a');await h.run('tick',7);assert.equal(env.model.world['world.result'],1,'an intervening action cannot replay the same period');
  await h.run('eat',8,'b');assert.equal(env.model.world['world.result'],2,'B finishes its own collection');
  await h.run('tick',22);assert.equal(env.model.world['world.result'],2,'jumping past 14 and 21 does not backfill those periods');
  await h.run('tick',28);assert.equal(env.model.world['world.result'],3,'next actual period completes A separately');
  before=JSON.stringify(env.model);for(let i=0;i<10;i++)G.evaluate(h.board(),env.cRead,'tick');assert.equal(JSON.stringify(env.model),before,'frame previews never dispatch or persist a periodic input');

  const anyH=harness();anyH.trigger().eventMode='any';await anyH.run('tick',7);assert.equal(anyH.env.model.world['world.result'],2,'ANY periodic input fires once for each online simulated player');await anyH.run('tick',7);assert.equal(anyH.env.model.world['world.result'],2);await anyH.run('tick',14);assert.equal(anyH.env.model.world['world.result'],4);
  const dailyH=harness();Object.assign(dailyH.trigger(),dailyOrdered);await dailyH.run('day',24000,'a');await dailyH.run('day',24000,'b');await dailyH.run('tick',24000);assert.equal(dailyH.env.model.world['world.result'],2,'explicit day for each actor then the shared scheduled tick matches the server ordering');
  const delayed=harness();delayed.trigger().mounts={timer:structuredClone(delay),range:{enabled:true,mode:'inside',region:structuredClone(region)}};
  await delayed.run('eat',1,'a');await delayed.run('tick',7);assert.equal(delayed.env.model.world['world.result'],0);await delayed.run('tick',10);assert.equal(delayed.env.model.world['world.result'],1,'delay resumes at a non-period time without creating another periodic member');await delayed.run('tick',10);assert.equal(delayed.env.model.world['world.result'],1);
  const ranged=harness();ranged.trigger().mounts={range:{enabled:true,mode:'inside',region:structuredClone(region)}};ranged.env.dimension='minecraft:the_nether';await ranged.run('tick',7);assert.equal(ranged.env.model.world['world.result'],0);assert.equal(Object.keys(ranged.board().triggerRuntime).length,0);ranged.env.dimension='minecraft:overworld';await ranged.run('eat',8);assert.equal(ranged.env.model.world['world.result'],0,'entering range later cannot backfill a missed period');await ranged.run('tick',14);assert.equal(ranged.env.model.world['world.result'],1);
  const windowed=harness();windowed.trigger().mounts={window:{enabled:true,startTick:1000,endTick:1100}};windowed.board().worldDayTime=1000;await windowed.run('eat',1);const windowProgress=JSON.stringify(windowed.board().triggerRuntime);windowed.board().worldDayTime=12000;await windowed.run('tick',7);assert.equal(JSON.stringify(windowed.board().triggerRuntime),windowProgress,'closed window neither collects the scheduled input nor clears prior members');windowed.board().worldDayTime=1000;await windowed.run('tick',7);assert.equal(windowed.env.model.world['world.result'],0,'reopening the same sampled tick cannot replay it');await windowed.run('tick',8);assert.equal(windowed.env.model.world['world.result'],0,'open window cannot synthesize an off-period input');await windowed.run('tick',14);assert.equal(windowed.env.model.world['world.result'],1);
  const windowDelay=harness();windowDelay.trigger().mounts={window:{enabled:true,startTick:1000,endTick:1100},timer:structuredClone(delay),range:{enabled:true,mode:'inside',region:structuredClone(region)}};windowDelay.board().worldDayTime=1000;await windowDelay.run('eat',1);await windowDelay.run('tick',7);windowDelay.board().worldDayTime=12000;await windowDelay.run('tick',10);assert.equal(windowDelay.env.model.world['world.result'],1,'accepted global combination delay finishes outside the window, at a non-period time');
  const expires=harness();expires.trigger().eventWindow=10;expires.trigger().mounts={window:{enabled:true,startTick:1000,endTick:1100}};expires.board().worldDayTime=1000;await expires.run('eat',1);expires.board().worldDayTime=12000;await expires.run('tick',7);expires.board().worldDayTime=1000;await expires.run('tick',14);assert.equal(expires.env.model.world['world.result'],0,'expiry uses real elapsed ticks, not just time inside the daily window');await expires.run('eat',15);assert.equal(expires.env.model.world['world.result'],1);
  const firstTick=harness();Object.assign(firstTick.trigger(),{event:'tick',events:['tick','eat'],eventMode:'ordered',mounts:{window:{enabled:true,startTick:22000,endTick:2000}}});firstTick.board().worldDayTime=23999;await firstTick.run('tick',7);firstTick.board().worldDayTime=24000;await firstTick.run('eat',8);assert.equal(firstTick.env.model.world['world.result'],1,'tick-first combination accepts the same context-aware window as action-first');

  h.board().nodes[0].kind='block';assert.equal(vm.runInContext('cCombinationChoices(cCurrent()).includes("tick")',env),true);await h.run('tick',35);assert.match(h.notices.at(-1),/未执行.*真实动作/);h.board().nodes[0].kind='world';
  let invalid='';const input={dataset:{cCombination:'ticks'},type:'number',value:'14',hasAttribute:name=>name==='data-c-combination',setCustomValidity:message=>invalid=message,reportValidity(){}};
  for(const fn of h.listeners.change)fn({target:input,stopImmediatePropagation(){}});assert.equal(h.trigger().ticks,14);assert.equal(h.board().triggerRuntime,undefined,'editing the interval resets collected preview inputs');
  input.value='0';for(const fn of h.listeners.change)fn({target:input,stopImmediatePropagation(){}});assert.equal(h.trigger().ticks,14,'invalid period cannot silently become the default');
  input.value='4294967297';for(const fn of h.listeners.change)fn({target:input,stopImmediatePropagation(){}});assert.equal(h.trigger().ticks,14);assert.match(invalid,/1–2147483647/);
  vm.runInContext('cTriggerAttach(cCurrent(),"timer");cTriggerEditing={id:cCurrent().id,kind:"timer"}',env);assert.equal(h.trigger().mounts.timer.mode,'delay');html=vm.runInContext('cTriggerInspector(cCurrent())',env);assert.match(html,/整个组合完成后延迟一次/);assert.doesNotMatch(html,/data-c-window-param="enabled"/);assert.doesNotMatch(html,/value="window"/);assert.doesNotMatch(html,/value="interval"/);
  h.board().periodicSimulationTick=14;for(const fn of h.listeners.click)fn({target:{closest:selector=>selector.includes('data-c-time-action')?{dataset:{cTimeAction:'reset'}}:null},stopImmediatePropagation(){}});assert.equal(h.board().periodicSimulationTick,undefined);assert.equal(h.board().timerElapsed,0);
  const oldWindow=harness();oldWindow.trigger().events=['eat','attack'];oldWindow.trigger().mounts={timer:structuredClone(window)};const preserved=JSON.stringify(oldWindow.board());vm.runInContext('cTriggerEventInspector(cCurrent());cTriggerEditing={id:cCurrent().id,kind:"timer"};cTriggerInspector(cCurrent())',oldWindow.env);assert.equal(JSON.stringify(oldWindow.board()),preserved,'opening the existing action-window combination does not rewrite its draft');
  console.log('PASS global periodic UI: per-player dispatch, same-clock dedup after actions, no catch-up, pure preview, interval editor, range, completion delay and explicit clock reset');
})().catch(error=>{console.error(error);process.exitCode=1;});
