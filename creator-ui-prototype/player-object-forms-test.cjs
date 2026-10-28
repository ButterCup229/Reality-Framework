const assert=require('node:assert/strict'),test=require('node:test'),G=require('./features/workspace/canvas-engine.cjs');
const edge=(from,to,port='next',mount=false)=>({id:from+'-'+to,from,to,port,...(mount?{mount:true}:{})});
function board(event=true){return {id:'forms',name:'Player forms',nodes:[
  {id:'a',type:'object',kind:'player',name:'A',props:{},slots:[]},
  {id:'health',type:'function',name:'生命',parentId:'a',ability:'health',enabled:true,params:{health:30}},
  ...(event?[{id:'first',type:'trigger',event:'use',name:'右键'}]:[]),
  {id:'check',type:'check',name:'条件',mode:'all',priority:10,conditions:[{source:'actor',ref:'qa:power',op:'>=',right:'number',value:2}]},
  {id:'b',type:'object',kind:'player',name:'B',props:{},slots:[]},
  {id:'attrs',type:'function',name:'玩家属性',parentId:'b',ability:'player_attributes',enabled:true,params:{armor:8,attackRange:6,blockRange:9}},
  {id:'next',type:'trigger',event:'use',name:'B右键'},
  {id:'out',type:'effect',effect:'add',target:'actor',name:'增加',ref:'qa:power',value:1}],
  edges:[edge('a','health','next',true),...(event?[edge('a','first'),edge('first','check')]:[edge('a','check')]),edge('check','b','yes'),edge('b','attrs','next',true),edge('b','next'),edge('next','out')]};}
test('player forms publish without the obsolete unique-object or global-function error',()=>{
  for(const b of [board(),board(false)]){assert.equal(G.playerBehaviorError(b),null);assert.equal(G.playerDisplayError(b),null);assert.deepEqual(G.triggerChainIssues(b),[]);}
});
test('same action changes form but does not execute destination input',()=>{
  const b=board();let r=G.evaluate(b,()=>2,'use');assert.equal(r.error,undefined);assert.deepEqual(r.chosen.map(p=>p.node.stageNode),['b']);assert(!r.active.includes('next'));
  b.simObjectStages={a:'b'};r=G.evaluate(b,()=>0,'use');assert.equal(r.error,undefined);assert.deepEqual(r.chosen.map(p=>p.node.id),['out']);assert.deepEqual(r.objects.map(p=>p.node.id),['b']);
});
test('condition-only player form recomputes and attributes remain attached to their object',()=>{
  const b=board(false);assert.deepEqual(G.evaluate(b,()=>2,'change').objects.map(p=>p.node.id),['b']);assert.deepEqual(G.evaluate(b,()=>0,'change').objects.map(p=>p.node.id),['a']);
  b.nodes.find(n=>n.id==='attrs').params.armor=-1;assert.match(G.playerDisplayError(b),/非负/);
});
test('mobility and environment abilities validate real player graphs and reject invalid ranges',()=>{
  const b=board(false),mobility={id:'mobility',type:'function',name:'移动',parentId:'b',ability:'player_mobility',enabled:true,params:{jumpStrength:.8,stepHeight:1.2,gravity:-.02,safeFallDistance:8,fallDamageMultiplier:.5,sneakingSpeed:.6}},environment={id:'environment',type:'function',name:'环境',parentId:'b',ability:'player_survival',enabled:true,params:{oxygenBonus:4,submergedMiningSpeed:1,waterMovementEfficiency:.8,burningTime:.5,explosionKnockbackResistance:.7}};
  b.nodes.push(mobility,environment);b.edges.push(edge('b','mobility','next',true),edge('b','environment','next',true));
  assert.equal(G.playerDisplayError(b),null);assert.equal(G.playerBehaviorError(b),null);assert.deepEqual(G.triggerChainIssues(b),[]);
  assert.deepEqual(G.evaluate(b,()=>2,'change').objects.map(p=>p.node.id),['b']);
  for(const [key,value] of [['gravity',-2],['stepHeight',11],['sneakingSpeed',2],['jumpStrength',NaN]]){const before=mobility.params[key];mobility.params[key]=value;assert.ok(G.playerDisplayError(b),key);mobility.params[key]=before;}
  environment.params.unknown=1;assert.ok(G.playerDisplayError(b));delete environment.params.unknown;
  environment.params.explosionKnockbackResistance=1.1;assert.ok(G.playerDisplayError(b));
});
