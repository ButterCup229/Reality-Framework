// The editor stores configuration. Cell snapshots stay in the world's autosaved draft.
const bLive={catalog:null,pending:null,scanTimer:null,requested:false,standalone:false,message:'从游戏打开编辑器可编辑建筑；独立样稿只编辑卡片、范围与连线。'};
function bScenes(){return model.buildingScenes||[];}
function bNewScene(name='新建筑'){
 change(()=>{const s={id:uid(),name,dimension:'minecraft:overworld',box:{min:{x:0,y:64,z:0},max:{x:15,y:80,z:15}},priority:-2147483648,empty:true,phases:[],flow:{checks:[],links:[]}};(model.buildingScenes??=[]).push(s);cFolders('building-library');model.canvas.folderAssignments['building:'+s.id]=cFolders('building-library').some(f=>f.id===model.buildingFolder)?model.buildingFolder:'';model.buildingSceneId=s.id;model.buildingPhaseId='root';model.view='buildings';});
}
function bDuplicateScene(id){
 const s=bScenes().find(s=>s.id===id);if(!s)return;
 if(s.pendingCopy||bLive.pending){announce('请先等待当前建筑操作完成');return;}
 bLive.libraryCopy=id;bRequest({operation:'read'},true);
}
function bScene(){return bScenes().find(s=>s.id===model.buildingSceneId)||bScenes()[0];}
function bCheck(s=bScene()){return s?.flow?.checks.find(p=>p.id===model.buildingPhaseId);}
function bPhase(s=bScene()){return s?.phases.find(p=>p.id===model.buildingPhaseId);}
function bCardId(){return model.buildingPhaseId==='root'?'base':model.buildingPhaseId;}
function bOpen(id,node){node??=RFBuildingModel.entry(bScenes().find(s=>s.id===id))||'';model.buildingFolder=model.canvas.folderAssignments?.['building:'+id]||'';model.buildingSceneId=id;model.buildingPhaseId=node;model.view='buildings';bUI.scene=null;render();if(bCheck()?.conditions.length){bUI.child='0';bRefreshSelection();bInspector();}persist();}
function bRow(id){return bLive.catalog?.entries?.find(e=>e.id===id);}
function bDeleteCards(sceneId,ids=[],all=false){
 if(bLive.pending&&!bLive.pending.body.automatic){announce('请先等待当前建筑操作完成，再删除');return;}
 const body={operation:'delete',sceneId,cardIds:ids.map(id=>id==='root'?'base':id),all};
 if(bLive.standalone)bApplyDelete(body);else bRequest(body);
}
function bApplyDelete(body){
 const s=bScenes().find(s=>s.id===body.sceneId);if(!s)return;
 if(body.all){cLibraryEdit(next=>RFLibrary.remove(next,'building:'+s.id));render();return;}
 const ids=new Set((body.cardIds||[]).map(id=>id==='base'?'root':id));
 change(()=>{if(ids.has('root'))s.rootRemoved=true;s.phases=s.phases.filter(p=>!ids.has(p.id));s.flow.checks=s.flow.checks.filter(c=>!ids.has(c.id));s.flow.links=s.flow.links.filter(e=>!ids.has(e.from)&&!ids.has(e.to));if(s.editor)for(const id of ids)delete s.editor.cards[id];if(s.pendingCopy){s.pendingCopy.copies=s.pendingCopy.copies.filter(c=>!ids.has(c.to==='base'?'root':c.to));if(!s.pendingCopy.copies.length)delete s.pendingCopy;}bUI.selected.clear();bUI.child=null;model.buildingPhaseId='';});
}
function bPoll(){
 clearTimeout(bLive.scanTimer);bLive.scanTimer=null;
 if(document.hidden)return;
 if(bLive.catalog?.scan||bLive.catalog?.upload||bLive.catalog?.externalEdit||bLive.catalog?.recording&&model.view==='buildings')bLive.scanTimer=setTimeout(()=>{bLive.scanTimer=null;bRequest({operation:'read',automatic:true},true);},bLive.catalog?.scan||bLive.catalog?.upload||bLive.catalog?.externalEdit?1000:2000);
}
document.addEventListener('visibilitychange',()=>bPoll());
function bProblem(s,publishing=false){
 if(s.pendingCopy)return '建筑内容复制尚未确认；请重试复制，完成前不能编辑或上传';
 if(!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(s.dimension))return '请填写有效维度 ID';
 if(publishing&&!RFBuildingModel.entry(s))return '请先连接一张起始建筑卡；不会自动把未连接的卡片当作原始世界';
 if(publishing&&RFBuildingModel.starts(s).length>1)return '上传前请将建筑连接为一条流程，只保留一张起始建筑卡；未连接的卡片不受影响';
 for(const id of [...(s.rootRemoved?[]:['root']),...s.phases.map(p=>p.id)]){const box=RFBuildingModel.bounds(RFBuildingModel.box(s,id));
  for(const axis of ['x','y','z']){const a=box.min[axis],b=box.max[axis],limit=axis==='y'?[-2048,2047]:[-30000000,30000000];if(!Number.isSafeInteger(a)||!Number.isSafeInteger(b))return '两点坐标需要整数';if(a<limit[0]||b>limit[1])return '范围坐标超出游戏有效范围';}
 }
 return '';
}
function bConditionText(c){return (c.source==='world'?'世界':'观看者')+' · '+(variable(c.variable)?.name||'未选择数值')+' '+(comparisons.find(([op])=>op===c.op)?.[1]||c.op)+(['has','missing'].includes(c.op)?'':' '+c.value);}
function bAddPhase(point=null){
 const s=bScene();if(!s||s.phases.length>=32)return;
 change(()=>{const p={id:uid(),name:'建筑 '+(s.phases.length+2),priority:10,mode:'all',conditions:[],box:clone(s.box),empty:true};s.phases.push(p);bPlacePhase(s,p.id,point);model.buildingPhaseId=p.id;bUI.selected=new Set([p.id]);bUI.child=null;bUI.edge=null;});
 requestAnimationFrame(bReveal);
}
function bAddCheck(point=null){
 const s=bScene();if(!s||s.flow.checks.length>=64)return;
 change(()=>{const c={id:uid(),name:'检查 '+(s.flow.checks.length+1),priority:10,mode:'all',conditions:[{source:'world',variable:'',op:'>=',value:1}]};s.flow.checks.push(c);bPlacePhase(s,c.id,point);model.buildingPhaseId=c.id;bUI.selected=new Set([c.id]);bUI.child='0';bUI.edge=null;});
 requestAnimationFrame(bReveal);
}
function bRenderToolbar(){
 const s=bScene(),row=s&&bRow(s.id),busy=!!bLive.pending||!!bLive.catalog?.scan||!!bLive.catalog?.upload||!!bLive.catalog?.externalEdit,recording=bLive.catalog?.recording,problem=s?bProblem(s,true):'';
 const mode=bLive.catalog?.editingOriginal?'编辑原始世界 · 仅自己绕过建筑规则':recording?'编辑模式 · 建造自动保存到锁定卡片':bLive.catalog?.previewScene?'查看模式 · 仅查看锁定卡片，不录制建造':'已退出卡片 · 按当前数值显示';
 if(!$('b-toolbar'))return;
 const toolbar='<div class="rf-b-toolbar-main"><select data-b-scene aria-label="当前建筑">'+opts(bScenes().map(s=>[s.id,s.name]),s?.id)+'</select><button data-b-action="new" '+(bScenes().length>=64?'disabled':'')+'>＋ 建筑画板</button><button data-b-action="phase-add" '+(!s||s.phases.length>=32?'disabled':'')+'>＋ 空白建筑卡</button><button data-b-action="check-add" '+(!s||s.flow.checks.length>=64?'disabled':'')+'>＋ 检查卡</button><span class="rf-b-toolbar-spacer"></span><button data-b-action="copy">复制</button><button data-b-action="paste">粘贴</button><button data-b-action="zoom-out" aria-label="缩小画板">−</button><span id="rf-b-zoom"></span><button data-b-action="zoom-in" aria-label="放大画板">＋</button><button data-b-action="fit">全图</button></div>'
  +(s?'<div class="rf-b-game-actions"><button data-b-action="enable" title="此建筑规则对所有玩家开启或关闭" '+(busy||!row?.published?'disabled':'')+'>'+(row?.enabled?'关闭':'开启')+'</button><button data-b-action="resume" title="解除自己的编辑或查看锁定，恢复按数值显示，不关闭规则" '+(!!bLive.pending||(!recording&&!bLive.catalog?.scan&&!bLive.catalog?.editingOriginal&&!bLive.catalog?.previewScene)?'disabled':'')+'>退出当前建筑卡</button><button data-b-action="original" '+(bLive.pending||bLive.catalog?.editingOriginal?'disabled':'')+'>编辑原始世界</button><button data-b-action="publish" '+(busy||(!row?.published&&problem)?'disabled':'')+'>'+(row?.published?'撤销应用':'应用到游戏')+'</button><button data-b-action="read" '+(bLive.pending?'disabled':'')+'>读取游戏记录</button><button data-b-action="copy-retry" '+(busy||!s.pendingCopy?'hidden':'')+'>重试内容复制</button><span class="rf-secondary">'+mode+'；'+(row?(row.published?(row.enabled?'规则已开启':'规则已关闭'):'仅草稿'):'尚未录制')+'</span></div>':'');
 // Keep controls stable across input blur, so committing a field cannot swallow a click.
 if(!$('b-toolbar').firstElementChild)$('b-toolbar').innerHTML=toolbar;
 else{
  const t=document.createElement('template');t.innerHTML=toolbar;
  for(const button of t.content.querySelectorAll('[data-b-action]')){const current=$('b-toolbar').querySelector('[data-b-action="'+button.dataset.bAction+'"]');if(!current)continue;current.disabled=button.disabled;current.hidden=button.hidden;current.className=button.className;current.textContent=button.textContent;}
  const select=$('b-toolbar').querySelector('[data-b-scene]'),options=t.content.querySelector('[data-b-scene]').innerHTML;if(select.innerHTML!==options)select.innerHTML=options;select.value=s?.id||'';
  const status=$('b-toolbar').querySelector('.rf-secondary');if(status)status.textContent=t.content.querySelector('.rf-secondary').textContent;
 }
 const editing=!!s&&recording===s.id,active=editing?bLive.catalog?.recordingCard:row?.activePhase;
 $('b-status').innerHTML='<span class="rf-b-message" role="status">'+esc(bLive.message)+'</span>'+(row?'<span>'+(editing?'正在编辑：':bLive.catalog?.previewScene===s.id?'仅本人查看：':'当前显示：')+esc(s.phases.find(p=>p.id===active)?.name||s.name)+(!row.published?' · 草稿未应用':'')+'</span>':'')+(problem?'<span class="rf-b-error">'+esc(problem)+'</span>':'');
 bCamera();
}
function bNotes(){return '<details class="rf-b-notes"><summary>作用说明</summary><p>连接方式：建筑 → 检查卡 → 建筑。条件写在检查子卡里；每张建筑卡有自己的范围。流程中没有输入连线的起始建筑卡作为默认建筑，没有条件命中时显示它；所有建筑卡都可以作为起始卡。多个分支命中时按检查卡优先级选择，空检查卡不生效。</p><p>新建筑卡默认全是空气。要保留已有结构，明确点击“导入范围内建筑”。选中建筑卡后点击“切换并编辑此建筑”，在游戏内修改会自动保存到这张卡，不随数值切换录制目标。未应用时只保存草稿；应用后，建造与有效设置自动热更新，不需要 Reload。多人可同时编辑，同坐标以后到达服务器的改动为准。</p><p>同一维度、同一坐标的功能数据共享，显示与否按卡变化。卡片中隐藏箱子时不能操作，但原库存不会删除；不同坐标各自独立。复制卡片会复制已保存结构，不复制或复制生成库存。</p><p>录制需要创作权限、创造模式和已加载范围。自定义方块默认优先于建筑层；只有其优先级明确更低时才被建筑层覆盖。不设建筑范围格数上限；大范围分批读取，进度显示在下方。两点坐标无大小顺序要求。不统计方块数量。连线可拖动端点改接，拖到空白处断开；选中连线后也可按 Delete。</p></details>';}
function renderBuildings(keep=false){
 if(model.view!=='buildings'){bUI.drag=null;return false;}
 $('object-view').hidden=true;$('database-view').hidden=true;$('rules-view').hidden=true;
 const s=bScene();if(s){model.buildingSceneId=s.id;RFBuildingModel.upgrade(s,uid);}bSyncSelection(s);
 const host=$('buildings-view');
 if(!host.querySelector('#rf-b-toolbar')||host.dataset.scene!==(s?.id||'')){
  host.dataset.scene=s?.id||'';
  host.innerHTML='<div id="rf-b-context" class="rf-c-context"><button data-c-nav="building-library">← 建筑区</button><strong>'+esc(s?.name||'建筑画板')+'</strong><label>所在文件夹<select data-c-move="building:'+esc(s?.id||'')+'">'+cFolderOptions(model.canvas.folderAssignments?.['building:'+s?.id]||'')+'</select></label></div><div class="rf-b-heading"><div><span class="rf-eyebrow">建筑创作</span><h2>建筑画板</h2></div><span class="rf-help">自动保存 · 应用后实时热更新</span></div><div id="rf-b-toolbar"></div>'
   +(s?'<div class="rf-c-instructions">建筑 → 检查 → 建筑 · 拖端口连线 · Ctrl＋左键框选 · 中键平移 · 滚轮缩放 · 复制粘贴 · 右键菜单</div><div id="rf-b-canvas-stage" class="rf-c-stage" tabindex="0" aria-label="建筑画板"><div id="rf-b-transform"><svg id="rf-b-wires" aria-label="建筑条件连线"></svg><div id="rf-b-nodes"></div></div></div>':'<div class="rf-empty">新建建筑画板，再添加检查卡与变化建筑卡。</div>')
   +'<div id="rf-b-status" class="rf-b-status"></div>'+bNotes();
 }
 const context=$('b-context');if(context&&s){const select=context.querySelector('[data-c-move]');select.innerHTML=cFolderOptions(model.canvas.folderAssignments?.['building:'+s.id]||'');context.querySelector('strong').textContent=s.name;}
 bRenderToolbar();bDraw();if(!keep)bInspector();else bRefreshInspectorActions();
 if(!bLive.requested){bLive.requested=true;queueMicrotask(()=>bRequest({operation:'read'}));}
 else if(!bLive.pending&&!bLive.scanTimer&&(bLive.catalog?.recording||bLive.catalog?.upload))bPoll();
 return true;
}
function bRangeFields(s,id){
 const box=RFBuildingModel.box(s,id);
 return '<label>画板维度 ID<input data-b-field="dimension" value="'+esc(s.dimension)+'"></label><p class="rf-help">同一画板共用维度，每张卡的范围独立。</p>'
  +'<p class="rf-help">两点确定整个范围，坐标大小顺序不限，包含两点所在方块。新卡范围默认空气，导入后才有现有建筑。</p>'+['min','max'].map((side,i)=>'<div class="rf-section-title"><span>'+(i?'点 B':'点 A')+'</span><button data-b-locate="'+side+'" '+(bLive.pending?'disabled':'')+'>取准星位置</button></div><div class="rf-b-xyz">'+['x','y','z'].map(axis=>'<label>'+axis.toUpperCase()+'<input data-b-coordinate="'+side+'.'+axis+'" data-b-owner="'+id+'" type="number" step="1" value="'+box[side][axis]+'"></label>').join('')+'</div>').join('');
}
function bConditionFields(c,i){return '<label>读取谁的数值<select data-b-condition="'+i+'" data-b-key="source">'+opts([['world','世界'],['player','观看者本人']],c.source)+'</select></label><label>数值<select data-b-condition="'+i+'" data-b-key="variable">'+opts([['','未选择 · 不生效'],...model.variables.filter(v=>v.domain===c.source).map(v=>[v.id,v.name])],c.variable)+'</select></label><div class="rf-b-pair"><label>比较<select data-b-condition="'+i+'" data-b-key="op">'+opts(comparisons,c.op)+'</select></label>'+(['has','missing'].includes(c.op)?'':'<label>目标值<input data-b-condition="'+i+'" data-b-key="value" type="number" step="any" value="'+c.value+'"></label>')+'</div>';}
function bInspector(){
 const s=bScene(),host=$('inspector-content');$('inspector-type').textContent='选中建筑卡片';
 if(bUI.edge){host.innerHTML='<p class="rf-help">已选中连线。拖动高亮端点可改接，拖到空白处断开；Delete 删除连线。</p>';return;}
 if(!s||!bUI.selected.size){host.innerHTML='<div class="rf-help">建筑 → 检查卡 → 建筑。点卡片或子卡，在这里编辑选中内容。</div>';return;}
 if(bUI.selected.size>1){host.innerHTML='<section class="rf-c-effect-editor"><header><h3>已选 '+bUI.selected.size+' 张卡片</h3></header><div class="rf-actions"><button data-b-action="copy">复制选中</button><button data-b-action="delete">删除选中</button></div><p>复制建筑卡同时复制已保存内容，两张卡独立编辑；不会复制库存。</p></section>';return;}
 const id=[...bUI.selected][0],p=s.phases.find(p=>p.id===id),c=s.flow.checks.find(c=>c.id===id);
 if(id==='root'||p){
  const row=bRow(s.id),key=id==='root'?'base':id,title=p||s,open=bUI.child==='range',busy=!!bLive.pending||!!bLive.catalog?.scan||!!bLive.catalog?.upload||!!bLive.catalog?.externalEdit,previewing=bLive.catalog?.previewScene===s.id&&bLive.catalog?.previewCard===key,editing=bLive.catalog?.recording===s.id&&bLive.catalog.recordingCard===key;
  host.innerHTML='<section class="rf-c-effect-editor"><header><h3>建筑卡</h3></header><div class="rf-c-effect-card-settings"><label>卡片名称<input '+(p?'data-b-phase-field':'data-b-field')+'="name" maxlength="100" value="'+esc(title.name)+'"></label><label>画板层优先级<input data-b-field="priority" type="number" step="1" value="'+s.priority+'"></label></div><div class="rf-c-effect-rows">'+cSubcardRow({key:'building-range',title:'范围子卡',value:s.dimension,style:cSubcardStyle(),select:'data-b-select="'+id+'" data-b-child="range" data-b-toggle',expanded:open,fields:open?bRangeFields(s,id):''})+'</div>'
   +'<div class="rf-actions"><button data-b-action="mode" aria-pressed="'+editing+'" class="'+(editing?'rf-primary':'')+'" '+(busy||bProblem(s)?'disabled':'')+'>'+bModeLabel(editing,previewing)+'</button><button data-b-action="capture" '+(busy||bProblem(s)?'disabled':'')+'>导入范围内建筑</button></div><p class="rf-help">同一个按钮切换编辑／查看模式。编辑时自动保存建造，查看时不录制；退出当前建筑卡后恢复按数值显示。</p>'
   +'<details class="rf-c-inspector-help"><summary>作用说明</summary><p>编辑／查看模式只锁定你自己的建筑显示，其他玩家继续按各自条件显示。“开启／关闭”控制此建筑规则对所有玩家是否生效，与个人模式分开。“编辑原始世界”绕过你自己的建筑覆盖，用于修改未覆盖的真实建筑。导入会替换此卡范围内的草稿结构，不影响其它卡和真实库存。</p><p>连线决定游玩时何种条件下显示，不决定录制到哪张卡。复制含已保存结构；同坐标的功能数据仍共享。</p></details></section>';return;
 }
 if(!c)return;
 const rows=c.conditions.map((v,i)=>{const open=bUI.child===String(i);return cSubcardRow({key:'building-condition:'+i,title:'检查子卡 '+(i+1),value:bConditionText(v),style:cSubcardStyle(i+1),select:'data-b-select="'+id+'" data-b-child="'+i+'" data-b-toggle',remove:'data-b-condition-remove="'+i+'"',expanded:open,fields:open?bConditionFields(v,i):''});}).join('');
 host.innerHTML='<section class="rf-c-effect-editor"><header><h3>检查卡</h3></header><div class="rf-c-effect-card-settings"><label>卡片名称<input data-b-check-field="name" maxlength="100" value="'+esc(c.name)+'"></label><div class="rf-b-pair"><label>分支优先级<input data-b-check-field="priority" type="number" step="1" value="'+c.priority+'"></label><label>条件组合<select data-b-check-field="mode">'+opts([['all','全部满足'],['any','任一满足']],c.mode)+'</select></label></div><label>观看者玩家 ID 锁定<input data-b-check-field="playerId" maxlength="36" placeholder="用户名／UUID，留空不限" value="'+esc(c.playerId||'')+'"></label></div><div class="rf-c-effect-rows">'+rows+'</div><button data-b-action="condition-add" '+(c.conditions.length>=32?'disabled':'')+'>＋ 空白检查子卡</button><details class="rf-c-inspector-help"><summary>作用说明</summary><p>检查当前世界／观看者数值，满足时选择后方建筑。条件只在这张检查卡内修改。玩家 ID 锁定与数值条件同时满足才生效；仅填写 ID 时只筛选此玩家。两者都为空或未连接时不生效，清空 ID 即取消锁定，数值变化后重新判断。</p></details></section>';
}
function bModeLabel(editing,viewing){return editing?'编辑模式 → 切换为查看':viewing?'查看模式 → 切换为编辑':'进入此卡 · 编辑模式';}
// Poll receipts must refresh button state without replacing a field being typed in.
function bRefreshInspectorActions(){
 const s=bScene();if(!s)return;
 const busy=!!bLive.pending||!!bLive.catalog?.scan||!!bLive.catalog?.upload||!!bLive.catalog?.externalEdit,problem=bProblem(s),editing=bLive.catalog?.recording===s.id&&bLive.catalog.recordingCard===bCardId();
 for(const button of $('inspector-content').querySelectorAll('[data-b-action]')){
  if(button.dataset.bAction==='mode'){const viewing=bLive.catalog?.previewScene===s.id&&bLive.catalog.previewCard===bCardId();button.disabled=busy||!!problem;button.textContent=bModeLabel(editing,viewing);button.setAttribute('aria-pressed',String(editing));button.classList.toggle('rf-primary',editing);}
  if(button.dataset.bAction==='capture')button.disabled=busy||!!problem;
 }
 for(const button of $('inspector-content').querySelectorAll('[data-b-locate]'))button.disabled=!!bLive.pending;
}
async function bRequest(body,prepared=false){
 if(bLive.pending){if(bLive.pending.body.automatic&&body.operation!=='read'){bLive.followup=body;bLive.followupPrepared=false;}return;}
 if(bLive.catalog?.scan&&!['read','stop','original','resume','locate','delete'].includes(body.operation)){announce('建筑范围正在分批读取，完成后再操作；也可以结束编辑取消');return;}
 if(cInstanceSession){announce('请先结束单实例编辑，再操作建筑');return;}
 if(!prepared&&['record','publish','withdraw','enable','capture','clone','preview','delete'].includes(body.operation)){
  // Saving applied configuration may advance the scene revision. Read it after the save.
  if(['record','publish','capture','clone','preview'].includes(body.operation)){
   bLive.pending={id:uid(),body};
   const saved=await persist();bLive.pending=null;
   if(saved!==true){bLive.followup=null;bLive.message='草稿未保存，建筑操作未发送';renderBuildings();return;}
  }
  bLive.followup=body;bLive.followupPrepared=true;return bRequest({operation:'read'},true);
 }
 const id=uid();bLive.pending={id,body};bLive.message='正在处理，请等待游戏回执…';renderBuildings(true);
 const result=await cEditorRequests.request('reality-building-request', {body}, {
  id,response:'reality-building-result',timeoutMessage:'未确认结果；请读取游戏记录核对。复制未确认前不会当成空白卡上传。'
 });
 bCompleteRequest(result);
}
function bRetryCopy(s=bScene()){if(s?.pendingCopy)bRequest({operation:'clone',sceneId:s.id,copyId:s.pendingCopy.id,copies:clone(s.pendingCopy.copies)});}
// A saved draft or an in-game edit can advance the source while the clipboard is open.
// Resolve ALL source revisions from the read performed AFTER saving, not the stale clipboard.
function bPrepareCopy(body){
 const copies=body.copies.map(copy=>{const row=bRow(copy.sceneId);if(!row)throw Error('来源建筑已不存在；请删除未完成的副本，或恢复来源后重试');return {...copy,revision:row.revision};});
 return {...body,copies};
}
function bCompleteRequest(d){
 if(d.id!==bLive.pending?.id)return;
 if(d.timeout){bLive.pending=null;bLive.followup=null;bLive.message=d.message;if(model.view==='buildings')renderBuildings();return;}
 const completed=bLive.pending.body;const keepInputs=completed.automatic&&document.activeElement?.matches('input,textarea,select');
 bLive.pending=null;bLive.message=d.message||'未收到操作说明';bLive.standalone=d.standalone===true;
 if(d.ok&&d.receipt?.entries){bLive.catalog=d.receipt;let changed=false;for(const s of bScenes())if(s.pendingCopy&&bRow(s.id)?.lastCopyId===s.pendingCopy.id){delete s.pendingCopy;changed=true;}if(changed)persist();}
 if(d.ok)bPoll();else{clearTimeout(bLive.scanTimer);bLive.scanTimer=null;}
 const libraryCopy=bLive.libraryCopy;bLive.libraryCopy=null;if(d.ok&&libraryCopy){const source=bScenes().find(s=>s.id===libraryCopy);if(source){bPaste({format:'reality-building-cards',version:2,kind:'building',scene:clone(source),nodes:bCardIds(source),source:{sceneId:source.id,revision:bRow(source.id)?.revision||0}});return;}}
 const next=bLive.followup,prepared=bLive.followupPrepared===true;bLive.followup=null;bLive.followupPrepared=false;
 if(d.ok&&completed.operation==='delete')bApplyDelete(completed);
 if(d.standalone&&next?.operation==='delete'){bApplyDelete(next);return;}
 if(d.ok&&next){if(next.operation==='clone'&&!bScenes().find(s=>s.id===next.sceneId)?.pendingCopy){if(model.view==='buildings')renderBuildings();return;}try{const body=prepared&&next.operation==='clone'?bPrepareCopy(next):next;bRequest(prepared?{...body,expectedRevision:bRow(body.sceneId)?.revision||0}:body,prepared);}catch(error){bLive.message=error.message;if(model.view==='buildings')renderBuildings();announce(bLive.message);}return;}
 if(d.ok&&d.receipt?.position&&d.locateSide){const s=bScenes().find(s=>s.id===d.sceneId),id=d.cardId==='base'?'root':d.cardId;if(s&&bCardIds(s).includes(id)){if(s.dimension!==d.receipt.dimension&&id!=='root'){bLive.message='位置来自另一维度，未修改此卡范围';}else{snapshot();if(id==='root')s.dimension=d.receipt.dimension;else {const p=s.phases.find(p=>p.id===id);p.box??=clone(s.box);}RFBuildingModel.box(s,id)[d.locateSide]=d.receipt.position;persist();}}}
 if(model.view==='buildings')renderBuildings(keepInputs);announce(bLive.message);
}
root.addEventListener('click',event=>{
 const el=event.target.closest('[data-b-action],[data-b-open],[data-b-select],[data-b-fold],[data-b-locate],[data-b-condition-remove]');if(!el||el.disabled||model.view!=='buildings')return;
 if(el.dataset.bOpen){bOpen(el.dataset.bOpen);return;}
 const s=bScene(),c=bCheck(s),action=el.dataset.bAction;
 if(action==='new'){bNewScene();return;}
 if(!s)return;
 if(el.dataset.bSelect){if(el.closest('#rf-b-canvas-stage')&&event.detail!==0)return;const child=el.dataset.bChild??null;bSelect(el.dataset.bSelect,el.hasAttribute('data-b-toggle')&&bUI.child===child?null:child);persist();return;}
 if(el.dataset.bFold){bFold(el.dataset.bFold);return;}
 if(action==='copy'){bCopy();return;}if(action==='paste'){bPaste();return;}if(action==='delete'){bDeleteSelected();return;}
 if(action==='fit'){bFit();return;}if(action==='zoom-in'||action==='zoom-out'){bZoom(action==='zoom-in'?1.1:1/1.1);return;}
 if(el.dataset.bLocate){bRequest({operation:'locate',sceneId:s.id,cardId:bCardId(),locateSide:el.dataset.bLocate});return;}
 if(el.hasAttribute('data-b-condition-remove')){if(c)change(()=>{c.conditions.splice(Number(el.dataset.bConditionRemove),1);bUI.child='deleted';});return;}
 if(action==='phase-add'){bAddPhase();return;}if(action==='check-add'){bAddCheck();return;}
 if(action==='condition-add'){if(c&&c.conditions.length<32)change(()=>{bUI.child=String(c.conditions.length);c.conditions.push({source:'world',variable:'',op:'>=',value:1});RFBuildingModel.editor(s).cards[c.id]={...RFBuildingModel.card(s,c.id),collapsed:false};});return;}
 if(action==='copy-retry'){bRetryCopy(s);return;}
 if(action==='mode'&&!bCheck()){const editing=bLive.catalog?.recording===s.id&&bLive.catalog.recordingCard===bCardId();bRequest({operation:editing?'preview':'record',sceneId:s.id,cardId:bCardId()});}
 if(action==='capture'&&!bCheck())bRequest({operation:action,sceneId:s.id,cardId:bCardId()});
 if(action==='original'||action==='resume')bRequest({operation:action});
 if(['stop','publish','read','enable','preview_stop'].includes(action))bRequest({operation:action==='publish'&&bRow(s.id)?.published?'withdraw':action,sceneId:s.id,enabled:!bRow(s.id)?.enabled});
});
root.addEventListener('change',event=>{
 if(event.target.hasAttribute('data-b-scene')){bOpen(event.target.value);return;}
 const el=event.target,s=bScene(),p=bPhase(s),c=bCheck(s);if(model.view!=='buildings'||!s||!el.matches('[data-b-field],[data-b-coordinate],[data-b-phase-field],[data-b-check-field],[data-b-condition]'))return;
 let value=el.value;if(el.type==='number'){value=numberFrom(el,{integer:!el.hasAttribute('data-b-condition')});if(value===null)return;if(el.step==='1'&&(value<-2147483648||value>2147483647)){el.setCustomValidity('请输入有效的 32 位整数');el.reportValidity();return;}}
 if((el.dataset.bField==='name'||el.dataset.bPhaseField==='name'||el.dataset.bCheckField==='name')&&!(value=nonempty(el)))return;
 change(()=>{
  if(el.dataset.bField)s[el.dataset.bField]=value;
  if(el.dataset.bCoordinate){const id=el.dataset.bOwner,phase=s.phases.find(p=>p.id===id);if(phase)phase.box??=clone(s.box);const [side,axis]=el.dataset.bCoordinate.split('.');RFBuildingModel.box(s,id)[side][axis]=value;}
  if(el.dataset.bPhaseField&&p)p[el.dataset.bPhaseField]=value;
  if(el.dataset.bCheckField&&c)c[el.dataset.bCheckField]=value;
  if(el.hasAttribute('data-b-condition')&&c){const condition=c.conditions[Number(el.dataset.bCondition)],key=el.dataset.bKey;condition[key]=value;if(key==='source')condition.variable='';}
 },{keepInputs:el.tagName==='INPUT'});
});
