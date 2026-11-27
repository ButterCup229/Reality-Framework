const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const G=require('./features/workspace/canvas-engine.cjs'),C=require('./features/triggers/conditional-clocks.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
function harness(kind='player'){
  const root={id:'root',type:'object',kind,props:{}},check={id:'check',type:'check',mode:'all',priority:0,conditions:[{source:'actor',ref:'test:gate',op:'>',right:'number',value:0}]},trigger={id:'t',type:'trigger',event:'tick',ticks:90};
  const board={id:'board',name:'condition',scope:'event',nodes:[root,check,trigger,{id:'out',type:'effect',effect:'add',target:'world',ref:'test:out',value:1}],edges:[{from:'root',to:'check',port:'next'},{from:'check',to:'t',port:'yes'},{from:'t',to:'out',port:'next'}]};
  const values={a:0,b:0},env={RFGraph:G,RFConditionalClocks:C,RFTriggerMounts:M,model:{actor:'a'},cBoard:()=>board,cTargetPlayer:()=>env.model.actor,document:{addEventListener(){}},clone:structuredClone};
  const read=(source,ref)=>ref==='test:gate'?values[env.model.actor]:0;read.acceptTrigger=()=>true;read.position=()=>({x:0,y:0,z:0,dimension:'minecraft:overworld'});env.cRead=read;vm.createContext(env);
  for(const file of ['canvas-trigger-mounts.js','canvas-conditional-clocks.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers',file),'utf8'),env);
  const run=code=>vm.runInContext(code,env);
  function sample(now,actor='a',commit=true){board.timerElapsed=now;env.model.actor=actor;board.event='tick';run('cObserveConditionalClocks();cTriggerTransitions=new Map()');const r=G.evaluate(board,read,'tick');assert.equal(r.error,undefined);if(commit)for(const [k,v] of run('cTriggerTransitions'))(board.triggerRuntime??={})[k]=v;run('cTriggerTransitions=null');return r.chosen.length;}
  return {board,trigger,check,values,env,run,sample};
}
for(const kind of ['player']){
  const h=harness(kind);assert.equal(h.sample(40),0);h.values.a=1;assert.equal(h.sample(47),0);h.values.b=1;assert.equal(h.sample(60,'b'),0);h.values.a=2;assert.equal(h.sample(70),0);assert.equal(h.sample(90),0,'world phase must not fire');assert.equal(h.sample(136),0);
  assert.equal(h.sample(137,'a',false),1);assert.equal(h.sample(137),1,'read-only preview does not consume');assert.equal(h.sample(137),0,'committed pulse cannot repeat');assert.equal(h.sample(149,'b'),0);assert.equal(h.sample(150,'b'),1,'recipient independent');
  h.values.a=0;h.sample(151);h.values.a=1;h.sample(152);assert.equal(h.sample(227),0);assert.equal(h.sample(242),1,'false cancels full wait');
  assert.equal(h.sample(0),0,'clock reset cancels');assert.equal(h.sample(89),0);assert.equal(h.sample(90),1);
}
{
  const h=harness('item');h.values.a=1;h.values.b=1;h.sample(5);assert.equal(h.sample(90),0);assert.equal(h.sample(95),1);assert.equal(h.sample(96,'b'),0);assert.equal(h.sample(180,'b'),0);assert.equal(h.sample(186,'b'),1,'new holder waits a full period');assert.equal(h.sample(187,'a'),0,'transferring back cannot revive A old start');
}
{
  const h=harness();h.values.a=1;h.trigger.events=['tick','jump'];h.trigger.eventMode='any';assert.equal(h.sample(5),0);assert.equal(h.sample(90),0);assert.equal(h.sample(95),1,'combined periodic input uses conditional deadline');
}
{
  const h=harness();h.values.a=1;h.trigger.mounts={timer:{enabled:true,mode:'delay',ticks:10,unit:'tick',exit:'cancel'}};h.sample(5);assert.equal(h.sample(90),0);assert.equal(h.sample(95),0);assert.equal(h.sample(104),0);assert.equal(h.sample(105),1,'explicit delay starts after complete conditional period');
}
{
  const h=harness();h.board.edges.find(e=>e.from==='check').port='no';const p=C.plan(h.board,h.trigger,G);assert.equal(p.open(h.env.cRead),true);h.values.a=1;assert.equal(p.open(h.env.cRead),false);h.board.nodes.push({id:'earlier',type:'trigger',event:'jump'});h.board.edges[0].from='earlier';assert.equal(C.plan(h.board,h.trigger,G),null,'sequential event sources keep their authored semantics');
}
console.log('CONDITIONAL_CLOCKS_PASS preview integration, 90 ticks, A/B, true changes, cancel/reopen, reset, any, delay and no-branch');
