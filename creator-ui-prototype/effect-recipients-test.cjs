const assert=require('node:assert/strict'),R=require('./features/effects/effect-recipients.cjs'),G=require('./features/workspace/canvas-engine.cjs');
const uuid='12345678-1234-1234-1234-123456789abc';
assert.deepEqual(R.normalize({mode:'named',players:[' Bob ','bob',uuid.replaceAll('-','')]}),{mode:'named',players:['bob',uuid],excluded:[]});
for(const p of [{mode:'named',players:[]},{mode:'all',players:['Bob']},{mode:'all',excluded:['@a']},{mode:'all',typo:1}])assert.throws(()=>R.normalize(p));
const n={id:'out',name:'效果',type:'effect',effect:'add',target:'actor',ref:'x',value:-1,text:'',enabled:true,color:'#ffffff',x:0,y:0};
const b={id:'recipients',name:'测试',kind:'player',scope:'event',nodes:[{id:'root',type:'object',kind:'player',name:'玩家',x:0,y:0},{id:'trigger',type:'trigger',event:'use_air',name:'右键',x:0,y:0},{id:'check',type:'check',mode:'all',priority:0,name:'检查本人',x:0,y:0,conditions:[{source:'actor',ref:'x',op:'==',right:'number',value:20}]},{...n,recipients:{mode:'all',players:[],excluded:['Bob']}}],edges:[{id:'e1',from:'root',to:'trigger',port:'next'},{id:'e2',from:'trigger',to:'check',port:'next'},{id:'e3',from:'check',to:'out',port:'yes'}]};
let actorValue=20;
const read=Object.assign((source,id)=>source==='actor'?actorValue:10,{effectPlayers:()=>[{source:'player:a',id:uuid,name:'Alice'},{source:'player:b',id:'87654321-1234-1234-1234-123456789abc',name:'Bob'}],playerIdentity:s=>s==='actor'?'Alice':'Bob',resolveTarget:s=>s==='actor'?'player:a':s==='target'?'player:b':s});
b.camera={x:0,y:0,zoom:1};G.validate(b,[{id:'x',domain:'player'}],[b]);
let result=G.evaluate(b,read,'use_air');assert.deepEqual(result.blocked,[]);assert.deepEqual(result.chosen.map(p=>p.node.target),['player:a']);
b.nodes[3].recipients={mode:'named',players:['Bob'],excluded:[]};result=G.evaluate(b,read,'use_air');assert.deepEqual(result.chosen.map(p=>p.node.target),['player:b']);
actorValue=10;assert.equal(G.evaluate(b,read,'use_air').chosen.length,0,'checks still use original actor');actorValue=20;
b.nodes[3].recipients={mode:'all',players:[],excluded:[]};assert.equal(G.evaluate(b,read,'use_air').chosen.length,2);
// Re-resolving a script plan expands once, without replaying the event or changing checks.
result=G.resolveScripts(G.evaluate(b,read,'use_air'),new Map(),read);assert.equal(result.chosen.length,2);
b.nodes[3].recipients={mode:'named',players:['Offline'],excluded:[]};assert.equal(G.evaluate(b,read,'use_air').chosen.length,0);
b.nodes[3].recipients={mode:'event',players:[],excluded:['Bob']};b.nodes[3].target='target';assert.equal(G.evaluate(b,read,'use_air').chosen.length,0);
assert.throws(()=>R.validate({...n,target:'world',recipients:{mode:'all'}}));
console.log('PASS effect recipients: exact identities, blacklist, named/all, actor guard isolation, no offline fallback, script resolution');
