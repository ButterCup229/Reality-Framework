const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const engine=require('./features/triggers/trigger-mount-engine.cjs'),graph=require('./features/workspace/canvas-engine.cjs');
const region={subject:'actor',shape:'sphere',origin:'fixed',dimension:'minecraft:overworld',minX:0,minY:0,minZ:0,maxX:16,maxY:256,maxZ:16,centerX:0,centerY:0,centerZ:0,radius:2};
const mount=mode=>({range:{enabled:true,mode,region}}),input=(now,inside,baseAccepted=true)=>({event:'tick',baseEvent:'enter_range',now,inside,baseAccepted});
assert.throws(()=>engine.step(mount('enter'),{...input(0,true),baseEvent:'eat'}),/独立事件/);
assert.throws(()=>engine.validateEvent('enter_range',undefined));
let step=engine.step(mount('enter'),input(0,false));step=engine.step(mount('enter'),input(1,true,false),step.next);assert.equal(step.fire,false);assert.equal(engine.step(mount('enter'),input(2,true),step.next).fire,false);
assert.equal(engine.step(mount('enter'),input(4,true),engine.step(mount('enter'),input(0,false)).next).fire,false,'gap is not crossing');
const leaveInput=(now,inside)=>({...input(now,inside),baseEvent:'leave_range'});
step=engine.step(mount('leave'),leaveInput(0,true));step=engine.step(mount('leave'),leaveInput(1,false),step.next);assert.equal(step.fire,true);assert.equal(engine.step(mount('leave'),leaveInput(1,false),step.next).fire,false);
const b={id:'b',name:'range',enabled:true,camera:{x:0,y:0,zoom:1},timerElapsed:0,nodes:[
 {id:'o',type:'object',name:'object',x:0,y:0,kind:'item',entry:true},
 {id:'c',type:'check',name:'check',x:0,y:0,priority:1,mode:'all',conditions:[{source:'actor',ref:'score',op:'>',right:'number',value:0}]},
 {id:'t',type:'trigger',name:'range',x:0,y:0,event:'enter_range',mounts:mount('enter')},
 {id:'e',type:'effect',name:'add',x:0,y:0,effect:'add',target:'actor',ref:'score',value:1,enabled:true}],edges:[{id:'a',from:'o',to:'c',port:'next'},{id:'b',from:'c',to:'t',port:'yes'},{id:'c',from:'t',to:'e',port:'next'}]};
let score=1,x=10;const read=()=>score;read.acceptTrigger=()=>true;read.position=()=>({x,y:0,z:0,dimension:'minecraft:overworld'});
const env={model:{actor:'a',view:'canvas'},cBoard:()=>b,cRead:read,RFTriggerMounts:engine,RFGraph:graph,document:{addEventListener(){}},clone:structuredClone,cRangeDefaults:()=>structuredClone(region),cCurrent:()=>b.nodes[2],cCommit:fn=>fn()};
env.cUseCurrentRangeDimension=()=>{}; // Isolated trigger test; context hydration has its own integration coverage.
vm.createContext(env);vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-trigger-mounts.js'),'utf8'),env);
require('./test-trigger-ui.cjs')(env);
function run(t){b.timerElapsed=t;vm.runInContext('cTriggerTransitions=new Map()',env);const result=graph.evaluate(b,read,'tick');b.triggerRuntime={...b.triggerRuntime,...Object.fromEntries(vm.runInContext('cTriggerTransitions',env))};vm.runInContext('cTriggerTransitions=null',env);return result.chosen.length;}
assert.equal(run(0),0);x=0;assert.equal(run(1),1);assert.equal(run(1),0);assert.equal(run(2),0);
x=10;assert.equal(run(3),0);score=0;x=0;assert.equal(run(4),0);score=1;assert.equal(run(5),0,'prefix change inside is not entry');
x=10;run(6);x=0;assert.equal(run(7),1);
const before=JSON.stringify(b.triggerRuntime);graph.evaluate(b,read,'tick');assert.equal(JSON.stringify(b.triggerRuntime),before,'render cannot commit movement');
env.el={dataset:{cField:'event'},value:'eat'};vm.runInContext('cTriggerChange(el)',env);assert.equal(b.nodes[2].mounts.range.mode,'inside');
env.el.value='leave_range';vm.runInContext('cTriggerChange(el)',env);assert.equal(b.nodes[2].mounts.range.mode,'leave');assert.equal(b.nodes[2].mounts.range.enabled,true);
console.log('PASS range events: explicit semantics, gaps, enter/leave, repeat suppression, prefix baseline, render purity and inspector normalization');
