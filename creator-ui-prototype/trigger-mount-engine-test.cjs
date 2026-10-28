const assert=require('node:assert/strict'),engine=require('./features/triggers/trigger-mount-engine.cjs'),graph=require('./features/workspace/canvas-engine.cjs');
const region={subject:'actor',shape:'dimension',dimension:'minecraft:overworld',origin:'fixed',minX:0,minY:0,minZ:0,maxX:16,maxY:256,maxZ:16,centerX:0,centerY:64,centerZ:0,radius:16};
const mounts={range:{enabled:true,mode:'inside',region},timer:{enabled:true,mode:'interval',ticks:20,unit:'tick',exit:'cancel'}};
const input=(now,inside,event='tick')=>({now,inside,event,baseEvent:'tick'});
let state={};let step=engine.step(mounts,input(20,false),state);assert.equal(step.fire,false);state=step.next;
step=engine.step(mounts,input(40,true),state);assert.equal(step.fire,true);state=step.next;
assert.equal(engine.step(mounts,input(40,true),state).fire,false);assert.equal(engine.step(mounts,input(41,true),state).fire,false);assert.equal(engine.step(mounts,input(60,null),state).fire,false);
const enter={range:{...mounts.range,mode:'enter'},timer:{...mounts.timer,mode:'delay',ticks:10}};
const spatialInput=(now,inside)=>({...input(now,inside),baseEvent:'enter_range'});
step=engine.step(enter,spatialInput(0,true));assert.equal(step.fire,false);assert.equal(step.next.due,undefined);
state=engine.step(enter,spatialInput(1,false),step.next).next;step=engine.step(enter,spatialInput(2,true),state);assert.equal(step.next.due,12);assert.equal(step.fire,false);state=step.next;
const before=JSON.stringify(state);assert.equal(engine.step(enter,spatialInput(12,true),state).fire,true);assert.equal(JSON.stringify(state),before,'preview must not mutate');
step=engine.step(enter,spatialInput(5,false),state);assert.equal(step.next.due,undefined);assert.equal(engine.step(enter,spatialInput(12,false),step.next).fire,false);
const continued={...enter,timer:{...enter.timer,exit:'continue'}};step=engine.step(continued,spatialInput(5,false),state);assert.equal(step.next.due,12);assert.equal(engine.step(continued,spatialInput(12,false),step.next).fire,true);
const food={...mounts,timer:{...mounts.timer,mode:'delay',ticks:2,unit:'second'}};state=engine.step(food,{...input(10,true,'eat'),baseEvent:'eat'}).next;assert.equal(state.due,50);assert.equal(engine.step(food,{...input(50,true),baseEvent:'eat'},state).fire,true);
assert.equal(engine.step(food,{...input(0,true),baseEvent:'eat'},state).fire,false,'rewind resets wait');
assert.throws(()=>engine.validate({...mounts,timer:{...mounts.timer,ticks:0}}));
const trigger={id:'t',type:'trigger',event:'tick',name:'组合触发',x:1,y:2,mounts},board={id:'b',name:'b',camera:{x:0,y:0,zoom:1},nodes:[trigger],edges:[]};graph.validate(board,[]);let id=0;const pasted=graph.paste(board,graph.copy(board,['t']),()=>String(++id),[]);assert.deepEqual(pasted.nodes[0].mounts,mounts);pasted.nodes[0].mounts.timer.ticks=99;assert.equal(trigger.mounts.timer.ticks,20);
console.log('PASS combined range/timer: interval gating, dedup, enter baseline, delay, cancel/continue, food delay, unloaded, rewind, validation and copy isolation');

// Current raw-tick fixture, independent of removed document migrations.
const fs=require('node:fs'),vm=require('node:vm');
const env={model:{},cRead:{},document:{addEventListener(){}},clone:structuredClone};
vm.createContext(env);vm.runInContext(fs.readFileSync(require('node:path').join(__dirname,'features/triggers/canvas-trigger-mounts.js'),'utf8'),env);
const simulated={nodes:[],edges:[],timerElapsed:0};env.cBoard=()=>simulated;env.RFTriggerMounts=engine;env.RFGraph=graph;env.cRead.acceptTrigger=()=>true;env.cRead.position=()=>({x:1,y:1,z:1,dimension:'minecraft:overworld'});env.model.actor='a';
env.rawTick={id:'raw',type:'trigger',event:'tick',ticks:7};
for(const [time,expected] of [[0,false],[6,false],[7,true],[8,false],[14,true]]){simulated.timerElapsed=time;assert.equal(vm.runInContext("cRead.acceptTriggerEvent(rawTick,'tick')",env),expected);}
env.rawTick.mounts={range:mounts.range,timer:{...mounts.timer,enabled:false,ticks:100}};
simulated.timerElapsed=6;assert.equal(vm.runInContext("cRead.acceptTriggerEvent(rawTick,'tick')",env),false);
simulated.timerElapsed=7;assert.equal(vm.runInContext("cRead.acceptTriggerEvent(rawTick,'tick')",env),true);
console.log('PASS raw/disabled interval preview: respects elapsed cadence even with a range mount');
