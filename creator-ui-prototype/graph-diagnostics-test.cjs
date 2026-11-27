const assert=require('node:assert/strict');
const graph=require('./features/workspace/canvas-engine.cjs');
const diagnostics=require('./features/workspace/graph-diagnostics.cjs');
function fixture(){
  const n=(id,type,data={})=>({id,type,name:id,x:0,y:0,...data});
  const e=(from,to)=>({id:from+'-'+to,from,to,port:'next',...(to==='use'?{mount:true}:{})});
  return {id:'qa',nodes:[n('root','object',{kind:'item',entry:true,props:{},slots:[]}),n('use','function',{ability:'use',parentId:'root',enabled:true,params:{}}),
    ...['a','b','safe'].map((id,i)=>n(id,'effect',{effect:'set',target:'actor',ref:id==='safe'?'qa:other':'qa:test',value:i+1,enabled:true})),n('independent','object',{kind:'item',entry:true,props:{},slots:[]})],edges:[e('root','use'),e('use','a'),e('use','b'),e('use','safe')]};
}
let b=fixture(),before=JSON.stringify(b),r=diagnostics.analyze(b,graph);
assert.equal(JSON.stringify(b),before,'diagnostics never mutate authoring data');
assert.deepEqual(r.issues.filter(i=>i.kind==='error').map(i=>i.nodeIds),[['a','b']]);
assert.equal(r.nodeMarks.get('a').role,'direct');assert.ok(!r.nodeMarks.has('root'),'an upstream object is not a faulty card');
assert.ok(r.edgeMarks.has('use-a'));assert.ok(!r.edgeMarks.has('use-safe'));assert.ok(!r.nodeMarks.has('safe'));assert.ok(!r.nodeMarks.has('independent'));
b.nodes.find(n=>n.id==='b').effectHostId='a';r=diagnostics.analyze(b,graph);assert.ok(r.edgeMarks.has('use-a'));assert.equal(r.nodeMarks.get('b').role,'direct');
b.nodes.find(n=>n.id==='b').value=1;r=diagnostics.analyze(b,graph);assert.equal(r.nodeMarks.size,0);assert.equal(r.edgeMarks.size,0,'repair clears highlights');
b=fixture();b.edges.push({id:'back',from:'a',to:'use',port:'next'});r=diagnostics.analyze(b,graph);assert.ok(r.issues.some(i=>i.kind==='error'&&i.message.includes('循环')));assert.ok(!r.nodeMarks.has('independent'));
// Unlocated errors stay visible in the issue panel, without blaming a whole component.
b=fixture();b.nodes.push({id:'bad-random',type:'random',name:'bad',x:0,y:0,randomMode:'exclusive',results:[{id:'r',name:'bad result',probability:101}]});b.edges.push({id:'random-in',from:'root',to:'bad-random',port:'next'});
r=diagnostics.analyze(b,graph);assert.ok(r.issues.some(i=>i.kind==='error'&&i.flowOnly));assert.equal(r.nodeMarks.size,0);assert.equal(r.edgeMarks.size,0);
// Different potential recipient aliases are only warnings, not definite red conflicts.
b=fixture();b.nodes.find(n=>n.id==='b').target='target';r=diagnostics.analyze(b,graph);assert.equal(r.nodeMarks.get('a').kind,'possible');
console.log('GRAPH_DIAGNOSTICS_PASS conflicts, routes, independent rules, nested inputs, repair, cycles, unlocated errors, warnings and immutability');
function checkFixture(kind='inventory'){
  const node=(id,type,extra)=>({id,type,name:id,x:0,y:0,...extra});
  const validSource=kind==='display'?'target':'actor';
  const gate=(id,source)=>node(id,'check',{priority:1,mode:'all',conditions:[{source,ref:'qa:test',op:'>',right:'number',value:1}]});
  const effect=id=>node(id,'effect',{enabled:true,value:1,text:'',color:'#ffffff',...(kind==='inventory'?{effect:'inventory',target:'actor',inventoryProfile:'qa:one'}:kind==='behavior'?{effect:'behavior',target:'actor',behaviorAction:'jump',behaviorDecision:'deny'}:{effect:'glow',target:'target'})});
  return {id:'check-qa',name:'检查卡定位',values:{},camera:{x:0,y:0,zoom:1},nodes:[node('root','object',{kind:'player',props:{},values:{},slots:[]}),gate('before',validSource),gate('bad',kind==='display'?'actor':'observer'),gate('safe-check',validSource),effect('output'),effect('safe'),node('independent','object',{kind:'item',props:{},values:{},slots:[]})],edges:[['root','before','next'],['before','bad','yes'],['bad','output','yes'],['root','safe-check','next'],['safe-check','safe','yes']].map(([from,to,port])=>({id:from+'-'+to,from,to,port}))};
}
for(const kind of ['inventory','behavior','display']){
  b=checkFixture(kind);before=JSON.stringify(b);r=diagnostics.analyze(b,graph);
  const issue=r.issues.find(i=>i.kind==='error');assert.deepEqual(issue.nodeIds,['bad'],kind+': '+issue.message);
  assert.deepEqual([...r.nodeMarks.keys()],['bad'],kind+' only the faulty check gets a red border');
  assert.deepEqual([...r.edgeMarks.keys()].sort(),['before-bad','root-before']);
  assert.equal(JSON.stringify(b),before);
  const errorFn=graph[kind==='inventory'?'playerInventoryError':kind==='behavior'?'playerBehaviorError':'playerDisplayError'];
  assert.equal(errorFn(b),issue.message,'publication error remains a string with unchanged wording');
  b.nodes.find(n=>n.id==='bad').conditions[0].source=kind==='display'?'target':'actor';
  r=diagnostics.analyze(b,graph);assert.equal(r.nodeMarks.size,0);assert.equal(r.edgeMarks.size,0);assert.equal(errorFn(b),null);
}
// A nested event part must carry the original check identity through player-display splitting.
b=checkFixture('display');b.nodes.find(n=>n.id==='before').conditions[0].source='actor';
Object.assign(b.nodes.find(n=>n.id==='output'),{effect:'set',ref:'qa:test',target:'actor'});
b.nodes.find(n=>n.id==='bad').conditions[0].source='observer';
b.nodes.push({id:'event',type:'trigger',name:'事件',event:'jump',x:0,y:0});
b.edges.find(e=>e.to==='before').from='event';b.edges.push({id:'root-event',from:'root',to:'event',port:'next'});
r=diagnostics.analyze(b,graph);assert.ok(r.issues.some(i=>i.nodeIds.includes('bad')));assert.ok(!r.nodeMarks.has('safe-check'));
console.log('CHECK_DIAGNOSTICS_PASS inventory, behavior, live display, mixed event display, upstream/sibling isolation, unchanged validation and repair');
module.exports={fixture,checkFixture};

