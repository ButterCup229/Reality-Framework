const assert=require('node:assert/strict'),F=require('./features/effects/effect-groups.cjs'),G=require('./features/workspace/canvas-engine.cjs');
let serial=0;const uid=()=>String(++serial),effect=(id,kind='status')=>({id,type:'effect',name:id,effect:kind,target:'actor',ref:'qa:power',text:'minecraft:strength',value:1,duration:200,enabled:true,color:'#ffffff',x:300,y:20});
const b={id:'groups',name:'groups',camera:{x:0,y:0,zoom:1},values:{},nodes:[{id:'root',type:'object',kind:'player',name:'player',props:{},values:{},slots:[],x:0,y:0},{id:'trigger',type:'trigger',name:'trigger',event:'interact',x:150,y:0},effect('strength'),effect('hunger')],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'strength',port:'next'}]};
b.nodes[3].text='minecraft:hunger';const defs=[{id:'qa:power',domain:'player'}];
F.attach(b,b.nodes[3],b.nodes[2],uid);G.validate(b,defs);assert.equal(b.nodes[3].effectHostId,'strength');
assert.deepEqual(b.edges.filter(e=>e.to==='hunger').map(({from,port})=>({from,port})),[{from:'trigger',port:'next'}]);
let result=G.evaluate(b,()=>20,'interact');assert.equal(result.chosen.length,2,'each homogeneous status remains a real output');
const mixed=effect('number','add');assert.equal(F.accepts(b,mixed,b.nodes[2]),false,'statuses never contain value modifications');
assert.equal(F.accepts(b,effect('behavior','behavior'),b.nodes[2]),false,'statuses never contain permissions');
assert.equal(F.family(effect('a','add')),F.family(effect('z','set')),'value modifications may choose a per-row operation');
const data=G.copy(b,['strength']);assert.equal(data.nodes.length,2);const pasted=G.paste(b,data,uid,defs);assert.equal(pasted.nodes[1].effectHostId,pasted.nodes[0].id);
assert.equal(G.copy(b,['hunger']).nodes[0].effectHostId,undefined,'copying a child alone detaches its presentation only');
b.edges=b.edges.filter(e=>e.to!=='strength');F.sync(b,uid);assert.equal(b.edges.some(e=>e.to==='hunger'),false,'disconnect clears every shared input');
b.edges.push({id:uid(),from:'trigger',to:'strength',port:'next'});F.sync(b,uid);G.validate(b,defs);
F.detach(b.nodes[3],{x:700,y:40});assert.equal(b.nodes[3].effectHostId,undefined);assert.equal(b.edges.filter(e=>e.to==='hunger').length,1,'detach keeps its own executable input');
F.attach(b,b.nodes[3],b.nodes[2],uid);b.nodes[3].effect='add';assert.throws(()=>G.validate(b,defs),/同挂/);
console.log('PASS homogeneous effect subcards: native statuses, category isolation, shared input/disconnect, copy/paste identity, detach and invalid graph rejection');

{
  const board={...structuredClone(b),nodes:structuredClone(b.nodes.slice(0,2)),edges:[structuredClone(b.edges[0])]};
  const delta={...effect('delta','add'),value:-2},set={...effect('set','set'),target:'world',ref:'qa:world',value:7};
  board.nodes.push(delta,set);board.edges.push({id:uid(),from:'trigger',to:'delta',port:'next'});F.attach(board,set,delta,uid);
  const variables=[...defs,{id:'qa:world',domain:'world'}];G.validate(board,variables);
  const outputs=G.evaluate(board,()=>30,'interact').chosen.map(p=>[p.node.target,p.node.ref,p.node.effect,p.node.value]);
  assert.deepEqual(outputs.sort(),[['actor','qa:power','add',-2],['world','qa:world','set',7]].sort(),'same-kind value card retains independent references, roles and operations');
  const restored=JSON.parse(JSON.stringify(board));G.validate(restored,variables);assert.equal(G.evaluate(restored,()=>30,'interact').chosen.length,2);
  const copied=G.copy(board,['delta']);const pasted=G.paste(board,copied,uid,variables);assert.equal(pasted.nodes[1].effectHostId,pasted.nodes[0].id);
  assert.equal(F.accepts(board,effect('buff','buff'),delta),false,'a temporary status is not an immediate numeric write');
}
console.log('PASS homogeneous value subcards: multiple references, independent roles, add/set, draft round-trip and copy/paste');
{
  const board={...structuredClone(b),nodes:structuredClone(b.nodes.slice(0,2)),edges:[structuredClone(b.edges[0])]};
  const first=effect('first'),second=effect('second'),third=effect('third');first.name='状态效果';
  board.nodes.push(first,second,third);board.edges.push({id:uid(),from:'trigger',to:first.id,port:'next'});
  F.attach(board,second,first,uid);F.attach(board,third,first,uid);
  assert.equal(F.remove(board,first),second);assert.equal(second.name,'状态效果');assert.equal(second.effectHostId,undefined);assert.equal(third.effectHostId,'second');
  F.sync(board,uid);G.validate(board,defs);assert.equal(G.evaluate(board,()=>20,'interact').chosen.length,2);
  assert.equal(F.remove(board,third),second);G.validate(board,defs);
  assert.equal(F.remove(board,second),null);assert.equal(board.nodes.some(n=>n.type==='effect'),false);
}
console.log('PASS effect row deletion: promote first successor, retain card identity and inputs, remove last row');
