const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
function harness(ability='eat',kind='item'){
  const root={id:'root',type:'object',kind,props:{},slots:[]},fn={id:'fn',type:'function',ability,parentId:'root',enabled:true,params:{timerMode:'once',timeUnit:'tick',interval:7,delay:3,repeat:0,dayTime:23000,windowStart:0,windowEnd:23999}};
  const t={id:'t',type:'trigger',event:ability,mounts:{timer:{enabled:true,mode:'delay',ticks:5,unit:'tick',exit:'continue'},window:{enabled:true,startTick:22000,endTick:2000}}};
  const source=['world','player'].includes(kind)?'world':'self';
  const before={id:'pre',type:'check',mode:'all',priority:4,conditions:[{source,ref:'energy',op:'>',right:'number',value:0}]},after={id:'post',type:'check',mode:'all',priority:9,conditions:[{source,ref:'energy',op:'<',right:'number',value:10}]};
  const out=id=>({id,type:'effect',effect:'add',target:'world',ref:'energy',value:1});
  const b={id:'function-time',form:'held',timerElapsed:0,worldDayTime:1000,simulationSerial:0,nodes:[root,fn,before,t,after,out('out'),out('immediate')],edges:[['root','fn'],['fn','pre'],['pre','t','yes'],['t','post'],['post','out','yes'],['fn','immediate']].map(([from,to,port='next'])=>({from,to,port}))};
  let value=8;const read=()=>value;read.acceptTrigger=()=>true;read.position=()=>({x:0,y:0,z:0,dimension:'minecraft:overworld'});
  const env={model:{view:'canvas',actor:'a'},cBoard:()=>b,cCurrent:()=>t,cRead:read,RFGraph:G,RFTriggerMounts:M,cTargetPlayer:()=> 'b',document:{addEventListener(){}},clone:structuredClone,cCommit:fn=>fn(),cInspector(){},announce(){},esc:String};
  vm.createContext(env);for(const file of ['features/world/canvas-time-world.js','features/triggers/canvas-trigger-mounts.js'])vm.runInContext(fs.readFileSync(__dirname+'/'+file,'utf8'),env);
  read.acceptFunction=(n,event)=>event===n.ability&&(n.ability!=='tick'||vm.runInContext('cTimerDue(cBoard().nodes.find(n=>n.id==="fn"))',env));
  return {b,t,fn,env,setValue:v=>value=v,validate:()=>vm.runInContext('cValidateTriggerMounts(cCurrent())',env),run(now,event=ability,day=1000){
    b.timerElapsed=now;b.worldDayTime=day;b.simulationSerial++;vm.runInContext('cTriggerTransitions=new Map()',env);const r=G.evaluate(b,read,event);assert.equal(r.error,undefined);
    b.triggerRuntime??={};for(const [key,state]of vm.runInContext('cTriggerTransitions',env))b.triggerRuntime[key]=state;vm.runInContext('cTriggerTransitions=null',env);
    if(r.active.includes('fn')&&ability==='tick'){const s=(b.timerRuns??={}).fn??={count:0};s.count++;s.last=now;if(fn.params.timerMode==='daily')s.day=Math.floor(day/24000);}
    return r.chosen.map(e=>e.node.id);
  }};
}
const action=harness();assert.doesNotThrow(action.validate);assert.deepEqual(action.run(1),['immediate']);action.setValue(0);assert.deepEqual(action.run(6,'tick',12000),['out'],'accepted prefix is frozen and daily window may close');assert.deepEqual(action.run(6,'tick'),[]);assert.deepEqual(action.run(7),['immediate'],'false prefix cannot create a future click');
action.setValue(8);assert.deepEqual(action.run(8),['immediate']);action.setValue(20);assert.deepEqual(action.run(13,'tick'),[],'suffix checks current values');
for(const kind of ['item','block','entity','world','player']){
  const h=harness('tick',kind);assert.doesNotThrow(h.validate);assert.deepEqual(h.run(2),[]);assert.deepEqual(h.run(3),['immediate']);assert.equal(h.b.timerRuns.fn.count,1);
  assert.deepEqual(h.run(7),[]);h.setValue(0);assert.deepEqual(h.run(8,'tick',12000),['out'],'wait resumes off cadence and without replaying the capability');assert.equal(h.b.timerRuns.fn.count,1);assert.deepEqual(h.run(20),[]);
  const closed=harness('tick',kind);assert.deepEqual(closed.run(3,'tick',12000),['immediate']);assert.deepEqual(closed.run(20,'tick'),[],'opening a window cannot revive an already consumed once clock');
  const daily=harness('tick',kind);daily.fn.params.timerMode='daily';assert.deepEqual(daily.run(7,'tick',23000),['immediate']);assert.deepEqual(daily.run(12,'tick',0),['out']);assert.deepEqual(daily.run(13,'tick',23000),[]);assert.deepEqual(daily.run(24007,'tick',47000),['immediate']);
  h.t.mounts.timer.mode='interval';assert.throws(h.validate,/第二个周期/);assert.ok(G.triggerChainIssues(h.b).length);
  delete h.t.mounts.timer;vm.runInContext('cTriggerAttach(cCurrent(),"timer")',h.env);assert.equal(h.t.mounts.timer.mode,'delay','adding a wait on a clock outlet never adds a second cadence');
}
const next=harness();next.t.event='attack';assert.doesNotThrow(next.validate);assert.deepEqual(next.run(1,'eat'),['immediate']);assert.deepEqual(next.run(2,'attack'),[]);assert.deepEqual(next.run(7,'tick'),['out'],'a different event follows the capability, then its explicit delay');
const disabled=harness();disabled.fn.enabled=false;assert.deepEqual(disabled.run(1),[]);assert.deepEqual(disabled.run(10,'tick'),[]);
for(const explicit of [false,true]){
  const h=harness('tick');delete h.t.mounts;
  if(!explicit)h.t.event='use_air';else{h.b.nodes.push({id:'later',type:'trigger',event:'use_air'});const output=h.b.edges.find(e=>e.from==='post');output.to='later';h.b.edges.push({from:'later',to:'out',port:'next'});}
  assert.deepEqual(h.run(2,'tick'),[]);assert.deepEqual(h.run(3,'tick'),['immediate']);assert.equal(h.b.timerRuns.fn.count,1);
  h.setValue(0);assert.deepEqual(h.run(4,'use_air'),[]);h.setValue(8);assert.deepEqual(h.run(5,'use_air'),['out']);assert.equal(h.b.timerRuns.fn.count,1,'later action never replays the source timer');
  assert.deepEqual(h.run(6,'use_air'),[]);assert.deepEqual(h.run(20,'tick'),[],'a consumed once clock cannot restart the completed sequence');
}
const unary=harness('tick');unary.t.events=['tick'];unary.t.eventMode='all';assert.deepEqual(unary.run(3),['immediate']);assert.deepEqual(unary.run(8,'tick',12000),['out'],'one-member matching combination shares its actual capability input');
const clocks=harness('tick');delete clocks.t.mounts;clocks.b.nodes.push({id:'later',type:'trigger',event:'tick',ticks:7});clocks.b.edges.find(e=>e.from==='post').to='later';clocks.b.edges.push({from:'later',to:'out',port:'next'});
assert.deepEqual(clocks.run(3,'tick'),['immediate']);assert.deepEqual(clocks.run(6,'tick'),[]);assert.deepEqual(clocks.run(7,'tick'),['out'],'downstream interval does not inherit the consumed once source');assert.equal(clocks.b.timerRuns.fn.count,1);assert.deepEqual(clocks.run(14,'tick'),[]);
const audience=harness('tick','world');audience.b.timerElapsed=3;
vm.runInContext(fs.readFileSync(__dirname+'/features/workspace/canvas-mounts.js','utf8'),audience.env);
audience.env.activeResult={objects:[{node:{id:'root'}}],active:['fn']};audience.env.lines=[];
vm.runInContext('cSimulateComponents(cBoard(),activeResult,"a",lines);cSimulateComponents(cBoard(),activeResult,"b",lines)',audience.env);
assert.equal(audience.b.timerRuns.fn.count,1,'all-player preview consumes one source pulse, not one per recipient');
audience.b.timerElapsed=10;vm.runInContext('cSimulateComponents(cBoard(),activeResult,"a",lines)',audience.env);assert.equal(audience.b.timerRuns.fn.count,2);
console.log('PASS function timing: source cadence, window, delay, prefix/suffix, siblings, no replay, daily identity, inactive capability');
