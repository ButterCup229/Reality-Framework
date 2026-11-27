// Source-only Node regression: no generated HTML, browser, build or world files.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),{randomUUID}=require('node:crypto');
const B=require('./features/building/building-model.cjs'),T=require('./features/content/studio-transfer.cjs');
const clone=value=>structuredClone(value);
function scene(){return {id:randomUUID(),name:'建筑基准',dimension:'minecraft:overworld',priority:0,empty:true,box:{min:{x:0,y:64,z:0},max:{x:15,y:80,z:15}},phases:[{id:randomUUID(),name:'后续建筑',priority:10,mode:'all',conditions:[],empty:true}],flow:{checks:[],links:[]}};}
function fixture(s=scene()){
 const listeners={},elements=new Map(),timers=new Map(),sent=[],dialogs=[],messages=[];let timerId=0,saves=0;
 const element=id=>{if(!elements.has(id))elements.set(id,{innerHTML:'',textContent:'',querySelectorAll:()=>[],querySelector:()=>null});return elements.get(id);};
 const context={console,structuredClone,Set,Map,model:{view:'buildings',buildingScenes:[s],buildingSceneId:s.id,buildingPhaseId:'root',variables:[],canvas:{folders:[],folderAssignments:{}}},RFBuildingModel:B,clone,uid:randomUUID,
  root:{addEventListener(type,listener){(listeners[type]??=[]).push(listener);},querySelector:()=>null,querySelectorAll:()=>[]},
  document:{hidden:false,activeElement:null,addEventListener(){}},$:element,
  setTimeout(fn,ms){const id=++timerId;timers.set(id,{fn,ms});return id;},clearTimeout(id){timers.delete(id);},requestAnimationFrame(){},
  change(fn){fn();},persist:async()=>{saves++;return true;},announce:message=>messages.push(message),cFolders:()=>[],cInstanceSession:null,
  cLibraryDialog:options=>dialogs.push(options),esc:value=>String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;'),opts:(values,current)=>values.map(([value,label])=>'<option value="'+value+'"'+(value===current?' selected':'')+'>'+label+'</option>').join(''),
  cSubcardStyle:()=>'',cSubcardRow:()=>'',cEditorRequests:{async request(type,{body},options){sent.push(clone(body));const result=await context.reply(body);return {id:options.id,...result};}}
 };
 vm.createContext(context);
 for(const file of ['studio-buildings.js','building-canvas.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,'features/building',file),'utf8'),context,{filename:file});
 vm.runInContext('renderBuildings=()=>{};bRenderToolbar=()=>{};bUI.selected=new Set(["root"]);',context);
 const live=vm.runInContext('bLive',context),ui=vm.runInContext('bUI',context);
 const receipt=(revision=2,patch={})=>({entries:[{id:s.id,revision,published:true,enabled:true,hasPlayChanges:true,restorePending:false,restoreError:'',...patch}],editors:[]});
 live.catalog=receipt();context.reply=()=>({ok:true,receipt:receipt()});
 return {context,live,ui,s,sent,dialogs,messages,timers,element,receipt,listeners,saves:()=>saves,select(id){context.model.buildingPhaseId=id;ui.selected=new Set([id]);}};
}
const settle=()=>new Promise(resolve=>setImmediate(resolve));
(async()=>{
 const legacy=scene();assert.equal(B.inventoryMode(legacy),'shared');for(const mode of ['shared','card',null]){const s=scene();s.inventoryMode=mode;s.phases[0].inventoryMode=mode;B.validate({buildingScenes:[s],variables:[]});}for(const value of ['',false,'player',{},[]]){const s=scene();s.inventoryMode=value;assert.throws(()=>B.validate({buildingScenes:[s],variables:[]}),/容器数据/);}assert.equal(B.interactionMode(legacy),'view');assert.equal(B.interactionMode({interactionMode:null}),'view');
 for(const mode of ['view','edit',undefined,null]){const s=scene();s.interactionMode=mode;s.phases[0].interactionMode=mode;B.validate({buildingScenes:[s],variables:[]});}
 for(const mode of ['', 'EDIT','editable',false,0,[],{},['view']])for(const target of ['root','phase']){const s=scene();(target==='root'?s:s.phases[0]).interactionMode=mode;assert.throws(()=>B.validate({buildingScenes:[s],variables:[]}),/进入模式/);}
 const project=clone(require('./studio-seed.json'));project.buildingScenes=[scene()];project.buildingScenes[0].interactionMode='edit';project.buildingScenes[0].phases[0].interactionMode='view';
 assert.deepEqual(T.parse(JSON.stringify(T.exportConfig(project))).buildingScenes,project.buildingScenes,'transfer retains independent root/phase modes');
 const bad=clone(project);bad.buildingScenes[0].interactionMode='unsafe';assert.throws(()=>T.parse(JSON.stringify(T.exportConfig(bad))),/进入模式/);
 {
  const f=fixture();f.context.bNewScene();assert.equal(f.context.bScene().interactionMode,'view');f.context.bAddPhase();assert.equal(f.context.bPhase().interactionMode,'view');
  f.context.bInspector();assert.match(f.element('b-inspector').innerHTML,/data-b-phase-field="interactionMode"/);assert.match(f.element('b-inspector').innerHTML,/冒险模式/);assert.match(f.element('b-inspector').innerHTML,/供作者修改制作基准/);
  const source=scene();source.interactionMode='edit';source.inventoryMode='card';source.phases[0].interactionMode='view';
  const clip={format:'reality-building-cards',version:2,kind:'building',scene:source,nodes:B.ids(source),source:{sceneId:source.id,revision:0}};
  f.context.bPaste(clip);assert.equal(f.context.bScene().interactionMode,'edit');assert.equal(f.context.bScene().inventoryMode,'card');assert.equal(f.context.bScene().phases[0].interactionMode,'view');
  f.context.bPaste({...clip,kind:'nodes',nodes:['root']},{x:20,y:20});assert.equal(f.context.bScene().phases.at(-1).interactionMode,'edit','root-to-phase copy keeps root play mode');assert.equal(f.context.bScene().phases.at(-1).inventoryMode,'card');
  f.context.bPaste({...clip,kind:'nodes',nodes:[source.phases[0].id]},{x:40,y:40});assert.equal(f.context.bScene().phases.at(-1).interactionMode,'view','phase copy keeps own mode');
  f.select('root');f.context.bInspector();assert.match(f.element('b-inspector').innerHTML,/data-b-field="interactionMode"/);
  const change=f.listeners.change[0],input={value:'view',type:'select-one',tagName:'SELECT',dataset:{bField:'interactionMode'},hasAttribute:name=>name==='data-b-field',matches:()=>true};
  change({target:input});assert.equal(f.context.bScene().interactionMode,'view');assert.equal(f.context.bScene().phases.at(-2).interactionMode,'edit','changing root does not inherit to phases');
  delete source.interactionMode;f.context.bPaste({...clip,kind:'nodes',nodes:['root']},{x:60,y:60});assert.equal(f.context.bScene().phases.at(-1).interactionMode,'view','legacy root copy defaults to view');
 }
 {
  const f=fixture(),row=f.live.catalog.entries[0];assert.equal(f.context.bRestoreProblem(f.s,'base'),'');
  row.hasPlayChanges=false;assert.equal(f.context.bRestoreProblem(f.s,'base'),'','container-only restoration remains available');
  for(const [key,value,pattern]of [['published',false,/先应用/],['enabled',false,/先开启/],['restorePending',true,/正在恢复/]]){const old=row[key];row[key]=value;assert.match(f.context.bRestoreProblem(f.s,'base'),pattern);row[key]=old;}
  f.live.catalog.editors=[{sceneId:f.s.id,player:'Other'}];assert.match(f.context.bRestoreProblem(f.s,'base'),/结束.*作者编辑/);f.live.catalog.editors=[];
  for(const key of ['scan','upload','externalEdit']){f.live.catalog[key]={};assert.match(f.context.bRestoreProblem(f.s,'base'),/等待/);delete f.live.catalog[key];}
  f.live.catalog.recording=f.s.id;assert.match(f.context.bRestoreProblem(f.s,'base'),/作者编辑/);delete f.live.catalog.recording;
  f.s.rootRemoved=true;assert.match(f.context.bRestoreProblem(f.s,'base'),/不存在/);delete f.s.rootRemoved;
  assert.match(f.context.bRestoreProblem(f.s,randomUUID()),/不存在/);
  f.context.bRestore();assert.equal(f.sent.length,0,'no request before confirmation');assert.equal(f.dialogs.length,1);
  for(const text of ['容器','画','展示框','背包保持不变','再次取物','同坐标','其他卡片和玩家','不修改制作基准'])assert.ok(f.dialogs[0].message.includes(text),text);
  f.select(f.s.phases[0].id);f.context.reply=body=>({ok:true,receipt:f.receipt(body.operation==='read'?19:20)});
  f.dialogs[0].submit();await settle();assert.deepEqual(f.sent.map(body=>body.operation),['read','restore']);assert.equal(f.sent[1].cardId,'base','confirmation binds its original card');assert.equal(f.sent[1].expectedRevision,19,'restore uses the post-read scene revision');assert.equal(f.saves(),0,'restore never persists/applies authored fields');
 }
 {
  const f=fixture();f.context.bRestore();f.live.catalog.recording=f.s.id;f.dialogs[0].submit();assert.equal(f.sent.length,0,'author started after dialog blocks restore');
 }
 {
  const f=fixture();f.context.reply=()=>({ok:true,receipt:{...f.receipt(23),editors:[{sceneId:f.s.id}]}});await f.context.bRequest({operation:'restore',sceneId:f.s.id,cardId:'base'});await settle();assert.deepEqual(f.sent.map(body=>body.operation),['read'],'fresh catalog revalidates remote author before destructive operation');assert.equal(f.saves(),0);
 }
 {
  const f=fixture();f.context.reply=()=>({ok:false,message:'读取失败'});await f.context.bRequest({operation:'restore',sceneId:f.s.id,cardId:'base'});await settle();assert.deepEqual(f.sent.map(body=>body.operation),['read'],'failed pre-read never sends restore');
 }
 {
  const f=fixture();f.live.pending={id:'poll',body:{operation:'read',automatic:true}};
  await f.context.bRequest({operation:'restore',sceneId:f.s.id,cardId:'base'});assert.equal(f.context.bActionPending(),true);assert.equal(f.sent.length,0);
  f.context.reply=body=>({ok:true,receipt:f.receipt(body.operation==='read'?30:31,{restorePending:body.operation==='restore'})});
  f.context.bCompleteRequest({id:'poll',ok:true,receipt:f.receipt(29)});await settle();assert.deepEqual(f.sent.map(body=>body.operation),['read','restore']);assert.equal(f.sent[1].expectedRevision,30);assert.equal(f.saves(),0);assert.equal(f.timers.size,1,'pending restoration polls without author recording');
  const button={dataset:{bAction:'restore'},disabled:false},host=f.element('b-inspector');host.innerHTML='keep field DOM';host.querySelectorAll=selector=>selector==='[data-b-action]'?[button]:[];
  f.context.bRefreshInspectorActions();assert.equal(button.disabled,true);assert.equal(button.textContent,'正在恢复建筑…');assert.equal(host.innerHTML,'keep field DOM');
  f.context.reply=()=>({ok:false,message:'暂时断线'});await f.context.bRequest({operation:'read',automatic:true},true);assert.equal(f.timers.size,1,'failed poll retains recovery polling');assert.equal(f.sent.filter(body=>body.operation==='restore').length,1,'poll errors do not replay restore');
  f.context.reply=()=>({ok:true,receipt:f.receipt(31,{restoreError:'磁盘故障',restorePending:false})});await f.context.bRequest({operation:'read',automatic:true},true);assert.equal(f.timers.size,0,'settled failure stops busy polling');assert.equal(f.live.catalog.entries[0].restoreError,'磁盘故障');f.context.bRefreshInspectorActions();assert.equal(button.disabled,false);assert.equal(host.innerHTML,'keep field DOM');
 }
 {
  const f=fixture();f.context.reply=body=>body.operation==='read'?{ok:true,receipt:f.receipt(9)}:{timeout:true,message:'未确认结果'};
  await f.context.bRequest({operation:'restore',sceneId:f.s.id,cardId:'base'});await settle();assert.equal(f.sent.filter(body=>body.operation==='restore').length,1);assert.equal(f.live.followup,null);assert.equal(f.live.pending,null);
 }
 console.log('BUILDING_PLAY_MODE_PASS legacy defaults/null/invalid enum; independent card UI; import and root/phase/board copies; restore confirmation and stable target; fresh revision without persist; author/busy guards; queued requests; failed-read/no-replay; restore polling and retained inspector DOM');
})().catch(error=>{console.error(error);process.exitCode=1;});
