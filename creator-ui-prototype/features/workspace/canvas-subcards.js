  // Shared presentation only: mounted functions keep their own IDs/parameters,
  // event rows keep the existing event list, and player skin keeps its properties.
  let cSkinEditing=null;
  let cConditionEditing=null;
  let cSelectedSubcard=null;
  function cRememberSubcard(target){
    const selectors='[data-c-random-select],[data-c-draft-select],[data-c-trigger-event-select],[data-c-trigger-select],[data-c-condition-select],[data-c-skin-select],[data-c-effect-select],[data-c-child-select],[data-c-select]';
    const el=target.closest(selectors)||target.closest('[data-c-subcard-row],[data-c-effect-row]')?.querySelector(selectors);if(!el)return;
    const d=el.dataset;
    cSelectedSubcard=d.cRandomSelect?{owner:d.cRandomSelect,kind:'random',id:d.result}:d.cDraftSelect?{owner:d.draftOwner,kind:'draft',id:d.cDraftSelect}:d.cTriggerEventSelect?{owner:d.cTriggerEventSelect,kind:'event',index:Number(d.eventIndex)}:d.cTriggerSelect?{owner:d.cTriggerSelect,kind:'mount',id:d.mountKind}:d.cConditionSelect?{owner:d.cConditionSelect,kind:'condition',index:Number(d.index)}:d.cSkinSelect?{owner:d.cSkinSelect,kind:'skin'}:d.cEffectSelect?{owner:cEffectHost(cBoard().nodes.find(n=>n.id===d.cEffectSelect)).id,kind:'effect',id:d.cEffectSelect}:null;
    const node=cBoard().nodes.find(n=>n.id===(d.cChildSelect||d.cSelect));if(node?.type==='function'&&node.parentId)cSelectedSubcard={owner:node.parentId,kind:'function',id:node.id};
  }
  document.addEventListener('pointerdown',event=>{if(model.view==='canvas'&&event.button===0&&root.contains(event.target))cRememberSubcard(event.target);},true);
  function cDeleteSelectedSubcard(){
    if(cSelectedEdge||cSelected.size!==1||!cSelectedSubcard)return false;
    const s=cSelectedSubcard,n=cCurrent(),owner=cBoard().nodes.find(n=>n.id===s.owner);if(!owner||![s.owner,s.id].includes(n?.id))return false;
    if(s.kind==='none')return true;
    let selector;
    if(s.kind==='random')selector=`[data-c-random-remove="${s.id}"]`;
    if(s.kind==='draft')selector=`[data-c-draft-remove="${s.id}"]`;
    if(s.kind==='event')selector=`[data-c-event-remove="${s.index}"]`;
    if(s.kind==='condition')selector=`[data-c-condition-remove="${s.owner}"][data-index="${s.index}"]`;
    if(s.kind==='mount')selector=`[data-c-trigger-remove="${s.id}"],${s.id==='window'?'[data-c-window-remove]':'[data-c-no-such-control]'}`;
    if(s.kind==='skin')selector='[data-c-skin-remove]';
    if(s.kind==='function')selector=`[data-c-child-remove="${s.id}"]`;
    if(s.kind==='effect')selector=`[data-c-effect-remove="${s.id}"]`;
    const button=selector&&$('c-inspector').querySelector(selector);if(button)button.click();
    // A repeated key must not escalate from a removed child to its parent.
    cSelectedSubcard={owner:s.owner,kind:'none'};return true;
  }
  function cChildTitle(label){return label?.endsWith('子卡')?label:(label||'空白')+'子卡';}
  function cChildrenFolded(n){return n.childrenCollapsed??(n.type==='trigger'?!!n.mountsCollapsed:false);}
  function cChildFold(n){return `<button type="button" class="rf-c-child-fold" data-c-fold-children="${n.id}" title="${cChildrenFolded(n)?'展开':'折叠'}子卡" aria-label="${cChildrenFolded(n)?'展开':'折叠'}子卡" aria-expanded="${!cChildrenFolded(n)}">${cChildrenFolded(n)?'▸':'▾'}</button>`;}
  function cCollapsedFunctionPorts(n){return cMountChildren(n.id).filter(child=>!cIsPassive(child)).map(child=>`<div class="rf-c-collapsed-ports"><span>${esc(child.name||cAbilities[child.ability])}</span>${cEquipmentPorts(child,true)}</div>`).join('');}
  function cCheckCards(n){return cChildrenFolded(n)?'':`<section class="rf-c-mount-slot">${n.conditions.map((c,index)=>`<button type="button" class="rf-c-effect-summary rf-c-subcard-summary ${cConditionEditing?.id===n.id&&cConditionEditing.index===index?'selected':''}" style="${cSubcardStyle(index)}" data-c-condition-select="${n.id}" data-index="${index}"><span>${esc(variable(c.ref)?.name||'数值条件')}</span><small>${esc(cConditionText(c))}</small></button>`).join('')}${cDraftCards(n,n.conditions.length)}</section>`;}
  function cCheckGroupInspector(n){
    const key=cBoard().id+':'+n.id;
    const rows=n.conditions.map((c,index)=>{const expanded=cConditionEditing?.id===n.id&&cConditionEditing.index===index;return cSubcardRow({key:'condition:'+index,title:variable(c.ref)?.name||'数值条件',value:cConditionText(c),style:cSubcardStyle(index),select:`data-c-condition-select="${n.id}" data-index="${index}" data-c-condition-toggle`,remove:`data-c-condition-remove="${n.id}" data-index="${index}"`,expanded,fields:expanded?cConditionEditor(c,index):''});}).join('');
    return `<section class="rf-c-effect-editor"><header><h3>检查条件</h3><span>${n.conditions.length} 条条件</span></header><details class="rf-c-effect-card-settings" data-c-effect-settings="${key}" ${cEffectClosedSettings.has(key)?'':'open'}><summary>卡片设置</summary>${cField('卡片名称','name',n.name)}<label>锁定哪位角色<select data-c-field="playerIdSource">${opts([['actor','事件发起者'],['target','目标玩家'],['observer','观察者（仅视角判断）']],n.playerIdSource||'actor')}</select></label>${cField('玩家 ID 锁定（用户名／UUID；留空不限）','playerId',n.playerId||'')}<small>必须先符合此身份，再判断下方条件；“任意符合”也不能绕过身份。</small>${cField('优先级（数字越大越优先）','priority',n.priority,'number')}<label>组合方式<select data-c-field="mode">${opts([['all','全部符合'],['any','任意符合']],n.mode)}</select></label><button data-c-action="delete" data-c-delete-parent>删除整张卡片</button></details><div class="rf-c-effect-rows">${rows}${cDraftRows(n,n.conditions.length)}</div>${cDraftAddButton(n)}<p>每条条件在自己的子卡中编辑，空白子卡不参加判断。条件全部删除后主卡仍保留；沿用原来的空条件逻辑：全部符合模式直接满足，任意符合模式不满足。检查只判断，不自行产生效果。</p></section>`;
  }
  document.addEventListener('click',event=>{
    const el=event.target.closest('[data-c-fold-children],[data-c-condition-select],[data-c-condition-remove]');if(!el||!root.contains(el)||model.view!=='canvas')return;event.stopImmediatePropagation();
    const n=cBoard().nodes.find(n=>n.id===(el.dataset.cFoldChildren||el.dataset.cConditionSelect||el.dataset.cConditionRemove));if(!n)return;
    if(el.hasAttribute('data-c-fold-children')){cCommit(()=>{n.childrenCollapsed=!cChildrenFolded(n);});return;}
    const index=Number(el.dataset.index);cSelected=new Set([n.id]);cSelectedEdge=null;cDraftEditing=null;
    if(el.hasAttribute('data-c-condition-remove')){cCommit(()=>{n.conditions.splice(index,1);cConditionEditing=null;cSelectedSubcard={owner:n.id,kind:'none'};});return;}
    cRememberSubcard(el);cConditionEditing=el.hasAttribute('data-c-condition-toggle')&&cConditionEditing?.id===n.id&&cConditionEditing.index===index?null:{id:n.id,index};cDraw();cInspector();
  },true);
  function cSubcardStyle(index=0){return `--rf-sub-accent:hsl(${(205+index*67)%360} 55% 62%)`;}
  function cPasteObjectChildren(data){
    const ids=new Set(data?.nodes?.map(n=>n.id)),loose=(data?.nodes||[]).filter(n=>n.type==='function'&&!ids.has(n.parentId));if(!loose.length)return false;
    const owner=cObjectOwner(cCurrent());if(!owner||loose.length!==data.nodes.length){announce('对象子卡不能独立粘贴；请先选中所属对象，或连同原对象一起复制');return true;}
    const used=new Set(cMountChildren(owner.id).map(n=>n.ability));for(const n of loose){if(used.has(n.ability)||!cMountPresets.some(g=>g.items.some(([id,,,kinds])=>id===n.ability&&kinds.includes(owner.kind)))){announce('目标对象已有此子卡，或不支持这项功能；未粘贴');return true;}used.add(n.ability);}
    const nodes=loose.map(n=>({...clone(n),id:uid(),parentId:owner.id})),edges=nodes.map(n=>({id:uid(),from:owner.id,to:n.id,port:'next',mount:true}));
    try{RFGraph.validateDraft({...cBoard(),nodes:[...cBoard().nodes,...nodes],edges:[...cBoard().edges,...edges]},model.variables,model.canvas.boards);}
    catch(error){announce('没有粘贴：'+error.message);return true;}
    cCommit(()=>{cBoard().nodes.push(...nodes);cBoard().edges.push(...edges);owner.childrenCollapsed=false;cSelected=new Set([nodes[0].id]);cSelectedEdge=null;});announce('已粘贴对象子卡，保持挂载');return true;
  }
  function cObjectOwner(n){return n?.type==='object'?n:n?.type==='function'?cBoard().nodes.find(x=>x.id===n.parentId&&x.type==='object'):null;}
  function cAppearanceOwner(n){return n?.type==='function'&&['appearance','model','texture'].includes(n.ability)?cObjectOwner(n):n;}
  function cHasSkinCard(n){return n?.kind==='player'&&n.skinCard!==false;}
  function cSkinCard(n){return `<button type="button" class="rf-c-effect-summary rf-c-subcard-summary ${cSkinEditing===n.id?'selected':''}" style="${cSubcardStyle()}" data-c-skin-select="${n.id}"><span>皮肤</span><small>${esc(cPlayerSkinSummary(n)||'沿用玩家外观')}</small></button>`;}
  function cSubcardRow({title,value='',style,select,remove='',expanded=false,fields='',order='',key=''}){
    return `<section class="rf-c-effect-row rf-c-subcard-row ${expanded?'expanded':''}" style="${style}" data-c-subcard-row="${esc(key)}"><div class="rf-c-effect-row-head"><button type="button" class="rf-c-subcard-toggle" ${select} aria-expanded="${expanded}"><span>${esc(title)}</span><small>${esc(value)}</small><span aria-hidden="true">${expanded?'▾':'▸'}</span></button>${order}${remove?`<button type="button" class="rf-c-effect-remove" ${remove} aria-label="删除${esc(title)}">×</button>`:''}</div>${expanded?`<div class="rf-c-effect-row-fields">${fields}</div>`:''}</section>`;
  }
  function cObjectGroupInspector(n){
    const owner=cObjectOwner(n);if(!owner)return '';
    const children=cMountChildren(owner.id),skin=cHasSkinCard(owner),settingsKey=cBoard().id+':'+owner.id;
    const settings=`<label>卡片名称<input data-c-owner-field="name" data-owner="${owner.id}" value="${esc(owner.name)}"></label><label>对象类型<select data-c-owner-field="kind" data-owner="${owner.id}">${opts(Object.entries(domains),owner.kind)}</select></label>${owner.kind==='player'?cPlayerIdentityEditor(owner):''}<button type="button" data-c-object-delete="${owner.id}">删除整张卡片</button>`;
    const rows=children.map((child,index)=>cSubcardRow({key:child.id,title:cChildTitle(child.name||cAbilities[child.ability]),value:child.enabled===false?'已停用':cAbilities[child.ability],style:cSubcardStyle(index+(skin?1:0)),select:`data-c-child-select="${child.id}"`,remove:`data-c-child-remove="${child.id}"`,expanded:n.id===child.id,fields:n.id===child.id?cFunctionEditor(child)+cField('子卡名称','name',child.name)+cMountInspector(child):''}));
    if(skin)rows.unshift(cSubcardRow({key:'skin',title:'皮肤',value:cPlayerSkinSummary(owner)||'沿用玩家外观',style:cSubcardStyle(),select:`data-c-skin-select="${owner.id}" data-c-skin-toggle`,remove:`data-c-skin-remove="${owner.id}"`,expanded:cSkinEditing===owner.id,fields:cSkinEditing===owner.id?cPlayerSkinEditor(owner):''}));
    return `<section class="rf-c-effect-editor"><header><h3>${esc(domains[owner.kind])}对象</h3><span>${rows.length+cDraftChildren(owner).length} 项</span></header><details class="rf-c-effect-card-settings" data-c-effect-settings="${settingsKey}" ${cEffectClosedSettings.has(settingsKey)?'':'open'}><summary>卡片设置</summary>${settings}</details><div class="rf-c-effect-rows">${rows.join('')}${cDraftRows(owner,rows.length)}</div>${cMountInspector(owner)}<p>主卡保留身份和只读预览；外观与功能在对应子卡中编辑。卡片名称用于创作识别，不替代名称子卡的游戏名称。</p></section>`;
  }
  function cTriggerGroupInspector(n){
    const key=cBoard().id+':'+n.id,events=cTriggerEvents(n),selection=cTriggerEditing?.id===n.id?cTriggerEditing:null;
    const rows=events.map((event,index)=>{const expanded=selection?.kind==='event'&&selection.index===index;return cSubcardRow({key:'event:'+index,title:cChildTitle(cTriggerEventLabel(n,event)),value:['key_press','key_release'].includes(event)?cInputKeyLabel(n.keyCode??71):event==='tick'?cTriggerClockSummary(n):n.eventMode==='ordered'?String(index+1):'',style:cSubcardStyle(index),select:`data-c-trigger-event-select="${n.id}" data-event-index="${index}" data-c-event-toggle`,remove:`data-c-event-owner="${n.id}" data-c-event-remove="${index}"`,expanded,fields:expanded?cTriggerEventEditor(n,index):'',order:n.eventMode==='ordered'?cTriggerEventOrder(n,index):''});});
    for(const [index,kind] of ['range','window','timer','budget','once','restore'].entries())if(n.mounts?.[kind]&&!(kind==='timer'&&cMergedTriggerClock(n))){
      const expanded=selection?.kind===kind;rows.push(cSubcardRow({key:kind,title:cChildTitle(({range:'范围',window:'每日时段',timer:cTriggerTimerTitle(n),budget:'计时储量',once:'次数限制',restore:'恢复次数'})[kind]),value:n.mounts[kind].enabled?'已启用':'已停用',style:cSubcardStyle(events.length+index),select:`data-c-trigger-select="${n.id}" data-mount-kind="${kind}" data-c-mount-toggle`,remove:`data-c-trigger-remove="${kind}"`,expanded,fields:expanded?cTriggerInspector(n):''}));
    }
    return `<section class="rf-c-effect-editor"><header><h3>触发事件</h3><span>${events.length} 个事件</span></header><details class="rf-c-effect-card-settings" data-c-effect-settings="${key}" ${cEffectClosedSettings.has(key)?'':'open'}><summary>卡片设置</summary>${cField('卡片名称','name',n.name)}${cTriggerEventInspector(n)}<button data-c-action="delete" data-c-delete-parent>删除整张卡片</button></details>${cTriggerOwnerHelp(n)}<div class="rf-c-effect-rows">${rows.join('')}${cDraftRows(n,rows.length)}</div>${cDraftAddButton(n)}</section>`;
  }
  function cChangeObjectKind(n,kind){n.kind=kind;delete n.playerId;n.props=cVisualProps(kind);n.slots=[];cObjectDefaults(n);if(n.entry){cBoard().kind=kind;cBoard().enabled=!['player','world'].includes(kind);}}
  document.addEventListener('change',event=>{
    const el=event.target;if(!el.hasAttribute('data-c-owner-field')||!root.contains(el))return;event.stopImmediatePropagation();
    const n=cBoard().nodes.find(x=>x.id===el.dataset.owner),key=el.dataset.cOwnerField,value=el.value.trim();if(!n||!value||n[key]===value)return;
    cCommit(()=>{if(key==='kind'){cChangeObjectKind(n,value);cSkinEditing=null;cSelected=new Set([n.id]);}else if(key==='name')n.name=value;},key==='name');
  },true);
  document.addEventListener('click',event=>{
    const el=event.target.closest('[data-c-child-select],[data-c-child-remove],[data-c-object-delete],[data-c-skin-select],[data-c-skin-remove],[data-c-skin-add]');if(!el||!root.contains(el))return;event.stopImmediatePropagation();
    const id=el.dataset.cChildSelect||el.dataset.cChildRemove||el.dataset.cObjectDelete||el.dataset.cSkinSelect||el.dataset.cSkinRemove||el.dataset.cSkinAdd,n=cBoard().nodes.find(x=>x.id===id);if(!n)return;
    cSelectedEdge=null;cDraftEditing=null;
    if(el.dataset.cChildSelect){cRememberSubcard(el);const owner=cObjectOwner(n);cSkinEditing=null;cSelected=new Set([cCurrent()?.id===id&&owner?owner.id:id]);cDraw();cInspector();return;}
    if(el.dataset.cSkinSelect){cRememberSubcard(el);cSkinEditing=el.hasAttribute('data-c-skin-toggle')&&cSkinEditing===id?null:id;cSelected=new Set([id]);cDraw();cInspector();return;}
    if(el.dataset.cSkinAdd){cCommit(()=>{n.skinCard=true;cSkinEditing=id;cSelected=new Set([id]);});return;}
    if(el.dataset.cSkinRemove){cCommit(()=>{n.skinCard=false;for(const key of ['skinSource','skinPlayer','skinExcludeSelf','skinAvoidRepeat','skinFallback','textureAsset','skinModel','ysmModel','ysmTexture'])delete n.props[key];cSkinEditing=null;cSelectedSubcard={owner:id,kind:'none'};cSelected=new Set([id]);});return;}
    cCommit(()=>{const owner=cObjectOwner(n),ids=cWithChildren(new Set([id]));cBoard().nodes=cBoard().nodes.filter(x=>!ids.has(x.id));cBoard().edges=cBoard().edges.filter(e=>!ids.has(e.from)&&!ids.has(e.to));cSelectedSubcard={owner:owner?.id,kind:'none'};cSelected=new Set(owner&&owner.id!==id?[owner.id]:[]);cSkinEditing=null;});
  },true);
