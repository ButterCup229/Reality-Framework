  // Flat executable nodes, presented as rows of one card rather than nested cards.
  let cEffectEditorKey=null,cEffectExpanded=null;
  const cEffectOpenDetails=new Set(),cEffectClosedSettings=new Set();
  function cEffectDetails(n,html){
    let i=0;return html.replace(/<details class="([^"]+)">/g,(_,cls)=>{const key=cBoard().id+':'+n.id+':'+i++;return `<details class="${cls}" data-c-effect-detail="${esc(key)}" ${cEffectOpenDetails.has(key)?'open':''}>`;});
  }
  document.addEventListener('toggle',event=>{const el=event.target;if(!el.isConnected||!root.contains(el))return;const key=el.dataset?.cEffectDetail,settings=el.dataset?.cEffectSettings;if(key){if(el.open)cEffectOpenDetails.add(key);else cEffectOpenDetails.delete(key);}if(settings){if(el.open)cEffectClosedSettings.delete(settings);else cEffectClosedSettings.add(settings);}},true);

  function cHideEditor(n){
    const group=n.hideViewerCheck||{mode:'all',conditions:[]}, rows=group.conditions||[];
    const choice=(i,key,options,value)=>`<select data-hide-row="${i}" data-hide-key="${key}">${opts(options,value)}</select>`;
    const conditions=rows.map((c,i)=>{
      const number=c.right==='number'||!c.right;
      return `<div class="rf-c-condition"><label>观看者数值<select data-hide-row="${i}" data-hide-key="ref">${cRefOptions('observer',c.ref)}</select></label>
        <label>判断${choice(i,'op',comparisons,c.op)}</label>${['has','missing'].includes(c.op)?'':`<label>比较对象${choice(i,'rightKind',[['number','填写数字'],['ref','观看者的另一个数值']],number?'number':'ref')}</label>${number?`<input type="number" step="any" aria-label="比较数字" data-hide-row="${i}" data-hide-key="value" value="${esc(c.value??0)}">`:`<select aria-label="比较数值" data-hide-row="${i}" data-hide-key="right">${cRefOptions('observer',c.right)}</select>`}`}
        <button type="button" data-hide-remove="${i}">删除条件</button></div>`;
    }).join('');
    const duration=n.hideMode||'condition';
    return `<label>持续方式<select data-c-field="hideMode">${opts([['condition','随条件'],['timed','触发后计时'],['permanent','触发后永久']],duration)}</select></label>
      ${duration==='timed'?cField('持续 tick（20 tick 约 1 秒）','displayTicks',n.displayTicks??200,'number'):''}
      <label>隐藏目标<select data-c-field="hideTargetMode">${opts([['target','当前目标玩家'],['player','指定玩家'],['value','拥有指定数值的玩家']],n.hideTargetMode||'target')}</select></label>
      ${n.hideTargetMode==='player'?cField('玩家游戏名或 UUID','hidePlayer',n.hidePlayer||''):n.hideTargetMode==='value'?'<label>目标拥有的数值<select data-c-field="hideVariable"><option value="">选择玩家数值</option>'+cRefOptions('observer',n.hideVariable)+'</select></label>':''}
      <section data-hide-viewer="${esc(n.id)}"><h4>谁能看见目标</h4>
      ${rows.length?`<p>符合下列条件的观看者能看见目标。</p>${rows.length>1?`<label>组合方式<select data-hide-mode>${opts([['all','全部符合'],['any','任意符合']],group.mode||'all')}</select></label>`:''}${conditions}`:'<p>生效期间，所有观看者都会隐藏目标。添加条件可以让部分人看见。</p>'}
      <button type="button" data-hide-add>添加观看者条件</button></section>`;
  }
  function cEditHideViewer(event){
    const el=event.target.closest?.('[data-hide-add],[data-hide-remove],[data-hide-mode],[data-hide-key]');
    const panel=el?.closest('[data-hide-viewer]');
    if(!panel||!root.contains(panel)||(event.type==='click')!==(el.tagName==='BUTTON'))return;
    const n=cBoard().nodes.find(row=>row.id===panel.dataset.hideViewer&&row.effect==='hide');
    if(!n)return;
    const first=cRefs('observer')[0]?.id;
    if(el.hasAttribute('data-hide-add')&&!first){announce('请先在数据库创建玩家数值');return;}
    if(el.hasAttribute('data-hide-add')&&(n.hideViewerCheck?.conditions.length||0)>=32){announce('每张卡最多 32 项观看者条件');return;}
    const key=el.dataset.hideKey, value=key==='value'?numberFrom(el):el.value;
    if(key==='value'&&value===null)return;
    cCommit(()=>{
      const group=n.hideViewerCheck??={mode:'all',conditions:[]},rows=group.conditions;
      if(el.hasAttribute('data-hide-add'))rows.push({source:'observer',ref:first,op:'has',right:'number',rightSource:'observer',value:0});
      else if(el.hasAttribute('data-hide-remove'))rows.splice(Number(el.dataset.hideRemove),1);
      else if(el.hasAttribute('data-hide-mode'))group.mode=value;
      else{const row=rows[Number(el.dataset.hideRow)];if(!row)return;if(key==='rightKind')row.right=value==='number'?'number':first;else row[key]=value;}
      if(!rows.length)delete n.hideViewerCheck;
    },key==='value');
  }
  document.addEventListener('click',cEditHideViewer,true);
  document.addEventListener('change',cEditHideViewer,true);
  function cEffectChildren(id){return RFEffectGroups.children(cBoard(),id);}
  function cEffectHost(n){return RFEffectGroups.host(cBoard(),n);}
  function cRemoveEffectChild(n){
    const owner=cEffectHost(n);if(n!==owner)return RFEffectGroups.remove(cBoard(),n);
    const next=cEffectChildren(owner.id)[0],kept={id:owner.id,type:'effect',name:owner.name,x:owner.x,y:owner.y,effect:owner.effect,target:owner.target,childrenCollapsed:!!owner.childrenCollapsed,draftChildren:owner.draftChildren||[]};
    for(const key of Object.keys(owner))delete owner[key];
    if(next){Object.assign(owner,clone(next),kept,{effect:next.effect,target:next.target});delete owner.effectHostId;cBoard().nodes=cBoard().nodes.filter(n=>n.id!==next.id);cBoard().edges=cBoard().edges.filter(e=>e.to!==next.id&&e.from!==next.id);}
    else Object.assign(owner,kept,{emptyEffect:true});
    cEffectExpanded=null;return owner;
  }
  function cEffectChoices(n){const grouped=!!n.effectHostId||cEffectChildren(n.id).length;return Object.entries(cEffects).filter(([effect])=>(['audio','video','animation','scene_entry','image','bgm','media_control','voice','screen','game_sound'].includes(effect)===(RFEffectGroups.family(n)==='media'))&&(!grouped||RFEffectGroups.family({...n,effect})===RFEffectGroups.family(n)));}
  function cGroupTitle(n){return ({media:'视听卡',status:'Buff 卡',numbers:'数值修改',behavior:'行为控制'})[RFEffectGroups.family(n)]||cEffects[n.effect]||'效果';}
  function cEffectRowTitle(n){if(['native_value','attribute','damage','heal'].includes(n.effect))return cNativeTitle(n);if(n.effect==='game_sound')return '游戏声音过滤';if(n.effect==='voice')return '语音控制';if(n.effect==='screen')return cScreenTitle(n);if(n.effect==='media_control')return '播放控制';if(['audio','video','animation','scene_entry','image','bgm'].includes(n.effect))return n.mediaName||cEffects[n.effect];
    if(n.effect==='behavior')return cBehaviorActions[n.behaviorAction]||'选择行为';
    if(n.effect==='status')return cStatusPresets.find(([id])=>id===n.text)?.[1]||n.text||'选择状态';
    if(['buff','add','set','grant','remove','revoke','value'].includes(n.effect))return variable(n.ref)?.name||'选择数值';
    return cEffects[n.effect]||'效果';
  }
  function cEffectRowValue(n){if(['native_value','attribute','damage','heal'].includes(n.effect))return cNativeSummary(n);if(n.effect==='game_sound')return cGameSoundSummary(n);if(n.effect==='voice')return cVoiceSummary(n);if(n.effect==='screen')return cScreenSummary(n);if(['audio','video','animation','scene_entry','image','bgm','media_control'].includes(n.effect))return cMediaSummary(n);
    if(n.effect==='behavior')return (n.behaviorTargets?.whitelist?.enabled?'白名单':n.behaviorDecision==='allow'?'允许':'禁止')+(n.behaviorTargets?.blacklist?.enabled?' · 排除名单':'')+(n.behaviorMode==='timed'?' · '+(n.behaviorTicks??200)/20+' 秒':' · 随条件');
    if(['status','buff'].includes(n.effect))return n.enabled?(n.effect==='status'?n.value+' 级':(n.value>=0?'+':'')+n.value)+' · '+(n.duration/20)+' 秒':'清除';
    if(n.effect==='add')return (n.value>=0?'+':'')+n.value;if(n.effect==='set')return '= '+n.value;
    if(n.effect==='hide')return '隐藏目标玩家';if(n.effect==='glow')return n.enabled?n.color:'关闭';if(n.effect==='value')return n.enabled?'显示':'隐藏';return '';
  }
  function cEffectParameters(n){return typeof cEffectRecipientFields==='function'?cEffectRecipientFields(n,cBaseEffectParameters(n)):cBaseEffectParameters(n);}
  function cBaseEffectParameters(n){
    if(n.effect==='peek')return cPeekEditor(n);
    if(['native_value','attribute','damage','heal'].includes(n.effect))return cNativeEditor(n);
    if(['audio','video','animation','scene_entry','image','bgm','media_control','voice','screen','game_sound'].includes(n.effect))return cMediaEffectEditor(n);
    if(n.effect==='behavior')return cBehaviorEditor(n);
    const targets=cEffectTargets(n),target=targets.length===1?`<div class="rf-c-effect-target" data-c-target-label>${esc(targets[0][1])}</div>`:`<label>作用对象<select data-c-field="target">${opts(targets,n.target)}</select></label>`;
    let body;
    if(['add','set'].includes(n.effect))body=`<label>数值<select data-c-field="ref">${cRefOptions(n.target,n.ref)}</select></label><div class="rf-c-effect-columns"><label>操作<select data-c-field="effect">${opts([['add','增减'],['set','设为']],n.effect)}</select></label>${cField('数额','value',n.value,'number')}</div>`;
    else if(n.effect==='status')body=`${cStatusEditor(n)}<div class="rf-c-effect-columns">${cField('等级','value',n.value,'number')}${RFNativeStatuses.instantaneous(n.text)?'<p>瞬时效果 · 执行一次（1 tick）</p>':cField('持续 tick','duration',n.duration??200,'number')}</div><label class="rf-check"><input type="checkbox" data-c-field="enabled" ${n.enabled?'checked':''}>给予状态（取消则清除）</label>`;
    else if(n.effect==='buff')body=cBuffEditor(n);
    else if(n.effect==='hide')body=cHideEditor(n);
    else if(n.effect==='glow')body=`<label class="rf-check"><input type="checkbox" data-c-field="enabled" ${n.enabled?'checked':''}>开启发光</label>${cField('颜色','color',n.color,'color')}`;
    else if(['value','grant','remove','revoke'].includes(n.effect))body=`<label>数值<select data-c-field="ref">${cRefOptions(n.target,n.ref)}</select></label>${n.effect==='grant'?cField('初始数值','value',n.value,'number'):''}${n.effect==='value'?`<label class="rf-check"><input type="checkbox" data-c-field="enabled" ${n.enabled?'checked':''}>显示数值</label>`:''}${['grant','revoke'].includes(n.effect)?cGrantEditor(n):''}`;
    else body=cPlayerSkinEditor(n);
    return (['status','buff'].includes(n.effect)?cStatusKindEditor(n):'')+target+body+(typeof cStatusPresentationEditor==='function'?cStatusPresentationEditor(n):'')+(cVisual(n)?cScopeEditor(n):'')+`<details class="rf-c-effect-help"><summary>作用说明</summary>${cStatusHelp(n)}${cEffectTargetHelp(n)}</details>`;
  }
  function cEffectGroupInspector(n){
    if(!RFEffectGroups.family(n))return '';
    const owner=cEffectHost(n),all=[...(owner.emptyEffect?[]:[owner]),...cEffectChildren(owner.id)],key=cBoard().id+':'+n.id,settingsKey=cBoard().id+':'+owner.id;
    if(cEffectEditorKey!==key){cEffectEditorKey=key;cEffectExpanded=null;}
    const type=RFEffectGroups.family(owner)==='numbers'?'add':RFEffectGroups.family(owner)==='status'?'status':owner.effect;
    const types=Object.entries(cEffects).filter(([id])=>!['set','audio','video','animation','scene_entry','image','bgm','media_control','voice','screen','game_sound'].includes(id)).map(([id,label])=>[id,id==='add'?'数值修改':label]);
    const settings=RFEffectGroups.family(owner)==='media'?cMediaPanel(owner,'card-settings','卡片设置',`<label>卡片名称<input data-c-effect-name="${owner.id}" value="${esc(owner.name)}"></label><button data-c-effect-card-delete="${owner.id}">删除整张卡片</button>`):`<details class="rf-c-effect-card-settings" data-c-effect-settings="${esc(settingsKey)}" ${cEffectClosedSettings.has(settingsKey)?'':'open'}><summary>卡片设置</summary><label>卡片名称<input data-c-effect-name="${owner.id}" value="${esc(owner.name)}"></label>${RFEffectGroups.family(owner)!=='media'&&all.length<=1?`<label>效果类别<select data-c-field="effect">${opts(types,type)}</select></label>`:''}<button data-c-effect-card-delete="${owner.id}">删除整张卡片</button></details>`;
    return `<section class="rf-c-effect-editor"><header><h3>${esc(cGroupTitle(owner))}</h3><span>${all.length+cDraftChildren(owner).length} 项</span></header>${settings}<div class="rf-c-effect-rows">${all.map((child,index)=>{
      const expanded=cEffectExpanded===child.id;
      return `<section class="rf-c-effect-row rf-c-subcard-row ${expanded?'expanded':''}" style="${cSubcardStyle(index)}" data-c-effect-row="${child.id}"><div class="rf-c-effect-row-head"><button type="button" data-c-effect-select="${child.id}" data-c-effect-toggle aria-expanded="${expanded}"><span>${esc(cEffectRowTitle(child))}</span><small>${esc(cEffectRowValue(child))}</small><span aria-hidden="true">${expanded?'▾':'▸'}</span></button><button type="button" class="rf-c-effect-remove" data-c-effect-remove="${child.id}" aria-label="删除${esc(cEffectRowTitle(child))}" title="删除此子卡，保留主卡">×</button></div>${expanded?`<div class="rf-c-effect-row-fields">${cEffectDetails(child,cEffectParameters(child))}${child.effectHostId?`<details class="rf-c-effect-help"><summary>更多操作</summary><button data-c-effect-detach="${child.id}">拆为独立卡片</button></details>`:''}</div>`:''}</section>`;
    }).join('')}${cDraftRows(owner,all.length)}</div><button type="button" class="rf-c-effect-add" data-c-effect-add="${owner.id}">＋ ${RFEffectGroups.family(owner)==='media'?'添加视听子卡':owner.effect==='behavior'?'添加行为':RFEffectGroups.family(owner)==='numbers'?'添加数值修改':'添加效果'}</button></section>`;
  }
  function cRenderEffectCard(n,active){
    if(!RFEffectGroups.family(n))return null;const all=[...(n.emptyEffect?[]:[n]),...cEffectChildren(n.id)];
    return `<article class="rf-c-node rf-c-child-group rf-c-effect-bundle ${cSelected.has(n.id)||all.some(x=>cSelected.has(x.id))?'selected':''}" data-c-node="${n.id}" style="left:${n.x}px;top:${n.y}px"><button type="button" class="rf-c-node-head" data-c-select="${n.id}"><small>${esc(cGroupTitle(n))} · ${all.length+cDraftChildren(n).length} 项</small><strong>${esc(n.name)}</strong></button>${cChildFold(n)}<section style="${cChildrenFolded(n)?'display:none':''}" class="rf-c-effect-slot" data-c-effect-slot="${n.id}" aria-label="效果列表">${all.map((child,index)=>`<button type="button" style="${cSubcardStyle(index)}" class="rf-c-effect-summary rf-c-subcard-summary ${cSelectedSubcard?.kind==='effect'&&cSelectedSubcard.id===child.id?'selected':''} ${active.includes(child.id)?'running':''}" data-c-effect-select="${child.id}"><span>${esc(cEffectRowTitle(child))}</span><small>${esc(cEffectRowValue(child))}</small>${child.effect==='appearance'?cPlayerSkinPreview(child):''}</button>`).join('')}${cDraftCards(n,all.length)}</section><div class="rf-c-ports"><button type="button" data-c-in="${n.id}">● 接入</button></div></article>`;
  }
  function cAddEffectChild(owner,kind,fields={},draftId=null){
    if(!owner)return;owner=cEffectHost(owner);kind=kind||owner.effect;
    const child=cNode('effect',owner.x+270,owner.y+40);child.effect=kind;child.target=owner.target;cInitEffect(child);cMediaEventDefaults(child,owner);
    if(['status','native_value','attribute','damage','heal'].includes(kind)&&!cEffectTargets(child).some(([key])=>key===child.target))child.target='actor';
    if(kind==='buff'){child.text='reality:custom_status';child.duration=200;}
    if(['buff','value','add','set','grant','remove','revoke'].includes(kind)){child.ref=cRefs(child.target)[0]?.id||'';if(!child.ref){announce('请先在数据库为此目标创建数值');return;}}
    Object.assign(child,fields);child.name=cEffectRowTitle(child);
    if(!RFEffectGroups.accepts(cBoard(),child,owner)){announce('只能添加同类效果');return;}
    cCommit(()=>{let selected=child;if(owner.emptyEffect){const kept={id:owner.id,name:owner.name,x:owner.x,y:owner.y,childrenCollapsed:!!owner.childrenCollapsed,draftChildren:owner.draftChildren||[]};Object.assign(owner,child,kept);delete owner.emptyEffect;selected=owner;}else{cBoard().nodes.push(child);RFEffectGroups.attach(cBoard(),child,owner,uid);}if(draftId)cDropDraft(owner,draftId);cSelected=new Set([selected.id]);cEffectExpanded=selected.id;cEffectEditorKey=cBoard().id+':'+selected.id;cSelectedSubcard={owner:owner.id,kind:'effect',id:selected.id};});
  }
  function cEffectAddMenu(owner,anchor){
    cAddDraftChild(owner);
  }
  function cEffectGroupDrop(event,n){
    if(n?.type!=='effect')return;const dragged=root.querySelector(`[data-c-node="${n.id}"]`);if(dragged)dragged.style.pointerEvents='none';
    const slot=document.elementsFromPoint(event.clientX,event.clientY).map(el=>el.closest('[data-c-effect-slot]')).find(el=>el&&el.dataset.cEffectSlot!==n.id);
    if(dragged)dragged.style.pointerEvents='';if(!slot)return;const owner=cBoard().nodes.find(x=>x.id===slot.dataset.cEffectSlot);
    if(!RFEffectGroups.accepts(cBoard(),n,owner)){announce('只能合并同类效果');return;}RFEffectGroups.attach(cBoard(),n,owner,uid);announce('已合并到效果列表，共用原卡片的输入');
  }
  document.addEventListener('change',event=>{const id=event.target.dataset.cEffectName;if(!id)return;event.stopImmediatePropagation();const name=event.target.value.trim(),n=cBoard().nodes.find(n=>n.id===id);if(name&&n)cCommit(()=>n.name=name,true);},true);
  document.addEventListener('click',event=>{
    const button=event.target.closest('[data-c-effect-add],[data-c-effect-select],[data-c-effect-detach],[data-c-effect-remove],[data-c-effect-card-delete]');if(!button||!root.contains(button))return;event.stopImmediatePropagation();
    if(button.dataset.cEffectAdd){cEffectAddMenu(cBoard().nodes.find(n=>n.id===button.dataset.cEffectAdd),button);return;}
    if(button.dataset.cEffectSelect){cRememberSubcard(button);const id=button.dataset.cEffectSelect;cDraftEditing=null;cEffectExpanded=button.hasAttribute('data-c-effect-toggle')&&cEffectExpanded===id?null:id;cEffectEditorKey=cBoard().id+':'+id;cSelectedEdge=null;cSelected=new Set([id]);cDraw();cInspector();return;}
    const id=button.dataset.cEffectDetach||button.dataset.cEffectRemove||button.dataset.cEffectCardDelete,n=cBoard().nodes.find(x=>x.id===id);if(!n)return;
    cCommit(()=>{if(button.dataset.cEffectCardDelete){const ids=new Set([id,...cEffectChildren(id).map(x=>x.id)]);cBoard().nodes=cBoard().nodes.filter(x=>!ids.has(x.id));cBoard().edges=cBoard().edges.filter(e=>!ids.has(e.from)&&!ids.has(e.to));cSelected.clear();}
      else if(button.dataset.cEffectRemove){const next=cRemoveEffectChild(n);cSelectedSubcard={owner:next?.id,kind:'none'};cSelected=new Set(next?[next.id]:[]);}
      else if(n.effectHostId){const owner=cEffectHost(n);RFEffectGroups.detach(n,{x:owner.x+300,y:owner.y+40});}});
  },true);
