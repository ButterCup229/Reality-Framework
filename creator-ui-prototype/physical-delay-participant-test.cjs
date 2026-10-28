const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),M=require('./features/triggers/trigger-mount-engine.cjs');
const region={subject:'target',shape:'sphere',origin:'self',dimension:'*',radius:5,minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0};
function harness(kind='block'){
  const board={id:'physical-delay',event:'interact',timerElapsed:0,simulationSerial:0,nodes:[
    {id:'root',type:'object',kind,props:{}},
    {id:'trigger',type:'trigger',event:'interact',players:{mode:'range',region:structuredClone(region)},mounts:{timer:{enabled:true,mode:'delay',unit:'tick',ticks:5,exit:'continue'}}},
    {id:'out',type:'effect',effect:'add',target:'world',ref:'world.result',value:1}
  ],edges:[{from:'root',to:'trigger',port:'next'},{from:'trigger',to:'out',port:'next'}]},read=()=>0;
  const env={model:{view:'canvas',actor:'a',observer:'a'},cRead:read,cBoard:()=>board,cCurrent:()=>board.nodes[1],cTargetPlayer:()=>env.target||'b',RFNativeAttributes:require('./features/effects/native-attributes.cjs'),RFGraph:G,RFTriggerMounts:M,document:{addEventListener(){}},structuredClone,esc:String,opts:rows=>rows.map(r=>r[1]).join('|')};
  read.acceptTrigger=()=>true;read.position=s=>({x:s==='self'?0:env.outside?20:2,y:0,z:0,dimension:'minecraft:overworld'});
  env.RFVariableBounds=require('./features/variables/variable-bounds.cjs');vm.createContext(env);vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-trigger-mounts.js'),'utf8'),env);
  function run(event,time,actor=env.model.actor,target=env.target||'b',inputSerial=null){
    board.event=event;board.timerElapsed=time;board.simulationSerial=inputSerial??board.simulationSerial+1;env.model.actor=actor;env.target=target;board.targetPlayer=target;
    vm.runInContext('cTriggerTransitions=new Map()',env);const result=G.evaluate(board,read,event);board.triggerRuntime??={};for(const [key,state] of vm.runInContext('cTriggerTransitions',env))board.triggerRuntime[key]=state;vm.runInContext('cTriggerTransitions=null',env);return result.chosen.length;
  }
  return {board,env,read,trigger:board.nodes[1],run,states:()=>Object.values(board.triggerRuntime||{}),waits:()=>Object.values(board.triggerRuntime||{}).filter(s=>s.due!==undefined||s.delay?.due!==undefined)};
}

for(const kind of ['block','entity']){
  const h=harness(kind);assert.equal(h.run('interact',10,'a','b'),0);assert.equal(h.run('interact',10,'c','b'),0);assert.equal(h.waits().length,2,kind+' participants must not occupy each other\'s target wait');
  assert.deepEqual(h.waits().map(s=>[s.participant,s.actor,s.target]).sort(),[['a','a','b'],['c','c','b']]);
  assert.equal(h.run('interact',11,'a','b'),0);assert.ok(h.waits().every(s=>s.due===15),'repeated actions while waiting do not restart or queue');
  assert.equal(h.run('tick',15,'a','c'),0,'another recipient cannot steal the wait');h.env.model.observer='c';assert.equal(h.run('tick',15,'a','b'),1,'observer is not a participant');assert.equal(h.waits().length,1);assert.equal(h.run('tick',15,'a','b'),0);assert.equal(h.run('tick',15,'c','b'),1,'second participant receives its independent completion');assert.equal(h.waits().length,0);

  const combo=harness(kind),second=kind==='block'?'break':'hurt';Object.assign(combo.trigger,{events:['interact',second],eventMode:'all'});
  assert.equal(combo.run('interact',20,'a','b'),0);assert.equal(combo.run(second,20,'c','b'),0,'C cannot borrow A first step');assert.equal(combo.run(second,20,'a','b'),0);assert.equal(combo.run('interact',20,'c','b'),0);assert.equal(combo.waits().length,2,'both combinations complete in the same tick without sharing progress');
  assert.equal(combo.run('tick',25,'a','b'),1);assert.equal(combo.run('tick',25,'c','b'),1);assert.equal(combo.run('tick',25,'c','b'),0);

  const automatic=harness(kind);automatic.trigger.event='enter_range';automatic.trigger.mounts.range={enabled:true,mode:'enter',region:structuredClone(region)};automatic.env.outside=true;assert.equal(automatic.run('tick',30,'a','b'),0);automatic.env.outside=false;assert.equal(automatic.run('tick',31,'a','b'),0);assert.equal(automatic.waits().length,1);
  assert.equal(automatic.waits()[0].participant,null);assert.equal(automatic.waits()[0].actor,null);automatic.env.model.observer='c';assert.equal(automatic.run('tick',36,'c','b'),1,'automatic waits do not acquire the last preview actor as participant');assert.equal(automatic.run('tick',36,'a','b'),0);
  const periodic=harness(kind);periodic.trigger.events=['interact','tick'];periodic.trigger.eventMode='all';assert.equal(G.periodicCombinationError(periodic.board),null,'physical periodic combinations are supported');
}

