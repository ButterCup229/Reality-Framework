const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const object=id=>({id,type:'object',kind:'item',name:id,props:{appearance:'minecraft:apple'},slots:[]});
const fn=(id,parentId)=>({id,type:'function',name:id,ability:'eat',enabled:true,parentId,params:{food:4}});
const effect=(id,value)=>({id,type:'effect',name:id,effect:'add',target:'self',ref:'item.energy',value});
const edge=(from,to,port='next',mount=false)=>({id:from+'-'+to,from,to,port,mount});
const b={nodes:[object('root'),{id:'check',type:'check',mode:'all',priority:10,conditions:[{source:'self',ref:'item.energy',op:'>',right:'number',value:0}]},object('other'),fn('f1','root'),fn('f2','other'),effect('a',1),effect('b',2)],edges:[edge('root','check'),edge('check','other','yes'),edge('root','f1','next',true),edge('other','f2','next',true),edge('f1','a'),edge('f2','b')]};
assert.deepEqual(G.evaluate(b,()=>10,'eat').chosen.map(p=>p.node.id),['b']);assert.deepEqual(G.evaluate(b,()=>0,'eat').chosen.map(p=>p.node.id),['a']);
// Parallel same-priority forms have the same looks and food, but distinct behavior.
b.nodes.push(object('parallel'),fn('f3','parallel'),effect('c',3));b.edges.push(edge('check','parallel','yes'),edge('parallel','f3','next',true),edge('f3','c'));
let result=G.evaluate(b,()=>10,'eat');assert.equal(result.objects.length,0);assert.equal(result.chosen.length,0);assert.ok(result.blocked.some(x=>x.key.startsWith('object:')));
b.nodes.find(n=>n.id==='c').value=2;result=G.evaluate(b,()=>10,'eat');assert.equal(result.blocked.length,0);assert.equal(result.objects.length,1);assert.equal(result.chosen.length,1,'equivalent copied behavior executes once, not twice');
console.log('PASS function owners: only selected form fires, equal-look unequal effects conflict, equivalent copied graphs execute once');
