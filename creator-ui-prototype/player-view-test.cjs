const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),G=require('./features/workspace/canvas-engine.cjs');
const defs=[{id:'player.sanity',domain:'player'},{id:'world.phase',domain:'world'}];
const node=(id,type,fields={})=>({id,type,name:id,x:0,y:0,...fields});
const effect=(id,fields={})=>node(id,'effect',{effect:'glow',target:'target',ref:'player.sanity',value:1,text:'',enabled:true,color:'#ff0000',...fields});
const edge=(from,to,port='next')=>({id:from+'-'+to,from,to,port});
const condition=(source,ref,value)=>({source,ref,op:'>=',right:'number',rightSource:source,value});
const make=()=>({id:'view',name:'View',camera:{x:0,y:0,zoom:1},values:{},nodes:[node('o','object',{kind:'player',props:{},slots:[],values:{}}),node('t','trigger',{event:'change',watchMode:'selected',watches:[]}),node('c','check',{mode:'all',priority:10,conditions:[condition('observer','player.sanity',40),condition('target','player.sanity',20),condition('world','world.phase',1)]}),effect('g')],edges:[edge('o','t'),edge('t','c'),edge('c','g','yes')]});
let board=make();assert.equal(G.validate(board,defs),true);assert.equal(G.playerDisplayError(board),null);
board.nodes[3].requireSight='true';assert.throws(()=>G.validate(board,defs),/布尔/);board.nodes[3].requireSight=false;assert.equal(G.validate(board,defs),true);delete board.nodes[3].requireSight;
const model={canvas:{version:1,boardId:'view',boards:[board]},variables:defs};
const ctx={model,RFGraph:G,root:{addEventListener(){}},document:{addEventListener(){}},opts:rows=>rows.map(([id,label])=>`<option value="${id}">${label}</option>`).join(''),esc:String,uid:()=> 'new-effect'};
vm.createContext(ctx);for(const file of ['features/workspace/canvas-app.js','features/workspace/canvas-project.js'])vm.runInContext(fs.readFileSync(file,'utf8'),ctx);
const exec=s=>vm.runInContext(s,ctx),reason=()=>exec('cVisualReason(cBoard().nodes[3])');
assert.equal(exec('cNode("effect").requireSight'),false,'new effects preserve the legacy through-wall default');
assert.equal(exec('cNode("effect").color'),'#ffffff','new outline effects default to vanilla white');
assert.equal(board.nodes[3].color,'#ff0000','existing authored colours are not rewritten');
assert.equal(reason(),'');board.spatial={loaded:true,inView:true,distance:10};assert.equal(exec('cScope().hasSight'),true,'old spatial drafts assume unobstructed simulation');
board.spatial.hasSight=false;assert.equal(reason(),'','missing setting permits through-wall display');board.nodes[3].requireSight=true;assert.match(reason(),/遮挡/);
for(const range of ['view','loaded','distance']){board.nodes[3].range=range;board.nodes[3].distance=20;assert.match(reason(),/遮挡/,range+' respects independent sight setting');board.nodes[3].requireSight=false;assert.equal(reason(),'');board.nodes[3].requireSight=true;}
board.spatial.hasSight=true;board.spatial.inView=false;board.nodes[3].range='view';assert.match(reason(),/不在视野/);board.nodes[3].range='loaded';assert.equal(reason(),'','loaded permits behind-camera targets');
board.nodes[3].range='distance';board.spatial.distance=21;assert.match(reason(),/超出/);board.spatial.distance=20;assert.equal(reason(),'','distance boundary inclusive');board.spatial.loaded=false;assert.match(reason(),/未加载/);
board.spatial={loaded:true,inView:true,hasSight:true,distance:10};board.nodes[3].effect='value';board.nodes[3].enabled=false;assert.equal(reason(),'','disabled label still participates in priority selection to suppress weaker labels');board.nodes[3].enabled=true;
assert.match(exec('cScopeEditor(cBoard().nodes[3])'),/data-c-field="requireSight"/);assert.doesNotMatch(exec('cScopeEditor(cBoard().nodes[3])'),/data-c-field="audience"/);
assert.doesNotThrow(()=>exec('validateCanvas(model.canvas,model.variables)'));board.spatial.hasSight=1;assert.throws(()=>exec('validateCanvas(model.canvas,model.variables)'),/模拟范围/);delete board.spatial.hasSight;
console.log('PASS sight UI: independent loaded/view/distance and occlusion, legacy defaults, disabled label and schema');