// An entity may produce two distinct action members in one tick. A repeated member is not a new hit.
const sameTick=harness('entity');Object.assign(sameTick.trigger,{events:['interact','hurt','interact'],eventMode:'ordered'});
assert.equal(sameTick.run('interact',40,'a'),0);assert.equal(sameTick.run('hurt',40,'a'),0);assert.equal(sameTick.run('interact',40,'a'),0);assert.equal(sameTick.waits().length,0,'intervening member cannot make same-tick duplicate count again');assert.equal(sameTick.run('interact',41,'a'),0);assert.equal(sameTick.waits().length,1);assert.equal(sameTick.run('tick',46,'a'),1);
const roots=harness('entity');Object.assign(roots.trigger,{event:'attack',events:['attack','hurt','attack'],eventMode:'ordered'});roots.run('attack',42,'a','b',100);roots.run('hurt',42,'a','b',100);roots.run('attack',42,'a','b',100);assert.equal(roots.waits().length,0,'same root event chain cannot feed the same member twice');roots.run('attack',42,'a','b',101);assert.equal(roots.waits().length,1,'another genuine top-level hit at the same tick remains an independent input');

// Range attack participant uses the actual hit selector, but actor effect identity remains absent.
const attack=harness('entity');Object.assign(attack.trigger,{events:['interact','attack'],eventMode:'all'});
assert.equal(attack.run('interact',50,'a','b'),0);assert.equal(attack.run('attack',50,'a','b'),0);assert.equal(attack.waits().length,1);assert.equal(attack.waits()[0].participant,'a');assert.equal(attack.waits()[0].actor,null);assert.equal(attack.waits()[0].target,'b');assert.equal(attack.waits()[0].actualEvent,'attack');assert.equal(attack.run('tick',55,'c','b'),0,'a different actual hit participant cannot steal this wait');assert.equal(attack.run('tick',55,'a','b'),1);
const actionLast=harness('entity');Object.assign(actionLast.trigger,{event:'attack',events:['attack','interact'],eventMode:'all'});actionLast.run('attack',60,'a','b');actionLast.run('interact',60,'a','b');assert.equal(actionLast.waits()[0].actor,'a','actor comes from the actual completing action, not every event listed on the trigger');assert.equal(actionLast.run('tick',65,'a','b'),1);

// Direct attacks use the actual hit recipient; meaningless actor/observer selectors cannot split them.
const hit=harness('entity');hit.trigger.event='attack';hit.trigger.players={mode:'target'};hit.run('attack',70,'a','b');hit.run('attack',70,'a','c');assert.equal(hit.waits().length,2);assert.ok(hit.waits().every(s=>s.actor===null&&s.participant===s.target));hit.env.model.observer='c';assert.equal(hit.run('tick',75,'c','b'),1);assert.equal(hit.run('tick',75,'b','c'),1);
const selfOnly=harness('entity');selfOnly.trigger.event='attack';selfOnly.trigger.players={mode:'none'};selfOnly.run('attack',80,'a','b');selfOnly.run('attack',80,'c','b');assert.equal(selfOnly.waits().length,2);assert.ok(selfOnly.waits().every(s=>s.actor===null&&s.target===null));assert.equal(selfOnly.run('tick',85,'a','b'),1);assert.equal(selfOnly.run('tick',85,'c','b'),1);

// State without a recorded participant is not guessed into a new physical waiting identity.
const legacy=harness('block');legacy.board.triggerRuntime={'trigger:target:b':{due:5,time:0,actor:'a',target:'b',owner:'root'}};assert.equal(legacy.run('tick',5,'a','b'),0);assert.match(vm.runInContext('cPhysicalLegacyWaitWarning()',legacy.env),/旧预览等待缺少来源.*重新计时/);assert.ok(legacy.board.triggerRuntime['trigger:target:b'],'legacy preview data remains available until explicit user reset');

