  // Event children are a presentation of the existing event list, not new runtime nodes.
  const cInspectorHelpOpen=new Set();
  function cTriggerEvents(n){return n.events||(n.event?[n.event]:[]);}
  function cTriggerGroupSummary(n){const events=cTriggerEvents(n);return !events.length?'未设置事件 · 不触发':events.length===1?'1 个事件':({any:'任意一个发生',all:'全部完成 · 顺序不限',ordered:'按子卡顺序完成'}[n.eventMode||'any'])+' · '+events.length+' 个事件';}
  const cClockUnits=[['tick','游戏 tick'],['second','游戏秒（20 tick）'],['day','游戏日（24000 tick）']];
  const cClockFactor={tick:1,second:20,day:24000};
  function cInheritedTriggerClock(n){return RFGraph.functionOutletContext(cBoard(),n)?.source.ability==='tick';}
  function cMergedTriggerClock(n){return !n.events&&n.event==='tick'&&n.mounts?.timer?.mode==='interval'&&!cInheritedTriggerClock(n);}
  function cTriggerClock(n){
    if(cMergedTriggerClock(n)&&n.mounts.timer.enabled)return {amount:n.mounts.timer.ticks,unit:n.mounts.timer.unit};
    const unit=Object.hasOwn(cClockFactor,n.tickUnit)?n.tickUnit:'tick';return {amount:(n.ticks??20)/cClockFactor[unit],unit};
  }
  function cReleaseTriggerClock(n){
    if(!cMergedTriggerClock(n))return;
    const clock=cTriggerClock(n);n.ticks=clock.amount*cClockFactor[clock.unit];n.tickUnit=clock.unit;delete n.mounts.timer;
  }
  function cTriggerClockSummary(n){const clock=cTriggerClock(n);return cInheritedTriggerClock(n)?'沿用来源功能的周期':`每隔 ${clock.amount} ${{tick:'tick',second:'秒',day:'游戏日'}[clock.unit]}`;}
  function cTriggerClockEditor(n){
    if(cInheritedTriggerClock(n))return '<div class="rf-c-event-context">沿用上游定时功能的周期；请在来源功能子卡中调整。</div>';
    const clock=cTriggerClock(n);return `<label>触发间隔<input type="number" min="${1/cClockFactor[clock.unit]}" max="${2147483647/cClockFactor[clock.unit]}" step="any" data-c-combination="ticks" value="${clock.amount}"></label><label>时间单位<select data-c-clock-unit>${opts(cClockUnits,clock.unit)}</select></label>`;
  }
  function cTriggerSubcard(n,kind,title,summary,index=null){
    const active=cTriggerEditing?.id===n.id&&cTriggerEditing.kind===kind&&(kind!=='event'||cTriggerEditing.index===index),attributes=kind==='event'?`data-c-trigger-event-select="${n.id}" data-event-index="${index}"`:`data-c-trigger-select="${n.id}" data-mount-kind="${kind}"`;
    const colorIndex=kind==='event'?index:cTriggerEvents(n).length+['range','window','timer','budget','once','restore'].indexOf(kind);
    return `<button type="button" class="rf-c-effect-summary rf-c-subcard-summary ${active?'selected':''}" style="${cSubcardStyle(colorIndex)}" data-trigger-child="${kind}" ${attributes}><span>${esc(cChildTitle(title))}</span><small>${esc(summary)}</small></button>`;
  }
  function cTriggerEventCards(n){return cTriggerEvents(n).map((event,index)=>cTriggerSubcard(n,'event',(n.eventMode==='ordered'?(index+1)+'. ':'')+cTriggerEventLabel(n,event),['key_press','key_release'].includes(event)?cInputKeyLabel(n.keyCode??71):event==='tick'?cTriggerClockSummary(n):event==='change'?(n.watchMode==='all'?'监听任意数值':(n.watches||[]).length?'已选 '+n.watches.length+' 项数值':'尚未选择监听数值'):'',index)).join('');}
  function cTriggerEventOrder(n,index){const count=cTriggerEvents(n).length;return count<2?'':`<div class="rf-c-event-order"><button type="button" data-c-event-owner="${n.id}" data-c-event-move="-1" data-event-index="${index}" ${index===0?'disabled':''} aria-label="上移事件 ${index+1}" title="上移">↑</button><button type="button" data-c-event-owner="${n.id}" data-c-event-move="1" data-event-index="${index}" ${index===count-1?'disabled':''} aria-label="下移事件 ${index+1}" title="下移">↓</button></div>`;}
  function cTriggerEventInspector(n){
    const events=cTriggerEvents(n),single=!n.events;
    if(!events.length)return '<p>尚未设置触发事件。主卡和连线保留，但这条分支不会执行；从下方添加空白子卡，再选择事件。</p>';
    let html=`<label>完成方式<select data-c-combination="mode">${opts([['single','单个事件'],['any','任意满足'],['all','全部满足（顺序不限）'],['ordered','按顺序满足']],single?'single':n.eventMode||'any')}</select></label>`;
    html+=`<p>${n.eventMode==='ordered'?'按子卡从上到下完成，可用上下箭头调顺序。':n.eventMode==='all'?'全部子卡都完成才向后执行，先后不限。':'任意一个事件发生就向后执行。'}数值变化、定时等事件可放在同一卡内，按这里选择的方式组合。每个事件的参数在对应子卡里调整。</p>`;
    if(n.events)html+=`<details class="rf-c-trigger-advanced"><summary>完成期限</summary><label>从首个事件起（tick；0 为不限）<input type="number" min="0" step="1" data-c-combination="window" value="${n.eventWindow||0}"></label></details>`;
    html+=cBlockPlayersInspector(n)+cTriggerTimingHelp(n);
    html+='<p>不同玩家各自保存组合进度，不能互相凑步骤。完成后收集下一轮；延迟期间不重复收集。每个输入都须满足前置要求；玩家／世界规则的前置数值条件变化会更新启用状态，失效后清除未完成的累计和等待。效果给谁仍由效果卡决定。</p>';
    const warning=cPhysicalLegacyWaitWarning();if(warning)html+=`<p role="alert">${esc(warning)}</p>`;
    const issues=RFGraph.triggerChainIssues(cBoard()).filter(issue=>issue.a===n.id||issue.b===n.id);if(issues.length)html+=`<p role="alert">${esc(issues[0].message)}</p>`;
    return html;
  }
  function cTriggerTimingHelp(n){
    const events=cTriggerEvents(n),global=cGlobalCombination(n),physical=cPhysicalTrigger(n);let html='';
    if(cBoard().form==='ground')html+='<p>地面物品没有玩家数值上下文，不借用原主人或附近玩家；涉及玩家的自动流程暂停。拾取后回到手持流程，保留自身数值。</p>';
    if(physical)html+='<p>自动事件不借用上次互动者；只处理明确选中的范围玩家或本对象。A、B 各自累计和等待，效果接收者仍由效果卡决定。</p>';
    if(cObjectActionInterval(n))html+='<p>动作间隔门控只接收世界累计 tick 到达间隔正整数倍时真实发生的动作；其余动作不保存，到点不补发。这不是动作后的冷却，也不是点一次等到期。每日时段、范围和当前数值仍需同时满足；需要攒够后随时使用，请挂载计时储量。</p>';
    if(events.includes('change'))html+='<p>数值变化及其延迟沿用同一条防循环连锁；到点开窗不制造数值改变。后续条件检查当前值，不保留曾经达标的资格。</p>';
    if(events.includes('sustain'))html+='<p>只在当前条件满足时续加状态；条件失效或关窗后停止续加，已有状态自然到期。手动关闭规则会撤销该规则给予的持续效果。不执行普通数值加减或主动清除。</p>';
    if(events.includes('tick')){
      if(RFConditionalClocks.plan(cBoard(),n,RFGraph))html+='<p>前置条件满足后开始完整间隔；条件持续满足时按此间隔重复，数值继续改变但仍满足不会重置。条件失效会取消本轮，重新满足后重新计时。每名玩家／每个实际对象分别计时。每日时段只限制到点后的新输入；已经接受的延迟仍按原设置结算。</p>';
      else if(global)html+='<p>全局单周期可叠加每日时段，不必改成事件组合。按世界累计 tick 的正整数倍到点；开窗不重置计时，不补发错过的周期。任意事件模式下每次周期到点都会执行一次，不是时间窗内连续通过。</p><p>游戏同刻先每天、后周期；模拟不会因经过 tick 自动发出每天事件。无需累计且无等待的纯周期不逐周期写组合进度。</p>';
      else if(physical||!n.events)html+='<p>本对象周期按真实对象的本地计时，不是全局 gameTime；先到点，再检查时段、范围与数值。等待期间不收下一轮，原到期时间不重置。</p>';
      else html+='<p>周期到点（本物品）：从原件首次被游戏观察到时计时，不是世界 gameTime。网页切换发起者表示同件物品换持有人；监听不会赋予相关能力，也不借用上次命中目标。</p>';
    }
    const sequence=RFGraph.sequencePlans(cBoard()).paths.get(n.id);if(sequence?.length>1)html+='<p>连线中的多张触发卡是先后步骤：每张完成后才开放下一张，同一动作不能跨过两步。每一步须满足前置要求；已成功消费的储量不会因后续取消退还。</p>';
    if(cPotionTrigger(n))html+='<p>药剂按原件、原使用者与每个实际命中目标分别累计和等待；周期只推进已命中过的目标，不制造新命中。</p>';
    return html;
  }
  function cTriggerEventEditor(n,index){
    const events=cTriggerEvents(n),event=events[index];if(event===undefined){cTriggerEditing=null;return cTriggerEventInspector(n);}
    const choices=n.events?cCombinationChoices(n).map(key=>[key,cTriggerEventLabel(n,key)]):cSingleEventChoices(n);
    if(!choices.some(([key])=>key===event))choices.push([event,cTriggerEventLabel(n,event)+'（当前流程不适用）']);
    let html=`<label>触发事件<select ${n.events?`data-c-combination="event" data-index="${index}"`:'data-c-field="event"'}>${opts(choices,event)}</select></label>`;
    if(['key_press','key_release'].includes(event))html+=cInputKeyEditor(n);
    if(['jump','sneak_start','sneak_end','sprint_start','sprint_end'].includes(event))html+='<p>监听实际动作的开始或结束；跳跃按成功起跳计算，不以空格代替。潜行和疾跑持续期间不会每 tick 重复触发。</p>';
    if(event==='change')html+=cWatchEditor(n);
    if(['enter','leave','world_load','weather_change'].includes(event))html+=cField('维度 ID','dimension',n.dimension||'*');
    if(event==='death_intercepted')html+='<p>「死亡 → 禁止」成功时触发。操作玩家是被拦截死亡的玩家。需要回血或切换数值时，在本触发卡后连接相应效果。</p>';
    if(event==='tick'){
      html+=cTriggerClockEditor(n);
      html+='<p>周期到点产生一次事件，不制造吃东西或攻击等动作。组合中的周期和其他子卡共同满足完成方式；需要完成后再等待，可另加“触发后等待”子卡。</p>';
    }
    if(event==='sustain')html+='<p>条件满足时续加状态；条件失效后停止续加，已有状态按剩余时间自然结束。持续检查不执行普通数值加减、清除或累计动作。</p>';
    if(['enter_range','leave_range'].includes(event))html+='<p>范围跨越本身是事件；具体区域在范围子卡设置。初次加载只建立位置基准，不补发进入或离开。</p>';
    html+='<p>这是实际事件监听，不会自动赋予食用、攻击等能力。游戏按真实动作与当前条件执行；测试区的模拟只在点击执行时推进，不会发布规则。</p>';
    return html;
  }
  function cApplyTriggerEvents(n,next,element,selectedIndex=null){
    if(cMergedTriggerClock(n)&&(next.events||next.event!=='tick')){
      const original=structuredClone(n);cReleaseTriggerClock(original);next.ticks=original.ticks;next.tickUnit=original.tickUnit;if(next.mounts)delete next.mounts.timer;
    }
    if(next.events?.length===0){delete next.events;delete next.eventMode;delete next.eventWindow;next.event='';}
    if(!cTriggerEvents(next).includes('change')){delete next.watchMode;delete next.watches;}
    cCombinationRangeMount(next);if(!cTriggerEvents(next).length&&next.mounts?.range)next.mounts.range.mode='inside';
    if(next.events?.includes('tick'))next.ticks??=20;
    try{RFGraph.combinationConfig(next);}
    catch(error){if(element?.setCustomValidity){element.setCustomValidity(error.message);element.reportValidity();}else announce(error.message);return false;}
    cCommit(()=>{delete n.events;delete n.eventMode;delete n.eventWindow;delete n.watchMode;delete n.watches;Object.assign(n,next);if(n.events&&cGlobalCombination(n))cBoard().scope='event';if(n.event==='sustain')cBoard().scope='all';delete cBoard().triggerRuntime;cTriggerEditing=selectedIndex!==null&&cTriggerEvents(n).length?{id:n.id,kind:'event',index:selectedIndex}:null;if(cSelectedSubcard?.owner===n.id&&cSelectedSubcard.kind==='event')cSelectedSubcard=cTriggerEditing?{owner:n.id,kind:'event',index:selectedIndex}:{owner:n.id,kind:'none'};});if(n.mounts?.range?.region?.dimension==='')cUseCurrentRangeDimension(n);return true;
  }
  function cTriggerAddEventMenu(n,button){
    cAddDraftChild(n);
  }
  document.addEventListener('change',event=>{
    const el=event.target;if((!el.hasAttribute('data-c-combination')&&!el.hasAttribute('data-c-clock-unit'))||model.view!=='canvas')return;event.stopImmediatePropagation();
    const n=cCurrent();if(n?.type!=='trigger')return;const next=structuredClone(n),kind=el.dataset.cCombination;el.setCustomValidity?.('');
    if(kind==='mode'){
      if(el.value==='single'){if(cTriggerEvents(n).length>1){el.setCustomValidity('先删除多余事件子卡，再使用单个事件；不会自动删除你的配置');el.reportValidity();return;}delete next.events;delete next.eventMode;delete next.eventWindow;}
      else {if(!cCombinationChoices(n).includes(n.event)){el.setCustomValidity('此事件不能累计组合；原配置未修改');el.reportValidity();return;}next.events=[...cTriggerEvents(n)];next.eventMode=el.value;next.eventWindow??=0;}
    }else if(kind==='event'){next.events=[...n.events];next.events[Number(el.dataset.index)]=el.value;next.event=next.events[0];}
    else if(kind==='ticks'||el.hasAttribute('data-c-clock-unit')){
      const clock=cTriggerClock(n),amount=kind==='ticks'?numberFrom(el,{positive:true}):clock.amount,unit=el.hasAttribute('data-c-clock-unit')?el.value:clock.unit;if(amount===null)return;
      const ticks=amount*cClockFactor[unit];if(!Number.isSafeInteger(ticks)||ticks<1||ticks>2147483647){el.setCustomValidity('间隔换算后必须是 1–2147483647 的整数 tick');el.reportValidity();return;}
      next.ticks=ticks;next.tickUnit=unit;if(cMergedTriggerClock(next))delete next.mounts.timer;
    }
    else {const value=numberFrom(el,{integer:true});if(value===null)return;next.eventWindow=value;}
    cApplyTriggerEvents(n,next,el,cTriggerEditing?.kind==='event'?cTriggerEditing.index:null);
  },true);
  document.addEventListener('click',event=>{
    const button=event.target.closest('[data-c-trigger-event-select],[data-c-event-add],[data-c-event-move],[data-c-event-remove]');if(!button||model.view!=='canvas'||button.disabled)return;event.stopImmediatePropagation();
    const owner=button.dataset.cTriggerEventSelect||button.dataset.cEventOwner,n=owner?cBoard().nodes.find(node=>node.id===owner):cCurrent();if(n?.type!=='trigger')return;
    if(button.dataset.cTriggerEventSelect){cRememberSubcard(button);const index=Number(button.dataset.eventIndex),close=button.hasAttribute('data-c-event-toggle')&&cTriggerEditing?.id===n.id&&cTriggerEditing.kind==='event'&&cTriggerEditing.index===index;cDraftEditing=null;cSkinEditing=null;cSelected=new Set([n.id]);cSelectedEdge=null;cTriggerEditing=close?null:{id:n.id,kind:'event',index};cDraw();cInspector();return;}
    if(button.hasAttribute('data-c-event-add')){cTriggerAddEventMenu(n,button);return;}
    const events=[...cTriggerEvents(n)],index=Number(button.dataset.eventIndex??button.dataset.cEventRemove);let selected=cTriggerEditing?.kind==='event'?cTriggerEditing.index:null;
    if(button.hasAttribute('data-c-event-move')){const to=index+Number(button.dataset.cEventMove);if(to<0||to>=events.length)return;[events[index],events[to]]=[events[to],events[index]];if(selected===index)selected=to;else if(selected===to)selected=index;}
    else {events.splice(index,1);if(selected!==null)selected=events.length?Math.min(selected>index?selected-1:selected,events.length-1):null;}
    const next={...structuredClone(n),events,event:events[0]||''};if(cApplyTriggerEvents(n,next,null,selected)&&button.hasAttribute('data-c-event-remove'))cSelectedSubcard={owner:n.id,kind:'none'};
  },true);
  function cFoldInspectorDescriptions(n){
    if(!n)return;const inspector=$('c-inspector');
    const paragraphs=[...inspector.querySelectorAll('p,.rf-help')].filter(el=>!el.closest('.rf-c-inspector-help,.rf-c-effect-help,[role="alert"],.rf-c-error,.rf-error,.rf-warning,[data-c-keep-visible]')&&!el.querySelector('input,button,select,textarea,a'));
    if(!paragraphs.length)return;
    const key=cBoard().id+':'+n.id+':'+(cTriggerEditing?.id===n.id?cTriggerEditing.kind+':'+(cTriggerEditing.index??''):'main');
    const details=document.createElement('details');details.className='rf-c-inspector-help';details.dataset.cInspectorHelp=key;details.open=cInspectorHelpOpen.has(key);
    const summary=document.createElement('summary');summary.textContent='作用说明';details.append(summary);for(const paragraph of paragraphs)if(!paragraphs.some(other=>other!==paragraph&&other.contains(paragraph)))details.append(paragraph);inspector.append(details);
  }
  document.addEventListener('toggle',event=>{const key=event.target.dataset?.cInspectorHelp;if(!key||!event.target.isConnected)return;if(event.target.open)cInspectorHelpOpen.add(key);else cInspectorHelpOpen.delete(key);},true);
  const cEventBaseInspector=cInspector;
  cInspector=function(){const n=cCurrent();if(!cSelectedEdge&&cObjectOwner(n))$('c-inspector').innerHTML=cObjectGroupInspector(n);else if(!cSelectedEdge&&n?.type==='check')$('c-inspector').innerHTML=cCheckGroupInspector(n);else if(!cSelectedEdge&&n?.type==='trigger')$('c-inspector').innerHTML=cTriggerGroupInspector(n);else cEventBaseInspector();cFoldInspectorDescriptions(n);};

  const cKeyboardCodes={Space:32,Quote:39,Comma:44,Minus:45,Period:46,Slash:47,Semicolon:59,Equal:61,BracketLeft:91,Backslash:92,BracketRight:93,Backquote:96,Escape:256,Enter:257,Tab:258,Backspace:259,Insert:260,Delete:261,ArrowRight:262,ArrowLeft:263,ArrowDown:264,ArrowUp:265,PageUp:266,PageDown:267,Home:268,End:269,CapsLock:280,ScrollLock:281,NumLock:282,PrintScreen:283,Pause:284,NumpadDecimal:330,NumpadDivide:331,NumpadMultiply:332,NumpadSubtract:333,NumpadAdd:334,NumpadEnter:335,NumpadEqual:336,ShiftLeft:340,ControlLeft:341,AltLeft:342,MetaLeft:343,ShiftRight:344,ControlRight:345,AltRight:346,MetaRight:347,ContextMenu:348};
  for(let i=0;i<26;i++)cKeyboardCodes['Key'+String.fromCharCode(65+i)]=65+i;
  for(let i=0;i<10;i++){cKeyboardCodes['Digit'+i]=48+i;cKeyboardCodes['Numpad'+i]=320+i;}
  for(let i=1;i<=25;i++)cKeyboardCodes['F'+i]=289+i;
  const cInputKeyChoices=Object.entries(cKeyboardCodes).map(([code,key])=>[key,({Space:'空格',Enter:'回车',Escape:'Esc',ShiftLeft:'左 Shift',ShiftRight:'右 Shift',ControlLeft:'左 Ctrl',ControlRight:'右 Ctrl',AltLeft:'左 Alt',AltRight:'右 Alt'}[code]||code.replace(/^Key|^Digit/,''))]).sort((a,b)=>a[0]-b[0]);
  function cInputKeyLabel(key){return cInputKeyChoices.find(([id])=>id===key)?.[1]||'按键 '+key;}
  function cInputKeyEditor(n){return '<label>指定按键<select data-c-input-key>'+opts(cInputKeyChoices,n.keyCode??71)+'</select></label><button type="button" data-c-record-key>点击后按键录入</button><p>只在游戏画面监听；聊天、背包和失焦时暂停。按住只算一次，松开后可再次触发。此卡的按下／松开使用同一个键；多个不同按键可建多张触发卡，并按连线依次触发。原有游戏按键仍正常工作。手持物品流程仅监听主手这件物品。</p>';}
  let cRecordingKey=null;
  document.addEventListener('change',event=>{const el=event.target;if(!el.hasAttribute('data-c-input-key')&&!el.hasAttribute('data-c-sim-key'))return;event.stopImmediatePropagation();const key=Number(el.value);if(!RFGraph.validInputKey(key))return;if(el.hasAttribute('data-c-sim-key')){cBoard().simKeyCode=key;cPreview();return;}const n=cCurrent();if(n?.type==='trigger')cCommit(()=>{n.keyCode=key;delete cBoard().triggerRuntime;});},true);
  document.addEventListener('click',event=>{const button=event.target.closest('[data-c-record-key]');if(!button)return;event.stopImmediatePropagation();const n=cCurrent();if(n?.type!=='trigger')return;cRecordingKey={board:cBoard().id,node:n.id};button.textContent='请按一个键（Esc 取消）';},true);
  document.addEventListener('keydown',event=>{if(!cRecordingKey)return;event.preventDefault();event.stopImmediatePropagation();const recording=cRecordingKey;cRecordingKey=null;if(event.code==='Escape'){cInspector();return;}const key=cKeyboardCodes[event.code],n=cBoard().id===recording.board?cBoard().nodes.find(n=>n.id===recording.node):null;if(n&&RFGraph.validInputKey(key))cCommit(()=>{n.keyCode=key;delete cBoard().triggerRuntime;});else cInspector();},true);
  const cInputBaseSimFields=cSimFields;
  cSimFields=function(){cInputBaseSimFields();if(!['key_press','key_release'].includes(cBoard().event))return;const box=$('c-sim-values');if(box)box.insertAdjacentHTML('afterbegin','<label>模拟按键<select data-c-sim-key>'+opts(cInputKeyChoices,cBoard().simKeyCode??71)+'</select></label>');};
