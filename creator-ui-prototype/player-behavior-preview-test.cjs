const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const defs=[{id:'behavior:skill',domain:'player'},{id:'behavior:world',domain:'world'}];
const board=()=>({id:'behavior',name:'玩家行为',enabled:true,values:{},camera:{x:0,y:0,zoom:1},nodes:[
  {id:'root',name:'玩家',type:'object',kind:'player',props:{},values:{},slots:[],x:0,y:0},
  {id:'gate',name:'能力不足',type:'check',priority:10,mode:'all',conditions:[{source:'actor',ref:'behavior:skill',op:'<',right:'number',value:20},{source:'world',ref:'behavior:world',op:'>',right:'number',value:0}],x:100,y:0},
  {id:'deny',name:'禁止破坏',type:'effect',effect:'behavior',target:'actor',behaviorAction:'break_block',behaviorDecision:'deny',value:1,text:'',enabled:true,color:'#ffffff',x:200,y:0}
],edges:[{id:'a',from:'root',to:'gate',port:'next'},{id:'b',from:'gate',to:'deny',port:'yes'}]});
const read=(value,world=1)=>Object.assign((source,id)=>source==='world'?world:value,{resolveTarget:source=>source==='actor'?'player:a':source});
let b=board(),before=structuredClone(b);G.validate(b,defs);assert.equal(G.playerBehaviorError(b),null);assert.deepEqual(G.triggerChainIssues(b),[]);
let result=G.evaluate(b,read(10));assert.equal(result.chosen[0].node.behaviorDecision,'deny');assert.deepEqual(b,before);
assert.equal(G.evaluate(b,read(50)).chosen.length,0,'current value, no stored grant');
assert.equal(G.evaluate(b,read(10,0)).chosen.length,0,'world condition participates');
assert.equal(G.evaluate(b,read(undefined)).chosen.length,0,'missing binding is not zero');
b.nodes[1].conditions[0].op='missing';assert.equal(G.evaluate(b,read(undefined)).chosen.length,1,'explicit missing can deny');
b=board();b.nodes.push({...b.nodes[2],id:'pickup',name:'禁止拾取',behaviorAction:'pickup_item'});b.edges.push({id:'p',from:'gate',to:'pickup',port:'yes'});
assert.equal(G.evaluate(b,read(10)).chosen.length,2);assert.ok(!G.conflicts(b).some(i=>i.kind==='error'),'different actions do not conflict');
b.nodes.push({...b.nodes[2],id:'allow',name:'允许破坏',behaviorDecision:'allow'});b.edges.push({id:'c',from:'gate',to:'allow',port:'yes'});
result=G.evaluate(b,read(10));assert.equal(result.behaviorConflicts.length,1);assert.equal(result.chosen.find(p=>p.node.behaviorAction==='break_block').node.behaviorDecision,'deny');assert.ok(G.conflicts(b).some(i=>i.kind==='error'),'same-priority disagreement is visible');
b.nodes.push({...structuredClone(b.nodes[1]),id:'higher',priority:20});b.edges.find(e=>e.to==='allow').from='higher';b.edges.push({id:'high',from:'root',to:'higher',port:'next'});
result=G.evaluate(b,read(10));assert.equal(result.behaviorConflicts.length,0);assert.equal(result.chosen.find(p=>p.node.behaviorAction==='break_block').node.behaviorDecision,'allow');
b=board();b.nodes.push({id:'marker',name:'实时检查',type:'trigger',event:'sustain',x:50,y:0});b.edges[0].to='marker';b.edges.push({id:'m',from:'marker',to:'gate',port:'next'});assert.equal(G.playerBehaviorError(b),null);assert.equal(G.evaluate(b,read(10),'attack').chosen.length,1);
b.nodes.at(-1).event='attack';assert.match(G.playerBehaviorError(b),/触发后计时/);assert.ok(G.evaluate(b,read(10)).error);
for(const source of ['observer','self']){b=board();b.nodes[1].conditions[0].source=source;assert.match(G.playerBehaviorError(b),/实际操作玩家/);}
b=board();b.nodes[1].conditions[0].source='target';b.nodes[2].target='target';before=structuredClone(b);
assert.equal(G.playerBehaviorError(b),null);G.validate(b,defs);
assert.equal(G.evaluate(b,Object.assign((role)=>role==='target'?100:role==='world'?1:10,read(10)) ).chosen[0].node.behaviorDecision,'deny');
assert.deepEqual(b,before,'target alias is compiled, never rewrites saved authoring choices');
b=board();b.nodes[2].effect='glow';b.nodes.push({...board().nodes[2],id:'behavior'});b.edges.push({id:'mix',from:'gate',to:'behavior',port:'yes'});assert.match(G.playerBehaviorError(b),/不存在历史事件发起者/);
b=board();b.nodes[0].props={skinSource:'original',skinAvoidRepeat:true};assert.equal(G.playerBehaviorError(b),null);b.nodes[0].props.skinSource='online_random';assert.equal(G.playerBehaviorError(b),null,'root skin and behavior use separate compiled branches');
b=board();b.enabled=false;assert.equal(G.evaluate(b,read(10)).chosen.length,0);
for(const action of G.behaviorActions.keys.filter(k=>k!=='break_block')){
  b=board();b.nodes[2].behaviorAction=action;G.validate(b,defs);assert.equal(G.playerBehaviorError(b),null);
  assert.equal(G.evaluate(b,read(10)).chosen[0].node.behaviorAction,action);
  assert.equal(G.evaluate(b,read(30)).chosen.length,0,'contact gate recovers with current values');
}
b=board();b.nodes[2].behaviorAction='hurt_player';b.nodes.push({...b.nodes[2],id:'collision',behaviorAction:'entity_collision',behaviorDecision:'allow'});b.edges.push({id:'collision',from:'gate',to:'collision',port:'yes'});
result=G.evaluate(b,read(10));assert.equal(result.chosen.length,2);assert.equal(result.behaviorConflicts.length,0,'attack contact and body collision are independent');
console.log('PASS player behavior preview: current actor/world, missing bindings, independent actions, priority/conflict, pure realtime marker, role/mixed-flow protection; no writes');
const group=(ids=[],conditions=[])=>({enabled:true,mode:'all',ids,conditions});
const targetRead=(target,id='minecraft:player')=>Object.assign((source,key)=>source==='target'?target:source==='world'?1:10,{resolveTarget:source=>'player:'+source,behaviorTargetId:()=>id,behaviorTargetPlayer:()=>id==='minecraft:player'});
b=board();b.nodes[2].behaviorAction='hurt_player';b.nodes[2].behaviorTargets={whitelist:group([],[{source:'target',ref:'behavior:skill',op:'has',right:'number',value:0}]),blacklist:group([],[{source:'target',ref:'behavior:skill',op:'>=',right:'number',value:30}])};G.validate(b,defs);before=structuredClone(b);
for(const [value,expect] of [[undefined,'deny'],[20,'allow'],[30,'deny']])assert.equal(G.evaluate(b,targetRead(value)).chosen[0].node.behaviorDecision,expect);
assert.deepEqual(b,before,'simulation must not rewrite author decisions');
b.nodes[2].behaviorTargets.whitelist.conditions[0].source='actor';assert.throws(()=>G.validate(b,defs),/目标玩家/);
b=board();b.nodes[2].behaviorAction='block_contact';b.nodes[2].behaviorDecision='allow';b.nodes[2].behaviorTargets={whitelist:group(['minecraft:stone','minecraft:chest']),blacklist:group(['minecraft:chest'])};G.validate(b,defs);
for(const [id,expect] of [['minecraft:stone','allow'],['minecraft:chest','deny'],['minecraft:dirt','deny']])assert.equal(G.evaluate(b,targetRead(undefined,id)).chosen[0].node.behaviorDecision,expect);
b.nodes[2].behaviorTargets.whitelist.ids=[];assert.equal(G.evaluate(b,targetRead(undefined,'minecraft:stone')).chosen[0].node.behaviorDecision,'deny');
b.nodes[2].behaviorTargets.whitelist.enabled=false;assert.equal(G.evaluate(b,targetRead(undefined,'minecraft:dirt')).chosen[0].node.behaviorDecision,'allow');
b.nodes[2].behaviorTargets.blacklist.enabled=false;b.nodes[2].behaviorAction='move';G.validate(b,defs);assert.equal(G.evaluate(b,read(10)).chosen[0].node.behaviorDecision,'allow','disabled stored IDs do not re-enable a list');
b.nodes[2].behaviorTargets.whitelist.enabled=true;assert.throws(()=>G.validate(b,defs),/没有外部目标/);
console.log('PASS target whitelist/blacklist preview: real target values, overlap denial, enabled empty whitelist, block IDs, no actor substitution, no draft mutation');
for(const action of ['eat_item','drink_item','drop_item']){
  b=board();b.nodes[2].behaviorAction=action;b.nodes[2].behaviorTargets={whitelist:group(['minecraft:apple'])};
  G.validate(b,defs);assert.equal(G.evaluate(b,targetRead(undefined,'minecraft:apple')).chosen[0].node.behaviorDecision,'allow');
  assert.equal(G.evaluate(b,targetRead(undefined,'minecraft:potion')).chosen[0].node.behaviorDecision,'deny');
}
for(const action of ['sprint','sneak']){
  b=board();b.nodes[2].behaviorAction=action;b.nodes[2].behaviorTargets={whitelist:group(['minecraft:player'])};
  assert.throws(()=>G.validate(b,defs),/没有外部目标/);
}
const java=require('node:fs').readFileSync(require('node:path').join(__dirname,'../reality-framework-next/core/src/main/java/com/reality/core/creator/player/CanvasPlayerBehavior.java'),'utf8');
assert.deepEqual([...java.matchAll(/[A-Z_]+\("([a-z_]+)"\)/g)].map(m=>m[1]),G.behaviorActions.keys,'editor and runtime keys/bit positions remain aligned');