function projectHarness(kind){
  const h=harness(kind),env=h.env;Object.assign(env.model,{canvas:{boardId:h.board.id,boards:[h.board]},world:{'world.result':0},players:{a:{'player.result':0},b:{'player.result':0}}});
  Object.assign(env,{clone:structuredClone,cScriptBusy:false,root:{inert:false,addEventListener(){}},snapshot(){},render(){},persist(){},announce(){},cPreview(){},cSimulateComponents(){},cResolvedObject:n=>({props:n.props}),
    cBag:target=>target==='world'?env.model.world:env.model.players[target==='target'?env.cTargetPlayer():env.model.actor],
    cScriptEvaluation:async(b,who)=>{env.model.actor=who;return {who,result:G.evaluate(b,h.read,b.event)};}});
  h.read.resolveTarget=target=>target==='world'?'world':target==='target'?'player:'+env.cTargetPlayer():'player:'+env.model.actor;
  for(const file of ['features/workspace/canvas-project.js','features/world/canvas-time-world.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,file),'utf8'),env);require('./test-trigger-quota-ui.cjs')(env);
  h.execute=async(event,time,actor='a',target='b')=>{h.board.event=event;h.board.timerElapsed=time;h.board.targetPlayer=target;env.target=target;env.model.actor=actor;await vm.runInContext('cRunProject()',env);};return h;
}
(async()=>{
  for(const kind of ['block','entity']){
    const h=projectHarness(kind);h.board.scope='all';h.board.nodes.push({id:'player-out',type:'effect',effect:'add',target:'target',ref:'player.result',value:1});h.board.edges.push({from:'trigger',to:'player-out',port:'next'});
    await h.execute('interact',100);assert.equal(h.waits().length,2);await h.execute('tick',105);assert.equal(h.env.model.world['world.result'],2,kind+' explicit A/B comparison must not fold distinct participants into one world output');assert.equal(h.env.model.players.b['player.result'],2);await h.execute('tick',105);assert.equal(h.env.model.world['world.result'],2);
    const manual=projectHarness(kind);manual.run('interact',110,'a','b');manual.run('interact',110,'c','b');await manual.execute('tick',115,'a','b');assert.equal(manual.env.model.world['world.result'],1);assert.equal(manual.waits().length,1,'event scope does not auto-dispatch another physical participant');
    const immediate=projectHarness(kind);delete immediate.trigger.mounts;immediate.board.scope='all';await immediate.execute('interact',120);assert.equal(immediate.env.model.world['world.result'],2,'ordinary physical actions keep distinct A/B world outputs too');
  }
  const targetOnly=projectHarness('entity');targetOnly.board.scope='all';targetOnly.trigger.event='attack';targetOnly.trigger.players={mode:'target'};targetOnly.board.nodes.push({id:'player-out',type:'effect',effect:'add',target:'target',ref:'player.result',value:1});targetOnly.board.edges.push({from:'trigger',to:'player-out',port:'next'});await targetOnly.execute('attack',130);assert.equal(targetOnly.waits().length,1);await targetOnly.execute('tick',135);assert.equal(targetOnly.env.model.world['world.result'],1,'A/B selector cannot duplicate the same actual hit participant');assert.equal(targetOnly.env.model.players.b['player.result'],1);
  const absentActor=projectHarness('entity');delete absentActor.trigger.mounts;absentActor.trigger.event='attack';absentActor.trigger.players={mode:'target'};Object.assign(absentActor.board.nodes[2],{target:'actor',ref:'player.result'});await absentActor.execute('attack',140);
  assert.match(vm.runInContext('cLastResult',absentActor.env),/没有玩家发起者/);assert.equal(absentActor.env.model.players.a['player.result'],0,'real hit participant does not create an actor effect role');
  const absentTarget=projectHarness('block');delete absentTarget.trigger.mounts;absentTarget.trigger.players={mode:'none'};Object.assign(absentTarget.board.nodes[2],{target:'target',ref:'player.result'});await absentTarget.execute('interact',150);
  assert.match(vm.runInContext('cLastResult',absentTarget.env),/没有选中目标玩家/);assert.equal(absentTarget.env.model.players.b['player.result'],0,'meaningless target selector never receives an unselected effect');
  console.log('PASS physical delayed preview: participant/actor/target separation, concurrent waits, native-click/root-input dedup, independent same-tick hits, automatic null identity, explicit A/B outputs and unchanged periodic boundary');
})().catch(error=>{console.error(error);process.exitCode=1;});
