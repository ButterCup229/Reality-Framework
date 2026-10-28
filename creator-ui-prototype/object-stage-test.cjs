const assert=require('node:assert/strict'),test=require('node:test'),G=require('./features/workspace/canvas-engine.cjs');
const object=(id,item)=>({id,type:'object',kind:'item',name:id,props:{appearance:'minecraft:'+item},slots:[]});
const edge=(from,to,port='next')=>({id:from+'-'+to,from,to,port});
function board(){return {id:'stages',nodes:[object('a','stone'),{id:'t',type:'trigger',event:'use'},
  {id:'check',type:'check',mode:'all',priority:10,conditions:[{source:'world',ref:'world.time',op:'>=',right:'number',value:2}]},
  object('b','apple'),object('c','bread'),{id:'next',type:'trigger',event:'use'},
  {id:'out',type:'effect',effect:'add',target:'world',ref:'world.time',value:1}],
  edges:[edge('a','t'),edge('t','check'),edge('check','b','yes'),edge('check','c','no'),edge('b','next'),edge('next','out')]};}
function result(b,value,event='use'){const r=G.evaluate(b,()=>value,event);assert.equal(r.error,undefined);assert.deepEqual(r.blocked,[]);return r;}
test('item events save a new phase and never fire the next object on the same input',()=>{
  const b=board();assert.deepEqual(G.triggerChainIssues(b),[]);
  assert.deepEqual(result(b,2,'change').objects.map(p=>p.node.id),['a']);
  const first=result(b,2);assert.deepEqual(first.chosen.map(p=>p.node.stageNode),['b']);assert(!first.active.includes('next'));
  b.simObjectStages={a:'b'};const next=result(b,0);assert.deepEqual(next.objects.map(p=>p.node.id),['b']);assert.deepEqual(next.chosen.map(p=>p.node.id),['out']);
  assert.deepEqual(result(board(),0).chosen.map(p=>p.node.stageNode),['c']);
  b.simObjectStages={a:'deleted'};assert.deepEqual(result(b,2,'change').objects.map(p=>p.node.id),['a']);
});
test('pure check object selection still reevaluates without a stored phase',()=>{
  const b=board();b.nodes=b.nodes.filter(n=>!['t','next','out'].includes(n.id));b.edges=[edge('a','check'),edge('check','b','yes'),edge('check','c','no')];
  assert.deepEqual(result(b,2,'change').objects.map(p=>p.node.id),['b']);assert.deepEqual(result(b,0,'change').objects.map(p=>p.node.id),['c']);
});
test('mounted action output belongs to the original instance',()=>{
  const b=board();Object.assign(b.nodes.find(n=>n.id==='t'),{type:'function',ability:'use',parentId:'a',enabled:true,params:{}});b.edges[0].mount=true;
  assert.equal(G.objectGroups(b).get('b'),'a');const first=result(b,2);assert.equal(first.chosen[0].node.stageGroup,'a');assert(!first.active.includes('next'));
});
test('consecutive gates end at the result object',()=>{
  const b=board();b.nodes.push({id:'first',type:'trigger',event:'attack'});b.edges[0]=edge('a','first');b.edges.push(edge('first','t'));
  const read=()=>2;read.sequenceState=()=>undefined;read.saveSequenceState=()=>{};
  const r=G.evaluate(b,read,'use');assert.equal(r.error,undefined);assert(!r.active.includes('next'));assert(!r.chosen.some(p=>p.node.id==='out'));
});
