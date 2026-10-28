const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
const mounts={window:{enabled:true,startTick:22000,endTick:2000}};
for(const event of ['change','sustain']){
  assert.doesNotThrow(()=>M.validateEvent(event,mounts,{reactiveWindow:true}));
  assert.throws(()=>M.validateEvent(event,mounts));
  for(const mode of ['delay','interval'])assert[event==='change'&&mode==='delay'?'doesNotThrow':'throws'](()=>M.validateEvent(event,{...mounts,timer:{enabled:true,mode,unit:'tick',ticks:5,exit:'continue'}},{reactiveWindow:true}));
  assert.throws(()=>M.validateEvent(event,{timer:{enabled:true,mode:'window',unit:'tick',ticks:5,exit:'continue',windowStart:0,windowEnd:23999}},{reactiveWindow:true}));
  const sample=(day,input=event)=>M.step(mounts,{event:input,baseEvent:event,now:10,worldDayTime:day,reactiveWindow:true});
  assert.equal(sample(21999).fire,false);assert.equal(sample(22000).fire,true);assert.equal(sample(24000).fire,true);assert.equal(sample(26000).fire,true);assert.equal(sample(26001).fire,false);
  assert.equal(sample(22000,'tick').fire,false,'opening the gate does not synthesize a reactive event');
}
function harness(kind,event,form='held'){
  const root={id:'root',name:'root',type:'object',kind,props:{},slots:[]},t={id:'t',name:'trigger',type:'trigger',event,watchMode:'all',watches:[],mounts:structuredClone(mounts)};
  const target=['world','player'].includes(kind)?'actor':'self';
  const out={id:'out',name:'out',type:'effect',effect:event==='sustain'?'buff':'add',target,ref:'score',value:1,text:'test:boost',duration:20,enabled:true};
  const b={id:'board',name:'reactive',scope:'all',form,camera:{x:0,y:0,zoom:1},timerElapsed:10,worldDayTime:1000,nodes:[root,t,out],edges:[{from:'root',to:'t',port:'next'},{from:'t',to:'out',port:'next'}]};
  for(const n of b.nodes){n.x=0;n.y=0;}
  const read=()=>8;read.acceptTrigger=()=>true;
  const env={model:{view:'canvas',actor:'a'},cRead:read,cBoard:()=>b,cCurrent:()=>t,RFGraph:G,RFTriggerMounts:M,document:{addEventListener(){}},clone:structuredClone,cCommit:fn=>fn(),cInspector(){},announce(){},esc:String,cEvents:{change:'数值改变',sustain:'持续检查'},opts:()=>'',cWatchEditor:()=>''};
  vm.createContext(env);vm.runInContext(fs.readFileSync(__dirname+'/features/triggers/canvas-trigger-mounts.js','utf8'),env);require('./test-trigger-ui.cjs')(env);
  return {b,t,root,out,env,validate:()=>vm.runInContext('cValidateTriggerMounts(cCurrent())',env),run(day,input=event){b.worldDayTime=day;b.timerElapsed++;vm.runInContext('cTriggerTransitions=new Map()',env);const r=G.evaluate(b,read,input);b.triggerRuntime??={};for(const [key,state] of vm.runInContext('cTriggerTransitions',env))b.triggerRuntime[key]=state;vm.runInContext('cTriggerTransitions=null',env);return r;}};
}
for(const event of ['change','sustain'])for(const kind of ['world','player','item','block','entity']){
  const h=harness(kind,event),draft=JSON.stringify(h.b.nodes);
  assert.doesNotThrow(h.validate);assert.equal(h.run(21999).chosen.length,0);assert.equal(h.run(22000,'tick').chosen.length,0);assert.equal(h.run(22000).chosen.length,1,kind+' '+event);
  assert.equal(h.run(2001).chosen.length,0);assert.equal(h.run(24000).chosen.length,1);assert.equal(JSON.stringify(h.b.nodes),draft);
  const notice=vm.runInContext('cTriggerEventInspector(cCurrent())+cTriggerEventEditor(cCurrent(),Math.max(0,(cCurrent().events||[cCurrent().event]).indexOf("tick")))',h.env);assert.match(notice,event==='change'?/防循环连锁/:/自然到期/);
}
const dropped=harness('item','change','ground');assert.doesNotThrow(dropped.validate);assert.equal(dropped.run(22000).chosen.length,1);
dropped.out.target='actor';assert.equal(dropped.run(22000).chosen.length,0,'dropped item still cannot borrow an actor');
const outlet=harness('item','change');outlet.b.nodes.push({id:'fn',type:'function',ability:'tick',enabled:true});outlet.b.edges[0].from='fn';outlet.b.edges.push({from:'root',to:'fn',port:'next'});assert.doesNotThrow(outlet.validate);
const disabled=harness('item','change');disabled.t.mounts.window.enabled=false;assert.doesNotThrow(disabled.validate);assert.equal(disabled.run(12000).chosen.length,1);assert.equal(disabled.t.mounts.window.startTick,22000);
const groundSustain=harness('item','sustain','ground');assert.doesNotThrow(groundSustain.validate);assert.equal(groundSustain.run(22000).chosen.length,1);groundSustain.out.target='actor';assert.equal(groundSustain.run(22000).chosen.length,0);const invalidItem=harness('item','sustain');invalidItem.out.target='target';assert.ok(invalidItem.run(22000).error);invalidItem.out.target='self';invalidItem.out.effect='add';assert.ok(invalidItem.run(22000).error);
console.log('REACTIVE_TIME_WINDOW_PASS changes and sustained states, all supported contexts, inclusive midnight, no synthetic input, disabled preservation and ground/player boundaries');
for(const [kind,form]of [['world','held'],['item','held'],['block','held'],['entity','held'],['item','ground']]){
  const h=harness(kind,'change',form);h.t.mounts.timer={enabled:true,mode:'delay',unit:'tick',ticks:3,exit:'continue'};
  assert.doesNotThrow(h.validate);assert.equal(h.run(1000).chosen.length,0);assert.equal(h.run(12000,'tick').chosen.length,0);assert.equal(h.run(12000,'tick').chosen.length,0);
  assert.equal(h.run(12000,'tick').chosen.length,1,kind+'/'+form+' accepted change survives closing daily window');assert.equal(h.run(12000,'tick').chosen.length,0,'idle clock does not synthesize next change');
}
console.log('CHANGE_DELAY_PREVIEW_PASS manual change input, persistent wait, closed window and no synthetic repeat in all source categories');
