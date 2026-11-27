  let cTriggerEditing=null,cTriggerTransitions=null,cPhysicalExecutions=null;
  document.addEventListener('click',event=>{if(!event.target.closest('[data-c-trigger-parent]'))return;event.stopImmediatePropagation();cTriggerEditing=null;cDraw();cInspector();},true);
  function cTriggerOwners(n){const b=cBoard(),map=new Map(b.nodes.map(x=>[x.id,x])),seen=new Set(),owners=new Map(),pending=[n.id];while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);for(const e of b.edges.filter(e=>e.to===id)){const p=map.get(e.from);if(p?.type==='object')owners.set(p.id,p);else if(p)pending.push(p.id);}}return [...owners.values()];}
  function cTriggerEventLabel(n,event){const owners=cTriggerOwners(n),kinds=new Set(owners.map(o=>o.kind));if(kinds.size!==1)return cEvents[event]||event;const kind=[...kinds][0];const labels={player:{eat:'玩家吃完任意食物',use:'玩家完成使用物品',attack:'玩家攻击命中',pickup:'玩家拾取物品',drop:'玩家丢出物品',place:'玩家放置方块',break:'玩家挖掘完成'},world:{eat:'世界中玩家吃完任意食物'},item:{eat:'这件物品被吃完',use:'这件物品使用完成',use_air:'拿这件物品空中右键',attack:'用这件物品攻击命中',drop:'这件物品被丢出',pickup:'这件物品被拾取',place:'这件物品放置完成'},block:{interact:'玩家右键这个方块',break:'这个方块被挖掘'},entity:{interact:'玩家与这只生物互动',attack:'这只生物攻击命中',hurt:'这只生物受到伤害',die:'这只生物死亡'}};return labels[kind]?.[event]||({player:'玩家 · ',world:'世界 · ',item:'本物品 · ',block:'本方块 · ',entity:'本生物 · '}[kind]||'')+(cEvents[event]||event);}
  function cTriggerOwnerHelp(n){const owners=cTriggerOwners(n),kinds=new Set(owners.map(o=>o.kind));if(!owners.length)return '<p class="rf-c-error">请先连接对象卡，才能确定检测谁的行为。</p>';if(kinds.size!==1)return '<p class="rf-c-error">此触发卡连接了不同类型的对象。请分别使用触发卡，再连接到共用效果。</p>';const kind=owners[0].kind;return `<div class="rf-c-event-context">检测对象：${owners.map(o=>esc(o.name||domains[o.kind])).join(' / ')}（${domains[kind]}）</div><p>${kind==='player'?'检测这个实际玩家的行为，吃完任意食物都可触发；不需要再建立物品卡。':kind==='item'?'只检测由本内容生成、且当前阶段生效的那件物品；外观 ID 相同的原版物品不属于它。选择“吃完”只监听事件，仍需挂载食用能力。':kind==='world'?'检测世界内实际发生的事件；玩家动作归属于真正执行动作的人。':'只检测当前这个实际对象的事件。'}效果给谁仍在效果卡中选择。</p>`;}
  function cTriggerOwnerKinds(n){const b=cBoard(),nodes=new Map(b.nodes.map(x=>[x.id,x])),seen=new Set(),kinds=new Set(),pending=[n.id];while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);for(const e of b.edges.filter(e=>e.to===id)){const parent=nodes.get(e.from);if(parent?.type==='object')kinds.add(parent.kind);else if(parent)pending.push(parent.id);}}return kinds;}
  function cBlockTrigger(n){const kinds=cTriggerOwnerKinds(n);return kinds.size===1&&kinds.has('block');}
  function cEntityTrigger(n){const kinds=cTriggerOwnerKinds(n);return kinds.size===1&&kinds.has('entity');}
  function cPhysicalTrigger(n){return cBlockTrigger(n)||cEntityTrigger(n);}
  function cSpatialCombination(n){return !!n.events?.some(e=>['enter_range','leave_range'].includes(e));}
  function cPhysicalClockCombination(n){return !!n.events&&(n.events.includes('tick')||n.events.includes('change')||cSpatialCombination(n))&&(n.eventMode||'any')!=='any'&&cPhysicalTrigger(n);}
  // Participant owns event progress; actor is an effect role; target is the selected recipient.
  // An entity attack has a real hit participant but never invents a player actor.
  function cPhysicalIdentity(n,event){
    const entity=cEntityTrigger(n),p=entity?cEntityPlayers(n):cBlockPlayers(n),actualEvent=event==='tick'&&['enter_range','leave_range'].includes(n.event)?n.event:event;
    const actor=(entity?['interact','hurt','die']:['interact','break']).includes(actualEvent)?model.actor:null;
    const target=p.mode==='none'?null:p.mode==='user'?model.actor:cTargetPlayer();
    const ranges=n._sequenceSteps?n._sequenceSteps.map(s=>s.range?.region):[n.mounts?.range?.region],targetCross=cSpatialCombination(n)&&ranges.some(r=>r?.subject==='target'||r?.shape==='sphere'&&r.origin==='target'),action=n.events?.some(e=>!['tick','enter_range','leave_range','change'].includes(e));
    const neutral=['tick','enter_range','leave_range','change'].includes(actualEvent)&&cPhysicalClockCombination(n);
    const participant=neutral?(targetCross&&actualEvent!=='tick'||targetCross&&!action?target:action?(entity&&p.mode==='target'?target:model.actor):null):entity&&actualEvent==='attack'?(p.mode==='target'?target:model.actor):actor;
    return {triggerId:n.id,actualEvent,participant,actor,target};
  }
  function cPhysicalIdentityKey(n,event){const identity=cPhysicalIdentity(n,event);return JSON.stringify([identity.participant,identity.target]);}
  function cPhysicalInputToken(n,event){return event+':'+(cBlockTrigger(n)||event==='interact'?'tick:'+(cBoard().timerElapsed??0):'input:'+(cBoard().simulationSerial??0));}
  function cPhysicalSampleDuplicate(n,event,previous){return cPhysicalTrigger(n)&&['interact','break','hurt','die','attack'].includes(event)&&previous?.sampledEvents?.[event]===cPhysicalInputToken(n,event);}
  function cPhysicalSample(n,event,next,previous){if(cPhysicalTrigger(n)&&['interact','break','hurt','die','attack'].includes(event))next.sampledEvents={...previous?.sampledEvents,[event]:cPhysicalInputToken(n,event)};}
  function cPhysicalRecord(n,event,owner,state=null){if(!cPhysicalExecutions||!cPhysicalTrigger(n))return;const identity=state||cPhysicalIdentity(n,event);cPhysicalExecutions.set(JSON.stringify([n.id,owner,identity.participant,identity.target]),{triggerId:n.id,owner,actualEvent:identity.actualEvent,participant:identity.participant,actor:identity.actor,target:identity.target});}
  function cPhysicalOutputKey(b,result,effect,executions){
    if(!executions?.length)return null;
    const active=new Set(result.active||[]),nodes=new Map(b.nodes.map(n=>[n.id,n])),identities=new Set();
    for(const source of executions||[]){const seen=new Set(),pending=[source.triggerId];while(pending.length){const id=pending.pop();if(seen.has(id)||!active.has(id))continue;seen.add(id);if(id===effect.id){
      if(effect.target==='actor'&&source.actor==null)throw Error('此事件没有玩家发起者，不能把模拟下拉框中的玩家当作效果接收者；请选择有效的目标玩家、本对象或世界');
      if(effect.target==='target'&&source.target==null)throw Error('此事件没有选中目标玩家，请先配置玩家选择；未借用模拟目标执行效果');
      identities.add(JSON.stringify([source.participant,source.target,source.actualEvent]));break;
    }const n=nodes.get(id);if(!n||n.type==='effect')continue;const port=['check','range'].includes(n.type)?result.checks?.[id]===true?'yes':result.checks?.[id]===false?'no':null:'next';for(const edge of b.edges)if(edge.from===id&&edge.port===port)pending.push(edge.to);}}
    if(identities.size>1)throw Error('当前物理对象预览含不同参与者 / 接收者的共用输出，请分别选择原参与者和目标后推进；未合并实际效果');
    return identities.size?'physical:'+ [...identities][0]:null;
  }
  function cPhysicalLegacyWaitWarning(b=cBoard()){
    const ids=b.nodes.filter(n=>n.type==='trigger'&&cPhysicalTrigger(n)).map(n=>n.id);
    return Object.entries(b.triggerRuntime||{}).some(([key,state])=>(state.due!==undefined||state.delay?.due!==undefined)&&(!Object.hasOwn(state,'participant')||!state.actualEvent)&&ids.some(id=>state.triggerId===id||key.startsWith(id+':')||key.startsWith('combination:'+id+':')||key.startsWith('object:'+id+':')))?'旧预览等待缺少来源，请重新计时 / 重置模拟后重试；未猜测参与者，也未删除原草稿或等待记录。':'';
  }
  function cEntityPlayers(n){const event=n.event||n.ability;return RFGraph.functionOutletContext(cBoard(),n)?.source.players||n.players||{mode:n.events?.includes('tick')?'none':['interact','hurt','die'].includes(event)?'user':event==='attack'?'target':'none'};}
  function cEntityAudienceAccepted(n,event,resume=null){if(resume)return true;const p=cEntityPlayers(n),clock=['tick','enter_range','leave_range','change'].includes(event)&&cPhysicalClockCombination(n);if(p.mode==='user'&&(!['interact','hurt','die'].includes(event)&&!clock||cTargetPlayer()!==model.actor))return false;if(p.mode==='target'&&event!=='attack'&&!clock)return false;return p.mode!=='range'||['enter_range','leave_range'].includes(event)||['enter_range','leave_range'].includes(n.event)||RFGraph.inRegion(p.region,cRead)===true;}
  function cEntityCombinationSupported(n){const p=cEntityPlayers(n),events=n.events;if(!events)return true;if(events.some(e=>!['interact','hurt','die','attack','tick','enter_range','leave_range','change'].includes(e)))return false;if(events.includes('tick')&&!RFGraph.periodicCombinationContext(cBoard(),n))return false;if(p.mode==='user'&&events.includes('attack')||p.mode==='target'&&events.some(e=>e!=='attack'&&!(['tick','enter_range','leave_range','change'].includes(e)&&cPhysicalClockCombination(n))))return false;return true;}
  function cPotionTrigger(n){return !cGlobalCombination(n)&&RFGraph.potionFlow(cBoard(),n);}
  function cPotionPreviewTarget(n,event=cBoard().event||n.event){if(!cPotionTrigger(n))return undefined;if(event==='potion_drink')return model.actor;if(['potion_hit','potion_pulse'].includes(event))return cTargetPlayer();if(['tick','enter_range','leave_range','change'].includes(event)&&Object.values(cBoard().triggerRuntime||{}).some(s=>s.potionLane&&s.actor===model.actor&&s.target===cTargetPlayer()))return cTargetPlayer();return undefined;}
  function cPotionPrevious(n,key,owner,event){const direct=cTriggerTransitions?.get(key)||cBoard().triggerRuntime?.[key];if(direct||!cPotionTrigger(n)||!event.startsWith('potion_'))return direct;return cBoard().triggerRuntime?.['combination:'+n.id+':'+owner+':'+JSON.stringify([model.actor,null])];}
  function cCombinationParticipant(n,event=cBoard().event||n.event){if((n.events||[n.event]).some(e=>['key_press','key_release','jump','sneak_start','sneak_end','sprint_start','sprint_end'].includes(e)))return model.actor;if(cBoard().form==='ground')return 'item';if(cPotionTrigger(n))return JSON.stringify([model.actor,cPotionPreviewTarget(n,event)??null]);if(cPhysicalTrigger(n))return cPhysicalIdentityKey(n,event);if(n._sequenceSteps?.some(s=>s.budget)||n.events?.includes('change')&&(n.eventMode||'any')!=='any')return model.actor;if(cItemPeriodicCombination(n))return 'item';return cGlobalCombination(n)?model.actor:'item';}
  function cEntityPlayersInspector(n){
    const p=cEntityPlayers(n),r=p.region,field=(label,key)=>`<label>${label}<input type="number" step="any" data-c-block-region="${key}" value="${r?.[key]??''}"></label>`;
    const range=p.mode==='range'&&r?`<label>范围类型<select data-c-block-region="shape">${opts(r.shape==='boxes'?[['boxes','多区域 · 两点长方体组合']]:[['sphere','球形距离'],['box','两点长方体'],['dimension','所选维度内在线玩家']],r.shape)}</select></label><label>维度 ID<input data-c-block-region="dimension" value="${esc(r.dimension)}"></label>${r.shape==='sphere'?`<label>距离中心<select data-c-block-region="origin">${opts([['self','这个生物'],['fixed','固定坐标']],r.origin)}</select></label>${r.origin==='fixed'?`<div class="rf-region-point"><strong>中心点</strong><div class="rf-region-xyz">${['X','Y','Z'].map(a=>field(a,'center'+a)).join('')}</div></div>`:''}${field('半径（格）','radius')}`:['box','boxes'].includes(r.shape)?cBoxRegionEditor(r,'players'):''}`:'';
    return `<h3>这次处理哪些玩家</h3><label>玩家选择<select data-c-block-players>${opts([['user','本次互动 / 伤害它的玩家'],['target','它本次攻击命中的玩家'],['range','范围内所有玩家'],['none','不选择玩家 · 仅生物与世界']],p.mode)}</select></label>${range}<p>“本对象”始终是这只真实生物。“事件发起者”只指与它互动、伤害或击杀它的玩家；它主动攻击时没有玩家发起者。“目标玩家”由上方选择，攻击命中时可直接选择被它打中的人。单独定时与数值改变没有使用者；动作＋周期累计组合可按参与玩家选择接收者，但周期不制造玩家发起者。</p><p>范围内逐人检查与输出，世界／自身数值也按实际命中人数执行。没有击杀玩家的死亡，不会临时找附近玩家；需要环境死亡也生效的流程请选择仅生物与世界或明确范围。死亡自身输出跳过，玩家与世界输出保留。已接普通右键互动、实际伤害、实际死亡、定时、数值改变和任意事件组合；全部无序／明确顺序的累计组合按实际参与玩家保存。可在事件或组合完成后延迟：锁定原发起者、原选中玩家及这只真实生物，等待时不收集下一轮；卸载则等它加载，确认死亡或删除则跳过自身输出，仍执行玩家／世界输出。同款生物不会顶替。持续检查可续加本生物／所选玩家状态及世界临时数值状态，条件失效只停止续期。进入／离开范围已接入，可在跨越后延迟；初次加载不补发跨越，离开以跨越前的人选为准。动作累计组合可输出给范围玩家，各实际参与者 × 接收者分别记录；没有玩家参与的环境伤害不凑个人步骤。数值变化可加入组合及连续步骤，并延续同一条防循环连锁；每张卡只收集自己监听的数值。页面预览只模拟当前选中的目标，切回原发起者／原目标后才能推进其等待，不代表多人实际结算。</p>`;
  }
  function cBlockUserEvent(n){return (n.events||[n.event]).every(e=>['interact','break'].includes(e));}
  function cBlockPlayers(n){return RFGraph.functionOutletContext(cBoard(),n)?.source.players||n.players||{mode:cBlockUserEvent(n)?'user':'none'};}
  function cBlockPreviewUsesUser(){const b=cBoard(),events=b.nodes.filter(n=>['trigger','function'].includes(n.type)&&((n.events||[n.event||n.ability]).includes(b.event)||b.event==='tick'&&Object.values(b.triggerRuntime||{}).some(state=>state.triggerId===n.id&&state.actor===model.actor&&(state.due!==undefined||state.delay?.due!==undefined)))&&cPhysicalTrigger(n)),players=n=>cEntityTrigger(n)?cEntityPlayers(n):cBlockPlayers(n);return events.length>0&&events.some(n=>players(n).mode==='user')&&events.every(n=>players(n).mode!=='range');}
  function cTriggerRuntimeKey(n,event=cBoard().event||n.event,owner=''){if(n.itemArea)return 'item-area:'+n.id+':'+cTargetPlayer();if(cPotionTrigger(n))return n.id+':potion:'+JSON.stringify([model.actor,cPotionPreviewTarget(n,event)??null]);return cPhysicalTrigger(n)?'object:'+n.id+':'+owner+':'+cPhysicalIdentityKey(n,event):n.id+':'+(cBoard().form==='ground'?'ground':cBoard().scope==='world'&&cScriptClock(n)?'world':model.actor);}
  function cTriggerPreviewActor(n,event=cBoard().event||n.event){if(n.itemArea)return null;return cBoard().form==='ground'?null:cPhysicalTrigger(n)?cPhysicalIdentity(n,event).actor:model.actor;}
  function cSpatialAudience(n){if(n.itemArea)return RFItemArea.preview(n.itemArea,cRead);const p=cEntityTrigger(n)?cEntityPlayers(n):cBlockTrigger(n)?cBlockPlayers(n):null;return !p||p.mode==='none'||p.mode==='range'&&RFGraph.inRegion(p.region,cRead)===true;}
  function cTriggerPreviewTarget(n){if(n.itemArea)return cTargetPlayer();if(cPotionTrigger(n))return cPotionPreviewTarget(n);const p=cEntityTrigger(n)?cEntityPlayers(n):cBlockTrigger(n)?cBlockPlayers(n):null;return !p?undefined:p.mode==='none'?null:p.mode==='user'?model.actor:cTargetPlayer();}
  function cTriggerPreviewMatches(n,state){if(cPhysicalTrigger(n)){if(!Object.hasOwn(state,'participant')||!state.actualEvent)return false;const identity=cPhysicalIdentity(n,state.actualEvent);return state.participant===identity.participant&&state.actor===identity.actor&&state.target===identity.target;}return (state.actor===undefined||state.actor===cTriggerPreviewActor(n))&&(state.target===undefined||state.target===cTriggerPreviewTarget(n));}
  function cBlockPlayersInspector(n){
    const origin=RFGraph.functionOutletContext(cBoard(),n)?.source;
    if(origin&&cPhysicalTrigger(n))return `<h3>这次处理哪些玩家</h3><p>沿用来源功能“${esc(origin.name||origin.ability)}”的人选，请在该功能卡上设置。下游检查、范围和效果使用同一批明确选中的玩家。</p>${n.players?'<button data-c-use-source-audience>移除本卡重复的人选，改用来源功能</button>':''}`;
    if(cEntityTrigger(n))return cEntityPlayersInspector(n);
    if(!cBlockTrigger(n))return cItemAreaInspector(n);
    const p=cBlockPlayers(n),r=p.region,field=(label,key)=>`<label>${label}<input type="number" step="any" data-c-block-region="${key}" value="${r?.[key]??''}"></label>`;
    const range=p.mode==='range'&&r?`<label>范围类型<select data-c-block-region="shape">${opts(r.shape==='boxes'?[['boxes','多区域 · 两点长方体组合']]:[['sphere','球形距离'],['box','两点长方体'],['dimension','所选维度内在线玩家']],r.shape)}</select></label><label>维度 ID<input data-c-block-region="dimension" value="${esc(r.dimension)}"></label>${r.shape==='sphere'?`<label>距离中心<select data-c-block-region="origin">${opts([['self','这个方块'],['fixed','固定坐标']],r.origin)}</select></label>${r.origin==='fixed'?`<div class="rf-region-point"><strong>中心点</strong><div class="rf-region-xyz">${['X','Y','Z'].map(a=>field(a,'center'+a)).join('')}</div></div>`:''}${field('半径（格）','radius')}`:['box','boxes'].includes(r.shape)?cBoxRegionEditor(r,'players'):''}`:'';
    return `<h3>这次处理哪些玩家</h3><label>玩家选择<select data-c-block-players>${opts([['user','本次实际使用者'],['range','范围内所有玩家'],['none','不选择玩家 · 仅方块与世界']],p.mode)}</select></label><p>事件决定什么时候执行，玩家选择决定给谁处理。范围内每个人独立检查、执行一次；同一分支中的世界／方块输出也按实际命中人数执行。“目标玩家”指这里选中的人；“事件发起者”只指实际互动／挖掘的人。单独自动变化和定时没有使用者；动作＋周期累计组合中的“使用者”指本份进度的参与玩家，不作为周期发起者。</p>${range}${!cBlockUserEvent(n)&&!cPhysicalClockCombination(n)&&p.mode==='user'?'<p role="alert">自动事件没有使用者，请改为范围玩家或仅方块与世界。</p>':''}<p>方块现已接入：右键互动、真正挖掘完成、数值改变、进入／离开范围及持续状态；离开以跨越前的人选为准，初次加载不补发跨越；定时子卡支持 tick／秒／游戏日、一次／重复／每日时刻／每日时段，以及次数限制，以及自定义数值／临时状态／玩家药水状态。互动／挖除可组合；累计组合可选择使用者、范围或仅本对象／世界；始终按真实使用者分别保存进度，范围接收者也各自记录。实际互动／挖除以及组合完成后可延迟：锁定原使用者和原选中玩家，不重新选附近的人；原方块消失或被同款替换后跳过原方块自身输出，玩家／世界输出继续。范围子卡可选择等待期间离开即取消；玩家选择范围只决定最初选谁。挖掘被保护取消时不执行；已挖掉的方块自身输出跳过，玩家／世界输出保留。页面范围预览只检查当前模拟目标，单独使用者流程自动选择发起者；游戏中会遍历范围内所有在线玩家。</p>`;
  }
  document.addEventListener('change',event=>{const el=event.target;if(model.view!=='canvas'||!el.hasAttribute('data-c-block-players')&&!el.hasAttribute('data-c-block-region'))return;event.stopImmediatePropagation();const n=cCurrent();if(!(n?.type==='trigger'||n?.type==='function')||!cBlockTrigger(n)&&!cEntityTrigger(n))return;
    const next=structuredClone(cEntityTrigger(n)?cEntityPlayers(n):cBlockPlayers(n));if(el.hasAttribute('data-c-block-players')){next.mode=el.value;if(next.mode==='range')next.region??={...cRangeDefaults(),subject:'target',shape:'sphere',origin:'self',radius:null};else delete next.region;}
    else {const value=el.type==='number'?(el.value.trim()===''?null:numberFrom(el)):el.value.trim();if(value===null&&el.value.trim()!=='')return;next.region={...next.region,[el.dataset.cBlockRegion]:value};if(next.region.origin==='fixed'&&next.region.dimension==='*')next.region.dimension='';el.setCustomValidity('');}
    cCommit(()=>{if(next.region)cRegionDraft(next.region);n.players=next;});cUseCurrentRangeDimension(n,'players');
  },true);
  function cGroundAutomaticAllowed(trigger){
    const b=cBoard();if(b.form!=='ground')return true;
    if(b.inheritBoardId||!(trigger.events||[trigger.event]).every(e=>['tick','enter_range','leave_range','change','sustain'].includes(e)))return false;
    if(['change','sustain'].includes(trigger.event)&&trigger.mounts?.timer?.enabled&&trigger.mounts.timer.mode!=='window'&&!(trigger.event==='change'&&trigger.mounts.timer.mode==='delay'))return false;
    if((trigger.events||[trigger.event]).includes('change')&&(trigger.watchMode==='all'?b.event==='change'&&['actor','observer','target'].includes(b.changedSource):(trigger.watches||[]).some(w=>['actor','observer','target'].includes(w.source))))return false;
    const player=s=>['actor','observer','target'].includes(s),playerRange=r=>r&&(player(r.subject)||r.shape==='sphere'&&player(r.origin)),depends=n=>(n.conditions||[]).some(c=>player(c.source)||c.right!=='number'&&player(c.rightSource))||playerRange(n.region)||n.mounts?.range?.enabled&&playerRange(n.mounts.range.region)||n.type==='effect'&&player(n.target);
    const nodes=new Map(b.nodes.map(n=>[n.id,n])),visual=new Set(),pending=b.nodes.filter(n=>n.type==='object'&&!b.edges.some(e=>e.to===n.id)).map(n=>n.id);
    while(pending.length){const id=pending.pop();if(visual.has(id))continue;visual.add(id);for(const e of b.edges.filter(e=>e.from===id))if(['object','check'].includes(nodes.get(e.to)?.type))pending.push(e.to);}
    // Only guards that actually reach another visual object control server-side selection.
    const visualGuards=new Set(b.nodes.filter(n=>n.type==='object').map(n=>n.id));let changed=true;
    while(changed){changed=false;for(const e of b.edges)if(visual.has(e.from)&&visualGuards.has(e.to)&&!visualGuards.has(e.from)){visualGuards.add(e.from);changed=true;}}
    if([...visualGuards].some(id=>depends(nodes.get(id))))return false;
    const branch=new Set([trigger.id]),scan=[trigger.id];while(scan.length){const id=scan.pop();for(const e of b.edges.filter(e=>e.from===id))if(!branch.has(e.to)){branch.add(e.to);scan.push(e.to);}}
    const prefix=[trigger.id];while(prefix.length){const id=prefix.pop();for(const e of b.edges.filter(e=>e.to===id))if(!branch.has(e.from)){branch.add(e.from);if(nodes.get(e.from)?.type!=='object')prefix.push(e.from);}}
    return ![...branch].some(id=>depends(nodes.get(id)));
  }
  function cGlobalCombination(n){return RFGraph.globalCombination(RFGraph.componentFor(cBoard(),n));}
  function cScriptClock(n,b=cBoard()){b=RFGraph.componentFor(b,n);return !n.events&&['tick','day'].includes(n.event)&&RFGraph.globalCombination(b)&&b.nodes.some(x=>x.type==='script');}
  function cItemPeriodicCombination(n){return !!n?.events?.includes('tick')&&['item','ground'].includes(RFGraph.periodicCombinationContext(cBoard(),n));}
  function cPeriodicWindowAllowed(n,b=cBoard()){return !!n.events?.includes('tick')&&['global','item','block','entity','ground'].includes(RFGraph.periodicCombinationContext(b,n));}
  function cGlobalSinglePeriodic(n,b=cBoard()){b=RFGraph.componentFor(b,n);return !n.events&&n.event==='tick'&&!RFGraph.functionOutletContext(b,n)&&(!!n.mounts?.window?.enabled||b.nodes.filter(x=>x.type==='trigger').length>1)&&b.form!=='ground'&&RFGraph.globalCombination(b);}
  function cObjectSinglePeriodicDelay(n,b=cBoard()){return !n.events&&n.event==='tick'&&(['item','block','entity','ground'].includes(RFGraph.directPeriodicContext(b,n))||RFGraph.functionOutletContext(b,n)?.source.ability==='tick');}
  function cObjectSinglePeriodic(n,b=cBoard()){return cObjectSinglePeriodicDelay(n,b)&&(!!n.mounts?.window?.enabled||n.mounts?.timer?.enabled&&n.mounts.timer.mode==='delay');}
  function cObjectActionInterval(n,b=cBoard()){
    if(n.events||!n.mounts?.timer?.enabled||n.mounts.timer.mode!=='interval'||b.nodes.some(x=>x.type==='script'))return false;
    const kind=RFGraph.directPeriodicContext(b,n)||RFGraph.functionOutletContext(b,n)?.kind||((RFGraph.sequencePlans(b).paths.get(n.id)?.length||0)>1?[...cTriggerOwnerKinds(n)][0]:null),events=kind==='block'?['interact','break']:kind==='entity'?['interact','attack','hurt','die']:kind==='item'?['eat','attack','hurt','use','use_air','sneak_use','attack_air','sneak_attack_air','drop','pickup','equip','unequip','interact','place','break','block_hit','potion_drink','potion_hit','potion_pulse']:[];
    return events.includes(n.event);
  }
  function cReactiveWindowAllowed(n,b=cBoard()){
    if(!n.mounts?.window?.enabled)return false;
    if(RFGraph.playerDisplayApplies(b)&&RFGraph.playerDisplayMode(b,n)==='realtime')return ['change','sustain'].includes(n.event);
    const context=RFGraph.directPeriodicContext(b,n);
    return (n.events||[n.event]).includes('change')&&['global','item','block','entity','ground'].includes(context)
      ||!n.events&&n.event==='sustain'&&['global','item','ground','block','entity'].includes(context);
  }
  function cValidateTriggerMounts(n,b=cBoard()){
    b=RFGraph.componentFor(b,n);
    const sequenceError=RFGraph.sequencePlans(b).errors.find(e=>e.a===n.id||e.b===n.id);if(sequenceError)throw Error(sequenceError.message);
    const outlet=RFGraph.functionOutletContext(b,n);if(outlet){const error=RFGraph.functionOutletError(b,n);if(error)throw Error(error);if(['block','entity'].includes(outlet.kind)&&n.players)throw Error('玩家选择请配置在来源功能子卡上，不在下游重复配置');}
    if(RFGraph.playerDisplayApplies(b)&&RFGraph.playerDisplayMode(b,n)==='realtime'){const error=RFGraph.playerDisplayError({...b,nodes:b.nodes.map(x=>x.id===n.id?n:x)});if(error)throw Error(error);return;}
    RFTriggerMounts.validateEvent(n.event,n.mounts,{spatialCombination:cSpatialCombination(n),periodicCombination:cPeriodicWindowAllowed(n,b),globalSinglePeriodic:cGlobalSinglePeriodic(n,b),objectSinglePeriodic:cObjectSinglePeriodic(n,b),reactiveWindow:cReactiveWindowAllowed(n,b)});
    if(cGlobalSinglePeriodic(n,b)&&(!Number.isSafeInteger(n.ticks??20)||(n.ticks??20)<1||(n.ticks??20)>2147483647))throw Error('Tick 间隔必须是 1–2147483647 的整数');
    if(cObjectSinglePeriodic(n,b)&&outlet?.source.ability!=='tick'&&(!n.mounts?.timer?.enabled||n.mounts.timer.mode==='delay')&&(!Number.isSafeInteger(n.ticks??20)||(n.ticks??20)<1))throw Error('本对象间隔需要可精确表示的正整数 tick');
    const timer=n.mounts?.timer;if(timer?.enabled&&!RFGraph.globalCombination(b)){
      if(timer.mode==='interval'&&n.event!=='tick'&&!cObjectActionInterval(n,b))throw Error('非 tick 间隔门控需要物品／方块／生物的独立真实动作入口；不支持自动事件、组合或代码');
      if(timer.mode==='delay'&&n.event==='tick'&&!n.events&&!cObjectSinglePeriodicDelay(n,b))throw Error('单周期延迟需要对象直接入口，或唯一的定时功能来源');
    }
  }
  function cToggleBoardEnabled(){const b=cBoard();b.enabled=b.enabled===false;if(cGlobalCombination())delete b.triggerRuntime;}
  function cSingleEventChoices(n){
    const b=cBoard(),automatic=['tick','change','sustain','enter_range','leave_range'];let keys;
    if(b.form==='ground')keys=automatic;
    
    else if(cBlockTrigger(n))keys=['interact','break',...automatic];
    else if(cEntityTrigger(n))keys=['interact','attack','hurt','die',...automatic];
    else if([...cTriggerOwnerKinds(n)].some(k=>['player','world'].includes(k)))keys=Object.keys(cEvents);
    else keys=['key_press','key_release','jump','sneak_start','sneak_end','sprint_start','sprint_end','use','use_air','sneak_use','attack_air','sneak_attack_air','eat','place','break','interact','pickup','drop','attack','hurt','equip','unequip','equipment_tick','block_hit','potion_drink','potion_hit','potion_pulse',...automatic];
    const choices=keys.map(key=>[key,cTriggerEventLabel(n,key)]);if(n.event&&!keys.includes(n.event))choices.push([n.event,(cEvents[n.event]||n.event)+'（当前对象不适用，原配置保留）']);return choices;
  }
  function cCombinationChoices(n=null){
    if(cBoard().form==='ground')return ['tick','enter_range','leave_range','change'];
    if(n&&cPhysicalTrigger(n)){const entity=cEntityTrigger(n),p=entity?cEntityPlayers(n):cBlockPlayers(n),choices=entity?(p.mode==='target'?['attack']:p.mode==='user'?['interact','hurt','die']:['interact','hurt','die','attack']):['interact','break'];choices.push('tick','change');choices.push('enter_range','leave_range');return choices;}
    return RFGraph.combinationEvents.filter(e=>cGlobalCombination(n)||!['die','death_intercepted','day','join','leave_server','enter','leave','world_load','weather_change'].includes(e)&&(e!=='tick'||n&&['item','ground'].includes(RFGraph.periodicCombinationContext(cBoard(),n))));
  }
  function cCombinationRangeMount(n){
    const spatial=cSpatialCombination(n),range=n.mounts?.range;
    if(spatial){n.mounts??={};n.mounts.range=range?{...range,mode:'events'}:{enabled:true,mode:'events',region:{...cRangeDefaults(),subject:cBoard().form==='ground'?'self':cPhysicalTrigger(n)?cTriggerPreviewTarget(n)?'target':'self':'actor'}};}
    else if(range?.mode==='events')range.mode=['enter_range','leave_range'].includes(n.event)?n.event==='enter_range'?'enter':'leave':'inside';
    if(spatial&&!range)cUseCurrentRangeDimension(n);
  }
  function cTriggerAttach(n,kind){n.mounts??={};if(!n.mounts[kind])n.mounts[kind]=kind==='window'?{enabled:false,startTick:0,endTick:23999}:kind==='range'?{enabled:true,mode:(cSpatialCombination(n)?'events':{enter_range:'enter',leave_range:'leave'}[n.event]||'inside'),region:{...cRangeDefaults(),...(RFGraph.playerDisplayApplies(cBoard())&&RFGraph.playerDisplayMode(cBoard(),n)==='realtime'?{subject:'target',origin:'observer'}:cBlockTrigger(n)||cEntityTrigger(n)?{subject:cTriggerPreviewTarget(n)?'target':'self',origin:'self'}:{})}}:cTriggerTimerMode({enabled:true,ticks:20,unit:'tick',exit:'cancel'},'delay');if(kind==='range')cUseCurrentRangeDimension(n);}
  function cTriggerSummary(n,kind){const m=n.mounts[kind];if(kind==='range')return `${m.enabled?'':'已停用 · '}${{inside:'范围内',enter:'进入范围',leave:'离开范围',events:'事件范围'}[m.mode]} · ${cSources[m.region.subject]} · ${m.region.shape==='boxes'?(m.region.boxes.length+1)+' 个区域 · ':''}${m.region.dimension}`;if(kind==='window')return `${m.enabled?'':'已停用 · '}${m.startTick}–${m.endTick} 日内 tick${m.startTick>m.endTick?'（跨午夜）':''}`;if(m.mode==='window')return `${m.enabled?'':'已停用 · '}旧时间窗 ${m.windowStart}–${m.windowEnd} 日内 tick${m.windowStart>m.windowEnd?'（跨午夜）':''}`;return `${m.enabled?'':'已停用 · '}${m.mode==='interval'?'每隔':'延迟'} ${m.ticks} ${{tick:'tick',second:'秒',day:'游戏日'}[m.unit]}`;}
  function cTriggerTimerMode(timer,mode){const next={...timer,mode};if(mode==='window'){next.windowStart??=0;next.windowEnd??=23999;}else {delete next.windowStart;delete next.windowEnd;}return next;}
  function cTriggerTimerTitle(n){return n.mounts?.timer?.mode==='interval'?'动作间隔要求':n.mounts?.timer?.mode==='window'?'旧版每日时段':'触发后等待';}
  function cTriggerCards(n){if(cChildrenFolded(n))return '';return `<section class="rf-c-mount-slot rf-c-trigger-mounts">${cTriggerEventCards(n)}${['range','window','timer','budget','once','restore'].filter(k=>n.mounts?.[k]&&!(k==='timer'&&cMergedTriggerClock(n))).map(k=>cTriggerSubcard(n,k,k==='range'?'范围':k==='window'?'每日时段':k==='budget'?'计时储量':k==='once'?'次数限制':k==='restore'?'恢复次数':cTriggerTimerTitle(n),cTriggerSummary(n,k))).join('')}${cDraftCards(n,cTriggerEvents(n).length+6)}</section>`;}
  function cTriggerWindowFields(n){
    const w=n.mounts?.window||{enabled:false,startTick:0,endTick:23999};
    return `<section><h3>每日允许时段 · 输入条件</h3><label><input type="checkbox" data-c-window-param="enabled" ${w.enabled?'checked':''}>只接受每日指定时段内的事件</label>${[['startTick','开始时刻'],['endTick','结束时刻']].map(([key,label])=>`<label>${label}（日内 tick）<input type="number" min="0" max="23999" step="1" data-c-window-param="${key}" value="${w[key]}"></label>`).join('')}<p>按世界日内时钟检查：0 清晨、6000 正午、12000 傍晚、18000 午夜；首尾包含，开始大于结束表示跨午夜。时段不是经过时间，也不是等待时长。</p><p>每次真实输入都要在窗内；周期先确认本卡到点，再验时段。窗外不累计也不清空组合，完成期限仍按真实经过 tick 计算，不因关窗暂停；不补发错过的事件。已经接受的等待到期不再检查时间窗，仍遵守范围的取消 / 继续设置。停用保留起止参数。</p>${n.mounts?.window?'<button data-c-window-remove>移除每日时段条件</button>':''}</section>`;
  }
  function cConvertLegacyWindow(n){
    const old=n.mounts?.timer;if(old?.mode!=='window')return false;
    if(n.mounts.window){announce('已有独立每日时段，未覆盖任一份参数；请先移除不需要的独立时段，再转换旧窗口。');return false;}
    const timer=cTriggerTimerMode({...old,enabled:false},!n.events&&n.event==='tick'?'interval':'delay');
    const mounts={...n.mounts,window:{enabled:old.enabled,startTick:old.windowStart,endTick:old.windowEnd},timer};
    try{RFTriggerMounts.validate(mounts);RFGraph.combinationConfig({...n,mounts});}catch(error){announce(error.message);return false;}
    cCommit(()=>{n.mounts=mounts;delete cBoard().triggerRuntime;cTriggerEditing={id:n.id,kind:'timer'};});return true;
  }
  function cTriggerInspector(n){
    let html='<h3>附加要求</h3><p>点击画板上的子卡单独设置参数；范围、时段、定时可以同时挂载。</p><div class="rf-actions">';
    for(const k of ['range','window','timer'])html+=`<button data-c-trigger-add="${k}">${n.mounts?.[k]?'编辑':'＋ 挂载'}${k==='range'?'范围':k==='window'?'每日时段':'定时'}</button>`;
    html+='</div>';try{cValidateTriggerMounts(n);RFGraph.combinationConfig(n);}catch(error){html+=`<p role="alert">${esc(error.message)}</p>`;}const kind=cTriggerEditing?.id===n.id?cTriggerEditing.kind:null,m=n.mounts?.[kind];if(!m)return html;html='';if(kind==='window')return cTriggerWindowFields(n);if(kind==='budget')return html;
    html+=`<h3>${kind==='range'?'范围':'定时'}子卡</h3><label><input type="checkbox" data-c-trigger-param="enabled" ${m.enabled?'checked':''}>启用此挂载</label>`;
    if(kind==='range')html+=`<p>${cSpatialCombination(n)?'事件范围：真实跨越时收集列表内的进入或离开；其它动作与周期不要求一直在里面':n.event==='enter_range'?'从范围外进入时产生事件':n.event==='leave_range'?'从范围内离开时产生事件':'此范围只检查动作发生时是否在里面，不产生新的动作事件'}</p>${cRangeEditor({region:m.region,priority:0}).replace(cField('优先级','priority',0,'number'),'')}<p>要监听进入 / 离开，请在触发卡上选择对应事件。位置首次加载、物品转交或观察中断后只建立基准，不补发跨越。单事件模拟用连续 tick 采样；组合模拟请分别选择已发生的进入／离开或周期输入，并设置相应内外位置。游戏同 tick 先采样跨越，再输入周期。</p>`;
    else {
      const choices=RFGraph.functionOutletContext(cBoard(),n)?.source.ability==='tick'?[['delay','来源功能到点后延迟一次']]:n.events?[['delay','整个组合完成后延迟一次']]:n.event==='tick'?[['delay','本卡周期到点后等待']]:[['delay','事件触发后延迟一次']];if(!choices.some(([key])=>key===m.mode)&&m.mode!=='window')choices.push([m.mode,'既有 '+m.mode+' 配置（请确认事件类型）']);
      if(n.events?.includes('tick'))html+='<p>周期间隔在定时触发子卡设置；这里仅设置整个组合完成后的等待，不改变周期。每日时段可与等待并用。</p>';
      if(m.mode!=='window'&&choices.length===1)html+=`<p>${esc(choices[0][1])}</p>`;if(m.mode!=='window'&&choices.length>1)html+=`<label>时间用途<select data-c-trigger-param="mode">${opts(choices,m.mode)}</select></label>`;
      if(m.mode==='window')html+=`<h3>旧版时间窗 · 兼容保留</h3>${[['windowStart','开始时刻'],['windowEnd','结束时刻']].map(([key,label])=>`<label>${label}（日内 tick）<input type="number" min="0" max="23999" step="1" data-c-trigger-param="${key}" value="${m[key]}"></label>`).join('')}<p>这仍是原来的窗口，不消耗每日次数；打开页面不会转换或丢参数。若要同时等待，请显式转换：起止时刻移至独立每日时段，原定时参数保留为停用的等待，再由你启用。两个窗口不能同时启用。</p><button data-c-window-convert ${n.mounts?.window?'disabled':''}>转换为独立每日时段</button>${n.mounts?.window?'<p>已有独立每日时段，先移除它才能转换；不会覆盖两份参数。</p>':''}`;
      else html+=`<label>${m.mode==='interval'?'间隔':'等待时间'}<input type="number" min="1" step="1" data-c-trigger-param="ticks" value="${m.ticks}"></label><label>时间单位<select data-c-trigger-param="unit">${opts([['tick','游戏 tick'],['second','游戏秒（20 tick）'],['day','游戏日（24000 tick）']],m.unit)}</select></label>${m.mode==='delay'?`<label>等待期间不再满足范围状态<select data-c-trigger-param="exit">${opts([['cancel','取消本次等待（偏离组合完成时的内外状态）'],['continue','继续等待，到时执行']],m.exit)}</select></label><p>${cPhysicalTrigger(n)?'同一对象、参与者和接收者在此入口已有等待时，不重复排队；其他参与者独立等待。':'同一对象已有等待时，不重复排队。'}等待到期用 tick 事件执行一次；位置未加载时暂停判断。</p>`:'<p>按经过 tick 的正整数倍检查，不补发跳过的时刻。普通周期请用“定时触发”。独立真实动作上的间隔是世界累计时间门控：必须在计时点实际操作，不存点击，不是冷却或计时储量。支持 tick／秒／游戏日；功能出口下游重挂时钟、组合及自动变化不开放。</p>'}`;
      if(m.mode==='delay'&&cGlobalCombination(n))html+=`<p>全局普通单事件和事件组合的等待都保存到世界私有数据。前置玩家／世界数值条件失效会取消尚未完成的等待，恢复后重新接收事件；后置条件用到期时的值。其余仍有效的等待在正常重启后保留，原玩家离线时暂缓执行，回服后按原到期时间处理，不重新开始等待。${n.events?'组合按玩家分别累计。':'普通单事件无需改成组合。同一轮定时检查汇总的多名玩家，其相同世界输出合并一次；不同真实动作入口不强行合并。'}</p>`;
      try{cValidateTriggerMounts(n);RFGraph.combinationConfig(n);}catch(error){html+=`<p role="alert">${esc(error.message)}</p>`;}
    }
    return html+`<button data-c-trigger-remove="${kind}">移除此${kind==='range'?'范围':'定时'}挂载</button>`;
  }
  function cTriggerChange(el){const n=cCurrent();if(n?.type!=='trigger')return false;
    if(el.hasAttribute?.('data-c-window-param')){
      const next={...(n.mounts?.window||{enabled:false,startTick:0,endTick:23999}),[el.dataset.cWindowParam]:el.type==='checkbox'?el.checked:numberFrom(el)},mounts={...n.mounts,window:next};
      try{cValidateTriggerMounts({...n,mounts});RFGraph.combinationConfig({...n,mounts});}catch(error){el.setCustomValidity(error.message);el.reportValidity();return true;}
      cCommit(()=>{n.mounts=mounts;delete cBoard().triggerRuntime;},true);cInspector();return true;
    }
    if(el.dataset.cField==='event'){
      const next=structuredClone(n);next.event=el.value;const mode={enter_range:'enter',leave_range:'leave'}[next.event];
      if(mode){cTriggerAttach(next,'range');next.mounts.range.enabled=true;next.mounts.range.mode=mode;}
      else if(next.mounts?.range)next.mounts.range.mode='inside';
      cApplyTriggerEvents(n,next,el,0);return true;
    }
    if(cTriggerEditing?.id!==n.id)return false;const m=n.mounts?.[cTriggerEditing.kind];if(!m)return false;
    if(el.hasAttribute('data-c-region')){const next={...m.region,[el.dataset.cRegion]:el.type==='number'?(el.value.trim()===''?null:numberFrom(el)):el.value.trim()};el.setCustomValidity('');cCommit(()=>{m.region=cRegionDraft(next);delete cBoard().triggerRuntime;},true);cInspector();return true;}
    if(!el.hasAttribute('data-c-trigger-param'))return false;let next={...m,[el.dataset.cTriggerParam]:el.type==='checkbox'?el.checked:el.type==='number'?numberFrom(el):el.value};if(cTriggerEditing.kind==='timer'&&el.dataset.cTriggerParam==='mode'){if(m.mode==='window'||next.mode==='window'){el.setCustomValidity('每日时段在上方单独设置；旧时间窗请点击显式转换，未删除原参数');el.reportValidity();return true;}next=cTriggerTimerMode(next,next.mode);}const candidate={...n.mounts,[cTriggerEditing.kind]:next};if(cTriggerEditing.kind==='range'&&next.mode!=='inside'&&candidate.timer&&candidate.timer.mode!=='window')candidate.timer=cTriggerTimerMode(candidate.timer,'delay');try{RFTriggerMounts.validate(candidate);RFGraph.combinationConfig({...n,mounts:candidate});}catch(e){el.setCustomValidity(e.message);el.reportValidity();return true;}cCommit(()=>{n.mounts=candidate;delete cBoard().triggerRuntime;},true);cInspector();return true;
  }
  document.addEventListener('click',event=>{const el=event.target.closest('[data-c-window-convert],[data-c-window-remove]');if(!el||el.disabled||model.view!=='canvas')return;event.stopImmediatePropagation();const n=cCurrent();if(n?.type!=='trigger')return;if(el.hasAttribute('data-c-window-convert'))cConvertLegacyWindow(n);else cCommit(()=>{if(n.mounts)delete n.mounts.window;delete cBoard().triggerRuntime;cTriggerEditing=null;cSelectedSubcard={owner:n.id,kind:'none'};});},true);
  document.addEventListener('click',event=>{const el=event.target.closest('[data-c-use-source-audience]');if(!el||model.view!=='canvas')return;event.stopImmediatePropagation();const n=cCurrent();if(!RFGraph.functionOutletContext(cBoard(),n))return;cCommit(()=>{delete n.players;delete cBoard().triggerRuntime;});},true);
  document.addEventListener('click',event=>{const el=event.target.closest('[data-c-trigger-add],[data-c-trigger-select],[data-c-trigger-remove]');if(!el||model.view!=='canvas')return;event.stopImmediatePropagation();
    const n=el.dataset.cTriggerSelect?cBoard().nodes.find(n=>n.id===el.dataset.cTriggerSelect):cCurrent();if(n?.type!=='trigger')return;
    const kind=el.dataset.cTriggerAdd||el.dataset.mountKind||el.dataset.cTriggerRemove,close=el.hasAttribute('data-c-mount-toggle')&&cTriggerEditing?.id===n.id&&cTriggerEditing.kind===kind;cDraftEditing=null;cSelected=new Set([n.id]);cSelectedEdge=null;cTriggerEditing=close?null:{id:n.id,kind};cSelectedSubcard={owner:n.id,kind:'mount',id:kind};
    if(el.dataset.cTriggerRemove)cCommit(()=>{delete n.mounts[kind];delete cBoard().triggerRuntime;cTriggerEditing=null;cSelectedSubcard={owner:n.id,kind:'none'};});
    else if(el.dataset.cTriggerAdd)cCommit(()=>{if(kind==='timer')cReleaseTriggerClock(n);cTriggerAttach(n,kind);});else {cRefreshSelection();cInspector();}
  },true);
  cRead.sampleInactiveTrigger=(n,event,owner)=>{
    if(!cGroundAutomaticAllowed(n))return;
    if(!cTriggerTransitions||!['enter_range','leave_range'].includes(n.event))return;
    try{cValidateTriggerMounts(n);}catch(error){return;}
    const b=cBoard(),key=cTriggerRuntimeKey(n,event,owner),previous=b.triggerRuntime?.[key];
    const result=RFTriggerMounts.step(n.mounts,{event,baseEvent:n.event,baseAccepted:false,inside:owner?RFGraph.inRegion(n.mounts.range.region,cRead):null,now:b.timerElapsed??0,worldDayTime:b.worldDayTime??0},previous?.owner===owner?previous:undefined);
    Object.assign(result.next,{owner,...(cPhysicalTrigger(n)?cPhysicalIdentity(n,event):{actor:cTriggerPreviewActor(n),target:cTriggerPreviewTarget(n)}),selected:cSpatialAudience(n)});cTriggerTransitions.set(key,result.next);
  };
  cRead.resumeTrigger=(n,event)=>{
    if(event!=='tick')return null;
    for(const [key,state] of Object.entries(cBoard().triggerRuntime||{}))if((cPhysicalTrigger(n)?state.triggerId===n.id:key===cTriggerRuntimeKey(n)||key.startsWith('combination:'+n.id+':')&&key.endsWith(':'+cCombinationParticipant(n)))&&cTriggerPreviewMatches(n,state)&&(state.due!==undefined||state.delay?.due!==undefined))return {priority:state.priority??-1,owner:state.owner,key,recheckPrefix:!n.events&&n.event!=='change'&&cGlobalCombination(n)&&!RFGraph.functionOutletContext(cBoard(),n)};
    return null;
  };
  cRead.sequenceState=(n,owner)=>{
    const key='combination:'+n.id+':'+owner+':'+cCombinationParticipant(n),previous=cPotionPrevious(n,key,owner,cBoard().event||n.event),range=n._sequenceCancels?.[(previous?.cursor??0)-1];
    if(previous?.readyAt==null||!range||previous.sequenceGuard?.status==='READY'||!cTriggerPreviewMatches(n,previous))return previous;
    const inside=RFGraph.inRegion(range.region,cRead);if(inside==null)return previous;
    let next=previous;
    if(inside!==previous.sequenceGuard?.inside)next={...previous,mask:0,cursor:0,start:null,time:-1,token:null,readyAt:undefined,sequenceGuard:undefined};
    else if((cBoard().timerElapsed??0)>=previous.readyAt)next={...previous,sequenceGuard:{...previous.sequenceGuard,status:'READY'}};
    if(next!==previous&&cTriggerTransitions)cTriggerTransitions.set(key,next);return next;
  };
  cRead.acceptTriggerEvent=(n,event,priority=-1,owner='',resume=null)=>{
    const conditional=resume?null:cRead.conditionalClockInput?.(n,event);if(conditional!=null)n={...n,_conditionalClockDue:conditional};
    if(n.itemArea&&!cSpatialAudience(n))return false;
    if(!resume&&!n._sequence&&!RFGraph.inputKeyMatches(n,event,cBoard().simKeyCode??71))return false;
    const sameSource=!n._sequence&&n.events?.length===1&&RFGraph.functionOutletContext(cBoard(),n)?.source;
    if(sameSource&&n.events[0]===RFGraph.functionEvent(sameSource))return cRead.acceptTriggerEvent({...n,events:undefined,eventMode:undefined,eventWindow:undefined},event,priority,owner,resume);
    if(!cGroundAutomaticAllowed(n))return false;
    if(!n._sequence&&['enter_range','leave_range'].includes(event)&&cBoard().simRangeSource&&cBoard().simRangeSource!==n.id)return false;
    if(cEntityTrigger(n)&&(!cEntityAudienceAccepted(n,event,resume)||!cEntityCombinationSupported(n)))return false;
    if(cPhysicalTrigger(n)&&!resume&&!(n.events||[n.event]).includes(event)&&!(event==='tick'&&['enter_range','leave_range'].includes(n.event)))return false;
    if(cBlockTrigger(n)){const players=cBlockPlayers(n);if(n.events&&(n.events.some(e=>!['interact','break','tick','enter_range','leave_range','change'].includes(e))||n.events.includes('tick')&&!RFGraph.periodicCombinationContext(cBoard(),n)))return false;if(players.mode==='user'&&(!['interact','break'].includes(event)&&!(['tick','enter_range','leave_range','change'].includes(event)&&cPhysicalClockCombination(n))&&!resume||cTargetPlayer()!==model.actor))return false;if(players.mode==='range'&&!resume&&!['enter_range','leave_range'].includes(event)&&!['enter_range','leave_range'].includes(n.event)&&RFGraph.inRegion(players.region,cRead)!==true)return false;}
    const b=cBoard(),inheritedClock=RFGraph.functionOutletContext(b,n)?.source.ability==='tick';
    try{if(!n._sequence)cValidateTriggerMounts(n);}catch(error){return false;}
    if(n.events){
      if(n.events.includes('tick')&&!RFGraph.periodicCombinationContext(b,n))return false;
      try{RFGraph.combinationConfig(n);}catch(error){return false;}
      const range=n.mounts?.range,timer=n.mounts?.timer;if(timer?.enabled&&!['delay','window'].includes(timer.mode)||range?.enabled&&range.mode!=='inside'&&!cSpatialCombination(n))return false;
      const key=resume?.key||'combination:'+n.id+':'+owner+':'+cCombinationParticipant(n,event),previous=cPotionPrevious(n,key,owner,event),inside=range?.enabled?RFGraph.inRegion(range.region,cRead):null;
      const waiting=previous?.delay?.due!==undefined;
      if(!waiting&&cPhysicalSampleDuplicate(n,event,previous))return false;
      if(!waiting&&event==='tick'&&n.events.includes('tick')&&(!(n._sequenceInputs?n._sequenceInputs.length>0:n._functionSource?.ability==='tick'?cRead.acceptFunction?.(n._functionSource,event):RFGraph.combinationTickDue(n,b.timerElapsed??0))||(cPhysicalClockCombination(n)?previous?.clockInputTick===(b.timerElapsed??0):RFGraph.combinationTickSampled(b,n))))return false;
      if(!waiting&&!RFTriggerMounts.acceptsTime(n.mounts,b.worldDayTime??0))return false;
      if(waiting&&!cTriggerPreviewMatches(n,previous))return false;
      const inputInside=n._sequenceInputRange?RFGraph.inRegion(n._sequenceInputRange.region,cRead):inside;
      if(!waiting&&(!n._sequence&&range?.enabled&&range.mode==='inside'&&inside!==true||['enter_range','leave_range'].includes(event)&&inputInside!==(event==='enter_range')||!(event==='tick'&&n.events.includes('tick'))&&!cRead.acceptTrigger({...n,event})))return false;
      if(!waiting&&n._sequenceBudget&&cRead.sequenceBudgetReady?.(n,event)===false)return false;
      const result=waiting?{fire:false,next:{...previous}}:RFGraph.combinationStep(n,event,b.timerElapsed??0,cPhysicalTrigger(n)?cPhysicalInputToken(n,event):event==='tick'?event+':'+(b.timerElapsed??0):String(b.simulationSerial??0),previous,b.simKeyCode??71);
      if(!waiting&&n._sequenceBudget&&(result.fire||result.next.cursor===n._sequenceBudget.stage+1&&JSON.stringify(result.next)!==JSON.stringify(previous))&&cRead.sequenceBudgetPay?.(n,event)===false)return false;
      if(result.next.readyAt!=null&&n._sequenceCancels?.[result.next.cursor-1]){
        if(result.next.readyAt===previous?.readyAt&&result.next.cursor===previous?.cursor)result.next.sequenceGuard=previous.sequenceGuard;
        else {const inside=RFGraph.inRegion(n._sequenceCancels[result.next.cursor-1].region,cRead);if(inside==null)return false;result.next.sequenceGuard={inside,status:'PENDING'};}
      }
      if(cPhysicalClockCombination(n))result.next.clockInputTick=!waiting&&event==='tick'?(b.timerElapsed??0):previous?.clockInputTick;
      if(!waiting)cPhysicalSample(n,event,result.next,previous);
      let fire=result.fire;
      if(timer?.enabled&&timer.mode==='delay'){const step=RFTriggerMounts.step(n.mounts,{event,baseEvent:waiting?n.event:event,baseAccepted:result.fire,inside,now:b.timerElapsed??0,worldDayTime:b.worldDayTime??0,spatialCombination:cSpatialCombination(n),periodicCombination:cPeriodicWindowAllowed(n),reactiveWindow:cReactiveWindowAllowed(n)},previous?.delay);result.next.delay=step.next;fire=step.fire;}
      Object.assign(result.next,{priority:waiting?previous.priority:priority,owner:waiting?previous.owner:owner,...(cPhysicalTrigger(n)?waiting?{triggerId:previous.triggerId,actualEvent:previous.actualEvent,participant:previous.participant,actor:previous.actor,target:previous.target}:cPhysicalIdentity(n,event):{actor:cTriggerPreviewActor(n),target:cTriggerPreviewTarget(n)})});
      if(cPotionTrigger(n))result.next.potionLane=true;if(cTriggerTransitions)cTriggerTransitions.set(key,result.next);if(fire)cPhysicalRecord(n,event,result.next.owner,result.next);return fire;
    }
    // Removing a timer attachment restores the trigger's own interval, not every-render firing.
    const mounts=n.event==='tick'&&!inheritedClock&&!n.mounts?.timer?.enabled?{...n.mounts,timer:{enabled:true,mode:'interval',ticks:n.ticks??20,unit:'tick',exit:'cancel'}}:n.mounts;
    if((!mounts||!Object.values(mounts).some(m=>m.enabled))&&!cScriptClock(n)){const fire=n.event===event&&cRead.acceptTrigger(n);if(fire)cPhysicalRecord(n,event,owner);return fire;}
    const key=resume?.key||cTriggerRuntimeKey(n,event,owner),range=mounts?.range;
    let previous=b.triggerRuntime?.[key];if(['enter_range','leave_range'].includes(n.event)&&previous?.owner!==owner)previous=undefined;
    if(cScriptClock(n)&&previous?.scriptClockSample===(b.timerElapsed??0))return false;
    if(cPhysicalSampleDuplicate(n,event,previous))return false;
    const selected=cSpatialAudience(n),baseAccepted=resume?false:n.event==='enter_range'?selected:n.event==='leave_range'?previous?.selected===true:n.event==='tick'?(n._conditionalClockDue??true):cRead.acceptTrigger(n);
    if(previous?.due!==undefined&&!cTriggerPreviewMatches(n,previous))return false;
    const result=RFTriggerMounts.step(mounts,{event,baseEvent:n.event,baseAccepted,inside:range?.enabled?RFGraph.inRegion(range.region,cRead):null,now:b.timerElapsed??0,worldDayTime:b.worldDayTime??0,globalSinglePeriodic:cGlobalSinglePeriodic(n,b),objectSinglePeriodic:cObjectSinglePeriodic(n,b),objectActionInterval:cObjectActionInterval(n,b),reactiveWindow:cReactiveWindowAllowed(n,b),intervalTicks:n.ticks??20,inheritedClock,conditionalClockDue:n._conditionalClockDue},previous);
    result.next.priority=previous?.due!==undefined?previous.priority:priority;result.next.owner=previous?.due!==undefined?previous.owner:owner;
    if(cScriptClock(n)&&result.fire)result.next.scriptClockSample=b.timerElapsed??0;
    Object.assign(result.next,cPhysicalTrigger(n)?previous?.due!==undefined?{triggerId:previous.triggerId,actualEvent:previous.actualEvent,participant:previous.participant,actor:previous.actor,target:previous.target}:cPhysicalIdentity(n,event):{actor:cTriggerPreviewActor(n),target:cTriggerPreviewTarget(n)});
    if(baseAccepted&&event===n.event)cPhysicalSample(n,event,result.next,previous);result.next.selected=selected;if(cPotionTrigger(n))result.next.potionLane=true;if(cTriggerTransitions)cTriggerTransitions.set(key,result.next);if(result.fire)cPhysicalRecord(n,event,result.next.owner,result.next);return result.fire;
  };
  
