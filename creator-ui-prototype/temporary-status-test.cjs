const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const bags={actor:{'test:x':50},world:{'test:x':50},self:{'test:x':50}},model={canvas:{simClock:0}},cRead=()=>0;cRead.resolveTarget=x=>x==='actor'?'a':x;
const context={RFVariableBounds:require('./features/variables/variable-bounds.cjs'),RFGraph:require('./features/workspace/canvas-engine.cjs'),model,cRead,cBoard:()=>({id:'one'}),cBag:x=>bags[x],document:{addEventListener(){}},n:null};context.RFNativeStatuses=require('./features/effects/native-statuses.cjs');vm.createContext(context);vm.runInContext(fs.readFileSync('features/workspace/canvas-advanced.js','utf8'),context);
const apply=(target,id='test:buff',value=10,duration=20,enabled=true)=>{context.n={effect:'buff',name:'Test',text:id,target,ref:'test:x',value,duration,enabled};vm.runInContext('cApplyTimedEffect(n,[])',context);};
const value=target=>{context.target=target;context.base=bags[target]['test:x'];return vm.runInContext('cBuffValue(target,"test:x",base)',context);};
for(const target of Object.keys(bags)){apply(target);assert.equal(value(target),60);bags[target]['test:x']=20;assert.equal(value(target),30,'setting base never removes status');}
model.canvas.simClock=10;apply('actor');assert.equal(value('actor'),30,'same ID refreshes');apply('actor','test:second',-3);assert.equal(value('actor'),27,'different IDs add');
model.canvas.simClock=20;assert.equal(value('world'),20);assert.equal(value('self'),20);assert.equal(value('actor'),27,'refresh deadline retained');
apply('actor','test:second',0,20,false);assert.equal(value('actor'),30);model.canvas.simClock=30;assert.equal(value('actor'),20,'expiry exposes latest base');
delete bags.self['test:x'];assert.throws(()=>apply('self'),/未绑定/);assert.throws(()=>apply('actor','test:bad',1,.5),/正整数/);assert.throws(()=>apply('actor','bad id'),/效果 ID/);
console.log('PASS temporary status preview: base/effective separation, refresh, addition, removal, expiry, missing binding rejection and integer ticks');
