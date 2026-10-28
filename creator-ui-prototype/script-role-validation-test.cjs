const assert=require('node:assert/strict'),S=require('./features/scripts/script-engine.cjs');
const defs=[{id:'qa:player',domain:'player'},{id:'qa:entity',domain:'entity'},{id:'qa:item',domain:'item'}];
const actions=[{target:'target',effect:'add',ref:'qa:entity',value:-2}],permissions={target:{write:['qa:entity'],nativeStatuses:['minecraft:glowing']}},bound={target:['qa:entity']};
assert.equal(S.validate(actions,defs,permissions,bound,{target:'entity'})[0].value,-2);
assert.throws(()=>S.validate(actions,defs,permissions,bound,{target:'player'}),/分区/,'entity output cannot mutate a simulated player');
assert.throws(()=>S.validate([{...actions[0],effect:'grant'}],defs,permissions,{}, {target:'player'}),/分区/,'grant cannot invent another target type');
assert.throws(()=>S.validate([{target:'self',effect:'grant',ref:'qa:entity',value:1}],defs,{self:{write:['qa:entity']}},{},{self:'item'}),/分区/,'self follows the actual authored object kind');
assert.equal(S.validate([{target:'target',effect:'status',text:'minecraft:glowing',value:1,duration:80}],defs,permissions,{}, {target:'entity'})[0].effect,'status');
console.log('PASS script preview roles: player/entity target separation, self partition, missing-binding rules and native status authority');