for(const kind of ['glow','value'])for(const property of ['range','distance','requireSight']){
  const b=make();b.nodes[3].effect=kind;const other={...b.nodes[3],id:'other'};b.nodes.push(other);b.edges.push(edge('c','other','yes'));
  assert.equal(G.evaluate(b,()=>50).chosen.length,1,'identical display branches merge');
  other[property]=property==='range'?'view':property==='distance'?16:true;
  assert.equal(G.evaluate(b,()=>50).chosen.length,1,kind+' '+property+' merges when both eligible and final output agrees');assert.equal(G.evaluate(b,()=>50).blocked.length,0);assert.ok(G.conflicts(b).some(i=>i.kind==='possible'),'scope differences are potential warnings, not contradictory results');assert.ok(!G.conflicts(b).some(i=>i.kind==='error'));
  other.color='#00ff00';assert.equal(G.evaluate(b,()=>50).blocked.length,1,'different eligible final colors still conflict');
}
{
  const b=make();b.nodes.push({...b.nodes[3],id:'other',range:'loaded',distance:32,requireSight:false,audience:'all'});b.edges.push(edge('c','other','yes'));assert.equal(G.evaluate(b,()=>50).chosen.length,1,'legacy defaults and qualified-all audience are equivalent');
  b.nodes[4].effect='value';b.nodes[3].effect='value';b.nodes[4].color='#ffffff';assert.equal(G.evaluate(b,()=>50).blocked.length,1,'labels with different colors are not equivalent');
  b.nodes[4].color='#FF0000';assert.equal(G.evaluate(b,()=>50).blocked.length,0,'hex letter case does not change the displayed color');
}
{
  const b=make();b.nodes[3].range='loaded';b.nodes.push(node('high','check',{mode:'all',priority:20,conditions:[]}),effect('near',{color:'#00ff00',range:'distance',distance:5,requireSight:true}));b.edges.push(edge('t','high'),edge('high','near','yes'));
  model.canvas.boards=[b];b.spatial={loaded:true,inView:true,distance:4,hasSight:false};const current=()=>{ctx.n=b.nodes[3];const r=()=>50;r.acceptEffect=n=>{ctx.n=n;return exec('!cVisualReason(n)');};return G.evaluate(b,r).chosen.map(p=>p.node.id);};
  assert.deepEqual(current(),['g'],'ineligible high-priority branch permits eligible lower-priority fallback');b.spatial.hasSight=true;assert.deepEqual(current(),['near']);
  b.nodes[5].effect='value';b.nodes[5].enabled=false;b.nodes[3].effect='value';assert.deepEqual(current(),['near'],'eligible disabled high-priority label suppresses weaker enabled label');model.canvas.boards=[board];
}
const read=(source,ref)=>source==='observer'?50:source==='target'?20:1;read.acceptTrigger=()=>false;read.acceptTriggerEvent=()=>false;
for(const event of ['change','sustain']){const b=make();b.nodes[1].event=event;assert.equal(G.evaluate(b,read,'eat').chosen.length,1,'pure display markers refresh without simulated input events');b.nodes[3].audience='all';assert.equal(G.evaluate(b,(source)=>source==='observer'?0:50,'change').chosen.length,0,'all viewers does not bypass observer conditions');}
{
  const b=make();b.nodes.push(node('s','trigger',{event:'sustain'}),effect('other',{color:'#00ff00'}));b.edges.push(edge('c','s','yes'),edge('s','other'));assert.equal(G.evaluate(b,read).blocked.length,1);assert.ok(G.conflicts(b).some(i=>i.kind==='error'),'change/sustain are the same continuous display domain');
}
console.log('PASS graph: display scope conflicts, equivalent legacy defaults, real-time markers and observer isolation');

const rejected=(edit,re)=>{const b=make();edit(b);assert.match(G.playerDisplayError(b),re);return b;};
for(const kind of ['add','status','appearance'])rejected(b=>{b.nodes.push(effect('extra',{effect:kind}));b.edges.push(edge('c','extra','yes'));},/不借用观看者/);
for(const type of ['script','function'])rejected(b=>{b.nodes.push(node('extra',type));b.edges.push(edge('o','extra'));},/触发卡|没有输出/);
{const b=make();b.nodes[0].props={skinSource:'online_random'};assert.equal(G.playerDisplayError(b),null);}
rejected(b=>b.nodes[0].props={modelAsset:'custom'},/外观/);rejected(b=>b.nodes[0].values={'player.sanity':10},/初始化/);
rejected(b=>b.values={'player.sanity':10},/初始化/);rejected(b=>b.nodes[0].slots=[{slot:0,item:'minecraft:apple',count:1}],/容器/);
rejected(b=>b.nodes[2].conditions[0].source='actor',/历史事件/);rejected(b=>b.nodes[3].target='observer',/目标玩家/);
rejected(b=>b.nodes[1].event='eat',/不借用观看者/);rejected(b=>b.nodes[1].events=['eat'],/不借用观看者/);rejected(b=>b.nodes[1].mounts={timer:{enabled:false}},/挂载/);
rejected(b=>{b.nodes.push(effect('orphan'));},/相连入口/);
const region={subject:'observer',origin:'target',shape:'sphere',dimension:'*',centerX:0,centerY:0,centerZ:0,minX:0,minY:0,minZ:0,maxX:1,maxY:1,maxZ:1,radius:10};
const ranged=make();ranged.nodes[2]={...ranged.nodes[2],type:'range',region};assert.equal(G.playerDisplayError(ranged),null);ranged.nodes[2].region.origin='actor';assert.match(G.playerDisplayError(ranged),/位置/);
const mixed=rejected(b=>{b.nodes[1].event='sustain';b.nodes.push(effect('extra',{effect:'add'}));b.edges.push(edge('c','extra','yes'));},/不借用观看者/);assert.equal(G.validate(mixed,defs),true,'unsupported but structurally valid draft is not destroyed');assert.match(G.evaluate(mixed,read).error,/不借用观看者/);
console.log('PASS publish boundary: mixed side effects are not silently dropped; unsupported drafts remain editable');

