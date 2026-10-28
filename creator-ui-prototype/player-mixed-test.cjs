const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const n=(id,type,data={})=>({id,type,name:id,x:0,y:0,...(type==='effect'?{enabled:true,color:'#ffffff',text:''}:{}),...data}),e=(from,to,port='next')=>({id:from+'-'+to,from,to,port});
const make=()=>({id:'mixed',name:'Mixed',camera:{x:0,y:0,zoom:1},nodes:[
 n('o','object',{kind:'player',props:{},values:{},slots:[]}),
 n('see','check',{mode:'all',priority:2,conditions:[{source:'observer',ref:'player.sight',op:'>',right:'number',value:0}]}),
 n('glow','effect',{effect:'glow',target:'target',enabled:true,color:'#ff0000',value:1}),
 n('eat','trigger',{event:'eat'}),n('add','effect',{effect:'add',target:'target',ref:'player.san',value:1}),
 n('skin','effect',{effect:'appearance',target:'target',skinSource:'online_random',displayTicks:20,enabled:true,value:1})
],edges:[e('o','see'),e('see','glow','yes'),e('o','eat'),e('eat','add'),e('eat','skin')]});
const defs=[{id:'player.sight',domain:'player'},{id:'player.san',domain:'player'}];
const read=(role,ref)=>role==='observer'?1:role==='actor'?10:50;
{
 const b=make(),before=JSON.stringify(b);assert.equal(G.playerDisplayError(b),null);assert.equal(G.validate(b,defs),true);
 const p=G.playerDisplayParts(b);assert.deepEqual([...p.eventDisplays],['skin']);assert.equal(G.playerDisplayMode(b,b.nodes[2]),'realtime');assert.equal(G.playerDisplayMode(b,b.nodes[5]),'event');
 for(let i=0;i<100;i++)assert.deepEqual(G.evaluate(b,read,'change').chosen.map(p=>p.node.id),['glow'],'viewing never replays actual outputs');
 const action=G.evaluate(b,read,'eat');assert.equal(action.error,undefined);assert.deepEqual(action.chosen.map(p=>p.node.id),['glow','add','skin']);assert.equal(action.chosen.find(p=>p.node.id==='add').node.target,'actor');assert.equal(action.chosen.find(p=>p.node.id==='skin').node.target,'actor');assert.equal(JSON.stringify(b),before,'split and simulation never edit authoring graph');
 const unseen=(role)=>role==='observer'?0:10;assert.deepEqual(G.evaluate(b,unseen,'eat').chosen.map(p=>p.node.id),['add','skin'],'observer eligibility does not gate gameplay side effects');
 b.edges.push(e('o','skin'));assert.match(G.playerDisplayError(b),/同时接实时与事件/);
}
{
 const b=make();b.edges=b.edges.filter(x=>x.to!=='eat');b.edges.push(e('see','eat','yes'));assert.match(G.playerDisplayError(b),/不借用观看者/);assert.ok(G.evaluate(b,read,'eat').error);
}
{
 const b=make();b.nodes[3].event='tick';b.nodes[3].ticks=7;assert.equal(G.playerDisplayError(b),null);assert.equal(G.evaluate(b,read,'eat').chosen.length,1);assert.equal(G.evaluate(b,read,'tick').chosen.length,3);
 b.nodes[5].displayTicks=-1;assert.match(G.playerDisplayError(b),/保持 tick/);assert.throws(()=>G.validate(b,defs),/保持 tick/);
 b.nodes[5].displayTicks=0;assert.equal(G.playerDisplayError(b),null);b.enabled=false;assert.equal(G.evaluate(b,read,'tick').chosen.length,0);
}
console.log('PASS mixed player board: readonly/event separation, actor mapping, trigger/timer gating, convergence rejection, duration, observer isolation and unchanged drafts');
{
 const b=make();b.nodes.push(n('poison','effect',{name:'中毒',effect:'status',target:'actor',text:'minecraft:poison',value:1,duration:200,enabled:true}));b.edges.push(e('o','poison'));
 const draft=JSON.stringify(b),issue=G.playerTriggerPathIssue(b);assert.equal(issue.a,'poison');assert.deepEqual(issue.path,['o','poison']);assert.match(issue.message,/其他分支的触发卡/);assert.match(issue.message,/中毒（minecraft:poison）/);
 assert.equal(G.conflicts(b).filter(i=>i.message.includes('这条分支没有经过触发卡')).length,1,'one actionable issue, not duplicate validation messages');assert.equal(JSON.stringify(b),draft,'diagnosis never inserts triggers or edits authored rules');
 b.edges=b.edges.filter(edge=>edge.to!=='poison');b.edges.push(e('eat','poison'));assert.equal(G.playerTriggerPathIssue(b),null);assert.equal(G.playerDisplayError(b),null,'the trigger connected to this branch is recognized');
}
{
 const b=make();b.nodes.push(n('deny','effect',{effect:'behavior',target:'actor',behaviorAction:'break_block',behaviorDecision:'deny',value:1}));b.edges.push(e('o','deny'));
 const before=JSON.stringify(b);assert.equal(G.validate(b,defs),true);assert.equal(G.playerDisplayError(b),null);
 const parts=G.playerDisplayParts(b);assert.ok(parts.behavior);assert.ok(parts.visual);assert.ok(parts.actual);
 assert.deepEqual(G.evaluate(b,read,'change').chosen.map(p=>p.node.id).sort(),['deny','glow']);
 assert.deepEqual(G.evaluate(b,read,'eat').chosen.map(p=>p.node.id).sort(),['add','deny','glow','skin']);
 assert.equal(JSON.stringify(b),before);b.enabled=false;assert.equal(G.evaluate(b,read,'eat').chosen.length,0);
 console.log('PASS mixed behavior/eating/display: no lost branch, no event on permission evaluation, unified enable flag');
}
