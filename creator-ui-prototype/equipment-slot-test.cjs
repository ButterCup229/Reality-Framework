const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const b={nodes:[],edges:[],event:'equipment_tick',equipmentPreview:{'a:chest':'old-node','b:head':'other-player'}};
const model={actor:'a'},env={RFGraph:require("./features/workspace/canvas-engine.cjs"),model,cBoard:()=>b,cEvents:{equip:'穿上',unequip:'卸下',equipment_tick:'装备 tick'},cSimulateWorld(){},esc:String,clone:structuredClone};vm.createContext(env);vm.runInContext(fs.readFileSync('features/workspace/canvas-mounts.js','utf8'),env);
const card={id:'new-node',type:'function',ability:'equipment',enabled:true,parentId:'object',params:{slot:'chest',armor:8}};b.nodes=[card];env.card=card;
const accept=event=>vm.runInContext(`cAcceptComponent(card,'${event}')`,env);
assert.equal(accept('equipment_tick'),true,'another form in the same slot remains equipped');card.params.slot='head';assert.equal(accept('equipment_tick'),false,'new slot does not move the physical item');assert.equal(b.equipmentPreview['a:chest'],'old-node');
card.params.slot='chest';assert.equal(accept('equipment_tick'),true,'returning compatible form resumes');
card.params.slot='head';b.event='equip';vm.runInContext("cSimulateComponents(cBoard(),{objects:[{node:{id:'object'}}],active:['new-node']},'a',[])",env);
assert.equal(b.equipmentPreview['a:head'],'new-node');assert.equal(b.equipmentPreview['a:chest'],undefined);assert.equal(b.equipmentPreview['b:head'],'other-player');
b.event='unequip';vm.runInContext("cSimulateComponents(cBoard(),{objects:[],active:[]},'a',[])",env);assert.equal(b.equipmentPreview['a:head'],undefined,'removing a non-equipment form still clears physical slot');assert.equal(b.equipmentPreview['b:head'],'other-player');
console.log('PASS equipment slots: same-slot forms, suspended wrong slot, manual move, removal without active ability and other-player isolation');
card.params={slot:'offhand',blocking:true,reduction:2};b.event='block_hit';
for(const [reduction,remaining] of [[2,0],[-2,10],[0.5,5]]){card.params.reduction=reduction;env.lines=[];vm.runInContext("cSimulateComponents(cBoard(),{objects:[{node:{id:'object'}}],active:['new-node']},'a',lines)",env);assert.ok(env.lines.some(line=>line.includes('剩余伤害 '+remaining)));assert.equal(card.params.reduction,reduction,'simulation must preserve authored value');}
console.log('PASS shield preview matches native effective blocking bounds without changing authored values');