{
  const b=make();b.nodes[1].mounts={window:{enabled:true,startTick:23000,endTick:1000}};
  const before=JSON.stringify(b);assert.equal(G.playerDisplayError(b),null);assert.equal(JSON.stringify(b),before);
  for(const day of [23000,23999,0,1000,25000]){b.worldDayTime=day;assert.equal(G.evaluate(b,read,'eat').chosen.length,1,'display reads the daily clock, not event type');}
  for(const day of [1001,22999,25001]){b.worldDayTime=day;assert.equal(G.evaluate(b,read,'sustain').chosen.length,0,'closed window withdraws display');}
  b.nodes[1].mounts.window.enabled=false;assert.equal(G.evaluate(b,read).chosen.length,1,'disabled window preserves realtime display');
  b.nodes[1].mounts.range={enabled:true,mode:'inside',region:{...region,subject:'target',origin:'observer'}};
  const located=Object.assign((...args)=>read(...args),{position:role=>({x:role==='target'?20:0,y:0,z:0,dimension:'minecraft:overworld'})});
  assert.equal(G.playerDisplayError(b),null);assert.equal(G.evaluate(b,located).chosen.length,0,'mounted range actually gates projection');
  located.position=role=>({x:role==='target'?4:0,y:0,z:0,dimension:'minecraft:overworld'});assert.equal(G.evaluate(b,located).chosen.length,1);
  b.nodes[1].mounts.range.region.subject='actor';assert.match(G.playerDisplayError(b),/位置/);
  delete b.nodes[1].mounts.range;b.nodes[1].mounts.timer={enabled:true,mode:'delay',ticks:10,unit:'tick',exit:'cancel'};assert.match(G.playerDisplayError(b),/不借用观看者/);
  b.nodes[1].mounts.timer.enabled=false;assert.equal(G.playerDisplayError(b),null);
  assert.equal(b.triggerRuntime,undefined,'continuous display does not allocate action progress');
}
console.log('PASS realtime display windows: midnight, closed branch, range mount, disabled settings and no action accumulation');

{
  const b=make();b.nodes[1].event='eat';b.nodes[2].conditions=b.nodes[2].conditions.filter(c=>c.source!=='observer');model.canvas.boards=[b];
  const html=exec('cScopeEditor(cBoard().nodes[3])');assert.match(html,/data-c-field="displayTicks"/);assert.match(html,/本次规则玩家/);assert.match(html,/不借用观看者|不能用观看者/);
ctx.RFNativeStatuses=require('./features/effects/native-statuses.cjs');  vm.runInContext(fs.readFileSync('features/workspace/canvas-advanced.js','utf8'),ctx);
  assert.equal(exec('cEffectTargets(cBoard().nodes[3]).length'),1);assert.equal(exec('cEffectTargets(cBoard().nodes[3])[0][1]'),'本次规则选中的玩家');
  b.nodes[3].effect='add';assert.deepEqual(Array.from(exec('cEffectTargets(cBoard().nodes[3]).map(x=>x[0])')),['target','world']);
  b.nodes[3].effect='status';assert.equal(exec('cEffectTargets(cBoard().nodes[3]).length'),1);model.canvas.boards=[board];
}
console.log('PASS inspector: event duration and clear rule-player/observer roles; unavailable output targets are not offered');

{
  const b=make();b.nodes[0].kind='item';b.nodes[3].effect='status';model.canvas.boards=[b];
  for(const [event,label] of [['attack','被命中的玩家／生物'],['potion_hit','药剂命中的玩家／生物'],['hurt','受伤的玩家（本人）']]){
    b.nodes[1].event=event;assert.equal(exec('cEffectTargets(cBoard().nodes[3]).find(x=>x[0]==="target")[1]'),label);
  }
  b.nodes[1].events=['attack','hurt'];assert.equal(exec('cEventTargetLabel(cBoard().nodes[3])'),'本次动作提供的目标（如被攻击者）');
  assert.equal(exec('cEventTargetLabel({})'),'本次动作提供的目标（如被攻击者）','an incomplete output keeps a generic label');model.canvas.boards=[board];
}
