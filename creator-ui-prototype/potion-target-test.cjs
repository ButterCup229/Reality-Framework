const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const board={event:'potion_hit',targetPlayer:'b'},context={model:{actor:'a'},cBoard:()=>board,cRead:()=>0,root:{addEventListener(){}}};vm.createContext(context);vm.runInContext(fs.readFileSync('features/workspace/canvas-project.js','utf8'),context);
assert.equal(vm.runInContext('cTargetPlayer()',context),'b');board.event='potion_drink';assert.equal(vm.runInContext('cTargetPlayer()',context),'a','drinking target is the actual drinker');
context.model.actor='b';assert.equal(vm.runInContext('cTargetPlayer()',context),'b');board.event='potion_pulse';board.targetPlayer='a';assert.equal(vm.runInContext('cTargetPlayer()',context),'a','cloud target remains independent from thrower');
console.log('PASS potion simulation: drinking aliases target to actor; splash/cloud retain independently selected target');
