const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),G=require('./features/workspace/canvas-engine.cjs');
const board={id:'b',name:'script proposal',scope:'event',nodes:[
 {id:'root',type:'object',kind:'world',props:{}},
 {id:'trigger',type:'trigger',event:'eat'},
 {id:'low',type:'check',mode:'all',priority:4,conditions:[{source:'actor',ref:'p:energy',op:'>',right:'number',value:0}]},
 {id:'high',type:'check',mode:'all',priority:11,conditions:[{source:'actor',ref:'p:energy',op:'>',right:'number',value:0}]},
 {id:'static',type:'effect',name:'static',effect:'add',target:'actor',ref:'p:energy',value:1},
 {id:'code',type:'script',name:'code',enabled:true,published:"actor.set('p:energy',9);",permissions:{actor:{read:['p:energy'],write:['p:energy']}}}
],edges:[['root','trigger','next'],['trigger','low','next'],['trigger','high','next'],['low','static','yes'],['high','code','yes']].map(([from,to,port])=>({from,to,port})),event:'eat'};
let accepts=0,calls=0,ready=true;const read=()=>10;
read.acceptTriggerEvent=()=>{accepts++;return ready;};
const env={RFGraph:G,cRead:read,cTargetPlayer:()=> 'b',cBoard:()=>board,model:{actor:'a',variables:[{id:'p:energy',domain:'player'}]},cSources:{actor:'actor',world:'world'},cRefs:role=>role==='actor'?[{id:'p:energy'}]:[],document:{addEventListener(){}}};
env.RFNativeStatuses=require('./features/effects/native-statuses.cjs');env.RFScript={execute:async()=>{calls++;return [{effect:'set',target:'actor',ref:'p:energy',value:9}];}};
vm.runInNewContext(fs.readFileSync('features/workspace/canvas-advanced.js','utf8')+'\nthis.runCode=cScriptEvaluation;',env);
(async()=>{
 const result=await env.runCode(board,'a');assert.equal(accepts,1,'real preview must not replay accepted trigger when code resolves');assert.equal(calls,1);
 assert.deepEqual(JSON.parse(JSON.stringify(result.result.chosen.map(p=>[p.node.effect,p.node.value,p.priority]))),[['set',9,11]]);
 accepts=calls=0;ready=false;const incomplete=await env.runCode(board,'a');assert.equal(accepts,1);assert.equal(calls,0,'waiting combination never runs worker');assert.equal(incomplete.result.chosen.length,0);
 ready=true;const initial=G.evaluate(board,read,'eat');assert.throws(()=>G.resolveScripts(initial,new Map(),read),/提案尚未齐全/);
 const sustained={...initial,scriptCalls:initial.scriptCalls.map(c=>({...c,sustained:true}))};
 assert.throws(()=>G.resolveScripts(sustained,new Map([['code',[{id:'bad',effect:'add',target:'actor',ref:'p:energy',value:1,enabled:true}]]]),read),/只能续加状态/);
 console.log('PASS async script proposal: actual UI evaluator consumes trigger once, unchanged raw priority inputs, incomplete code never commits, sustained writes rejected');
})().catch(e=>{console.error(e);process.exitCode=1;});
