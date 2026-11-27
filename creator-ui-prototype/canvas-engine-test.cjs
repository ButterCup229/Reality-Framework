const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');let seq=0;const uid=()=>String(++seq),defs=[{id:'san',domain:'player'},{id:'world',domain:'world'}];
const cond=(op,v)=>({source:'target',ref:'san',op,right:'number',rightSource:'target',value:v});
const o={id:'o',type:'object',kind:'player',name:'o',x:0,y:0},t={id:'t',type:'trigger',event:'change',name:'t',x:0,y:0};
const check=(id,conditions,priority=10)=>({id,type:'check',name:id,x:0,y:0,conditions,priority,mode:'all'});
const effect=(id,color='#ff0000')=>({id,type:'effect',name:id,x:0,y:0,effect:'glow',target:'target',ref:'san',value:1,text:'minecraft:strength',enabled:true,color});
const edge=(from,to,port='next')=>({id:uid(),from,to,port});
const b={id:'b',name:'test',camera:{x:0,y:0,zoom:1},nodes:[o,t,check('a',[cond('<',35)]),check('b',[cond('>=',35),cond('<',65)]),effect('red'),effect('gold','#ffff00')],edges:[edge('o','t'),edge('t','a'),edge('t','b'),edge('a','red','yes'),edge('b','gold','yes')]};
assert.equal(G.validate(b,defs),true);assert.equal(G.conflicts(b).length,0);assert.equal(G.evaluate(b,()=>20).chosen[0].node.id,'red');assert.equal(G.evaluate(b,()=>50).chosen[0].node.id,'gold');assert.equal(G.evaluate(b,()=>35).chosen[0].node.id,'gold');assert.equal(G.evaluate(b,()=>undefined).chosen.length,0);
b.nodes.find(n=>n.id==='b').conditions=[cond('>=',10)];assert.equal(G.conflicts(b)[0].kind,'error');assert.equal(G.evaluate(b,()=>20).blocked.length,1);
b.nodes.find(n=>n.id==='b').priority=20;assert.equal(G.conflicts(b)[0].kind,'resolved');assert.equal(G.evaluate(b,()=>20).chosen[0].node.id,'gold');
b.nodes.find(n=>n.id==='b').conditions=[{...cond('>=',10),right:'world',rightSource:'world'}];assert.equal(G.conflicts(b)[0].kind,'possible');
assert.ok(G.edgeError(b,'b','a','yes')===null);const cyclic={...b,edges:[...b.edges,edge('b','a','yes')]};assert.match(G.edgeError(cyclic,'a','b','yes'),/循环/);assert.match(G.edgeError(b,'red','a'),/末端/);
const copied=G.copy(b,['a','red']);assert.equal(copied.edges.length,1);const pasted=G.paste(b,copied,uid,defs);assert.equal(pasted.nodes.length,2);assert.equal(pasted.edges[0].from,pasted.nodes[0].id);assert.notEqual(pasted.nodes[0].id,'a');assert.equal(pasted.nodes[0].x,40);
assert.throws(()=>G.paste(b,{...copied,nodes:[{...copied.nodes[0],conditions:[{...cond('>',0),ref:'missing'}]}]},uid,defs));
// One shared effect runs once even when both checks pass.
const shared={...b,edges:[...b.edges,edge('b','red','yes')]};assert.equal(G.evaluate(shared,()=>20).chosen.filter(p=>p.node.id==='red').length,0); // Higher gold wins channel.
const additive=structuredClone(b);for(const n of additive.nodes.filter(n=>n.type==='effect')){n.effect='add';n.value=-1;}assert.equal(G.evaluate(additive,()=>20).chosen.length,2);assert.equal(G.conflicts(additive).length,0);
const notPath=structuredClone(b);notPath.nodes.find(n=>n.id==='b').conditions=[cond('>=',10)];notPath.edges.find(e=>e.to==='gold').port='no';assert.ok(G.conflicts(notPath).every(i=>i.kind==='possible'));
assert.equal(G.possible([cond('>=',35),cond('<',35)]),'no');assert.equal(G.possible([cond('>=',35),cond('<=',35)]),'yes');assert.equal(G.possible([cond('has',0),cond('missing',0)]),'no');
const alias=structuredClone(b);alias.nodes.find(n=>n.id==='gold').target='actor';alias.nodes.find(n=>n.id==='b').priority=10;const read=()=>20;read.resolveTarget=()=> 'player:a';assert.equal(G.evaluate(alias,read).blocked.length,1);
// Display publication diagnostics may precede the pairwise alias diagnostic.
assert.equal(G.conflicts(alias).find(issue=>issue.a==='red'&&issue.b==='gold').kind,'possible');
console.log('PASS engine: bounds, parallel conflicts, priority, unresolved conditions, cycles, shared outputs, additive effects, identity aliases and copied internal edges');
// Mounted function ownership is part of data, not just visual nesting.
const mountBoard={id:'mounts',name:'mounts',camera:{x:0,y:0,zoom:1},nodes:[{...o,kind:'item',entry:true,props:{appearance:'minecraft:dirt'},slots:[],groupId:'o'},{id:'f',type:'function',name:'eat',x:10,y:10,ability:'eat',enabled:true,parentId:'o'},{...effect('out'),effect:'add',target:'actor'}],edges:[{...edge('o','f'),mount:true},edge('f','out')]};
assert.equal(G.validate(mountBoard,defs),true);assert.equal(G.evaluate(mountBoard,()=>20,'eat').chosen.length,1);assert.equal(G.evaluate(mountBoard,()=>20,'use').chosen.length,0);
const ownerCopy=G.copy(mountBoard,['o']);assert.equal(ownerCopy.nodes.length,2);assert.equal(ownerCopy.edges.length,1);const ownerPaste=G.paste(mountBoard,ownerCopy,uid,defs);assert.equal(ownerPaste.nodes[1].parentId,ownerPaste.nodes[0].id);
const childCopy=G.copy(mountBoard,['f']);assert.equal(childCopy.nodes[0].parentId,undefined);assert.throws(()=>G.validate({...mountBoard,nodes:mountBoard.nodes.map(n=>n.id==='f'?{...n,parentId:'absent'}:n)},defs));
const childDetach=structuredClone(mountBoard);delete childDetach.nodes[1].parentId;childDetach.edges=childDetach.edges.filter(e=>!e.mount);assert.equal(G.evaluate(childDetach,()=>20,'eat').chosen.length,0);
console.log('PASS mounted ownership, owner/child copy boundaries, disabled event, invalid parent and detached inactivity');

