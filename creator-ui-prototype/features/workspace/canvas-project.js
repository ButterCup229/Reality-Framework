
  // One-time, lossless source import. Thereafter graph nodes own authored configuration.
  const cVisual=n=>['glow','value','hide','appearance'].includes(n.effect);
  
  
  
  
  function cOwnerBoard(b=cBoard()){return model.canvas.boards.find(x=>x.ownerId&&x.ownerId===b.ownerId&&x.form==='held')||b;}
  function cSelfBag(id){const b=cBoard();if(variable(id)?.domain==='block'&&b.placedRootId){const n=b.nodes.find(n=>n.id===b.placedRootId);if(n)return n.values??={};}if(variable(id)?.domain==='item'&&b.kind==='block'&&b.sourceBoardId){const source=model.canvas.boards.find(x=>x.id===b.sourceBoardId);if(source)return cOwnerBoard(source).values;}return cOwnerBoard().values;}
  function cTargetPlayer(){return ['potion_drink','hurt'].includes(cBoard().event)||typeof cBlockPreviewUsesUser==='function'&&cBlockPreviewUsesUser()?model.actor:cBoard().targetPlayer||'b';}
  function cTargetOptions(){return [['a','玩家 A'],['b','玩家 B'],...(cBoard().nodes.some(n=>n.type==='object'&&n.kind==='item')?[['entity','生物目标（模拟）']]:[])];}
  function cTargetLabel(){return cTargetPlayer()==='entity'?'生物目标':'玩家 '+cTargetPlayer().toUpperCase();}
  function cScope(){return {loaded:true,inView:true,hasSight:true,distance:10,...cBoard().spatial};}
  function cVisualReason(n){if(!cVisual(n))return '';const context=cScope();if(!context.loaded)return '目标未加载';if((n.range||'loaded')==='view'&&!context.inView)return '目标不在视野';if(n.range==='distance'&&context.distance>(n.distance??32))return '目标超出显示距离';if(n.requireSight===true&&!context.hasSight)return '目标被遮挡（此效果要求无遮挡）';return '';}
  function cEventDisplayEditor(n){return `<h3>事件产生的显示</h3>${cField('保持 tick（20 tick 约 1 秒；0 为保持）','displayTicks',n.displayTicks??200,'number')}<p>前面的检查读取本次规则玩家／世界，触发成功后将显示附在这名玩家身上。再次执行本卡会更新并重新计时；0 表示保持到本卡再次更新或规则重新发布／停用。不是给观看者施加真实状态，观看也不会重复执行数值效果。显示数值读取该玩家的当前值。</p>${n.effect==='appearance'?'<p>皮肤对跟踪到此玩家的观看者可见。随机来源在每次真实事件时重抽；查看、转镜头不会重抽。</p>':`<label>哪些观看者能看见<select data-c-field="range">${opts([['view','目标进入观看者视野'],['loaded','目标在已加载范围（可在身后）'],['distance','目标在指定距离内']],n.range||'loaded')}</select></label>${n.range==='distance'?cField('距离（格）','distance',n.distance??32,'number'):''}<label class="rf-check"><input type="checkbox" data-c-field="requireSight" ${n.requireSight===true?'checked':''}>要求观看者与目标之间无遮挡</label><p>视野与遮挡分别判断，未勾选可隔墙显示。事件分支不能用观看者数值决定实际副作用；按观看者资格显示请并联只读显示分支。</p>`}<p>网页模拟展示本次事件会产生的输出；保持倒计时与真实在线皮肤由游戏服务端执行。</p>`;}
  function cScopeEditor(n){if(n.effect!=='hide'&&RFGraph.playerDisplayNode(n)&&RFGraph.playerDisplayMode(cBoard(),n)==='event')return cEventDisplayEditor(n);if(n.effect==='appearance')return '<p class="rf-help">皮肤对已加载目标生效；观看资格由前面的检查卡决定，不使用发光轮廓的视锥／遮挡开关。</p>'+((n.range&&n.range!=='loaded'||n.requireSight)?'<button type="button" data-c-skin-scope-reset>清除不支持的皮肤显示范围设置</button>':'');if(['behavior','inventory'].includes(n.effect))return '';if(!cVisual(n))return '<p>这是实际属性 / 数值输出，不受观看者镜头朝向限制。</p>';return `<h3>显示范围</h3><label>显示范围<select data-c-field="range">${opts([['view','目标进入观看者视野'],['loaded','目标在已加载范围（可在身后）'],['distance','目标在指定距离内']],n.range||'loaded')}</select></label>${n.range==='distance'?cField('距离（格）','distance',n.distance??32,'number'):''}<label class="rf-check"><input type="checkbox" data-c-field="requireSight" ${n.requireSight===true?'checked':''}>要求观看者与目标之间无遮挡</label><p>每位观看者分别判断距离、视野与遮挡。</p>`;}
  const cPropNames={attitude:'对当前玩家的态度',appearance:'物品样式 / 模型资源 ID',handSkin:'玩家手中皮肤 / 材质 ID',edible:'可以吃',food:'饱食度',damage:'伤害',durability:'耐久',visible:'可以看到',interactable:'可以选中 / 触碰互动',passable:'可以穿过',unbreakable:'无法破坏',hardness:'硬度',container:'可以打开容器',drop:'掉落（inherit 为默认、none 为无）',health:'生命'};
  function cContainerEditor(n){return `<h3>此分支首次打开时的内容</h3><p class="rf-help">每个实际放下的箱子、每位玩家、每个容器分支分别存放。仅第一次打开时生成这里的内容；切换数值、重新打开或修改模板，都不会重刷已有库存。拆掉箱子后，所有玩家和历史分支尚存的物品全部掉落，包括离线玩家；未打开过的分支不会凭空生成。游戏目前接通的是方块容器，背包容器功能尚未接通。</p>${n.slots.map((s,i)=>`<div class="rf-c-condition"><label>格号（1–27）<input data-c-slot="${i}" data-key="slot" type="number" min="1" max="27" value="${s.slot+1}"></label><label>物品 ID<input data-c-slot="${i}" data-key="item" value="${esc(s.item)}"></label><label>数量（不超过物品单格堆叠上限）<input data-c-slot="${i}" data-key="count" type="number" min="1" value="${s.count}"></label><button data-c-remove-slot="${i}">移除此格</button></div>`).join('')}<button data-c-action="add-slot">＋ 配置一个空格</button>`;}
  function cPropertiesEditor(n){if(n.type==='object')return '';return cPlayerSkinEditor(n)+(n.kind==='player'?'':cAssetEditor(n))+`<h3>对象外观</h3>${Object.entries(n.props||{}).filter(([k])=>['appearance','handSkin'].includes(k)).map(([k,v])=>`<label>${k==='appearance'&&n.kind==='entity'?'生物外观 ID':cPropNames[k]||k}<input data-c-prop="${k}" type="text" value="${esc(v)}"></label>`).join('')}`;}
  function cPlacementEditor(){return '<p>放置内容已移入当前画板，请编辑放置功能卡后面的方块对象。</p>';}
  function cInitEffect(n){
    if(['native_value','attribute','damage','heal'].includes(n.effect))cNativeDefaults(n);
    if(cVisual(n)&&cBoard().nodes.some(o=>o.type==='object'&&o.kind==='item'))n.target='actor';
    if(n.effect==='peek'){n.target='self';n.peekOverrides??=[];}
    if(n.effect==='hide'){n.target='target';n.hideTargetMode??='target';}
    if(n.effect==='appearance'){n.range='loaded';n.requireSight=false;}
    if(n.effect==='game_sound')cGameSoundDefaults(n);if(n.effect==='voice')cVoiceDefaults(n);if(n.effect==='screen')cScreenDefaults(n);
    if(['audio','video','animation','scene_entry','image','bgm','media_control'].includes(n.effect))cMediaDefaults(n);
    if(n.effect==='inventory'){n.target='actor';n.inventoryProfile??='';n.inventoryDeath??=cInventoryDeathDefault();}
    if(n.effect==='behavior'){n.target='actor';n.behaviorAction??='break_block';n.behaviorDecision??='deny';if(cBoard().nodes.some(o=>o.type==='object'&&o.kind==='item')){n.behaviorMode='timed';n.behaviorTicks??=200;}}
    if(n.effect==='status'){n.text='minecraft:strength';n.value=1;n.duration=200;}
    if(n.effect==='properties'){n.kind=cBoard().kind&&['item','block','entity'].includes(cBoard().kind)?cBoard().kind:'item';n.props??=props(n.kind);n.slots??=[];n.target='self';}
    if(n.effect==='placement'){n.links??=[];n.choice??=null;n.target='self';}
  }
  function cImportNavigation(){if(!cEnsure())return;if(model.view==='object'){if(!object()){model.view='library';return;}const b=cObjectBoard(object(),model.form);model.canvas.boardId=b.id;cSelected.clear();cSelectedEdge=null;model.view='canvas';}if(model.view==='canvas'){const b=cBoard();if(!b||b.inlineArchive||b.placementOnly){model.view='library';return;}if(b.ownerId){model.objectId=b.ownerId;model.form=b.form;}}}


  cRead.acceptEffect=n=>!cVisualReason(n);
  cRead.acceptTrigger=n=>(!['enter','leave'].includes(n.event)&&!RFGraph.globalCombination(cBoard())||!n.dimension||n.dimension==='*'||n.dimension===(cBoard().simDimension||'minecraft:the_nether'))&&(n.event!=='tick'||cBoard().edges.some(e=>e.to===n.id&&cBoard().nodes.find(f=>f.id===e.from)?.ability==='tick')||(n.ticks||20)===(cBoard().simTicks||20));
  function cProjectChange(el){
    const b=cBoard(),n=cCurrent();
    if(['rf-c-potion-distance','rf-c-potion-elapsed'].includes(el.id)){const v=numberFrom(el);if(v!==null)cCommit(()=>b[el.id==='rf-c-potion-distance'?'potionDistance':'potionElapsed']=v,true);return true;}
    if(el.id==='rf-c-incoming-damage'){const v=numberFrom(el);if(v!==null)cCommit(()=>b.incomingDamage=v,true);return true;}
    if(el.id==='rf-c-combat-health'){const value=numberFrom(el);if(value!==null)cCommit(()=>{b.combatHealth=value;delete b.combatPreview;},true);return true;}
    if(el.id==='rf-c-target'){b.targetPlayer=el.value;cLastResult='';render();persist();return true;}
    if(el.hasAttribute('data-c-spatial')){const v=el.type==='checkbox'?el.checked:numberFrom(el);if(v!==null&&!(el.type==='number'&&v<0)){b.spatial={...cScope(),[el.dataset.cSpatial]:v};cLastResult='';cDraw();cPreview();persist();}return true;}
    if(el.id==='rf-c-dimension'||el.id==='rf-c-ticks'){const v=el.id==='rf-c-ticks'?numberFrom(el,{integer:true,positive:true}):el.value.trim();if(v!==null&&v!==''){b[el.id==='rf-c-ticks'?'simTicks':'simDimension']=v;cDraw();cPreview();persist();}return true;}
    if(el.hasAttribute('data-c-prop')&&n?.type==='object'){const v=el.type==='checkbox'?el.checked:el.type==='number'?numberFrom(el):el.value.trim();if(v!==null&&v!==''&&n.props[el.dataset.cProp]!==v)cCommit(()=>n.props[el.dataset.cProp]=v,false);return true;}
    if(el.hasAttribute('data-c-slot')&&n?.type==='function'&&n.ability==='container'){const slot=n.slots[Number(el.dataset.cSlot)],key=el.dataset.key,v=key==='item'?el.value.trim():numberFrom(el,{integer:true,positive:true});if(v===null)return true;if(key==='slot'&&(v>27||n.slots.some(x=>x!==slot&&x.slot===v-1))||key==='item'&&!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(v)){el.setCustomValidity('格号不能重复且必须为 1–27；物品请填写完整 ID');el.reportValidity();return true;}cCommit(()=>slot[key]=key==='slot'?v-1:v,true);return true;}
    return false;
  }
  function cProjectClick(button,act){
    const n=cCurrent(),b=cBoard();
    if(act==='reset-combat'){cCommit(()=>delete b.combatPreview);return true;}
    if(button.hasAttribute('data-c-remove-slot')){cCommit(()=>n.slots.splice(Number(button.dataset.cRemoveSlot),1));return true;}
    if(button.hasAttribute('data-c-remove-flow')){cCommit(()=>{n.links=n.links.filter(l=>l.id!==button.dataset.cRemoveFlow);if(n.choice===button.dataset.cRemoveFlow)n.choice=null;});return true;}
    if(act==='add-slot'){const index=Array.from({length:27},(_,i)=>i).find(i=>!n.slots.some(s=>s.slot===i));if(index!==undefined)cCommit(()=>n.slots.push({slot:index,item:'minecraft:apple',count:1}));return true;}
    if(act==='independent-ground'){cCommit(()=>{const source=model.canvas.boards.find(x=>x.id===b.inheritBoardId);if(!source)return;const visual=source.nodes.filter(n=>n.type==='object'||n.type==='check'||n.type==='function'&&cIsPassive(n));const copied=RFGraph.paste(b,RFGraph.copy(source,visual.map(n=>n.id)),uid,model.variables);b.nodes=copied.nodes;b.edges=copied.edges;delete b.inheritBoardId;});return true;}
    return false;
  }
  async function cRunProject(){
    if(cBoard().enabled!==false&&RFGraph.playerInventoryApplies(cBoard())){cInventoryPreview();return;}if(cBoard().enabled!==false&&RFGraph.playerBehaviorApplies(cBoard())&&!RFGraph.playerDisplayApplies(cBoard())){cBehaviorPreview();return;}
    if(cBoard().enabled===false){announce('此流程已停用，请先启用');return;}
    const chain=RFGraph.triggerChainIssues(cBoard())[0];if(chain){cLastResult='未执行：'+chain.message;announce(cLastResult);cPreview();return;}
    const scriptFlowError=RFGraph.scriptFlowError(cBoard());if(scriptFlowError){cLastResult='未执行：'+scriptFlowError;announce(cLastResult);cPreview();return;}
    const periodicError=RFGraph.periodicCombinationError(cBoard());if(periodicError){cLastResult='未执行：'+periodicError;announce(cLastResult);cPreview();return;}
    if(cBoard().form==='ground'&&(cBoard().inheritBoardId||!['tick','enter_range','leave_range','change','sustain'].includes(cBoard().event))){announce('地面仅模拟自动定时、范围、数值变化及持续状态；丢出、拾取及玩家动作请在手持流程配置。沿用手持只沿用外观。');return;}
    if(cScriptBusy)return;cScriptBusy=true;const ui=root;ui.inert=true;
    const board=cBoard(),before=clone(model),actor=model.actor,lines=[],worldDone=new Set(),physicalDone=new Set(),quotaDone=new Set();let destination=null;
    const legacyWait=typeof cPhysicalLegacyWaitWarning==='function'?cPhysicalLegacyWaitWarning(board):'';if(legacyWait)lines.push(legacyWait);
    const global=RFGraph.globalCombination(board),personal=global&&board.nodes.some(n=>n.type==='trigger'&&n.events),periodic=personal&&board.nodes.some(n=>n.type==='trigger'&&n.events?.includes('tick'));
    const itemPeriodic=!board.placedRootId&&board.nodes.some(n=>n.type==='trigger'&&n.events?.includes('tick')&&['item','ground'].includes(RFGraph.periodicCombinationContext(board,n)));
    const objectPeriodic=board.nodes.some(n=>n.type==='trigger'&&n.events?.includes('tick')&&['block','entity'].includes(RFGraph.periodicCombinationContext(board,n)));
    snapshot();try{
      for(const n of board.nodes)if(n.type==='trigger')cValidateTriggerMounts(n,board);
      cTriggerTransitions=new Map();
      board.simulationSerial=(board.simulationSerial||0)+1;
      // Only the new held-item clock preview is one physical item with one current holder.
      // Keep existing A/B placement comparisons and other preview audiences unchanged.
      const actors=new Set(!itemPeriodic&&board.scope==='all'||periodic&&board.event==='tick'?['a','b']:[actor]);if(!itemPeriodic&&board.event==='tick')for(const state of Object.values(board.triggerRuntime||{}))if(!Object.hasOwn(state,'participant')&&(state.due!==undefined||state.delay?.due!==undefined)&&['a','b'].includes(state.actor))actors.add(state.actor);
      const evaluations=[];for(const who of actors){if(personal){evaluations.push({who});continue;}cPhysicalExecutions=new Map();const evaluated=await cScriptEvaluation(board,who);evaluated.physicalExecutions=[...cPhysicalExecutions.values()];cPhysicalExecutions=null;evaluations.push(evaluated);}model.actor=actor;
      if(!personal)cPrepareWorldBatch(board,evaluations);if(global&&!personal&&['tick','day'].includes(board.event)&&board.nodes.some(n=>n.type==='script'))cScriptWorldBatch(evaluations);
      if(board.event==='place'&&evaluations.length>1){const roots=evaluations.map(({result})=>RFGraph.placementStarts(board,result));if(roots.some(r=>r.length!==1)||new Set(roots.map(r=>r[0].id)).size!==1)throw Error('不同模拟玩家的放置入口不同或无效；请分别模拟，未改动方块入口和数值');}
      for(const evaluation of evaluations){const {who}=evaluation,playerBefore=personal?clone(model):null,transitionsBefore=personal?new Map(cTriggerTransitions):null,linesBefore=lines.length,quotasBefore=personal?new Set(quotaDone):null;try{const {result}=personal?await cScriptEvaluation(cBoard(),who):evaluation;model.actor=who;if(result.error||result.blocked?.length)throw Error(result.error||'本次存在冲突，未提交输出或进度');if(result.scriptErrors?.length)throw Error(result.scriptErrors.map(x=>x.message).join('；'));const object=(result.objects||[]).find(p=>['item','block','entity'].includes(p.node.kind))?.node,property=object?cResolvedObject(object).props:null;
        
        if(board.event==='break'&&property&&(property.unbreakable||property.interactable===false)){lines.push('当前变化不可挖掘互动，未执行');continue;}
        if(board.event==='place'){const starts=RFGraph.placementStarts(board,result);if(starts.length!==1){lines.push(starts.length?'多条放置分支冲突，未放置；物品保留，未执行放置成功效果':'未连接有效方块卡或当前阶段不允许放置；物品保留，未执行放置成功效果');continue;}board.placedRootId=starts[0].id;lines.push('已放置：进入方块卡「'+starts[0].name+'」，后续变化只从这里继续');}
        const worldPlan=personal?cWorldPreviewPlan(cBoard(),result):evaluation.worldChanges;cSimulateComponents(board,result,who,lines);
        cApplyQuotaEffects(result,lines,quotaDone);
        for(const {node:n} of result.chosen){if(n.effect==='world'||n._quotaInternal)continue;
          if(n._stageInternal){(board.simObjectStages??={})[n.stageGroup]=n.stageNode;lines.push('本次事件切换为「'+n.name+'」；后续触发从下一次真实事件开始');continue;}
          const physicalKey=typeof cPhysicalOutputKey==='function'?cPhysicalOutputKey(board,result,n,evaluation.physicalExecutions):null;
          if(physicalKey){const outputKey=physicalKey+':'+n.id+(n._recipientsResolved?':'+n.target:'');if(physicalDone.has(outputKey))continue;physicalDone.add(outputKey);}
          if(n.target==='world'){const outputKey=(personal?who+':':physicalKey?physicalKey+':':'')+n.id;if(worldDone.has(outputKey))continue;worldDone.add(outputKey);}
          if(typeof cBudgetEffect==='function'&&cBudgetEffect(n,lines))continue;
          if(n.effect==='screen'){lines.push(n.name+'：屏幕强度 '+Math.round(RFScreen.strength(n,cRead(n.screenSource||'actor',n.screenRef))*100)+'%；仅模拟输出，真实叠加在游戏内显示');continue;}
          if(n.effect==='behavior'){cApplyBehaviorEffect(n,lines);continue;}
          if(RFNativeAttributes.isNative(n)){lines.push(n.name+'：'+cNativeSummary(n)+'；实际结果由 MC 执行，网页不模拟原版生命／饥饿／属性');continue;}
          if(n.effect==='rotation'){lines.push(cEffectText(n));continue;}
      if(['buff','status'].includes(n.effect)){cApplyTimedEffect(n,lines);continue;}
          if(['add','set','grant','remove','revoke'].includes(n.effect)){
            const bag=cBag(n.target,n.ref),had=Object.hasOwn(bag,n.ref),owner=n.target==='self'?cBuffOwner(n.target):cRead.resolveTarget(n.target),dimension=board.simDimension||'minecraft:the_nether';
            model.canvas.grants??={};const registry=model.canvas.grants,key=owner+':'+n.ref;
            if(n.effect==='grant'){if(!had){bag[n.ref]=RFVariableBounds.clamp(model.variables?.find(v=>v.id===n.ref),n.value);if(n.temporary||board.event==='enter')registry[key]=n.grantKey||dimension;lines.push(n.name+'：已给予');}else lines.push(n.name+'：已拥有，保持原值');continue;}
            if(n.effect==='remove'||n.effect==='revoke'){if(n.effect==='remove'||registry[key]===(n.grantKey||dimension)){delete bag[n.ref];delete registry[key];for(const [buffKey,f] of Object.entries(model.canvas.buffs||{}))if(f.owner===cBuffOwner(n.target)&&f.ref===n.ref)delete model.canvas.buffs[buffKey];lines.push(n.name+'：已移除');}else lines.push(n.name+'：保留原有绑定');continue;}
            if(!had)throw Error(n.name+'：尚未绑定数值；本次输出和事件进度均保留原状');const v=RFVariableBounds.clamp(model.variables?.find(v=>v.id===n.ref),n.effect==='add'?bag[n.ref]+n.value:n.value);lines.push(n.name+'：'+bag[n.ref]+' → '+v);bag[n.ref]=v;
          }else if(n.effect==='placement'){
            const link=n.links.find(l=>l.id===n.choice);if(!link){lines.push('未指定放置流程，未放置');continue;}const next=model.canvas.boards.find(x=>x.id===link.boardId);if(next){destination=next;next.sourceBoardId=board.id;lines.push('已放置，进入 '+next.name);}
          }else if(n.effect==='appearance'&&n.skinSource==='fixed_player')lines.push(n.name+'：指定 '+n.skinPlayer+' 的皮肤；这里只模拟规则，不代表游戏皮肤已下载');else if(n.effect==='appearance'&&n.skinSource==='ysm')lines.push(n.name+'：已匹配 YSM 模型 '+n.ysmModel+'；仅模拟条件，不代表游戏内模型已加载');else if(n.effect==='appearance'&&n.skinSource==='online_random')lines.push(n.name+'：已匹配随机皮肤配置；未连接在线玩家名单，未实际抽取或换肤');else lines.push(n.name+'：已模拟');
        }
        cApplyWorldPreview(cBoard(),worldPlan,lines);}catch(error){if(!personal)throw error;model=playerBefore;cTriggerTransitions=transitionsBefore;quotaDone.clear();for(const receipt of quotasBefore)quotaDone.add(receipt);lines.splice(linesBefore);lines.push('玩家 '+who.toUpperCase()+'：'+error.message);}
      }
      if(board.event==='place'&&board.placedRootId)board.event='change';
      cBoard().triggerRuntime??={};for(const [key,next] of cTriggerTransitions)cBoard().triggerRuntime[key]=next;cTriggerTransitions=null;
      if(periodic&&board.event==='tick')cBoard().periodicSimulationTick=board.timerElapsed??0;
      // Sampling belongs to this simulated item, not its current holder or any function clock.
      // Keep it outside combination state so an intervening action cannot replay the same tick.
      if(itemPeriodic&&board.event==='tick')cBoard().itemPeriodicSimulationTick=board.timerElapsed??0;
      if(objectPeriodic&&board.event==='tick')cBoard().objectPeriodicSimulationTick=board.timerElapsed??0;
      model.actor=actor;if(destination){model.canvas.boardId=destination.id;destination.event='change';cSelected.clear();cSelectedEdge=null;}
      cLastResult=lines.join('；')||'本次无效果';
    }catch(error){model=before;cLastResult=error.message;}
    cTriggerTransitions=null;cPhysicalExecutions=null;cScriptBusy=false;ui.inert=false;render();persist();
  }
  function cStartWire(event,stage){
    const out=event.target.closest('[data-c-out]'),handle=event.target.closest('[data-c-rewire]');if(event.button!==0||!out&&!handle)return false;
    event.preventDefault();const edge=handle?cBoard().edges.find(e=>e.id===handle.dataset.cRewire):null;
    cWireDrag={from:edge?.from||out.dataset.cOut,port:edge?.port||out.dataset.port,edgeId:edge?.id||null,startX:event.clientX,startY:event.clientY,moved:false};cPending=null;stage.setPointerCapture(event.pointerId);return true;
  }
  function cMoveWire(event){
    const d=cWireDrag;if(!d)return;if(Math.hypot(event.clientX-d.startX,event.clientY-d.startY)>4)d.moved=true;
    const out=root.querySelector(`[data-c-out="${d.from}"][data-port="${d.port}"]`);if(!out)return;const a=out.getBoundingClientRect(),origin=$('c-transform').getBoundingClientRect(),z=cBoard().camera.zoom,x=(a.right-origin.left)/z,y=(a.top+a.height/2-origin.top)/z,tx=(event.clientX-origin.left)/z,ty=(event.clientY-origin.top)/z;
    cWires();$('c-wires').insertAdjacentHTML('beforeend',`<path class="wire-preview" d="M ${x} ${y} C ${x+60} ${y},${tx-60} ${ty},${tx} ${ty}"></path>`);
  }
  function cCancelWire(){cWireDrag=null;$('c-wires')?.querySelector('.wire-preview')?.remove();}
  function cFinishWire(event){
    const d=cWireDrag;cCancelWire();if(!d)return;
    if(!d.moved){if(!d.edgeId)cPending={from:d.from,port:d.port};return;}
    cIgnoreClick=Date.now()+150;const target=document.elementFromPoint(event.clientX,event.clientY)?.closest('[data-c-in]');const b=cBoard(),without={...b,edges:b.edges.filter(e=>e.id!==d.edgeId)};
    if(target){const error=RFGraph.edgeError(without,d.from,target.dataset.cIn,d.port);if(error){$('c-notice').textContent=error+'，原连线保留';cWires();return;}
      cCommit(()=>{b.edges=without.edges;b.edges.push({id:d.edgeId||uid(),from:d.from,to:target.dataset.cIn,port:d.port});cSelectedEdge=d.edgeId;});
    }else if(d.edgeId&&document.elementFromPoint(event.clientX,event.clientY)?.closest('#rf-canvas-stage')&&!document.elementFromPoint(event.clientX,event.clientY)?.closest('.rf-c-node')){cSelectedEdge=null;cCommit(()=>b.edges=without.edges);}
    else {$('c-notice').textContent='未接到入口，原有连接保持不变';cWires();}
  }
  root.addEventListener('dblclick',event=>{const edge=event.target.closest('[data-c-edge]');if(edge){event.preventDefault();cSelectedEdge=null;cCommit(()=>cBoard().edges=cBoard().edges.filter(e=>e.id!==edge.dataset.cEdge));}});
  root.addEventListener('keydown',event=>{const edge=event.target.closest('[data-c-edge]');if(edge&&['Enter',' '].includes(event.key)){event.preventDefault();cSelectedEdge=edge.dataset.cEdge;cSelected.clear();cWires();cInspector();}});
