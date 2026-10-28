const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
for(const kind of ['world','player']){
  const b={id:'sustain-siblings',scope:'event',nodes:[
    {id:'root',type:'object',kind,props:{}},
    {id:'attack',type:'trigger',event:'attack'},
    {id:'instant',type:'effect',effect:'add',target:'world',ref:'world:x',value:1},
    {id:'guard',type:'check',priority:5,mode:'all',conditions:[{source:'actor',ref:'player:san',op:'<',right:'number',value:20}]},
    {id:'sustain',type:'trigger',event:'sustain'},
    {id:'status',type:'effect',effect:'status',target:'actor',text:'minecraft:strength',value:2,duration:100,enabled:true},
    {id:'world-buff',type:'effect',effect:'buff',target:'world',text:'world:state',ref:'world:x',value:3,duration:100,enabled:true}
  ],edges:[['root','attack'],['attack','instant'],['root','guard'],['guard','sustain','yes'],['sustain','status'],['sustain','world-buff']].map(([from,to,port='next'])=>({from,to,port}))};
  const draft=JSON.stringify(b),low=()=>10,high=()=>30;
  assert.deepEqual(G.triggerChainIssues(b),[]);
  assert.deepEqual(G.evaluate(b,low,'attack').chosen.map(p=>p.node.id),['instant']);
  const active=G.evaluate(b,low,'sustain');assert.equal(active.error,undefined);assert.deepEqual(active.chosen.map(p=>p.node.id),['status','world-buff']);
  assert.deepEqual(G.evaluate(b,high,'sustain').chosen,[],'condition loss stops producing renewals');assert.equal(JSON.stringify(b),draft);
  b.nodes.find(n=>n.id==='world-buff').effect='add';assert.match(G.evaluate(b,low,'sustain').error,/持续检查仅续加/,'continuous ordinary subtraction is not silently accepted');
}
console.log('PASS parallel global sustain: player/world roots, current guards, actual event isolation, world variable status and immutable drafts');
