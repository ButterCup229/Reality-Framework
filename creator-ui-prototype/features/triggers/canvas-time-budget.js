  function cBudgetGlobal(b=cBoard()){return RFGraph.globalCombination(b);}
  function cBudgetSource(b=cBoard()){return b.form==='ground'&&b.ownerId?(model.canvas?.boards||[]).find(x=>x.ownerId===b.ownerId&&x.form==='held')||b:b;}
  function cBudgetBindings(){return cBudgetSource().nodes.map(n=>n.mounts?.budget).filter(b=>b?.enabled);}
  function cBudgetTimeline(){const b=cBoard(),source=cBudgetSource();return cBudgetBindings().length&&b.ownerId?[b,...(model.canvas?.boards||[]).filter(x=>x!==b&&x.ownerId===b.ownerId&&['held','ground'].includes(x.form))]:[b];}
  function cBudgetNodeKind(b,n){if(b.form==='ground')return null;return RFGraph.directPeriodicContext(b,n)||RFGraph.functionOutletContext(b,n)?.kind||((RFGraph.sequencePlans(b).paths.get(n?.id)?.length||0)>1?[...cTriggerOwnerKinds(n)][0]:null);}
  function cBudgetKind(binding,b=cBudgetSource()){return cBudgetNodeKind(b,b.nodes.find(n=>n.mounts?.budget?.id===binding?.id));}
  function cBudgetSharedSource(){return cBudgetGlobal()?'world':'self';}
  function cBudgetBinding(ref){return typeof ref==='string'&&ref.startsWith('timer:')?cBudgetBindings().find(b=>'timer:'+b.id===ref):null;}
  function cBudgetKey(binding,source='actor',participant){const player=participant??(cBudgetGlobal()?model.actor:source==='target'?cTargetPlayer():source==='observer'?model.observer:model.actor);return 'budget:value:'+binding.id+':'+(binding.value.scope==='shared'?'shared':player);}
  function cBudgetState(binding,key){const state=cTriggerTransitions?.get(key)||cBudgetSource().triggerRuntime?.[key];return state?.signature===JSON.stringify(binding.value)?state:RFTimeBudget.start(binding.value,0);}
  function cBudgetRead(source,ref){const b=cBudgetBinding(ref);if(!b)return undefined;if(b.value.scope==='shared'?source!==cBudgetSharedSource():!(cBudgetKind(b)==='item'?['actor','observer']:cBudgetGlobal()?['actor','target']:['actor','target','observer']).includes(source))return undefined;if(cBoard().form==='ground'&&cTriggerTransitions&&b.value.scope==='player')return undefined;const who=cBudgetKind(b)==='item'&&cTriggerTransitions&&source==='observer'?model.actor:undefined;return RFTimeBudget.advance(b.value,cBudgetState(b,cBudgetKey(b,source,who)),cBudgetSource().timerElapsed??0).balance;}
  function cBudgetSave(b,key,state){if(cTriggerTransitions)cTriggerTransitions.set(key,{...state,signature:JSON.stringify(b.value)});}
  const cBudgetReceipts=new WeakMap();
  function cBudgetBefore(binding,key){const state=cBudgetSource().triggerRuntime?.[key];return state?.signature===JSON.stringify(binding.value)?state:RFTimeBudget.start(binding.value,0);}
  function cBudgetSequenceIdentity(n,event){return cPhysicalTrigger(n)?cPhysicalIdentity(n,event).participant:model.actor;}
  function cBudgetSequenceReady(binding,participant){return !(binding.value.scope==='player'&&!participant)&&RFTimeBudget.ready(binding.value,RFTimeBudget.advance(binding.value,cBudgetBefore(binding,cBudgetKey(binding,'actor',participant)),cBoard().timerElapsed??0));}
  function cBudgetSequencePay(binding,participant){
    if(!cBudgetSequenceReady(binding,participant))return false;
    const key=cBudgetKey(binding,'actor',participant),receipts=cTriggerTransitions?(cBudgetReceipts.get(cTriggerTransitions)||new Set()):null;
    if(receipts?.has(key))return true;
    const spent=RFTimeBudget.debit(binding.value,cBudgetBefore(binding,key),cBoard().timerElapsed??0);if(!spent.accepted)return false;
    cBudgetSave(binding,key,spent.next);if(receipts){receipts.add(key);cBudgetReceipts.set(cTriggerTransitions,receipts);}return true;
  }
  cRead.sequenceRead=function(source,ref,after){const binding=cBudgetBinding(ref);if(!binding||after)return cRead(source,ref);if(cBudgetRead(source,ref)===undefined)return undefined;return RFTimeBudget.advance(binding.value,cBudgetBefore(binding,cBudgetKey(binding,source)),cBoard().timerElapsed??0).balance;};
  cRead.sequenceBudgetReady=(n,event)=>cBudgetSequenceReady(n._sequenceBudget.binding,cBudgetSequenceIdentity(n,event));
  cRead.sequenceBudgetPay=(n,event)=>cBudgetSequencePay(n._sequenceBudget.binding,cBudgetSequenceIdentity(n,event));
  function cBudgetEffect(n,lines){if(!n.ref?.startsWith('timer:'))return false;const b=cBudgetBinding(n.ref);if(!b||!['add','set'].includes(n.effect)||cBoard().form==='ground'||cBudgetKind(b)==='item'&&!['actor','self'].includes(n.target)||cBudgetRead(n.target,n.ref)===undefined)throw Error('计时储量需要已启用的本触发挂载和正确归属，只能增减或设置；观看者和地面引用只读');const key=cBudgetKey(b,n.target),old=cBudgetState(b,key),now=cBoard().timerElapsed??0;const next=RFTimeBudget.change(b.value,old,n.effect,n.value,now);cBudgetSave(b,key,next);lines.push(n.name+'：'+RFTimeBudget.advance(b.value,old,now).balance+' → '+next.balance);return true;}
  function cBudgetFields(n){const b=n.mounts.budget,v=b.value;return `<h3>计时储量 · 动作时检查</h3>
    <label><input type="checkbox" data-c-budget="enabled" ${b.enabled?'checked':''}>启用计时要求</label><label>储量名称<input data-c-budget="name" maxlength="80" value="${esc(b.name)}"></label>
    <label>归属<select data-c-budget-value="scope">${opts([['player','每名实际参与玩家独立'],['shared',cBudgetGlobal()?'同一规则的所有玩家共用':'同一个对象共用']],v.scope)}</select></label>
    <label>计时方式<select data-c-budget-value="mode">${opts([['pause_ready','满足要求后暂停，消耗后继续'],['fixed','持续按固定间隔补充']],v.mode)}</select></label>
    <label>间隔单位<select data-c-budget-value="unit">${opts([['tick','tick'],['second','游戏秒（20 tick）'],['day','游戏日']],v.unit)}</select></label>
    ${[['interval','每隔'],['increment','增加储量'],['threshold','满足门槛'],['capacity','最多存储'],['cost','本卡完成时消耗'],['initial','初始储量']].map(([key,label])=>`<label>${label}<input type="number" step="${key==='interval'?'1':'any'}" data-c-budget-value="${key}" value="${v[key]}"></label>`).join('')}
    <h4>玩家查看</h4><label><input type="checkbox" data-c-budget="display" ${b.display===true?'checked':''}>允许玩家查看此储量，并自行固定到左上角</label>
    <p>默认不公开。个人储量只显示查看者自己的值，共用储量显示这一个来源的共用值；不公开计时内部记录和动作进度。玩家在“我的状态 → 计时储量”选择固定。这里不会给予数值，也不会产生触发。</p>
    <p>物品仅当前主手／副手且本对象卡生效时展示；方块／生物仅近距离指向、可见且本对象卡生效时展示（不隔墙，最多 16 格且不超过实际互动距离）。全局规则启用且符合其维度时可查看。离开来源或作者关闭授权后隐藏，固定选择保留；重新靠近才读取当前值。</p>
    ${b.enabled&&b.display===true?(()=>{const source=v.scope==='shared'?cBudgetSharedSource():'actor',value=cBudgetRead(source,'timer:'+b.id);return `<p>当前模拟展示：${esc(b.name)} · ${value===undefined?'暂无可读来源':value+' / '+v.capacity}（仅计时要求，不代表其它条件已满足）</p>`;})():''}
    <p>先有足够储量，再右键／执行本卡动作才触发。不足时不记录这次动作；后来储量满了也不会自动补发，需再次操作。组合的每次动作都在当时检查，仍按实际参与玩家独立累计。普通范围接收的一次群体输出只扣一次；药剂按每名实际命中目标独立接受与结算，各目标不拼接进度，余额仍按本来源的个人／共用配置。</p>
    <p>想做“右键增加数值，再按数值触发”？用普通右键触发卡连接增减效果；另一条“数值改变”流程连接检查与效果。不要用这里隐藏记录一次点击。只能增减已经绑定的数值。</p>
    ${cBudgetKind(b)==='item'?'<p>手持物品可同时挂“事件后等待”：实际动作／组合完成时扣款，再等待。原件等待期间转交给别人，也不会另外接收同一入口的新一轮。到期仍给原发起者效果，自身输出跟随原件；触发后的检查读取当前数值和储量，不重复扣款。原件明确消失时，跳过自身与本件储量输出；不依赖这些值的玩家／世界输出仍可执行。找不到但未确认销毁的原件，需要自身数据的等待先保留，不借同模板物品。</p>':''}
    ${cBudgetGlobal()?'<p>全局个人储量选“事件发起者”，共享储量选“世界”；只属于本规则，不自动生成数据库数值。可同时挂“事件后等待”：动作或明确组合完成时检查并扣款，再开始延迟；等待期间本玩家不收下一轮，其他玩家仍按自己的动作与当前余额判断。到期只检查触发后的条件，不再检查入口储量或每日时段；范围设为离开取消时不返还已消费储量。重新发布或开关启用会开始新一代，旧代动作不重放。</p>':''}
    ${['block','entity'].includes(cBudgetKind(b))?'<p>方块／生物可叠加“事件后等待”：足额的动作／组合完成时先扣一次，再为当时选中的接收者保存等待。参与者决定消耗谁的储量，效果卡决定给谁；同一参与者等待中换了接收范围，也不另开下一轮，其他玩家可独立操作。到期保留原角色，读取当前后置数值／储量；原对象确认消失后，跳过自身与其储量输出，不依赖它们的已接受玩家／世界输出继续。只改查看授权不重置余额或使等待失效。取消不退款，不重复扣款。</p>':''}
    <p>服务器运行期间离线或卸载继续补充储量，返回时补算至上限；关服不计现实时间。来源销毁不再接受新触发，已接受延迟按上述规则处理。模拟推进 tick 不制造动作；不足点击不补发，已接受延迟到期才结算。</p><button data-c-trigger-remove="budget">移除此计时要求</button>`;}
  const cBudgetOldAttach=cTriggerAttach,cBudgetOldSummary=cTriggerSummary,cBudgetOldInspector=cTriggerInspector,cBudgetOldValidate=cValidateTriggerMounts,cBudgetOldAccept=cRead.acceptTriggerEvent,cBudgetOldResume=cRead.resumeTrigger,cBudgetOldRefs=cRefOptions,cBudgetOldVariable=variable;
  cTriggerAttach=function(n,kind){if(kind!=='budget')return cBudgetOldAttach(n,kind);n.mounts??={};n.mounts.budget??={enabled:true,id:'reality:timer_'+uid().replace(/[^a-z0-9_]/gi,'').toLowerCase(),name:'计时储量',value:{mode:'pause_ready',scope:'player',unit:'second',interval:10,increment:1,threshold:1,capacity:1,cost:1,initial:0}};};
  cTriggerSummary=function(n,kind){if(kind!=='budget')return cBudgetOldSummary(n,kind);const b=n.mounts.budget;return `${b.enabled?'':'已停用 · '}${b.name} · 动作时检查 · ${b.value.scope==='player'?'个人':'共用'} · 每次消耗 ${b.value.cost}`;};
  cTriggerInspector=function(n){let html=cBudgetOldInspector(n);if(!(cTriggerEditing?.id===n.id&&n.mounts?.[cTriggerEditing.kind])&&(cPhysicalTrigger(n)||cBudgetGlobal()||cBudgetNodeKind(cBoard(),n)==='item'))html+=`<button data-c-trigger-add="budget">${n.mounts?.budget?'编辑计时储量':'＋ 挂载计时储量'}</button>`;if(cTriggerEditing?.id===n.id&&cTriggerEditing.kind==='budget'&&n.mounts?.budget)html+=cBudgetFields(n)+(cBudgetKind(n.mounts.budget)==='item'?'<p>储量跟随这一件物品，转交、丢出、换槽不重置。对象外观检查可引用本物品已绑定的储量：个人选“观看者”，共用选“本对象”；独立地面画板也能读取同一份。连续流程可引用本物品已绑定的各步储量，个人选发起者，共用选本物品。作者开启玩家查看后，持有人可固定这件原物品的储量。</p><p>全部／顺序组合按实际玩家分别累计，A 的动作不能由 B 补齐；每一步仍在实际输入时检查，补满不制造动作。连续流程每张卡只扣自己的储量；一个来源分叉不重复收费，后续取消或超时不退还已经成功扣除的储量。</p>':'');return html;};
  cValidateTriggerMounts=function(n,b=cBoard()){cBudgetOldValidate(n,b);if(!n.mounts?.budget)return;RFTimeBudget.binding(n.mounts.budget);if(!n.mounts.budget.enabled)return;const kind=cBudgetNodeKind(b,n),allowed=kind==='block'?['interact','break']:kind==='entity'?['interact','attack','hurt','die']:['item','global'].includes(kind)?['eat','attack','hurt','pickup','break','place','use','use_air','drop','interact','equip','unequip',...(kind==='global'?['join','enter','leave','leave_server','die','block_hit','potion_drink','potion_hit','potion_pulse']:['potion_drink','potion_hit','potion_pulse'])]:[];if(!(n.events||[n.event]).every(e=>allowed.includes(e))||n.mounts.timer?.enabled&&n.mounts.timer.mode!=='delay'||n.mounts.range?.enabled&&n.mounts.range.mode!=='inside'||kind==='global'&&b.scope&&b.scope!=='event')throw Error('计时储量支持实际动作入口与连续动作步骤，可叠加范围内、每日时段和完成后延迟；代码末端仍需通过角色与权限检查。另一周期或自动事件不能代替足额的实际动作');};
  cRefOptions=function(source,id){const n=cCurrent(),supported=n?.type==='check'||n?.type==='effect'&&['add','set'].includes(n.effect)&&cBoard().form!=='ground';const extra=supported?cBudgetBindings().filter(b=>b.value.scope==='shared'?source===cBudgetSharedSource():(cBudgetKind(b)==='item'?(n?.type==='check'?['actor','observer']:['actor']):n?.type==='check'&&!cBudgetGlobal()?['actor','target','observer']:['actor','target']).includes(source)):[];return cBudgetOldRefs(source,id)+opts(extra.map(b=>['timer:'+b.id,b.name+' · 计时储量']),id);};
  const cBudgetGraphValidate=RFGraph.validate,cBudgetGraphPaste=RFGraph.paste;
  RFGraph.validate=(board,defs,boards=model.canvas?.boards||[])=>cBudgetGraphValidate(board,defs,boards);
  RFGraph.paste=(board,data,uid,defs,boards=model.canvas?.boards||[])=>cBudgetGraphPaste(board,data,uid,defs,boards);
  variable=function(id){const b=cBudgetBinding(id);return b?{id,name:b.name,domain:b.value.scope==='player'?'player':cBudgetGlobal()?'world':cBudgetKind(b)||'block'}:cBudgetOldVariable(id);};
  document.addEventListener('change',event=>{const el=event.target;if(!el.hasAttribute?.('data-c-budget')&&!el.hasAttribute?.('data-c-budget-value'))return;const n=cCurrent();if(!n?.mounts?.budget)return;event.stopImmediatePropagation();el.setCustomValidity('');const b=clone(n.mounts.budget);if(el.dataset.cBudget)b[el.dataset.cBudget]=el.type==='checkbox'?el.checked:el.value.trim();else b.value[el.dataset.cBudgetValue]=el.type==='number'?numberFrom(el):el.value;try{cValidateTriggerMounts({...n,mounts:{...n.mounts,budget:b}});}catch(error){el.setCustomValidity(error.message);el.reportValidity();return;}cCommit(()=>{n.mounts.budget=b;if(el.dataset.cBudget!=='display')delete cBoard().triggerRuntime;});},true);
  cRead.resumeTrigger=function(n,event){
    if(!n.mounts?.budget?.enabled)return cBudgetOldResume(n,event);
    if(event!=='tick'||n.mounts.timer?.mode!=='delay'||!n.mounts.timer.enabled)return null;
    for(const [key,state]of Object.entries(cBoard().triggerRuntime||{}))if(key.startsWith('budget:action:'+n.id+':')&&state.budgetGate===2&&state.due!==undefined&&(cPhysicalTrigger(n)||cPotionTrigger(n)?cTriggerPreviewMatches(n,state):state.actor===model.actor))
      return {key,priority:state.priority??-1,owner:state.owner,recheckPrefix:false};
    return null;
  };
  cRead.acceptTriggerEvent=function(n,event,priority=-1,owner='',resume=null){
    if(!resume&&!n._sequence&&!RFGraph.inputKeyMatches(n,event,cBoard().simKeyCode??71))return false;
    if(!n.mounts?.budget?.enabled)return cBudgetOldAccept(n,event,priority,owner,resume);
    cValidateTriggerMounts(n);const b=cBoard(),binding=n.mounts.budget,now=b.timerElapsed??0,directActor=cBudgetGlobal()||cBudgetKind(binding)==='item',identity=directActor?{participant:model.actor,actor:model.actor,actualEvent:event,...(cPotionTrigger(n)?{target:cPotionPreviewTarget(n,event),potionLane:true}:{})}:cPhysicalIdentity(n,event),key=resume?.key||'budget:action:'+n.id+':'+owner+':'+JSON.stringify([identity.participant,identity.target]);
    let previous=cTriggerTransitions?.get(key)||b.triggerRuntime?.[key],next={...previous};
    if(previous&&previous.budgetGate!==2)throw Error('此计时模拟保留了旧版“先点后等”进度，请重置模拟后再试；草稿未修改');
    if(resume){
      if(!previous||!(cPhysicalTrigger(n)||cPotionTrigger(n)?cTriggerPreviewMatches(n,previous):previous.actor===model.actor)||previous.due===undefined)return false;
      const range=n.mounts.range,inside=range?.enabled?RFGraph.inRegion(range.region,cRead):true;
      if(inside===null&&n.mounts.timer.exit==='cancel')return false;
      if(inside===false&&n.mounts.timer.exit==='cancel'){delete next.due;if(cTriggerTransitions)cTriggerTransitions.set(key,next);return false;}
      if(now<previous.due)return false;
      delete next.due;if(cTriggerTransitions)cTriggerTransitions.set(key,next);cPhysicalRecord(n,event,next.owner,next);return true;
    }
    if(previous?.due!==undefined)return false;
    // A physical item's existing queue is exclusive across holders, unlike a global rule.
    if(cBudgetKind(binding)==='item'&&!cPotionTrigger(n)&&Object.entries(b.triggerRuntime||{}).some(([k,s])=>k.startsWith('budget:action:'+n.id+':')&&s.due!==undefined))return false;
    if(cPhysicalTrigger(n)&&Object.entries(b.triggerRuntime||{}).some(([k,s])=>k.startsWith('budget:action:'+n.id+':')&&s.due!==undefined&&s.participant===identity.participant))return false;
    if(!resume){if(!(n.events||[n.event]).includes(event)||!RFTriggerMounts.acceptsTime(n.mounts,b.worldDayTime??0)||n.mounts.range?.enabled&&RFGraph.inRegion(n.mounts.range.region,cRead)!==true||!cRead.acceptTrigger({...n,event})||cPhysicalSampleDuplicate(n,event,previous))return false;if(cEntityTrigger(n)&&!cEntityAudienceAccepted(n,event,null))return false;if(cBlockTrigger(n)){const p=cBlockPlayers(n);if(p.mode==='user'&&identity.target!==identity.actor||p.mode==='range'&&RFGraph.inRegion(p.region,cRead)!==true)return false;}if(binding.value.scope==='player'&&!identity.participant)return false;
      const sequence=RFGraph.sequencePlans(b).involved.has(n.id),balance=RFTimeBudget.advance(binding.value,sequence?cBudgetBefore(binding,cBudgetKey(binding,'actor',identity.participant)):cBudgetState(binding,cBudgetKey(binding,'actor',identity.participant)),now);if(!RFTimeBudget.ready(binding.value,balance))return false;
      const step=RFGraph.combinationStep(n.events?n:{...n,events:[n.event],eventMode:'any'},event,now,directActor?event+':input:'+(b.simulationSerial??0):cPhysicalInputToken(n,event),previous,b.simKeyCode??71);next={...step.next,waiting:step.fire,priority,owner,budgetGate:2,...identity};cPhysicalSample(n,event,next,previous);
    }
    let fire=false;if(next.waiting){const balanceKey=cBudgetKey(binding,'actor',next.participant),spent=RFTimeBudget.debit(binding.value,RFGraph.sequencePlans(b).involved.has(n.id)?cBudgetBefore(binding,balanceKey):cBudgetState(binding,balanceKey),now);if(spent.accepted){fire=true;next.waiting=false;if(n.mounts.timer?.enabled&&n.mounts.timer.mode==='delay'){next.due=now+n.mounts.timer.ticks*({tick:1,second:20,day:24000}[n.mounts.timer.unit]);if(!Number.isSafeInteger(next.due))throw Error('储量延迟时长超出可表示范围');fire=false;}if(RFGraph.sequencePlans(b).involved.has(n.id))cBudgetSequencePay(binding,next.participant);else cBudgetSave(binding,balanceKey,spent.next);}}
    next.waiting=false;if(cTriggerTransitions)cTriggerTransitions.set(key,next);if(fire)cPhysicalRecord(n,event,next.owner,next);return fire;
  };
