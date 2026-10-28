function snapshot(){history.push(clone(model));if(history.length>40)history.shift();}

const draftDirtyInputs=new WeakSet();
root.addEventListener('input',event=>draftDirtyInputs.add(event.target),true);
root.addEventListener('change',event=>draftDirtyInputs.delete(event.target),true);
function renderMergedDraft(){
    const active=document.activeElement,editable=root.contains(active)&&active.matches('input,textarea,select');
    const selector=editable?(active.id?'#'+CSS.escape(active.id):active.tagName.toLowerCase()+[...active.attributes].filter(a=>a.name.startsWith('data-')).map(a=>'['+a.name+'="'+CSS.escape(a.value)+'"]').join('')):null;
    const dirty=editable&&draftDirtyInputs.has(active),value=editable?active.value:null,start=editable?active.selectionStart:null,end=editable?active.selectionEnd:null;
    const searchSource=editable?active.dataset.searchSource:null;
    render();
    const restore=()=>{if(selector){const source=searchSource?root.querySelector(searchSource):null;const next=source?cSearchControls.get(source)?.input:root.querySelector(selector);if(next){next.focus({preventScroll:true});if(dirty){next.value=value;draftDirtyInputs.add(next);if(searchSource)cSearchList(cSearchControls.get(source),value);}if(start!=null&&typeof next.setSelectionRange==='function')next.setSelectionRange(start,end);}}};
    if(searchSource)queueMicrotask(restore);else restore();
}

// Merge a save receipt into the still-editable page without discarding edits made in flight.
window.addEventListener('message',event=>{
    const data=event.data;if(event.source!==parent||data?.type!=='reality-draft-merged')return;
    if(typeof cInstanceSession!=='undefined'&&cInstanceSession)return;
    try{const next=RFDraftMerge.merge(data.base,savedState(),data.state).privateContent.studio;validate(next);model=next;globalThis.__rfAuthoringEpoch=data.epoch||0;safeSelection();renderMergedDraft();}
    catch(error){announce(error.message);}
});

function savedState(candidate=model){
    const selected=candidate.objects.find(o=>o.id===candidate.objectId),board=candidate.canvas?.boards.find(b=>b.id===candidate.canvas.boardId);

    return {modelContent:{prototype:'Reality 创作室 v4',view:candidate.view,object:selected?.name||board?.name||'内容库',state:board?.name||''},privateContent:{studio:candidate}};
  }

function persist(explicit=false){
    if(typeof cInstanceSession!=='undefined'&&cInstanceSession)return cInstanceSave(explicit);
    if(cMigrationError){announce('草稿校验未通过，已阻止覆盖原保存；可以导出原始样稿');return;}
    if(loadBlocked){announce('原保存数据无法读取，已阻止覆盖；当前仅可临时预览');return;}
    const seq=++saveSequence,payload=savedState();
    if(new TextEncoder().encode(JSON.stringify(payload)).length>1900000){announce('超出本地保存容量，请导出画板；当前修改尚未保存');return;}
    if(!window.openai?.setWidgetState){announce('此预览不支持保存，修改仅在当前页');return;}
    return window.openai.setWidgetState(payload).then(()=>true).catch(()=>{if(seq===saveSequence)announce('自动保存失败，修改仍在当前页面，请勿关闭；可导出备份');return false;});
  }

function change(fn,{keepInputs=false}={}){snapshot();fn();safeSelection();render(keepInputs);persist();}

function validate(candidate){
    RFProject.requireCurrent(candidate);
    if(!Array.isArray(candidate.variables)||!Array.isArray(candidate.objects))throw Error('缺少数据库或内容目录');
    const ids=new Set();for(const v of candidate.variables){if(!v||typeof v.id!=='string'||!v.id||ids.has(v.id)||!domains[v.domain]||typeof v.name!=='string'||!v.name.trim()||!Number.isFinite(v.initial)||Object.hasOwn(v,'playerVisible')&&typeof v.playerVisible!=='boolean')throw Error('数值定义无效或重复');RFVariableBounds.validate(v);ids.add(v.id);}
    const owners=new Set();for(const o of candidate.objects){if(!o||typeof o.id!=='string'||owners.has(o.id)||!kinds[o.kind]||typeof o.name!=='string'||!o.forms)throw Error('内容定义无效或重复');owners.add(o.id);}
    for(const [index,bag] of [candidate.values,candidate.otherValues].entries()){
      if(!bag||typeof bag!=='object'||Array.isArray(bag))throw Error('缺少模拟数值');
      for(const [id,value] of Object.entries(bag))if(!candidate.variables.some(v=>v.id===id&&(v.domain==='player'||index===0&&v.domain==='world'))||!Number.isFinite(value))throw Error('模拟数值无效');
    }
    if(!['a','b'].includes(candidate.actor)||!['a','b'].includes(candidate.observer))throw Error('模拟玩家无效');
    cValidateAssets(candidate);validateCanvas(candidate.canvas,candidate.variables);RFBuildingModel.validate(candidate);
    for(const b of candidate.canvas.boards)if(b.ownerId&&!owners.has(b.ownerId))throw Error('画板内容来源不存在');
  }

function restore(saved){
    const raw=saved?.privateContent?.studio;if(!raw)return false;
    try{const next=clone(raw);validate(next);model=next;model.view=['canvas','library','database','test','global','players','buildings','building-library'].includes(model.view)?model.view:'library';model.density=['compact','normal','large'].includes(model.density)?model.density:'normal';model.layout=['cards','lanes'].includes(model.layout)?model.layout:'cards';safeSelection();design.layout=model.layout;design.density=model.density;loadBlocked=false;cMigrationError=null;return true;}
    catch{loadBlocked=true;return false;}
  }
