const assert=require('node:assert/strict'),B=require('./features/triggers/time-budget-engine.cjs');
const c={mode:'pause_ready',scope:'player',unit:'tick',interval:10,increment:.1,threshold:1,capacity:2,cost:.5,initial:0};
let s=B.advance(c,B.start(c),100);assert.equal(s.balance,1);assert.equal(s.nextTick,null);
s=B.advance(c,s,10000);assert.equal(s.balance,1);s=B.debit(c,s,10000).next;assert.equal(s.balance,.5);assert.equal(s.nextTick,10010);
s=B.change(c,s,'add',.5,10000);assert.equal(s.balance,1);assert.equal(s.nextTick,null);
const fixed={...c,mode:'fixed'};s=B.advance(fixed,B.start(fixed),105);assert.equal(s.balance,1);s=B.debit(fixed,s,105).next;assert.equal(s.nextTick,110);assert.equal(s.balance,.5);assert.equal(B.advance(fixed,s,Number.MAX_SAFE_INTEGER).balance,2);
assert.throws(()=>B.validate({...c,cost:3}));assert.throws(()=>B.advance(c,B.start(c,10),9));
const huge={...fixed,increment:1e308,threshold:1e308,capacity:1e308,cost:0};assert.equal(B.advance(huge,B.start(huge),100).balance,1e308);
console.log('TIME_BUDGET_DECIMAL_PHASE_CATCHUP_PASS');
