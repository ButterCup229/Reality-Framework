const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const object=id=>({id,type:'object',kind:'item',name:id,props:{appearance:'minecraft:apple'},slots:[]});
const trigger=id=>({id,type:'trigger',event:'eat'});
const effect=(id,value)=>({id,type:'effect',effect:'add',target:'self',ref:'item.energy',value});
const check=(id,priority,op='>',value=0)=>({id,type:'check',priority,mode:'all',conditions:[{source:'self',ref:'item.energy',op,right:'number',value}]});
const edge=(from,to,port='next')=>({from,to,port});
let b={nodes:[object('root'),check('select',10),object('apple'),trigger('a'),trigger('b'),effect('ea',1),effect('eb',2)],edges:[edge('root','select'),edge('select','apple','yes'),edge('root','a'),edge('apple','b'),edge('a','ea'),edge('b','eb')]};
assert.deepEqual(G.evaluate(b,()=>8,'eat').chosen.map(p=>p.node.id),['eb']);
assert.deepEqual(G.evaluate(b,()=>0,'eat').chosen.map(p=>p.node.id),['ea']);
assert.equal(G.evaluate(b,()=>8,'change').chosen.length,0);
// Different paths from default and selected forms converge before a trigger. Keep provenance.
b.nodes.push(check('shared',7));b.edges=b.edges.filter(e=>e.to!=='a'&&e.to!=='b');b.edges.push(edge('root','shared'),edge('apple','shared'),edge('shared','b','yes'));
assert.deepEqual(G.evaluate(b,()=>8,'eat').chosen.map(p=>p.node.id),['eb']);
// Parallel selected forms with unequal direct behavior are unsafe even if their appearances match.
b={nodes:[object('root'),check('select',10),object('a'),object('b'),trigger('ta'),trigger('tb'),effect('ea',1),effect('eb',2)],edges:[edge('root','select'),edge('select','a','yes'),edge('select','b','yes'),edge('a','ta'),edge('b','tb'),edge('ta','ea'),edge('tb','eb')]};
let result=G.evaluate(b,()=>8,'eat');assert.equal(result.objects.length,0);assert.equal(result.chosen.length,0);assert.ok(result.blocked.some(p=>p.key.startsWith('object:')));
b.nodes.find(n=>n.id==='eb').value=1;result=G.evaluate(b,()=>8,'eat');assert.equal(result.objects.length,1);assert.equal(result.chosen.length,1);
// Shared output card is evaluated once even with multiple active listeners and mounted outlets.
b={nodes:[object('root'),trigger('a'),trigger('b'),{id:'food',type:'function',ability:'eat',enabled:true,parentId:'root',params:{food:4}},effect('out',1)],edges:[edge('root','a'),edge('root','b'),edge('root','food'),edge('food','out'),edge('a','out'),edge('b','out')]};
assert.equal(G.evaluate(b,()=>8,'eat').chosen.length,1);
console.log('PASS direct triggers: selected owner, shared path provenance, event isolation, semantic conflicts and one shared output');
