const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs'),F=require('./features/effects/effect-groups.cjs');
let id=0;const uid=()=>`new-${++id}`;
const b={id:'blank',name:'blank',camera:{x:0,y:0,zoom:1},values:{},nodes:[
  {id:'root',type:'object',kind:'player',name:'player',x:0,y:0,props:{},values:{},slots:[]},
  {id:'event',type:'trigger',name:'eat',event:'eat',x:250,y:0},
  ...['strength','hunger'].map(name=>({id:name,type:'effect',name,effect:'status',target:'actor',text:'minecraft:'+name,value:1,duration:100,enabled:true,color:'#ffffff',x:500,y:0}))
],edges:[{id:'a',from:'root',to:'event',port:'next'},{id:'b',from:'event',to:'strength',port:'next'}]};
F.attach(b,b.nodes[3],b.nodes[2],uid);G.validate(b,[]);
const outputs=()=>G.evaluate(b,()=>20,'eat').chosen.map(p=>({id:p.node.id,effect:p.node.effect,text:p.node.text}));
const before=outputs(),issues=G.conflicts(b);
for(const n of b.nodes)n.draftChildren=[{id:'empty-1'},{id:'empty-2'}];
G.validate(b,[]);assert.deepEqual(outputs(),before);assert.deepEqual(G.conflicts(b),issues);
const saved=JSON.stringify(b);G.evaluate(b,()=>20,'eat');assert.equal(JSON.stringify(b),saved);
const copy=G.paste(b,G.copy(b,['root','event','strength']),uid,[]);
assert.equal(copy.nodes.length,4);assert.ok(copy.nodes.every(n=>n.draftChildren.length===2));
assert.equal(new Set([...b.nodes,...copy.nodes].map(n=>n.id)).size,8);
const next=F.remove(b,b.nodes[2]);assert.equal(next.id,'hunger');assert.equal(next.draftChildren.length,4);
G.validate(b,[]);assert.equal(outputs().length,1);
console.log('EMPTY_SUBCARDS_PASS inert metadata, no new events/effects, non-blocking validation, copy/paste, draft persistence, host promotion');
