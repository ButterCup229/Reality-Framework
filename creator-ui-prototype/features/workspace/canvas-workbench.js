  // Presentation state is deliberately not part of a published rule or saved draft.
  let cWorkspaceMode='edit',cWorkspaceBoard=null,cGameTestReturn='database';
  const cTestSections=new Set(['roles','values']);
  function cWorkspaceTabs(){
    if(cWorkspaceBoard!==cBoard().id){cWorkspaceBoard=cBoard().id;cWorkspaceMode='edit';}
    return '';
  }
  function cWorkspaceApply(){
    const testing=cWorkspaceMode==='test';
    $('c-authoring').hidden=testing;$('c-workbench').hidden=!testing;
    const b=cBoard(),entry=RFGraph.componentEntry(cRulePart(b)),rule=['world','player'].includes(entry?.kind);
    for(const control of root.querySelectorAll('#rf-canvas-app [data-c-publish],#rf-canvas-app [data-c-deliver],#rf-canvas-app .rf-form-tabs'))control.hidden=testing||rule&&control.hasAttribute('data-c-deliver');
    const label=root.querySelector('.rf-c-context>span');if(label)label.textContent=testing?'模拟测试':'画板编辑';
    for(const button of root.querySelectorAll('[data-c-workspace]')){button.dataset.cWorkspace=testing?'edit':'test';button.textContent=testing?'← 返回制作画板':'测试区';button.setAttribute('aria-controls',testing?'rf-c-authoring':'rf-c-workbench');}
  }
  function cSwitchWorkspace(mode){
    if(!['edit','test'].includes(mode))return;
    cWorkspaceMode=mode;cHideMenu();cCancelWire();cPending=null;cWorkspaceApply();
    if(mode==='edit'){cDraw();if(!cFitted.has(cBoard().id)){cFitted.add(cBoard().id);requestAnimationFrame(cFit);}}
    else {cSimFields();cPreview();}
  }
  document.addEventListener('change',event=>{const el=event.target;if(!el.hasAttribute('data-c-preview-player')||!root.contains(el))return;event.stopImmediatePropagation();cCommit(()=>{cBoard().previewPlayerIds??={};cBoard().previewPlayerIds[el.dataset.cPreviewPlayer]=el.value.trim();},true);},true);
  function cTestGroup(id,title,body){return `<details class="rf-c-test-group" data-c-test-section="${id}" ${cTestSections.has(id)?'open':''}><summary>${title}</summary><div class="rf-c-test-fields">${body}</div></details>`;}
  function cTestModeTabs(mode){return `<div class="rf-c-workspace-tabs" aria-label="测试方式"><button type="button" data-c-test-mode="simulation" aria-pressed="${mode==='simulation'}" ${cBoard()?'':'disabled'}>草稿模拟</button><button type="button" data-c-test-mode="game" aria-pressed="${mode==='game'}">游戏联调</button></div>`;}
  function cRenderGameTest(){
    if(model.view!=='test')return false;
    $('object-view').hidden=true;$('database-view').hidden=true;$('rules-view').hidden=false;
    root.querySelector('.rf-shell > .rf-inspector').hidden=true;root.querySelector('.rf-shell').classList.add('rf-collection');
    $('rules-view').innerHTML=`<section id="rf-c-game-workbench"><header class="rf-c-test-heading"><div><h2>测试区</h2><p>游戏联调会操作实际游戏；读取是只读，发布与修改需要明确确认。</p></div><button type="button" data-c-test-return>← ${cGameTestReturn==='canvas'&&cBoard()?'返回制作画板':'返回数值数据库'}</button></header>${cTestModeTabs('game')}<div id="rf-c-game-test-panels"></div></section>`;
    renderDatabaseValues();renderDatabaseRules();return true;
  }
  function cSwitchTestMode(mode){
    if(mode==='game'){if(model.view!=='test')cGameTestReturn=model.view==='canvas'?'canvas':'database';model.view='test';cHideMenu();cCancelWire();cPending=null;render();persist();}
    else if(mode==='simulation'&&cBoard()){model.view='canvas';render();cSwitchWorkspace('test');persist();}
  }
  function cWorkbench(){return `<section id="rf-c-workbench" aria-label="测试工作台" hidden>
    <header class="rf-c-test-heading"><div><h2>测试区</h2><p>草稿模拟只改变模拟数据，不修改实际游戏。切回画板继续编辑。</p></div><button type="button" data-c-action="run">执行一次</button></header>${cTestModeTabs('simulation')}
    <div class="rf-c-test-grid"><div class="rf-c-test-inputs">
    ${cTestGroup('roles','本次事件与参与者',`<label>模拟触发<select id="rf-c-event">${opts(Object.entries(cEvents),cBoard().event||'change')}</select></label><label>操作玩家（事件发起者）<select id="rf-c-actor">${opts([['a','玩家 A'],['b','玩家 B']],model.actor)}</select></label><label>本次事件作用对象 / 被显示的玩家<select id="rf-c-target">${opts(cTargetOptions(),cTargetPlayer())}</select></label><label>观看画面的玩家<select id="rf-c-observer">${opts([['a','玩家 A'],['b','玩家 B']],model.observer)}</select></label><label>模拟玩家 A 的用户名 / UUID<input data-c-preview-player="a" value="${esc(cBoard().previewPlayerIds?.a||'PlayerA')}" maxlength="36"></label><label>模拟玩家 B 的用户名 / UUID<input data-c-preview-player="b" value="${esc(cBoard().previewPlayerIds?.b||'PlayerB')}" maxlength="36"></label><p class="rf-help">这些身份只用于测试区验证玩家锁定，不会修改真实玩家。攻击时区分出手者与被命中者；受伤、饮用时目标就是本人。观看者只代表谁在看，不等于承受实际效果的人。</p><label>本次改变的数值<select id="rf-c-changed">${opts(cChangedOptions(),cBoard().changedSource?cBoard().changedSource+'|'+cBoard().changedRef:'')}</select></label>${RFGraph.playerBehaviorApplies(cBoard())?`<label>行为测试 · 目标注册 ID<input data-c-behavior-preview-id value="${esc(cBoard().behaviorTargetId||'')}" placeholder="例如 minecraft:stone、minecraft:apple"></label><p class="rf-help">移动、跳跃没有外部目标；放置检查将放下的方块注册 ID。攻击接触仍使用上面选择的目标玩家。</p>`:''}${cBoard().placedRootId?'<button data-c-action="return-held">返回手持模拟</button>':''}`)}
    ${cTestGroup('values','数值输入','<div id="rf-c-sim-values"></div><p class="rf-help">这里只有当前流程用到的模拟数值，不修改在线玩家。</p>')}
    ${cTestGroup('scene','位置、维度与可见范围',`${cRangeSimulation()}<label>事件维度<input id="rf-c-dimension" value="${esc(cBoard().simDimension||'minecraft:the_nether')}"></label><label class="rf-check"><input type="checkbox" data-c-spatial="loaded" ${cScope().loaded?'checked':''}>目标已加载（同维度）</label><label class="rf-check"><input type="checkbox" data-c-spatial="inView" ${cScope().inView?'checked':''}>目标在观看者视野内</label><label class="rf-check"><input type="checkbox" data-c-spatial="hasSight" ${cScope().hasSight?'checked':''}>观看者与目标之间无遮挡</label><label>与观看者距离<input type="number" min="0" step="any" data-c-spatial="distance" value="${cScope().distance}"></label>`)}
    ${cTestGroup('time','时间与周期',`<label>模拟 tick 间隔<input id="rf-c-ticks" type="number" min="1" value="${cBoard().simTicks||20}"></label><label>定时模拟 · 经过 tick<input id="rf-c-timer-elapsed" type="number" step="1" value="${cBoard().timerElapsed??0}"></label><label>世界累计时间（tick；每日 24000）<input id="rf-c-world-daytime" type="number" step="1" value="${cBoard().worldDayTime??0}"></label><div class="rf-actions"><button data-c-time-action="step">计时推进 20 tick</button><button data-c-time-action="reset">重新开始计时</button><button data-c-action="advance-time">模拟时间前进 20 tick</button></div>`)}
    ${cTestGroup('combat','药剂、攻击与盾牌',`<label>药剂模拟 · 目标距落点<input id="rf-c-potion-distance" type="number" step="any" value="${cBoard().potionDistance??0}"></label><label>滞留模拟 · 已经过 tick<input id="rf-c-potion-elapsed" type="number" step="any" value="${cBoard().potionElapsed??0}"></label><label>攻击模拟 · 目标起始生命<input type="number" step="any" id="rf-c-combat-health" value="${cBoard().combatHealth??20}"></label><button data-c-action="reset-combat">重置生命与耐久模拟</button><label>盾牌模拟 · 来袭伤害<input id="rf-c-incoming-damage" type="number" step="any" value="${cBoard().incomingDamage??10}"></label>`)}
    </div><section class="rf-c-test-result"><h3>模拟结果</h3><div id="rf-c-output" aria-live="polite"></div></section></div>
  </section>`;}
  document.addEventListener('click',event=>{const button=event.target.closest('[data-c-workspace]');if(!button||!root.contains(button))return;event.stopImmediatePropagation();cSwitchWorkspace(button.dataset.cWorkspace);},true);
  document.addEventListener('click',event=>{const button=event.target.closest('[data-c-test-mode],[data-c-test-return]');if(!button||button.disabled||!root.contains(button))return;event.stopImmediatePropagation();if(button.hasAttribute('data-c-test-return')){model.view=cGameTestReturn==='canvas'&&cBoard()?'canvas':'database';cWorkspaceMode='edit';render();persist();}else cSwitchTestMode(button.dataset.cTestMode);},true);
  document.addEventListener('toggle',event=>{const el=event.target;if(!el.matches?.('[data-c-test-section]')||!el.isConnected||!root.contains(el))return;if(el.open)cTestSections.add(el.dataset.cTestSection);else cTestSections.delete(el.dataset.cTestSection);},true);
