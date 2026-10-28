const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const defs=[{id:'player.r1',domain:'player'}];
const edge=(from,to,port='next')=>({id:from+'-'+to,from,to,port});
const make=()=>({id:'r1',name:'食用限制',kind:'player',enabled:true,camera:{x:0,y:0,zoom:1},values:{},nodes:[
 {id:'root',name:'玩家',type:'object',kind:'player',props:{},values:{},slots:[],x:0,y:0},
 {id:'eat',name:'吃完',type:'trigger',event:'eat',x:0,y:0},
 {id:'check',name:'数值检查',type:'check',priority:5,mode:'all',conditions:[{source:'target',ref:'player.r1',op:'>=',right:'number',value:2}],x:0,y:0},
 {id:'deny',name:'禁止食用',type:'effect',effect:'behavior',target:'actor',behaviorAction:'eat_item',behaviorDecision:'deny',behaviorMode:'timed',behaviorTicks:200,enabled:true,value:1,text:'',color:'#ffffff',x:0,y:0}
],edges:[edge('root','eat'),edge('eat','check'),edge('check','deny','yes')]});
const read=value=>Object.assign((role)=>role==='actor'?value:100,{resolveTarget:role=>role==='actor'?'player:a':role});
let b=make(),before=structuredClone(b);G.validate(b,defs);assert.equal(G.playerDisplayError(b),null);
assert.equal(G.evaluate(b,read(2),'eat').chosen[0].node.behaviorTicks,200);
assert.equal(G.evaluate(b,read(1),'eat').chosen.length,0,'event rechecks the actor, not preview target');
assert.equal(G.evaluate(b,read(2),'attack').chosen.length,0,'other events do not apply the lease');
assert.deepEqual(b,before,'compilation and simulation do not modify the draft');
b.enabled=false;assert.equal(G.evaluate(b,read(2),'eat').chosen.length,0);
for(const duration of [0,-1,0.2,Infinity,Number.MAX_SAFE_INTEGER+1]){b=make();b.nodes[3].behaviorTicks=duration;assert.ok(G.playerDisplayError(b));assert.throws(()=>G.validate(b,defs));}
b=make();b.edges[0].to='check';b.nodes=b.nodes.filter(n=>n.id!=='eat');b.edges=b.edges.filter(e=>e.from!=='eat');assert.match(G.playerDisplayError(b),/没有经过触发卡/);
b.nodes.find(n=>n.id==='deny').behaviorMode='condition';assert.equal(G.playerBehaviorError(b),null);assert.equal(G.evaluate(b,read(2),'attack').chosen.length,1);assert.equal(G.evaluate(b,read(1),'eat').chosen.length,0);
b=make();b.nodes.push({...b.nodes[3],id:'deny-long',behaviorTicks:400});b.edges.push(edge('check','deny-long','yes'));
assert.equal(G.evaluate(b,read(2),'eat').chosen.length,2,'separate lease sources both survive selection');
console.log('PASS behavior time: trigger gating, live check without trigger, actor alias, independent lease sources, valid duration, draft unchanged');
