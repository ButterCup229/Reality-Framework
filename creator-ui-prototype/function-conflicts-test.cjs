const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const edge=(from,to,port='next',mount=false)=>({id:from+'-'+to,from,to,port,mount});
const node=(id,type,fields)=>({id,type,name:id,x:0,y:0,...fields});
const effect=(id,operation,ref,target='actor')=>node(id,'effect',{effect:operation,target,ref,value:1,enabled:true,text:'',color:'#ffffff'});
function board(target='actor'){
  return {id:'switch',name:'亚空间切换',camera:{x:0,y:0,zoom:1},nodes:[
    node('item','object',{kind:'item',props:{appearance:'minecraft:dirt'},slots:[]}),
    node('right','function',{ability:'use',parentId:'item',enabled:true,params:{}}),
    node('shift','function',{ability:'sneak_use',parentId:'item',enabled:true,params:{}}),
    effect('remove-subspace','remove','test:subspace',target),
    effect('grant-overworld','grant','test:overworld',target),
    effect('remove-overworld','remove','test:overworld',target),
    effect('grant-subspace','grant','test:subspace',target)
  ],edges:[edge('item','right','next',true),edge('item','shift','next',true),
    edge('right','remove-subspace'),edge('right','grant-overworld'),
    edge('shift','remove-overworld'),edge('shift','grant-subspace')]};
}

for(const target of ['actor','world']){
  const b=board(target),before=JSON.stringify(b);
  G.validate(b,['test:subspace','test:overworld'].map(id=>({id,domain:target==='actor'?'player':'world'})));
  assert.deepEqual(G.conflicts(b),[],'ordinary and sneak right-click are independent event inputs');
  for(const [event,ids] of [['use',['remove-subspace','grant-overworld']],['sneak_use',['remove-overworld','grant-subspace']]]){
    const result=G.evaluate(b,()=>1,event);
    assert.equal(result.blocked.length,0);
    assert.deepEqual(result.chosen.map(p=>p.node.id).sort(),ids.sort(),'only this event writes its two variables');
  }
  assert.equal(JSON.stringify(b),before,'diagnosis and preview must not change the authored graph');
}

// Checks/ranges between a mounted input and outputs must retain the originating event.
{
  const b=board();
  b.nodes.push(node('guard','check',{mode:'all',priority:10,conditions:[]}));
  b.edges=b.edges.map(e=>e.from==='right'?{...e,from:'guard',port:'yes'}:e);
  b.edges.push(edge('right','guard'));
  assert.deepEqual(G.conflicts(b),[],'different event inputs are not a priority dispute');
}

// Real contradictions in a single event must remain visible and be blocked in preview.
{
  const b=board();b.edges=b.edges.map(e=>e.from==='shift'?{...e,from:'right'}:e);
  assert.equal(G.conflicts(b).filter(i=>i.kind==='error').length,2);
  assert.equal(G.evaluate(b,()=>1,'use').blocked.length,2);
}

// Direct triggers and mounted inputs share one event vocabulary.
for(const [event,expected] of [['use',2],['sneak_use',0]]){
  const b=board();b.nodes=b.nodes.map(n=>n.id==='shift'?node(n.id,'trigger',{event}):n);
  b.edges=b.edges.map(e=>e.to==='shift'?{...e,mount:false}:e);
  assert.equal(G.conflicts(b).filter(i=>i.kind==='error').length,expected);
}

// A disabled input cannot propose conflicting writes.
{
  const b=board();b.nodes.find(n=>n.id==='shift').ability='use';b.nodes.find(n=>n.id==='shift').enabled=false;
  assert.deepEqual(G.conflicts(b),[]);
}

// Potion and equipment outlets use their real event names, not their ability names.
for(const [ability,params,event,port] of [
  ['potion',{delivery:'drink'},'potion_drink','next'],
  ['potion',{delivery:'splash'},'potion_hit','next'],
  ['potion',{delivery:'lingering'},'potion_pulse','next'],
  ['equipment',{slot:'offhand',blocking:true},'block_hit','block'],
  ['equipment',{slot:'chest'},'equipment_tick','next']
]){
  const b=board();Object.assign(b.nodes.find(n=>n.id==='right'),{ability,params});
  b.nodes=b.nodes.map(n=>n.id==='shift'?node(n.id,'trigger',{event}):n);
  b.edges=b.edges.map(e=>e.from==='right'?{...e,port}:e.to==='shift'?{...e,mount:false}:e);
  assert.equal(G.conflicts(b).filter(i=>i.kind==='error').length,2,ability+' still conflicts with a matching direct event');
}

// One native action can emit both use and a more specific completion event.
for(const event of ['use_air','eat','potion_drink']){
  const b=board();b.nodes=b.nodes.map(n=>n.id==='shift'?node(n.id,'trigger',{event}):n);
  b.edges=b.edges.map(e=>e.to==='shift'?{...e,mount:false}:e);
  assert.equal(G.conflicts(b).filter(i=>i.a&&i.b).length,2,'overlapping native callbacks cannot be certified independent');
}
console.log('FUNCTION_CONFLICTS_PASS independent right-click branches, same-event collisions, disabled inputs, typed outlets and overlapping native events');
