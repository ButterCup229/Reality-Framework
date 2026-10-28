const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs');
function board(){return {id:'world',scope:'event',nodes:[
 {id:'root',type:'object',kind:'world',props:{}},
 {id:'event',type:'trigger',event:'attack'},
 {id:'guard',type:'check',priority:5,mode:'all',conditions:[{source:'actor',ref:'p:x',op:'<=',right:'number',value:20}]},
 {id:'time',name:'时间',type:'function',ability:'world_time',parentId:'root',enabled:true,params:{timeAction:'add',timeValue:500,cycle:false}},
 {id:'rain',name:'天气',type:'function',ability:'world_weather',parentId:'root',enabled:true,params:{weather:'thunder',weatherDuration:200}}
 ],edges:[['root','event'],['event','guard'],['guard','time','yes'],['guard','rain','yes']].map(([from,to,port='next'])=>({from,to,port})).concat(['time','rain'].map(to=>({from:'root',to,port:'next',mount:true})))};}
const b=board(),saved=JSON.stringify(b),read=()=>10;
assert.deepEqual(G.evaluate(b,read,'change').chosen,[],'publishing/repainting is not an event');
assert.deepEqual(G.evaluate(b,()=>30,'attack').chosen,[],'current condition fails');
const evaluated=G.evaluate(b,read,'attack');assert.equal(evaluated.error,undefined);assert.deepEqual(evaluated.blocked,[]);
const values=G.worldChanges(evaluated.chosen);assert.equal(values.time.number,500);assert.equal(values['rule:doDaylightCycle'].flag,false);assert.equal(values.weather.text,'thunder');assert.equal(JSON.stringify(b),saved,'execution graph never mutates draft');
assert.deepEqual(G.triggerChainIssues(b),[]);assert.deepEqual(G.conflicts(b),[]);
const env={RFGraph:G,document:{addEventListener(){}},model:{},cBoard:()=>b};vm.createContext(env);vm.runInContext(fs.readFileSync(__dirname+'/features/world/canvas-time-world.js','utf8'),env);env.b=b;env.result=evaluated;
const plan=vm.runInContext('cWorldPreviewPlan(b,result)',env);assert.equal(b.worldPreview,undefined,'planning is read only');env.plan=plan;vm.runInContext('cApplyWorldPreview(b,plan,[])',env);assert.equal(b.worldDayTime,500);assert.equal(b.worldPreview.weather,'thunder');assert.equal(b.worldPreview.cycle,false);
env.evaluations=[{result:evaluated},{result:evaluated}];vm.runInContext('cPrepareWorldBatch(b,evaluations)',env);assert.equal(Object.keys(env.evaluations[1].worldChanges).length,0,'same simultaneous world output commits once');
const conflict=board();conflict.nodes.push({id:'rule',type:'function',ability:'world_rules',parentId:'root',enabled:true,params:{ruleName:'doDaylightCycle',ruleEnabled:true}});conflict.edges.push({from:'root',to:'rule',port:'next',mount:true},{from:'guard',to:'rule',port:'yes'});
assert.equal(G.evaluate(conflict,read,'attack').blocked.length,1,'time card daylight flag conflicts with explicit rule');assert.ok(G.conflicts(conflict).some(x=>x.kind==='error'));
const unlinked=board();unlinked.edges=unlinked.edges.filter(e=>e.to!=='time'||e.mount);assert.match(G.evaluate(unlinked,read,'attack').error,/不会在发布时执行/);
const passive=board();passive.edges.find(e=>e.to==='time'&&!e.mount).from='root';assert.match(G.evaluate(passive,read,'change').error,/必须经过触发/);
const disabled=board();disabled.nodes.find(n=>n.id==='time').enabled=false;assert.equal(G.worldChanges(G.evaluate(disabled,read,'attack').chosen).time,undefined);
const event=board();Object.assign(event.nodes[1],{type:'function',ability:'world_event',parentId:'root',enabled:true,params:{worldEvent:'weather_change',dimension:'minecraft:overworld'}});delete event.nodes[1].event;event.edges[0].mount=true;
assert.equal(G.worldChanges(G.evaluate(event,read,'weather_change').chosen).time.number,500);event.nodes[1].enabled=false;assert.deepEqual(G.evaluate(event,read,'weather_change').chosen,[]);
const old=board();old.nodes[1].event='world_apply';assert.match(G.evaluate(old,read,'world_apply').error,/不是游戏事件/);
assert.match(G.edgeError(b,'time','event'),/末端输出/);
console.log('PASS world functions: trigger-only, live guards, immutable drafts, native channels, daylight conflict, disabled source, legacy diagnostics, simultaneous output dedup');