// Autosave keeps an unfinished target. Publication and non-player variable domains remain strict.
{
  const hide={...effect('hide'),effect:'hide',hideTargetMode:'value',hideVariable:''};
  const board={...b,nodes:[o,hide],edges:[edge('o','hide')]};
  G.validateDraft(board,defs);assert.equal(hide.hideTargetMode,'value');assert.throws(()=>G.validate(board,defs),/目标玩家或玩家数值/);
  hide.hideVariable='world';assert.throws(()=>G.validateDraft(board,defs),/目标玩家或玩家数值/);
  hide.hideVariable='san';G.validate(board,defs);
  hide.hideViewerCheck={mode:'all',conditions:[{source:'observer',ref:'san',op:'has',right:'number',value:0}]};
  const result=(viewer,target)=>G.evaluate(board,(role)=>role==='observer'?viewer:target).chosen.some(p=>p.node.id==='hide');
  assert.equal(result(undefined,0),true);assert.equal(result(0,0),false);assert.equal(result(0,undefined),false);
  hide.hideViewerCheck.conditions.push({source:'observer',ref:'san',op:'>',right:'number',value:5});
  assert.equal(result(0,1),true);hide.hideViewerCheck.mode='any';assert.equal(result(0,1),false);
  hide.hideViewerCheck.conditions[0].source='actor';assert.throws(()=>G.validate(board,defs),/可见者/);
}
// Newly added cards have their own IDs: connection, not hidden group metadata, establishes variants.
{const object=(id,look)=>({id,type:'object',kind:'item',groupId:id,props:{appearance:look},slots:[]});const b={nodes:[object('base','minecraft:stone'),check('condition',[cond('<',30)]),object('apple','minecraft:apple')],edges:[edge('base','condition'),edge('condition','apple','yes')]};assert.deepEqual(G.evaluate(b,()=>20).objects.map(x=>x.node.id),['apple']);assert.deepEqual(G.evaluate(b,()=>50).objects.map(x=>x.node.id),['base']);}
