  // Unconfigured children are authoring metadata, never executable graph nodes.
  // Their IDs are local to the parent; realization allocates a fresh runtime ID,
  // so copying a parent with unfinished children cannot create duplicate nodes.
  let cDraftEditing=null;
  function cDraftChildren(owner){return owner.draftChildren||[];}
  function cDraftSelected(owner,child){return cCurrent()?.id===owner.id&&cDraftEditing?.owner===owner.id&&cDraftEditing.id===child.id;}
  function cDropDraft(owner,id){owner.draftChildren=cDraftChildren(owner).filter(child=>child.id!==id);cDraftEditing=null;}
  function cAddDraftChild(owner){
    if(!owner)return;if(owner.type==='effect')owner=cEffectHost(owner);
    cCommit(()=>{const child={id:uid()};(owner.draftChildren??=[]).push(child);owner.collapsed=false;owner.mountsCollapsed=false;owner.childrenCollapsed=false;cSelectedEdge=null;cSelected=new Set([owner.id]);cSkinEditing=null;cTriggerEditing=null;cConditionEditing=null;cEffectExpanded=null;cEffectEditorKey=cBoard().id+':'+owner.id;cDraftEditing={owner:owner.id,id:child.id};cSelectedSubcard={owner:owner.id,kind:'draft',id:child.id};});
  }
  function cDraftChoices(owner){
    // Pick the definition once; the condition's source field selects whose value
    // to read afterwards. Enumerating actor/target/observer here repeats player
    // definitions, and a searchable select does not display optgroup headings.
    if(owner.type==='check')return Object.entries(domains).map(([domain,title])=>({title,items:model.variables.filter(v=>v.domain===domain).map(v=>['condition:'+RFProject.source(v.domain)+':'+v.id,title+' · '+(v.name||v.id)])}));
    if(owner.type==='object'){
      const used=new Set(cMountChildren(owner.id).map(n=>n.ability));
      return [...(owner.kind==='player'?[{title:'外观',items:[['skin','皮肤',cHasSkinCard(owner)]]}]:[]),...cMountPresets.map(group=>({title:group.title,items:group.items.filter(item=>item[3].includes(owner.kind)).map(([id,title])=>[id,title,used.has(id)])}))];
    }
    if(owner.type==='trigger'){
      const events=cTriggerEvents(owner),choices=events.length?cCombinationChoices(owner):cSingleEventChoices(owner).map(([key])=>key),allowed=events.length<32;
      return [{title:'触发事件',items:allowed?choices.map(event=>['event:'+event,cTriggerEventLabel(owner,event),owner.eventMode!=='ordered'&&events.includes(event)]):[]},{title:'附加要求',items:[['range','范围'],['window','每日时段'],['timer','触发后等待'],['budget','计时储量'],['once','次数限制'],['restore','恢复次数']].map(([id,title])=>['mount:'+id,title,!!owner.mounts?.[id]&&id!=='range'&&!(id==='timer'&&cMergedTriggerClock(owner))])}];
    }
    const family=RFEffectGroups.family(owner);
    if(family==='media')return [{title:'视听子卡',items:[['effect:audio','音频'],['effect:bgm','背景音乐 BGM'],['effect:video','视频'],['effect:animation','动画'],['effect:scene_entry','场景演出'],['effect:image','图片'],['effect:media_control','播放控制 · 暂停／继续／停止'],['effect:voice','语音控制 · Simple Voice Chat'],['screen:filter','屏幕效果 · 滤镜'],['screen:vignette','屏幕效果 · 暗角'],['screen:image','屏幕效果 · 透明图片覆盖']]}];
    if(family==='behavior')return ['移动','物品','方块','实体','生存'].map(group=>({title:group,items:Object.entries(RFGraph.behaviorActions.entries).filter(([,d])=>d.group===group).map(([id,d])=>['behavior:'+id,d.label])}));
    if(family==='status')return [{title:'Buff 子卡',items:[['effect:status','原版 Buff'],['effect:native_value','数值修改'],['effect:attribute','属性修改']]}];
    return [{title:cGroupTitle(owner),items:family==='numbers'?[['effect:add','增减数值'],['effect:set','设置数值']]:[['effect:'+owner.effect,cEffects[owner.effect]||'效果']]}];
  }
  function cDraftRows(owner,offset=0){return cDraftChildren(owner).map((child,index)=>{
    const expanded=cDraftSelected(owner,child),attributes=`data-draft-owner="${owner.id}"`;
    const choices=cDraftChoices(owner).filter(group=>group.items.length).map(group=>`<optgroup label="${esc(group.title)}">${group.items.map(([value,title,disabled])=>`<option value="${esc(value)}" ${disabled?'disabled':''}>${esc(title)}${disabled?'（已添加）':''}</option>`).join('')}</optgroup>`).join('');
    return cSubcardRow({key:'draft:'+child.id,title:'空白子卡',value:'未选择',style:cSubcardStyle(offset+index),select:`data-c-draft-select="${child.id}" ${attributes}`,remove:`data-c-draft-remove="${child.id}" ${attributes}`,expanded,fields:expanded?`<label>选择${owner.type==='object'?'功能':owner.type==='trigger'?'事件 / 要求':owner.type==='check'?'检查数值':RFEffectGroups.family(owner)==='media'?'视听类型':'效果'}<select data-c-draft-kind="${child.id}" ${attributes}><option value="" selected>请选择…</option>${choices}</select></label><p>选择后在这张子卡中配置参数。空白子卡会自动保存；没有效果，发布时忽略。</p>`:''});
  }).join('');}
  function cDraftCards(owner,offset=0){return cDraftChildren(owner).map((child,index)=>`<button type="button" class="rf-c-effect-summary rf-c-subcard-summary ${cDraftSelected(owner,child)?'selected':''}" style="${cSubcardStyle(offset+index)}" data-c-draft-select="${child.id}" data-draft-owner="${owner.id}"><span>空白子卡</span><small>未选择</small></button>`).join('');}
  function cDraftAddButton(owner){return `<button type="button" class="rf-c-effect-add" data-c-draft-add="${owner.id}">＋ 添加子卡</button>`;}
  function cChooseDraft(owner,id,value,element){
    if(!cDraftChildren(owner).some(child=>child.id===id))return;
    const choice=cDraftChoices(owner).flatMap(group=>group.items).find(([key])=>key===value);
    if(!choice||choice[2]){element.setCustomValidity('此功能已添加或不适用于当前卡片');element.reportValidity();return;}
    if(owner.type==='check'){
      const [source,...ref]=value.slice('condition:'.length).split(':');
      cCommit(()=>{owner.conditions.push({source,ref:ref.join(':'),op:'>=',right:'number',rightSource:source,value:0});cDropDraft(owner,id);cConditionEditing={id:owner.id,index:owner.conditions.length-1};cSelectedSubcard={owner:owner.id,kind:'condition',index:owner.conditions.length-1};});return;
    }
    if(owner.type==='object'){
      cCommit(()=>{
        if(value==='skin'){owner.skinCard=true;cSkinEditing=owner.id;cSelected=new Set([owner.id]);}
        else {const child=cNode('function',owner.x+260,owner.y);child.ability=value;child.params=clone(owner.functionDefaults?.[value]||{});cInitFunctionParams(child);child.name=cAbilities[value];cBoard().nodes.push(child);if(!cMount(child,owner)){cBoard().nodes.pop();announce('此功能不能挂载到当前对象，空白子卡已保留');return;}cSelected=new Set([child.id]);cSelectedSubcard={owner:owner.id,kind:'function',id:child.id};}
        cDropDraft(owner,id);
      });return;
    }
    if(owner.type==='trigger'){
      if(value.startsWith('event:')){
        const events=cTriggerEvents(owner),chosen=value.slice(6),next={...structuredClone(owner),event:events[0]||chosen};
        if(events.length)Object.assign(next,{events:[...events,chosen],eventMode:owner.eventMode||'any',eventWindow:owner.eventWindow||0});
        if(['enter_range','leave_range'].includes(chosen)&&!events.length){cTriggerAttach(next,'range');next.mounts.range.mode=chosen==='enter_range'?'enter':'leave';}
        next.draftChildren=next.draftChildren.filter(child=>child.id!==id);
        if(cApplyTriggerEvents(owner,next,element,events.length)){cDraftEditing=null;cSelectedSubcard={owner:owner.id,kind:'event',index:events.length};}
      }else cCommit(()=>{const kind=value.slice(6);if(kind==='timer')cReleaseTriggerClock(owner);if(kind==='range'&&owner.mounts?.range){if(!['box','boxes'].includes(owner.mounts.range.region.shape)){announce('请先将范围改为两点长方体，再添加组合区域');return;}cAddBoxRegion(owner.mounts.range.region);}else cTriggerAttach(owner,kind);cDropDraft(owner,id);cTriggerEditing={id:owner.id,kind};cSelectedSubcard={owner:owner.id,kind:'mount',id:kind};delete cBoard().triggerRuntime;});
      return;
    }
    if(value.startsWith('screen:'))cAddEffectChild(owner,'screen',{screenType:value.slice(7)},id);
    else if(value.startsWith('behavior:'))cAddEffectChild(owner,'behavior',{behaviorAction:value.slice(9),behaviorDecision:'deny'},id);
    else if(value.startsWith('status:'))cAddEffectChild(owner,'status',{text:value.slice(7)},id);
    else cAddEffectChild(owner,value.slice(7),{},id);
  }
  document.addEventListener('click',event=>{
    const el=event.target.closest('[data-c-draft-add],[data-c-draft-select],[data-c-draft-remove]');if(!el||!root.contains(el)||model.view!=='canvas')return;event.stopImmediatePropagation();
    const owner=cBoard().nodes.find(n=>n.id===(el.dataset.cDraftAdd||el.dataset.draftOwner));if(!owner)return;
    if(el.hasAttribute('data-c-draft-add')){cAddDraftChild(owner);return;}
    if(el.hasAttribute('data-c-draft-remove')){cCommit(()=>{cDropDraft(owner,el.dataset.cDraftRemove);cSelectedSubcard={owner:owner.id,kind:'none'};cSelected=new Set([owner.id]);});return;}
    const child=cDraftChildren(owner).find(n=>n.id===el.dataset.cDraftSelect);if(!child)return;
    cRememberSubcard(el);const close=!!el.closest('#rf-c-inspector')&&cDraftSelected(owner,child);cSelected=new Set([owner.id]);cSelectedEdge=null;cSkinEditing=null;cTriggerEditing=null;cConditionEditing=null;cEffectExpanded=null;cDraftEditing=close?null:{owner:owner.id,id:child.id};cDraw();cInspector();
  },true);
  document.addEventListener('change',event=>{
    const el=event.target;if(!el.hasAttribute('data-c-draft-kind')||!root.contains(el))return;event.stopImmediatePropagation();el.setCustomValidity('');
    const owner=cBoard().nodes.find(n=>n.id===el.dataset.draftOwner);if(owner&&el.value)cChooseDraft(owner,el.dataset.cDraftKind,el.value,el);
  },true);
