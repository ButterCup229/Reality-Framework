
  const cAbilities={attitude:'对玩家态度',peek:'窥视',eat:'食用',drop:'丢出',use_air:'空中右键',use:'右键使用',place:'放置',equipment:'装备',potion:'药剂',attack:'攻击能力',durability:'耐久',mining:'挖掘',physics:'可见与碰撞',loot:'掉落配置',health:'生命',player_attributes:'玩家属性',player_mobility:'跳跃与移动',player_survival:'环境适应',container:'容器',interact:'互动',pickup:'拾取',hurt:'受伤',die:'死亡',tick:'定时功能',world_time:'世界时间',world_weather:'世界天气',world_rules:'游戏规则',world_event:'世界事件'};
  function cObjectDefaults(n){n.props??=['item','block','entity'].includes(n.kind)?props(n.kind):{};n.slots??=[];n.collapsed??=false;n.entry??=true;n.groupId??=n.id;n.values??={};if(n.kind==='item'){n.props.handSkin??=n.props.appearance||'minecraft:dirt';}}
  
  function cWatchSources(n){
    if(cGlobalCombination(n))return ['actor','world'];
    const players=cEntityTrigger(n)?cEntityPlayers(n):cBlockTrigger(n)?cBlockPlayers(n):null;
    return players?(players.mode==='range'||players.mode!=='none'&&cPhysicalClockCombination(n)?['self','target','world']:['self','world']):cBoard().form==='ground'?['self','world']:cPotionTrigger(n)?['self','actor','target','world']:['self','actor','world'];
  }
  function cWatchSourceOptions(n,selected){
    const sources=cWatchSources(n),rows=sources.map(s=>[s,cSources[s]]);
    if(!sources.includes(selected))rows.push([selected,(cSources[selected]||selected)+'（此事件不可用，请改选）']);
    return opts(rows,selected);
  }
  function cWatchEditor(n){
    const global=cGlobalCombination(n),block=cBlockTrigger(n),entity=cEntityTrigger(n),physical=block?'方块':'生物';
    const help=cPotionTrigger(n)?'药剂保留原使用者和实际命中过的原目标；原件仍在时，可由自身／世界／原使用者／原目标的变化继续流程。未命中者不产生进度，来源销毁后不再接收新输入；已接受延迟仍按原归属执行。':global?'监听本玩家 / 世界的实际生效值。玩家变化只给该玩家处理；世界变化按在线玩家分别检查。':block||entity?`监听本${physical}、世界或明确选中的目标玩家。范围里 A 的数值改变，只给 A 检查；世界／${physical}改变则分别检查范围里的所有人。自动事件没有使用者，不借用上次互动者或观看者。`:'物品可监听自身、实际持有人和世界的数值变化。转交后只读取新持有人。独立地面流程只运行不依赖玩家的自身 / 世界分支；存入容器后暂停，取回不补发离身期间的变化。';
    const all=cPotionTrigger(n)?'原件、世界、原使用者及本份流程的原命中目标':global?'本玩家和世界':block||entity?`本${physical}、世界，以及范围内选中玩家`:'自身、实际持有人和世界，不包括命中目标或其他玩家';
    return `<h3>监听哪些数值</h3><p>${help}</p><p>同一次连锁中，同一入口对同一实际对象最多执行一次；多个匹配入口汇入同一效果卡只结算一次。绑定、解绑和状态到期会触发；相同值、仅续时和失败回滚不触发。外观重新判断不会重播吃／攻击事件。变化事件可挂延迟，等待仍属于原连锁，重启不会刷新已执行记录。页面只模拟当前画板的一次输入，不自动运行跨画板连锁。</p><label>监听方式<select data-c-watch-mode>${opts([['selected','仅所选数值改变时'],['all','任意数值改变时']],n.watchMode||'selected')}</select></label>${n.watchMode==='all'?`<p>监听${all}的任意数值。</p>`:`${(n.watches||[]).map((w,i)=>`<div class="rf-c-condition"><select data-c-watch="${i}" data-key="source">${cWatchSourceOptions(n,w.source)}</select><select data-c-watch="${i}" data-key="ref">${cRefOptions(w.source,w.ref)}</select><button data-c-remove-watch="${i}">移除此监听</button></div>`).join('')}<button data-c-action="add-watch">＋ 添加监听数值</button><p>任意一项改变就触发。空列表不触发，不会隐含监听全部。</p>`}`;
  }
  function cFunctionEditor(n){if(['model','texture'].includes(n.ability))return '';const targets=cBoard().edges.filter(e=>e.from===n.id).map(e=>cBoard().nodes.find(x=>x.id===e.to)).filter(n=>n?.type==='object'&&n.kind==='block');return `<label>子卡类型<select data-c-field="ability">${opts(cFunctionAbilityOptions(n),n.ability)}</select></label><p>这是对象的子卡，只能挂载在对象上；参数在这张子卡中设置。${RFGraph.worldOutput(n)?'输入接触发或检查分支，满足时修改世界；这是末端输出。':cIsPassive(n)?'属性组件随对象生效，不需要事件连线。':'出口可接触发、检查和效果。'}</p>${n.ability==='attitude'?'<p>根据当前玩家／世界／生物自身数值选中对象，再使用这张子卡的态度。追击只选当前敌对的生存玩家，放过会解除当前攻击目标；同一生物仍共用身体、移动和死亡。原版及其他模组的保护仍有效。不模拟具体寻路。</p>':''}${n.ability==='tick'?'<p>直接在本卡设置时间，不需要额外的 tick 触发卡。计时随游戏 tick 推进，不是现实钟表；每天按 24000 tick 计算。模拟中填写经过 tick，再执行一次。重新开始计时会清除次数记录。</p>':''}${n.ability.startsWith('world_')?'<p>世界事件是流程来源，可接检查和效果。时间 / 天气 / 游戏规则则接收触发线，发布、启用或挂载本身均不执行。多个输出从同一触发分支并联。维度加载只在实际加载时发生，重新发布不补发；天气事件观察主世界天气。</p>':''}${n.ability==='equipment'?'<p>装备属性在穿戴时生效，无需拉线。选择副手后可在本卡开启盾牌格挡，设置减伤比例与耐久消耗。格挡出口只在成功格挡时触发；普通出口仍处理穿上 / 卸下 / 穿戴期间事件。需要穿上、卸下或穿戴期间产生额外效果时，从出口连接对应触发卡，再接检查 / 效果。</p>':n.ability==='potion'?'<p>饮用时“目标”就是饮用者；喷溅 / 滞留时“目标”是这一轮实际命中的对象，“事件发起者”仍是原投掷者。每命中一人独立执行整条分支：命中三人、每次世界 -1，就共 -3。自身是这一份药剂，不是投掷者后来手上的物品。出口可接检查卡和自定义数值效果；增减要求已绑定。滞留按间隔重新检查范围内的人，投出后不因手中阶段改变而改用其他分支。原版云雾半径支持 0–32 格；饮用耗时 32 tick。原生状态与自定义数值状态已接通；已接通按原件、原使用者、每个命中目标分别保存的组合与延迟。周期只推进已命中过的目标；后续条件读取当前值。原药剂销毁后不再接受新步骤，已接受的延迟跳过自身输出；玩家／世界及仍存在的原目标按已接受流程结算。</p>':''}${n.ability==='place'?`<button data-c-action="append-block">在后面添加方块卡</button>${targets.length>1?`<label>此功能放置哪一支<select data-c-field="routeChoice">${opts(targets.map(x=>[x.id,x.name]),n.routeChoice)}</select></label>`:''}<p>${targets.length?'放置时由当前手持阶段选择此连接；放下后只运行该方块后面的变化。':'未连接方块卡，暂不可放置。物品保留，不执行放置成功效果。'}</p><p>各手持阶段分别挂载放置子卡，连接各自的方块卡。方块流程仍在同一画板。</p>`:''}`;}
  function cObjectBody(n){const skin=cPlayerSkinSummary(n);if(n.kind==='player')return cPlayerSkinPreview(n);if(skin)return `<div class="rf-c-object-look"><span aria-hidden="true">♟</span><strong>${skin}</strong></div>`;const imported=cAssetPreview(n);if(imported)return imported;const visual=n.props?.handSkin||n.props?.appearance||n.kind;return `<div class="rf-c-object-look"><span aria-hidden="true">${{item:'◆',block:'▣',entity:'◉',player:'♟',world:'◎'}[n.kind]}</span><strong>${esc(visual)}</strong></div>`;}
  function cRefreshSelection(){for(const el of root.querySelectorAll('[data-c-node]'))el.classList.toggle('selected',cSelected.has(el.dataset.cNode));cWires();cInspector();cSyncRuleControl();}
  function cBeginPointer(event,stage){
    if(event.button!==0&&event.button!==1)return;
    // Canvas gestures prevent the browser's normal focus change. Commit the old
    // inspector before selection/redraw removes it, while it still owns the edit.
    const input=document.activeElement;
    const subcard=event.target.closest('[data-c-condition-select],[data-c-trigger-select],[data-c-effect-select],[data-c-skin-select]');
    const owner=subcard?.closest('[data-c-node]')?.dataset.cNode;
    const selection=subcard&&[...subcard.attributes].filter(a=>a.name.startsWith('data-')).map(a=>'['+a.name+'="'+CSS.escape(a.value)+'"]').join('');
    if(input?.matches('input,textarea')&&input.closest('#rf-c-inspector,#rf-c-authoring')){
      input.blur();
      if(!input.validity.valid){event.preventDefault();input.focus();return;}
      stage=$('canvas-stage')||stage;
    }
    cHideMenu();
    // Middle button always pans, even over a card, a control or a port.
    if(event.button===1){event.preventDefault();stage.focus({preventScroll:true});cDrag={type:'pan',x:event.clientX,y:event.clientY,camera:{...cBoard().camera},moved:false};stage.setPointerCapture(event.pointerId);return;}
    if(subcard&&!subcard.isConnected&&owner&&selection){event.preventDefault();root.querySelector('[data-c-node="'+CSS.escape(owner)+'"] '+selection)?.click();return;}
    const card=event.target.closest('[data-c-node]');
    if(!card&&(event.ctrlKey||event.metaKey)){event.preventDefault();stage.focus({preventScroll:true});const rect=stage.getBoundingClientRect();cDrag={type:'box',x:event.clientX,y:event.clientY,stageX:rect.left,stageY:rect.top,initial:new Set(event.shiftKey?cSelected:[]),moved:false};cSelectedEdge=null;stage.setPointerCapture(event.pointerId);return;}
    if(event.target.closest('[data-c-edge]'))return;if(cStartWire(event,stage))return;
    if(event.target.closest('input,select,textarea,[data-c-collapse]'))return;
    if(event.target.closest('button')&&!event.target.closest('[data-c-select]'))return;
    event.preventDefault();
    // Pointer capture suppresses native focus, including focus entering our iframe.
    // Keyboard commands must follow the selected canvas instead of an old input.
    stage.focus({preventScroll:true});
    cSelectedSubcard=null;if(card)cRememberSubcard(card.querySelector('[data-c-select]')||card);
    if(card){cSkinEditing=null;cTriggerEditing=null;cConditionEditing=null;cSelectedEdge=null;const id=card.dataset.cNode;if(event.shiftKey||event.ctrlKey||event.metaKey){if(cSelected.has(id))cSelected.delete(id);else cSelected.add(id);}else if(!cSelected.has(id))cSelected=new Set([id]);cDrag={type:'nodes',x:event.clientX,y:event.clientY,before:clone(model),positions:cBoard().nodes.filter(n=>cSelected.has(n.id)&&!cSelected.has(n.parentId||n.effectHostId)).map(n=>({id:n.id,...cNodeWorldPosition(n)})),moved:false};cRefreshSelection();}
    else {cSelectedEdge=null;if(!event.shiftKey)cSelected.clear();cDrag={type:'pan',x:event.clientX,y:event.clientY,camera:{...cBoard().camera},moved:false};cRefreshSelection();}stage.setPointerCapture(event.pointerId);
  }
  function cBoxMove(event){const d=cDrag;if(d?.type!=='box')return false;const x=Math.min(d.x,event.clientX),y=Math.min(d.y,event.clientY),right=Math.max(d.x,event.clientX),bottom=Math.max(d.y,event.clientY);let el=$('c-marquee');if(!el){el=document.createElement('div');el.id='rf-c-marquee';$('canvas-stage').append(el);}Object.assign(el.style,{left:x-d.stageX+'px',top:y-d.stageY+'px',width:right-x+'px',height:bottom-y+'px'});cSelected=new Set(d.initial);for(const card of root.querySelectorAll('[data-c-node]')){if(cBoard().nodes.find(n=>n.id===card.dataset.cNode)?.parentId||cBoard().nodes.find(n=>n.id===card.dataset.cNode)?.effectHostId)continue;const r=card.getBoundingClientRect();if(r.left<right&&r.right>x&&r.top<bottom&&r.bottom>y)cSelected.add(card.dataset.cNode);}cRefreshSelection();return true;}
  root.addEventListener('auxclick',event=>{if(event.button===1&&event.target.closest('#rf-canvas-stage'))event.preventDefault();});
  root.addEventListener('click',event=>{
    const fold=event.target.closest('[data-c-collapse]');if(fold){event.stopImmediatePropagation();cCommit(()=>{const n=cBoard().nodes.find(n=>n.id===fold.dataset.cCollapse);n.collapsed=!n.collapsed;});}
  },true);
  const oldAcceptTrigger=cRead.acceptTrigger;
  cRead.acceptTrigger=n=>oldAcceptTrigger(n)&&(n.event!=='change'||cWatchSources(n).includes(cBoard().changedSource)&&(n.watchMode==='all'||(n.watches||[]).some(w=>w.source===cBoard().changedSource&&w.ref===cBoard().changedRef)));
  cRead.acceptFunction=(n,event)=>cAcceptComponent(n,event);
  cRead.isRoot=n=>cBoard().placedRootId?n.id===cBoard().placedRootId:n.entry!==false&&!n.phaseStart&&!cBoard().edges.some(e=>e.to===n.id);
  function cAuthorChange(el){const n=cCurrent(),b=cBoard();if(el.id==='rf-c-changed'){const parts=el.value.split('|');b.changedSource=parts[0];b.changedRef=parts[1];cDraw();cPreview();persist();return true;}
    if(el.hasAttribute('data-c-watch-mode')){cCommit(()=>{n.watchMode=el.value;n.watches??=[];});return true;}
    if(el.hasAttribute('data-c-watch')){const w=n.watches[Number(el.dataset.cWatch)],key=el.dataset.key;if(key==='source'&&!cRefs(el.value).length){announce('这个来源还没有可监听数值');return true;}cCommit(()=>{w[key]=el.value;if(key==='source')w.ref=cRefs(w.source)[0].id;});return true;}
    return false;
  }
  function cAuthorClick(button,act){const n=cCurrent(),b=cBoard();if(button.hasAttribute('data-c-remove-watch')){cCommit(()=>n.watches.splice(Number(button.dataset.cRemoveWatch),1));return true;}
    if(act==='add-watch'){const kinds=cTriggerOwnerKinds(n),selfKind=kinds.size===1?[...kinds][0]:null,sources=cWatchSources(n);const refs=s=>cRefs(s).filter(v=>s!=='self'||!selfKind||v.domain===selfKind),source=sources.find(s=>refs(s).length),ref=source&&refs(source)[0];if(ref)cCommit(()=>{n.watches??=[];n.watches.push({source,ref:ref.id});});else announce('先在数值库创建可监听数值，或选择任意数值监听');return true;}
    if(act==='append-block'){cCommit(()=>{const position=cNodeWorldPosition(n);const target=cNode('object',position.x+310,position.y);target.name='放置后的方块';target.kind='block';target.props=cVisualProps('block');target.slots=[];target.entry=false;target.phaseStart=true;target.groupId=target.id;target.values={};b.nodes.push(target);cConnect(b,n,target);n.routeChoice??=target.id;});return true;}
    if(act==='return-held'){cCommit(()=>{delete b.placedRootId;b.event='change';});return true;}
    return false;
  }
  function cChangedOptions(){const refs=new Map();for(const n of cBoard().nodes.filter(n=>n.type==='trigger'&&(n.events||[n.event]).includes('change')))for(const w of n.watches||[])refs.set(w.source+'|'+w.ref,[w.source+'|'+w.ref,cSources[w.source]+' · '+variableLabel(w.ref)]);for(const v of model.variables){const source=RFProject.source(v.domain,'target');refs.set(source+'|'+v.id,[source+'|'+v.id,cSources[source]+' · '+variableLabel(v.id)]);}return [['','未指定改变数值'],...refs.values()];}
