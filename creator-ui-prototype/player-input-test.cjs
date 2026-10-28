const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),G=require('./features/workspace/canvas-engine.cjs');
for(const key of [32,65,71,257,290,314,340])assert.ok(G.validInputKey(key));
for(const key of [-1,0,58,349,71.5,Infinity])assert.ok(!G.validInputKey(key));
const t={id:'t',type:'trigger',event:'key_press',keyCode:72,events:['key_press','jump'],eventMode:'all'};
assert.equal(G.combinationConfig(t).keyCode,72);
let step=G.combinationStep(t,'key_press',1,'a',null,71);assert.equal(step.next.mask,0);
step=G.combinationStep(t,'key_press',2,'b',step.next,72);assert.equal(step.fire,false);assert.equal(step.next.mask,1);
assert.equal(G.combinationStep(t,'jump',3,'c',step.next).fire,true);
assert.throws(()=>G.combinationConfig({...t,keyCode:71.5}));
const b={id:'input',name:'按键',scope:'event',form:'held',timerElapsed:0,simKeyCode:72,nodes:[{id:'o',type:'object',kind:'item',entry:true,props:{appearance:'minecraft:paper'}},{id:'t',type:'trigger',event:'key_press',keyCode:71},{id:'t2',type:'trigger',event:'key_press',keyCode:72},{id:'e',type:'effect',effect:'native_value',nativeOperation:'food_add',target:'actor',value:1}],edges:[{from:'o',to:'t',port:'next'},{from:'t',to:'t2',port:'next'},{from:'t2',to:'e',port:'next'}]};
b.camera={x:0,y:0,zoom:1};for(const n of b.nodes){n.name=n.id;n.x=0;n.y=0;if(n.type==='object')n.slots=[];if(n.type==='effect')Object.assign(n,{text:'',enabled:true,color:'#ffffff'});}
for(const [i,e] of b.edges.entries())e.id='edge-'+i;
const read=()=>8;read.acceptTrigger=()=>true;
const env={RFVariableBounds:require('./features/variables/variable-bounds.cjs'),model:{view:'canvas',actor:'a'},cRead:read,cBoard:()=>b,RFNativeAttributes:require('./features/effects/native-attributes.cjs'),RFGraph:G,RFTriggerMounts:require('./features/triggers/trigger-mount-engine.cjs'),document:{addEventListener(){}},clone:structuredClone};vm.createContext(env);vm.runInContext(fs.readFileSync('features/triggers/canvas-trigger-mounts.js','utf8'),env);
function run(key,event='key_press'){b.simKeyCode=key;b.simulationSerial=(b.simulationSerial||0)+1;vm.runInContext('cTriggerTransitions=new Map()',env);const result=G.evaluate(b,read,event);b.triggerRuntime??={};for(const [k,v] of vm.runInContext('cTriggerTransitions',env))b.triggerRuntime[k]=v;vm.runInContext('cTriggerTransitions=null',env);return result;}
G.validate(b,[],[b]);assert.equal(run(72).chosen.length,0);assert.equal(run(71).chosen.length,0);assert.equal(run(73).chosen.length,0);assert.equal(run(72).chosen.length,1);
assert.equal(run(72).chosen.length,0);run(71);env.model.actor='b';assert.equal(run(72).chosen.length,0,'B cannot complete A input chain');env.model.actor='a';assert.equal(run(72).chosen.length,1);
// A key property survives ordinary copy/paste and no parent card is invented.
const copied=G.copy(b,new Set(['t']));assert.match(JSON.stringify(copied),/"keyCode":71/);
console.log('PASS player input: real graph validation, key filtering, ALL, two distinct-key stages, actor isolation and copy data');
