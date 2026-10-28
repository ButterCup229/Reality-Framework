const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),A=require('./features/content/entity-abilities.cjs');
function node(ability,params={}){return {id:ability,type:'function',ability,enabled:true,parentId:'root',params};}
for(const mode of ['native','stationary','follow','flee'])assert.equal(A.error(node('entity_ai',{aiMode:mode})), '');
assert.equal(A.error(node('entity_attributes',{armorBonus:4,movementMultiplier:2})), '');
for(const p of [{aiMode:'teleport'},{aiRange:0},{aiRange:257},{aiRange:4,stopDistance:5},{aiSpeed:0},{attackIntervalTicks:0},{attackIntervalTicks:1.5},{attackIntervalTicks:72001},{invented:1}])assert.notEqual(A.error(node('entity_ai',p)),'');
for(const p of [{movementMultiplier:NaN},{movementMultiplier:-1},{movementMultiplier:17},{armorBonus:'4'},{knockbackResistanceBonus:1.1}])assert.notEqual(A.error(node('entity_attributes',p)),'');
assert.equal(A.boardError({nodes:[node('entity_ai'),node('entity_ai',A.defaults('entity_ai'))]}),'');
assert.notEqual(A.boardError({nodes:[node('entity_ai'),node('entity_ai',{aiMode:'flee'})]}),'');
assert.equal(A.boardError({nodes:[node('entity_ai'),{...node('entity_ai',{aiMode:'flee'}),enabled:false}]}),'');
assert.equal(A.edgeError({type:'object',kind:'entity'},node('entity_ai')),'');
assert.notEqual(A.edgeError({type:'object',kind:'player'},node('entity_ai')),'');
assert.notEqual(A.edgeError(node('entity_ai'),{type:'object',kind:'entity'}),'');
const env={RFEntityAbilities:A,cAbilities:{},cFunctionFields:{},cFunctionOptions:{},cPassiveAbilities:[],cMountPresets:[{title:'能力与属性',items:[]}]};
vm.createContext(env);vm.runInContext(fs.readFileSync(__dirname+'/features/content/canvas-entity-abilities.js','utf8'),env);
assert.equal(env.cAbilities.entity_ai,'生物共享 AI');assert.equal(env.cFunctionFields.entity_attributes.length,5);assert.equal(env.cFunctionOptions.aiMode.length,4);assert.equal(env.cPassiveAbilities.length,2);
env.n=node('entity_ai');assert.match(vm.runInContext('cEntityAbilityHelp(n)',env),/不随观看者/);assert.match(vm.runInContext('cEntityAbilityHelp(n)',env),/不会瞬移/);
console.log('PASS entity abilities: validation, shared conflict, disabled declaration, ownership, UI fields and safety text');
