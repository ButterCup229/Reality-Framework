const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const handlers=new Map(),node={id:'buff-one',effect:'buff',value:5,duration:20,target:'actor'};
let commits=0;
const context={model:{view:'canvas'},document:{addEventListener:(name,fn)=>handlers.set(name,fn)},root:{contains:()=>true},esc:value=>String(value??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;'),cBoard:()=>({nodes:[node]}),cCommit:fn=>{commits++;fn();}};
context.RFNativeStatuses=require('./features/effects/native-statuses.cjs');vm.createContext(context);vm.runInContext(fs.readFileSync(require('node:path').join(__dirname,'features/effects/canvas-status-presentation.js'),'utf8'),context);
assert.match(context.cStatusPresentationEditor(node),/游戏 HUD 和 O 窗口/);assert.match(context.cStatusPresentationEditor(node),/按 F1 隐藏游戏 HUD/);assert.equal(node.presentation,undefined);
const change=(key,value,type='text')=>handlers.get('change')({target:{dataset:{cStatusNode:node.id,cStatusPresentation:key},value,type,checked:value},stopImmediatePropagation(){}});
change('visible',true,'checkbox');change('name','<custom>');change('description','第一行\n第二行');change('icon','texture:custom:textures/gui/a.png');
assert.equal(node.presentation.visible,true);assert.equal(node.presentation.name,'<custom>');assert.equal(node.presentation.description,'第一行\n第二行');
assert.match(context.cStatusPresentationEditor(node),/&lt;custom>/);assert.match(context.cStatusPresentationEditor(node),/texture:custom:textures\/gui\/a.png/);
change('visible',false,'checkbox');assert.equal(node.presentation.visible,false);assert.equal(node.value,5);assert.equal(node.duration,20);assert.equal(node.target,'actor');
node.effect='behavior';assert.match(context.cStatusPresentationEditor(node),/解除交互限制/);node.effect='audio';assert.equal(context.cStatusPresentationEditor(node),'');
const before=commits;change('visible',true);assert.equal(commits,before);
console.log('STATUS_PRESENTATION_UI_PASS defaults, author metadata, XSS escaping, hidden does not change effect, behavior, unrelated types');

// Both the grouped child-card inspector and the legacy inspector call the real
// shared behavior editor. Test these entry points, not just the optional widget.
Object.assign(context,{document:{addEventListener:()=>{}},RFGraph:require('./features/workspace/canvas-engine.cjs'),cRead:()=>{},opts:rows=>rows.map(([value,label])=>`<option value="${value}">${label}</option>`).join('')});
for(const file of ['features/workspace/canvas-advanced.js','features/effects/canvas-effect-groups.js'])vm.runInContext(fs.readFileSync(require('node:path').join(__dirname,file),'utf8'),context);
node.effect='behavior';node.behaviorAction='move';node.behaviorDecision='deny';node.behaviorMode='timed';node.behaviorTicks=80;
const behaviorBefore=JSON.stringify(node);
for(const html of [context.cBehaviorEditor(node),context.cEffectParameters(node)]){
  assert.equal((html.match(/data-c-status-presentation="visible"/g)||[]).length,1,'the actual behavior editor must contain exactly one display toggle');
  for(const field of ['name','description','icon'])assert.match(html,new RegExp(`data-c-status-presentation="${field}"`));
  assert.match(html,/data-c-behavior-seconds value="4"/);
}
assert.equal(JSON.stringify(node),behaviorBefore,'rendering must not alter behavior permissions or metadata');
console.log('STATUS_PRESENTATION_BEHAVIOR_ENTRY_PASS grouped and shared inspector expose one editable presentation, no mutation');

// Exercise the production graph validator, not a duplicate test-only validator.
const graph=require('./features/workspace/canvas-engine.cjs');
const nodeOf=(id,type,data)=>({id,type,name:id,x:0,y:0,...data});
const effect=nodeOf('out','effect',{effect:'buff',target:'actor',ref:'x:value',value:5,text:'x:status',enabled:true,color:'#ffffff',duration:20});
const board={id:'p',name:'p',kind:'player',scope:'event',values:{},camera:{x:0,y:0,zoom:1},nodes:[nodeOf('root','object',{kind:'player',props:{},slots:[],values:{}}),nodeOf('trigger','trigger',{event:'eat'}),effect],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'out',port:'next'}]};
const defs=[{id:'x:value',name:'数值',domain:'player',initial:0}];
for(const presentation of [undefined,null,{}, {visible:true,name:'自定义',description:'多行\n说明',icon:'item:minecraft:apple'}, {icon:'texture:custom:textures/gui/test.png'}, {name:' '.repeat(200)+'短名'+' '.repeat(200)}]){
  effect.presentation=presentation;const before=structuredClone(board);graph.validate(board,defs);assert.deepEqual(board,before);
}
for(const presentation of [[],false,{visible:'true'},{name:null},{description:5},{extra:'bad'},{name:'x'.repeat(129)},{description:'x'.repeat(1025)},{name:'\0'},{icon:'https://host/a.png'},{icon:'texture:custom:../a.png'},{icon:'texture:custom:textures/a.jpg'},{name:'\u00a0'.repeat(129)}]){
  effect.presentation=presentation;assert.throws(()=>graph.validate(board,defs));
}
effect.presentation={visible:true,name:'not lost',description:'export metadata',icon:'item:minecraft:apple'};
assert.deepEqual(graph.executable(board).nodes.find(n=>n.id==='out').presentation,effect.presentation);
console.log('STATUS_PRESENTATION_GRAPH_PASS strict production validation, Java whitespace parity, no draft mutation, executable preserves metadata');
