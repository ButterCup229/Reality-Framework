const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
function harness(kind='item'){
  const trigger={id:'t',type:'trigger',event:'interact',players:{mode:'none'},mounts:{timer:{enabled:true,mode:'interval',ticks:2,unit:'second',exit:'cancel'}}};
  const board={id:'board',name:'gate',event:'interact',nodes:[{id:'root',type:'object',kind,props:{}},trigger,{id:'out',type:'effect',effect:'add',target:'world',ref:'test:score',value:1}],edges:[{from:'root',to:'t',port:'next'},{from:'t',to:'out',port:'next'}]};
  const env={RFGraph:G,RFTriggerMounts:M,cEvents:{interact:'互动'},model:{actor:'a',observer:'a',view:'canvas'},cBoard:()=>board,cCurrent:()=>trigger,cTargetPlayer:()=>env.target||env.model.actor,clone:structuredClone,document:{addEventListener(){}},esc:String,opts:()=>'',cField:()=>''};
  const read=()=>0;read.acceptTrigger=()=>true;read.position=()=>({x:0,y:0,z:0,dimension:'minecraft:overworld'});env.cRead=read;
  vm.createContext(env);vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-trigger-mounts.js'),'utf8'),env);const execute=code=>vm.runInContext(code,env);require('./test-trigger-ui.cjs')(env);
  function run(event,now,actor='a'){
    env.model.actor=actor;board.event=event;board.timerElapsed=now;board.simulationSerial=(board.simulationSerial||0)+1;execute('cTriggerTransitions=new Map()');const result=G.evaluate(board,read,event);
    for(const [key,state]of execute('cTriggerTransitions')){board.triggerRuntime??={};board.triggerRuntime[key]=state;}execute('cTriggerTransitions=null');if(result.error)throw Error(result.error);return result.chosen.length;
  }
  return {trigger,board,env,read,execute,run};
}
for(const kind of ['item','block','entity']){
  const h=harness(kind),t=h.trigger;assert.doesNotThrow(()=>h.execute('cValidateTriggerMounts(cCurrent())'));
  assert.equal(h.run('interact',0),0);assert.equal(h.run('interact',39),0);assert.equal(h.run('tick',40),0,'no pending click can become a clock event');assert.equal(h.run('interact',40),1);assert.equal(h.run('interact',40,'b'),1,'another participant is not suppressed');assert.equal(h.run('interact',41),0);assert.equal(h.run('tick',80),0);assert.equal(h.run('interact',80),1);
  if(kind==='item')assert.equal(h.run('interact',80),1,'a second real item action in the same tick keeps its own event identity');
  t.mounts.window={enabled:true,startTick:22000,endTick:2000};h.board.worldDayTime=12000;assert.equal(h.run('interact',120),0);h.board.worldDayTime=1000;assert.equal(h.run('interact',121),0,'day-time changes do not satisfy elapsed gate');assert.equal(h.run('interact',160),1);
  t.mounts.range={enabled:true,mode:'inside',region:{subject:'self',shape:'dimension',dimension:'minecraft:the_nether',origin:'fixed',minX:0,minY:0,minZ:0,maxX:16,maxY:16,maxZ:16,centerX:0,centerY:0,centerZ:0,radius:16}};assert.equal(h.run('interact',200),0);t.mounts.range.region.dimension='minecraft:overworld';assert.equal(h.run('interact',240),1,kind+' spatial gate at valid clock point');
  assert.equal(Object.values(h.board.triggerRuntime||{}).some(s=>s.due!==undefined),false,'no delay is created');
  const before=JSON.stringify(h.board);assert.match(h.execute('cTriggerEventInspector(cCurrent())+cTriggerEventEditor(cCurrent(),Math.max(0,(cCurrent().events||[cCurrent().event]).indexOf("tick")))'),/不是.*冷却/);assert.equal(JSON.stringify(h.board),before,'inspector is read-only');
  t.events=['interact'];t.eventMode='any';assert.throws(()=>h.execute('cValidateTriggerMounts(cCurrent())'),/独立真实动作/);delete t.events;delete t.eventMode;
  t.event='change';assert.throws(()=>h.execute('cValidateTriggerMounts(cCurrent())'));
}
const h=harness();h.trigger.mounts.timer.enabled=false;assert.equal(h.run('interact',1),1,'disabled parameters restore the ordinary action');
const old=M.step(h.trigger.mounts,{event:'interact',baseEvent:'interact',now:1});assert.equal(old.fire,true);
const globalMount={timer:{enabled:true,mode:'interval',ticks:20,unit:'tick',exit:'cancel'}};const first=M.step(globalMount,{event:'interact',baseEvent:'interact',now:20});assert.equal(first.fire,true);assert.equal(M.step(globalMount,{event:'interact',baseEvent:'interact',now:20},first.next).fire,false,'existing global duplicate policy unchanged');
console.log('ACTION_INTERVAL_PREVIEW_PASS item/block/entity exact input timing, no queued clicks, A/B, daily window, range, disabled controls and read-only inspector');
