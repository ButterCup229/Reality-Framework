const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path'),G=require('./features/workspace/canvas-engine.cjs');
const combo={id:'t',type:'trigger',event:'eat',events:['eat','attack','drop'],eventMode:'all',eventWindow:0};
for(const events of [['eat','drop','attack'],['drop','attack','eat'],['attack','eat','drop']]){
  let state;for(let i=0;i<events.length;i++){const r=G.combinationStep(combo,events[i],i,String(i),state);assert.equal(r.fire,i===2);state=r.next;}
  assert.equal(G.combinationStep(combo,events[2],2,'2',state).fire,false);
  assert.equal(G.combinationStep(combo,events[2],3,'3',state).fire,false);
}
let state=G.combinationStep(combo,'eat',20,'a').next;
assert.equal(G.combinationStep(combo,'eat',21,'b',state).fire,false);
const ordered={...combo,eventMode:'ordered',events:['eat','eat']};
state=G.combinationStep(ordered,'eat',1,'a').next;
assert.equal(G.combinationStep(ordered,'eat',1,'a',state).fire,false);
assert.equal(G.combinationStep(ordered,'eat',2,'b',state).fire,true);
const expiring={...combo,events:['eat','attack'],eventWindow:10};state=G.combinationStep(expiring,'eat',20,'a').next;
assert.equal(G.combinationStep(expiring,'attack',30,'b',state).fire,true);
assert.equal(G.combinationStep(expiring,'attack',31,'b',state).fire,false);
assert.equal(G.combinationStep(expiring,'attack',10,'b',state).fire,false);
assert.throws(()=>G.combinationConfig({...combo,events:['eat','eat']}));assert.throws(()=>G.combinationConfig({...combo,eventWindow:1.5}));
assert.equal(G.combinationConfig({...combo,events:['tick']}).ticks,20);assert.throws(()=>G.combinationConfig({...combo,events:['sustain']}));
const board={id:'b',name:'b',camera:{x:0,y:0,zoom:1},timerElapsed:0,simulationSerial:0,nodes:[{id:'root',type:'object',kind:'item',name:'r',x:0,y:0,props:{appearance:'minecraft:apple'},slots:[]},{...combo,name:'combo',x:1,y:1},{id:'out',type:'effect',effect:'add',target:'self',ref:'item.energy',value:1}],edges:[{from:'root',to:'t',port:'next'},{from:'t',to:'out',port:'next'}]};
const read=()=>8;read.acceptTrigger=()=>true;
const env={RFVariableBounds:require('./features/variables/variable-bounds.cjs'),model:{view:'canvas',actor:'a'},cRead:read,cBoard:()=>board,RFNativeAttributes:require('./features/effects/native-attributes.cjs'),RFGraph:G,RFTriggerMounts:require('./features/triggers/trigger-mount-engine.cjs'),document:{addEventListener(){}},clone:structuredClone};vm.createContext(env);vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-trigger-mounts.js'),'utf8'),env);
function run(event){board.simulationSerial++;vm.runInContext('cTriggerTransitions=new Map()',env);const result=G.evaluate(board,read,event);board.triggerRuntime??={};for(const [key,value] of vm.runInContext('cTriggerTransitions',env))board.triggerRuntime[key]=value;vm.runInContext('cTriggerTransitions=null',env);return result;}
assert.equal(run('eat').chosen.length,0);let before=JSON.stringify(board.triggerRuntime);
for(let i=0;i<10000;i++)G.evaluate(board,read,'attack');assert.equal(JSON.stringify(board.triggerRuntime),before,'rendering does not collect events');
assert.equal(run('drop').chosen.length,0);assert.equal(run('attack').chosen.length,1);
assert.equal(run('attack').chosen.length,0);assert.equal(run('eat').chosen.length,0);assert.equal(run('drop').chosen.length,1);
// Different object-card owners do not share the same trigger's accumulated state.
board.triggerRuntime={};board.simulationSerial++;
vm.runInContext('cTriggerTransitions=new Map();cRead.acceptTriggerEvent(cBoard().nodes[1],"eat",0,"owner-a")',env);
for(const [key,value] of vm.runInContext('cTriggerTransitions',env))board.triggerRuntime[key]=value;
assert.equal(vm.runInContext('cRead.acceptTriggerEvent(cBoard().nodes[1],"attack",0,"owner-b")',env),false);
// Static conflict checking includes every possible completion event, not just the first.
const conflict=structuredClone(board);conflict.nodes[2].effect='set';conflict.nodes.push({id:'attack',type:'trigger',event:'attack'},{id:'other',type:'effect',effect:'set',target:'self',ref:'item.energy',value:2});conflict.edges.push({from:'root',to:'attack',port:'next'},{from:'attack',to:'other',port:'next'});
assert.ok(G.conflicts(conflict).some(p=>p.a==='out'&&p.b==='other'));
console.log('PASS event combinations: any/all/order, exact window, duplicates, pure preview, real simulation commit, owner separation and conservative conflicts');
// A completed combination may wait; frame previews must not schedule or consume the wait.
env.RFTriggerMounts=require('./features/triggers/trigger-mount-engine.cjs');board.triggerRuntime={};board.nodes[1].mounts={timer:{enabled:true,mode:'delay',unit:'tick',ticks:5,exit:'continue'}};
board.timerElapsed=0;assert.equal(run('eat').chosen.length,0);assert.equal(run('attack').chosen.length,0);assert.equal(run('drop').chosen.length,0);
before=JSON.stringify(board.triggerRuntime);board.timerElapsed=5;
assert.equal(G.evaluate(board,read,'tick').chosen.length,1);assert.equal(JSON.stringify(board.triggerRuntime),before);
assert.equal(run('tick').chosen.length,1);assert.equal(run('tick').chosen.length,0);
// Previously accepted prefix is not rechecked after an event starts its delay.
const gate={id:'gate',type:'check',mode:'all',priority:8,conditions:[{source:'self',ref:'item.energy',op:'>',right:'number',value:5}]};board.nodes.push(gate);board.edges=board.edges.filter(e=>e.from!=='root');board.edges.push({from:'root',to:'gate',port:'next'},{from:'gate',to:'t',port:'yes'});
board.triggerRuntime={};board.timerElapsed=10;run('eat');run('attack');run('drop');board.timerElapsed=15;
const lowered=()=>0;Object.assign(lowered,read);assert.equal(G.evaluate(board,lowered,'tick').chosen.length,1);
console.log('PASS combination+delay: no immediate fire, pure wait preview, one completion and frozen pre-trigger acceptance');
// Global rules have per-player accumulators too; actors cannot complete each other's events.
board.nodes[0].kind='world';board.nodes[1].events=['eat','attack'];board.nodes[1].eventMode='all';delete board.nodes[1].mounts;board.triggerRuntime={};
env.model.actor='a';assert.equal(run('eat').chosen.length,0);env.model.actor='b';assert.equal(run('attack').chosen.length,0);env.model.actor='a';assert.equal(run('attack').chosen.length,1);
assert.ok(vm.runInContext('cCombinationChoices().includes("day")',env));board.nodes[0].kind='item';assert.equal(vm.runInContext('cCombinationChoices().includes("day")',env),false);
console.log('PASS global combination preview: A/B isolated, rule-only event options separated from item events');
board.nodes[0].kind='world';board.triggerRuntime={};board.nodes[1].mounts={timer:{enabled:true,mode:'delay',unit:'tick',ticks:5,exit:'continue'}};
env.model.actor='a';board.timerElapsed=20;run('eat');run('attack');
env.model.actor='b';run('eat');board.timerElapsed=25;assert.equal(run('tick').chosen.length,0,'B cannot execute A wait');
env.model.actor='a';assert.equal(run('tick').chosen.length,1);assert.equal(run('tick').chosen.length,0);
board.timerElapsed=30;run('eat');run('attack');vm.runInContext('cToggleBoardEnabled()',env);assert.equal(board.enabled,false);assert.equal(board.triggerRuntime,undefined);
vm.runInContext('cToggleBoardEnabled()',env);assert.equal(board.enabled,true);board.timerElapsed=40;assert.equal(run('tick').chosen.length,0,'toggle cancels original wait');
assert.equal(run('attack').chosen.length,0,'no old unfinished round after toggle');
console.log('PASS global delay preview: original actor, one completion, toggle clears progress and pending wait');
(async()=>{
  board.triggerRuntime={};board.timerElapsed=50;board.nodes[2].target='world';board.nodes[2].ref='world.result';
  env.model.actor='a';run('eat');run('attack');env.model.actor='b';run('attack');run('eat');
  env.model.canvas={boards:[board]};env.model.world={'world.result':0};board.event='tick';board.timerElapsed=55;
  Object.assign(env,{cScriptBusy:false,root:{inert:false,addEventListener(){}},snapshot(){},render(){},persist(){},cSimulateComponents(){},cBag:()=>env.model.world,
    cScriptEvaluation:async(b,who)=>{env.model.actor=who;return {who,result:G.evaluate(b,read,b.event)};}});read.resolveTarget=()=> 'world';
  for(const file of ['features/workspace/canvas-project.js','features/world/canvas-time-world.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,file),'utf8'),env);require('./test-trigger-quota-ui.cjs')(env);
  await vm.runInContext('cRunProject()',env);assert.equal(env.model.world['world.result'],2,'two personal completions each produce their own world output');
  await vm.runInContext('cRunProject()',env);assert.equal(env.model.world['world.result'],2,'same waits cannot replay');
  board.triggerRuntime={};board.timerElapsed=60;board.nodes.push({id:'personal-output',type:'effect',effect:'add',target:'actor',ref:'player.result',name:'个人结果',value:1});board.edges.push({from:'t',to:'personal-output',port:'next'});
  env.model.actor='a';run('eat');run('attack');env.model.actor='b';run('eat');run('attack');board.timerElapsed=65;
  env.model.world['world.result']=0;env.model.players={a:{},b:{'player.result':0}};
  env.cBoard=()=>env.model.canvas.boards[0];env.cBag=target=>target==='world'?env.model.world:env.model.players[env.model.actor];
  await vm.runInContext('cRunProject()',env);assert.equal(env.model.world['world.result'],1,'A failed output rolls back only A; B can complete');assert.equal(env.model.players.b['player.result'],1);
  assert.ok(Object.values(env.cBoard().triggerRuntime).some(s=>s.actor==='a'&&s.delay?.due!==undefined),'A retains its failed wait');
  env.model.players.a['player.result']=0;env.cBoard().timerElapsed=70;await vm.runInContext('cRunProject()',env);
  assert.equal(env.model.world['world.result'],2);assert.equal(env.model.players.a['player.result'],1);assert.equal(env.model.players.b['player.result'],1);
  console.log('PASS actual project simulation: two personal waits mature together without collapsing their world outputs');
  console.log('PASS personal output failure: A retains wait, B commits independently, recovered A completes once');
})().catch(error=>{console.error(error);process.exitCode=1;});
