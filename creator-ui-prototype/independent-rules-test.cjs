const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs'),C=require('./features/workspace/board-components.cjs');
const node=(id,type,rest={})=>({id,type,name:id,x:0,y:0,...(type==='effect'?{text:'',enabled:true,color:'#ffffff'}:{}),...rest});
const edge=(from,to,rest={})=>({id:from+'-'+to,from,to,port:'next',...rest});
const b={id:'board',name:'two rules',camera:{x:0,y:0,zoom:1},values:{},nodes:[
 node('p','object',{kind:'player',entry:true,props:{},slots:[],values:{}}),node('join','trigger',{event:'join'}),node('p-out','effect',{effect:'add',target:'world',ref:'qa:count',value:1}),
 node('i','object',{kind:'item',entry:true,props:{appearance:'minecraft:stick'},slots:[],values:{}}),node('use','function',{ability:'use',enabled:true,parentId:'i',params:{}}),node('i-out','effect',{effect:'add',target:'world',ref:'qa:count',value:2})
],edges:[edge('p','join'),edge('join','p-out'),edge('i','use',{mount:true}),edge('use','i-out')]};
const defs=[{id:'qa:count',domain:'world',initial:0}];G.validate(b,defs);C.anchor(b);
assert.equal(G.components(b).length,2);assert.equal(G.playerDisplayError(b),null);assert.equal(G.playerBehaviorError(b),null);assert.deepEqual(G.triggerChainIssues(b),[]);
assert.equal(G.componentEntry(G.componentFor(b,'i-out')).id,'i');
const tick=structuredClone(b);tick.nodes.find(n=>n.id==='join').event='tick';assert.equal(G.directPeriodicContext(tick,tick.nodes.find(n=>n.id==='join')),'global');
const read=()=>0;read.playerIdentity=()=>null;
const result=G.evaluate(b,read,'join');assert.equal(result.error,undefined);assert.ok(result.chosen.some(p=>p.node.id==='p-out'));assert.ok(!result.chosen.some(p=>p.node.id==='i-out'));
const connected=structuredClone(b);connected.edges.push(edge('p','i'));assert.match(G.playerDisplayError(connected),/玩家形态/);
// The primary anchor is persistent even if nodes are reordered or its entry is removed.
b.nodes.reverse();C.anchor(b);assert.equal(b.primaryEntryId,'p');b.nodes.reverse();
const copied=G.copy(b,['i','i-out']);assert.equal(copied.nodes.length,3);assert.equal(copied.edges.length,2);
let serial=0;const pasted=G.paste({...b,id:'destination'},copied,()=>`fresh-${++serial}`,defs);assert.ok(pasted.nodes.every(n=>!b.nodes.some(old=>old.id===n.id)));assert.equal(pasted.edges.length,2);
const assembled={...b,nodes:[...b.nodes,...pasted.nodes],edges:[...b.edges,...pasted.edges]};assert.equal(G.components(assembled).length,3);assert.equal(G.playerDisplayError(assembled),null);
pasted.nodes.find(n=>n.type==='object').props.appearance='minecraft:apple';assert.equal(b.nodes.find(n=>n.id==='i').props.appearance,'minecraft:stick');
// Child discovery is independent of storage order.
const grouped={...b,nodes:[node('grandchild','effect',{effect:'add',target:'world',ref:'qa:count',value:3,effectHostId:'child'}),node('child','effect',{effect:'add',target:'world',ref:'qa:count',value:2,effectHostId:'host'}),node('host','effect',{effect:'add',target:'world',ref:'qa:count',value:1})],edges:[]};
assert.equal(G.copy(grouped,['host']).nodes.length,3);
const budget=structuredClone(b);budget.nodes.find(n=>n.id==='join').mounts={budget:{enabled:true,id:'qa:budget',name:'次数储量',value:{mode:'fixed',scope:'player',unit:'tick',interval:20,increment:1,threshold:1,capacity:10,cost:1,initial:1}}};
budget.nodes.push(node('watch','trigger',{event:'change',watchMode:'selected',watches:[{source:'actor',ref:'timer:qa:budget'}]}));budget.edges.push(edge('p','watch'));
const timerCopy=G.paste(targetBoard(),G.copy(budget,['p','join','p-out','watch']),()=>`timer-copy-${++serial}`,defs);
const binding=timerCopy.nodes.find(n=>n.mounts?.budget).mounts.budget;assert.notEqual(binding.id,'qa:budget');assert.equal(timerCopy.nodes.find(n=>n.watches)?.watches[0].ref,'timer:'+binding.id);assert.equal(budget.nodes.find(n=>n.id==='watch').watches[0].ref,'timer:qa:budget');
function targetBoard(){return {id:'empty',name:'empty',camera:{x:0,y:0,zoom:1},values:{},nodes:[],edges:[]};}
// The editor mutates an open board in place. Joining or removing a link must take effect immediately.
const draft = {nodes:[node('a','object',{groupId:'forms'}),node('b','object'),node('c','object',{groupId:'forms'}),node('d','effect',{effectHostId:'b',groupId:'forms'})],edges:[edge('b','pending')]};
const ids = () => C.forNode(draft, 'b').nodes.map(card => card.id);
assert.deepEqual(ids(), ['b','d']);
draft.edges.push(edge('b','c'));
assert.deepEqual(ids(), ['a','b','c','d']);
draft.edges.pop();
assert.deepEqual(ids(), ['b','d']);
assert.deepEqual(C.forNode(draft, 'b').edges, []);
assert.equal(C.forNode(draft, 'b').nodes[0], draft.nodes[1]);
console.log('INDEPENDENT_RULES_PASS mixed components, diagnostics, simulation, periodic context, stable anchor, cross-board copies and recursive child ownership');
