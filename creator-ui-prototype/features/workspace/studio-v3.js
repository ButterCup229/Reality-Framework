(() => {
  'use strict';
  const root=document.getElementById('rf-studio-preview');
  const $=id=>root.querySelector('#rf-'+id);
  const clone=v=>JSON.parse(JSON.stringify(v));
  const esc=v=>String(v).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const uid=()=>globalThis.crypto.randomUUID();
  const domains={player:'玩家',world:'世界',item:'物品',block:'方块',entity:'生物'};
const kinds={item:'物品',block:'方块',entity:'生物'};
const formNames={held:'背包 / 手持',ground:'丢在地上',placed:'放置成方块',base:'本体'};
const comparisons=[['<','<'],['<=','<='],['==','=='],['!=','≠'],['>=','>='],['>','>'],['has','已拥有'],['missing','尚未拥有']];
  const props=kind=>({appearance:kind==='entity'?'minecraft:villager':kind==='block'?'minecraft:chest':'minecraft:dirt'});
  const makeObject=(id,name,kind)=>({id,name,kind,ownValues:{},forms:kind==='item'?{held:{},ground:{inherit:true}}:{base:{}}});
  const initial=RFProject.seed(RFStudioSeed);
  let model=clone(initial),history=[],saveSequence=0,loadBlocked=false,lastPreview='',newVariableOpen=false;
  const runtimeErrors=[];
  const design={layout:model.layout,density:model.density};
  const object=()=>model.objects.find(o=>o.id===model.objectId);
  const actorValues=(actor=model.actor)=>actor==='b'?model.otherValues:model.values;
  const ownValueKey=(v,actor=model.actor)=>v.domain==='world'?model.values:v.domain==='player'?actorValues(actor):object()?.ownValues||{};
  const valueOf=(id,actor=model.actor)=>{const v=variable(id);return v?ownValueKey(v,actor)[id]:undefined;};
  function renderDiagnostics(){
    $('error-report').value=`Reality UI v3 · 仅独立样稿\n当前：${model.view} / ${model.objectId} / ${model.form} / ${model.stateId}\n`+(runtimeErrors.length?runtimeErrors.join('\n\n'):'尚未捕获到页面脚本错误。');
  }

function captureError(label,error){runtimeErrors.push(`[${new Date().toISOString()}] ${label}\n${String(error?.stack||error).slice(0,10000)}`);if(runtimeErrors.length>8)runtimeErrors.shift();renderDiagnostics();$('diagnostics').open=true;}

function variable(id){return model.variables.find(v=>v.id===id);}

function variableLabel(id){const v=variable(id);return v?`${domains[v.domain]} · ${v.name}`:'未找到数值';}

function opts(rows,value){return rows.map(([id,label])=>`<option value="${esc(id)}" ${String(value)===String(id)?'selected':''}>${esc(label)}</option>`).join('');}

function icons(){globalThis.lucide?.createIcons({root,attrs:{width:16,height:16}});}

function announce(text){$('status').textContent=text;}

function renderLibrary(){
    if(cInstanceSidebar())return;
    const building=cCollectionView()==='building-library';$('library-list').innerHTML=building?'':cLibraryItems();$('building-list').innerHTML=building?cLibraryItems():'';
    for(const nav of root.querySelectorAll('[data-c-nav="library"],[data-c-nav="building-library"]'))nav.setAttribute('aria-pressed',String(nav.dataset.cNav===cCollectionView()));
    $('database').setAttribute('aria-pressed',String(model.view==='database'));
    $('global').setAttribute('aria-pressed',String(model.view==='global'||model.view==='canvas'&&cBoardSection(cBoard())==='global'));$('player-effects').setAttribute('aria-pressed',String(model.view==='players'||model.view==='canvas'&&cBoardSection(cBoard())==='players'));
    $('variable-list').innerHTML=Object.entries(domains).map(([id,label])=>`<button type="button" class="rf-db-shortcut" data-db-domain="${id}"><span>${label}</span><span>${model.variables.filter(v=>v.domain===id).length}</span></button>`).join('');
  }

function applyDesign(){const dims={compact:['12px','11px'],normal:['13px','14px'],large:['14px','17px']}[model.density];root.style.setProperty('--rf-font',dims[0]);root.style.setProperty('--rf-pad',dims[1]);$('scale').value=model.density;}

function numberFrom(el,{integer=false,positive=false}={}){const n=Number(el.value);if(!el.value.trim()||!Number.isFinite(n)||(integer&&!Number.isSafeInteger(n))||(positive&&n<1)){el.setCustomValidity(integer?'请输入至少 1 的有效整数':'请输入有效数字');el.reportValidity();return null;}el.setCustomValidity('');return n;}

function nonempty(el){const value=el.value.trim();if(!value){el.setCustomValidity('名称不能为空');el.reportValidity();return null;}return value;}
  function safeSelection(){
    if(!object())model.objectId=model.objects[0]?.id||null;
    if(!object())model.form=null;
    else if(!object().forms[model.form])model.form=object().kind==='item'?'held':'base';
    if(!variable(model.variableId))model.variableId=model.variables[0]?.id||null;
  }
  function usages(id){
    const result=canvasUsages(id);
    for(const actor of ['a','b'])if(Object.hasOwn(actorValues(actor),id))result.push({simulation:actor,label:'模拟绑定 · '+(variable(id)?.domain==='world'?'世界':'玩家 '+actor.toUpperCase())});
    return result;
  }
  // CANVAS_ENGINE
  // CANVAS_APP
  // SEARCHABLE_SELECT
  // CANVAS_INSTANCE
  // STUDIO_PERSISTENCE
  // STUDIO_DATABASE
  // STUDIO_BACKUPS
  // STUDIO_BUILDINGS
  function render(keepInputs=false){
    cHideMenu();cImportNavigation();safeSelection();applyDesign();renderLibrary();renderDiagnostics();$('undo').disabled=!history.length;
    $('load-warning').hidden=!loadBlocked;
    $('load-warning').textContent='草稿格式不受支持或内容无效，未覆盖原数据。本版不自动转换旧格式；当前仅可临时预览。';
    $('buildings-view').hidden=model.view!=='buildings';root.classList.toggle('rf-buildings',model.view==='buildings');
    if(renderCanvas(keepInputs)||renderBuildings(keepInputs)||cRenderGameTest()||cRenderCollection()){icons();return;}
    $('object-view').hidden=true;$('rules-view').hidden=true;$('database-view').hidden=false;$('test-controls').replaceChildren();
    renderDatabase(keepInputs);if(!keepInputs)renderVariableInspector();icons();
  }
  window.addEventListener('error',event=>captureError('界面错误',event.error||event.message));
  window.addEventListener('unhandledrejection',event=>captureError('异步错误',event.reason));
  root.addEventListener('input',event=>{if(event.target instanceof HTMLInputElement)event.target.setCustomValidity('');});
  root.addEventListener('change',event=>{
    const el=event.target;
    if(el.id==='rf-scale'){model.density=el.value;design.density=el.value;applyDesign();persist();return;}
    if(el.id==='rf-actor'||el.id==='rf-observer'){model[el.id==='rf-actor'?'actor':'observer']=el.value;render();persist();return;}
    if(model.view!=='database')return;
    const v=variable(model.variableId);if(!v)return;
    if(el.id==='rf-var-name'){const name=nonempty(el);if(name&&name!==v.name){if(model.variables.some(x=>x.id!==v.id&&x.domain===v.domain&&x.name===name)){el.setCustomValidity('同一分区已有这个名称');el.reportValidity();return;}change(()=>v.name=name,{keepInputs:true});}}
    if(['rf-var-initial','rf-var-min','rf-var-max'].includes(el.id))databaseChangeNumeric(v,el);
    if(el.id==='rf-var-player-visible'&&v.domain==='player')change(()=>v.playerVisible=el.checked);
    if(el.id==='rf-var-domain')databaseChangeDomain(v,el.value);
  });
  root.addEventListener('click',event=>{
    const b=event.target.closest('button');if(!b||b.disabled)return;
    if(b.id==='rf-select-report'){const report=$('error-report');report.focus({preventScroll:true});report.setSelectionRange(0,report.value.length);return;}
    if(b.id==='rf-save'){cCreateBackup();return;}
    if(b.id==='rf-undo'){if(history.length){model=history.pop();design.layout=model.layout;design.density=model.density;render();persist();}return;}
    if(b.id==='rf-database'||b.dataset.dbDomain){model.view='database';model.dbDomain=b.dataset.dbDomain||'all';newVariableOpen=false;render();persist();return;}
    if(b.dataset.variable){model.variableId=b.dataset.variable;render();persist();return;}
    if(b.hasAttribute('data-usage')){const use=usages(model.variableId)[Number(b.dataset.usage)];if(use?.simulation)cLibraryEdit(next=>{delete (use.simulation==='b'?next.otherValues:next.values)[model.variableId];});else if(use?.buildingId)bOpen(use.buildingId,use.phaseId);else if(use?.boardId){cOpenBoard(use.boardId);if(use.nodeId){cSelected=new Set([use.nodeId]);cRefreshSelection();cInspector();}}return;}
    if(b.id==='rf-new-variable'){newVariableOpen=!newVariableOpen;$('new-variable-form').hidden=!newVariableOpen;return;}
    if(b.id==='rf-create-variable'){
      const name=nonempty($('new-var-name')),domain=$('new-var-domain').value,initial=numberFrom($('new-var-initial'));if(!name||initial===null)return;
      if(model.variables.some(v=>v.domain===domain&&v.name===name)){$('new-var-name').setCustomValidity('同一分区已有这个名称');$('new-var-name').reportValidity();return;}
      change(()=>{const id=domain+'.'+uid();model.variables.push({id,name,domain,initial,playerVisible:true});model.variableId=id;model.dbDomain=domain;newVariableOpen=false;});return;
    }
    if(b.id==='rf-delete-variable'){databaseDelete(model.variableId);return;}
  });
  window.addEventListener('openai:set_globals',event=>{if(cInstanceSession)return;const saved=event.detail?.globals?.widgetState;if(!saved||JSON.stringify(saved.privateContent?.studio)===JSON.stringify(model))return;if(restore(saved)){history=[];render();}});
  restore(window.openai?.widgetState);
  render();
})();
