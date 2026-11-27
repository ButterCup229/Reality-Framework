function renderDatabase(keepInputs=false){
    const rows=model.variables.filter(v=>model.dbDomain==='all'||v.domain===model.dbDomain);
    if(!keepInputs)$('database-view').innerHTML=`<div class="rf-object-heading"><div><div class="rf-eyebrow">全局定义 · 按用途分区</div><h2>数值数据库</h2></div><div class="rf-actions"><button type="button" data-c-test-mode="game">测试区</button><button type="button" id="rf-new-variable">＋ 新增数值</button></div></div><div class="rf-db-filters" aria-label="数据库分区">${[['all','全部'],...Object.entries(domains)].map(([id,name])=>`<button type="button" data-db-domain="${id}" aria-pressed="${model.dbDomain===id}">${name}</button>`).join('')}</div><div id="rf-new-variable-form" ${newVariableOpen?'':'hidden'} class="rf-new-var-form"><label>名称<input id="rf-new-var-name" placeholder="例如：温度" maxlength="30"></label><label>用于<select id="rf-new-var-domain">${opts(Object.entries(domains),model.dbDomain==='all'?'item':model.dbDomain)}</select></label><label>默认值<input id="rf-new-var-initial" type="number" step="any" value="0"></label><button type="button" id="rf-create-variable">创建数值</button></div><div id="rf-variable-rows" class="rf-variable-rows"></div><div class="rf-help">玩家、世界数值可以被不同内容引用；物品、方块、生物数值按所属类型提供，不混在一起。</div>`;
    $('variable-rows').innerHTML=rows.map(v=>`<button type="button" class="rf-variable-row" data-variable="${esc(v.id)}" aria-pressed="${v.id===model.variableId}"><span><strong>${esc(v.name)}</strong><small>${domains[v.domain]}${v.domain==='player'?(v.playerVisible===false?' · 玩家不可查看':' · 玩家可查看／固定'):''}</small></span><span>默认 ${v.initial}</span><span>${canvasUsages(v.id).length} 处卡片引用</span></button>`).join('')||'<div class="rf-empty">这个分区还没有数值。</div>';
  }

  // The authorized outer page owns the game connection; the editor only sends requests.
  const databaseRules={catalog:null,message:'从游戏打开编辑器后，可在这里控制实际规则。',pending:null,requested:false};
  const cRuleSelections=new Map();
  function cRulePart(b=cBoard()){
    if(!b)return null;const parts=RFGraph.components(b),selected=parts.filter(p=>p.nodes.some(n=>cSelected.has(n.id)));
    if(selected.length>1)return null;
    if(selected.length===1){const entry=RFGraph.componentEntry(selected[0]);if(entry)cRuleSelections.set(b.id,entry.id);return selected[0];}
    return parts.find(p=>RFGraph.componentEntry(p)?.id===cRuleSelections.get(b.id))||parts.find(p=>RFGraph.componentEntry(p)?.id===(b.primaryEntryId||b.nodes.find(n=>n.type==='object')?.id))||parts[0];
  }
  function cApplicationRow(b=cBoard(),entryId=RFGraph.componentEntry(cRulePart(b))?.id){
    if(!entryId)return null;
    return databaseRules.catalog?.rules?.find(r=>r.boardId===b?.id&&(r.entryId===entryId||!r.entryId&&entryId===(b.primaryEntryId||b.nodes.find(n=>n.type==='object')?.id)));
  }
  function cBoardApplicationRows(b=cBoard()){return (databaseRules.catalog?.rules||[]).filter(r=>r.boardId===b?.id&&r.applied!==false);}
  function cApplied(b=cBoard()){return cBoardApplicationRows(b).length>0;}
  function cRuleControlContents(b){
    const rows=cBoardApplicationRows(b),running=rows.length>0&&rows.every(r=>r.enabled),busy=!!databaseRules.pending||cDeliveryBusy;
    return `<button type="button" data-c-live-rule title="${rows.length?'开启／关闭当前画板已应用的全部规则':'请先应用到游戏'}" ${busy||!rows.length?'disabled':''}>${running?'关闭':rows.some(r=>r.enabled)?'开启全部':'开启'}</button>`;
  }
  function cSyncRuleControl(){const panel=root.querySelector('[data-c-live-rule-controls]');if(panel&&cBoard())panel.innerHTML=cRuleControlContents(cBoard());}
  function renderDatabaseRules(){
    if(model.view!=='test')return;
    let panel=$('database-rules');
    if(!panel){panel=document.createElement('section');panel.id='rf-database-rules';panel.className='rf-inspector-section';$('c-game-test-panels').append(panel);}
    const rules=databaseRules.catalog?.rules||[],groups=new Map();
    for(const rule of rules){const key=rule.boardId||rule.id;if(!groups.has(key))groups.set(key,[]);groups.get(key).push(rule);}
    const rows=[...groups.values()].map(parts=>{const applied=parts.filter(r=>r.applied!==false),board=model.canvas?.boards?.find(b=>b.id===parts[0].boardId);return {...parts[0],name:board?.name||parts[0].name,applied:applied.length>0,enabled:applied.length>0&&applied.every(r=>r.enabled),mixed:applied.some(r=>r.enabled)&&!applied.every(r=>r.enabled)};});
    panel.innerHTML=`<div class="rf-section-title"><h3>规则运行</h3><button type="button" data-db-rules-refresh ${databaseRules.pending?'disabled':''}>刷新游戏状态</button></div><div role="status" class="rf-help">${esc(databaseRules.message)}</div>${rows.map(rule=>`<div class="rf-section-title"><span>${esc(rule.name)} · ${rule.applied===false?'已撤销应用':rule.mixed?'部分开启':rule.enabled?'运行中':'已应用 · 已关闭'}</span><button type="button" ${rule.boardId?`data-db-board="${esc(rule.boardId)}"`:`data-db-rule="${esc(rule.id)}"`} ${databaseRules.pending||rule.applied===false?'disabled':''}>${rule.enabled?'关闭':rule.mixed?'开启全部':'开启'}</button></div>`).join('')}${databaseRules.catalog&&!rows.length?'<div class="rf-help">这里没有已应用规则；请先将草稿应用到游戏。</div>':''}<div class="rf-help">关闭会立即清除本规则的药水、临时数值状态、显示和行为限制，并取消等待效果；其他来源保留，已经完成的数值增减不回退。规则适用哪些玩家由画板条件决定。</div>`;
    if(!databaseRules.requested){databaseRules.requested=true;requestDatabaseRules();}
  }
  function requestDatabaseRules(change){
    if(databaseRules.pending)return change?Promise.resolve({ok:false,message:'上一项操作仍在处理中'}):databaseRules.pending.promise;
    const id=crypto.randomUUID();
    const promise=cEditorRequests.request('reality-database-rules', {change}, {
      id,response:'reality-database-rules-result',timeoutMessage:'连接超时；请刷新确认实际状态，未自动重复提交。'
    }).then(data=>{
      if(databaseRules.pending?.id!==id)return data;
      databaseRules.pending=null;
      if(data.ok)databaseRules.catalog=data.catalog;
      databaseRules.message=data.message;renderDatabaseRules();cSyncRuleControl();
      if(!data.timeout&&model.view==='canvas'&&!cDeliveryBusy)announce(data.message);
      return data;
    });
    databaseRules.pending={id,promise};
    databaseRules.message=change?'正在修改游戏运行状态…':'正在读取游戏运行状态…';renderDatabaseRules();cSyncRuleControl();
    return promise;
  }
  async function cToggleBoardRules(b=cBoard()){
    if(cDeliveryBusy||databaseRules.pending)return;
    const rows=cBoardApplicationRows(b);if(!rows.length)return;
    const enabled=!rows.every(r=>r.enabled);cDeliveryBusy=true;cSyncRuleControl();
    try{
      // A single server operation owns membership, revision checks and all component switches.
      const result=await requestDatabaseRules({boardId:b.id,enabled,revision:databaseRules.catalog.revision});
      if(!result.ok)throw Error(result.message);
      announce(enabled?'已开启整个画板':'已关闭整个画板');
    }catch(error){await requestDatabaseRules();announce(`画板启停未完成：${error.message}`);}
    finally{cDeliveryBusy=false;cSyncRuleControl();}
  }
  root.addEventListener('click',event=>{
    const control=event.target.closest('[data-c-live-rule]');
    if(control){
      event.stopImmediatePropagation();if(control.disabled)return;
      cToggleBoardRules();return;
    }
    const button=event.target.closest('[data-db-rules-refresh],[data-db-rule],[data-db-board]');if(!button||button.disabled||cDeliveryBusy)return;
    if(button.hasAttribute('data-db-rules-refresh')){requestDatabaseRules();return;}
    if(button.hasAttribute('data-db-board')){cToggleBoardRules({id:button.dataset.dbBoard});return;}
    const rule=databaseRules.catalog?.rules.find(rule=>rule.id===button.dataset.dbRule);
    if(rule)requestDatabaseRules({id:rule.id,enabled:!rule.enabled,revision:databaseRules.catalog.revision});
  });

function renderVariableInspector(){
    const v=variable(model.variableId);$('inspector-type').textContent='数据库 / 数值定义';
    if(!v){$('inspector-content').innerHTML='<div class="rf-empty">先新增一项数值。</div>';return;}
    const uses=usages(v.id),real=uses.filter(use=>!use.simulation);
    const visibility=v.domain==='player'?`<section class="rf-inspector-section"><h3>玩家查看权限</h3><label class="rf-check"><input id="rf-var-player-visible" type="checkbox" ${v.playerVisible!==false?'checked':''}>允许玩家查看，并自行固定到左上角</label><div class="rf-help">这是该数值的查看权限，不是给予数值。关闭后隐藏玩家面板和已固定的显示，数值仍然同步、计算。修改先留在草稿；在“测试区 → 游戏联调”点击“发布数值库”才在游戏生效。发布引用它的内容／规则也会应用相关定义。</div></section>`:'';
    $('inspector-content').innerHTML=`<section class="rf-inspector-section"><label>名称<input id="rf-var-name" value="${esc(v.name)}" maxlength="30"></label><label>用于<select id="rf-var-domain" ${real.length?'disabled':''}>${opts(Object.entries(domains),v.domain)}</select></label><label>给予时的默认值<input id="rf-var-initial" type="number" step="any" value="${v.initial}"></label><div class="rf-variable-bounds"><label>下限<input id="rf-var-min" type="number" step="any" placeholder="不限制" value="${esc(v.min??'')}"></label><label>上限<input id="rf-var-max" type="number" step="any" placeholder="不限制" value="${esc(v.max??'')}"></label></div><div class="rf-help">上下限可单独设置，留空表示不限制。修改范围时，超出的默认值会调整到边界。草稿自动保存；发布后，给予、增减和设置数值才按此范围保护。</div><div class="rf-help">创建定义不会给任何对象数值；未给予不等于 0。${real.length?'卡片正在使用，修改分区前请先处理下面的引用。':'模拟玩家绑定不限制改分区或删除。'}</div><small class="rf-id">${esc(v.id)}</small></section>${visibility}<section class="rf-inspector-section"><h3>用于哪里 · ${real.length} 处卡片引用</h3>${uses.map((use,i)=>`<button type="button" class="rf-usage" data-usage="${i}">${esc(use.label)}${use.simulation?' · 解除测试绑定':' →'}</button>`).join('')||'<div class="rf-help">尚未被引用。</div>'}<div class="rf-help">右键数据库中的数值可删除。实际卡片引用处理完后才能删除；删除草稿不会清理游戏里已发布的数据。</div></section>`;
  }

  function databaseChangeNumeric(v,el){
    const key=el.id.slice('rf-var-'.length),next={...v};
    if(key!=='initial'&&!el.value.trim()&&!el.validity.badInput)delete next[key];
    else {const value=numberFrom(el);if(value===null)return;next[key]=value;}
    try{
      if(key!=='initial')next.initial=RFVariableBounds.clamp(next,next.initial);
      RFVariableBounds.validate(next);
    }catch(error){el.setCustomValidity(error.message);el.reportValidity();announce('未保存：'+error.message);return;}
    if(next[key]===v[key]&&next.initial===v.initial)return;
    const adjusted=next.initial!==v.initial&&key!=='initial';
    change(()=>{if(next[key]===undefined)delete v[key];else v[key]=next[key];v.initial=next.initial;},{keepInputs:true});
    $('var-initial').value=v.initial;
    if(adjusted)announce('默认值已调整为 '+v.initial+'；仅保存草稿，尚未发布。');
  }

  function databaseClearSimulation(next,id){
    delete next.values[id];delete next.otherValues[id];
    for(const o of next.objects)delete o.ownValues?.[id];
    for(const b of next.canvas.boards)delete b.targetEntityValues?.[id];
    for(const [key,buff] of Object.entries(next.canvas.buffs||{}))if(buff.ref===id)delete next.canvas.buffs[key];
  }
  function databaseReferences(id){
    const uses=canvasUsages(id);if(!uses.length)return false;
    model.variableId=id;model.view='database';render();
    cLibraryDialog({title:'请先处理卡片引用',message:'此数值尚未删除。点击下面的位置，先移除或替换卡片中的引用，再回来删除。',confirm:'知道了',submit:()=>{}});
    const dialog=root.querySelector('#rf-library-dialog'),list=document.createElement('div');
    for(const use of uses){const button=document.createElement('button');button.type='button';button.className='rf-usage';button.textContent=use.label;button.onclick=()=>{dialog.close();dialog.remove();if(use.buildingId){bOpen(use.buildingId,use.phaseId);return;}cOpenBoard(use.boardId);if(use.nodeId){cSelected=new Set([use.nodeId]);cRefreshSelection();cInspector();}};list.append(button);}
    dialog.querySelector('p').after(list);return true;
  }
  function databaseDelete(id){
    const v=variable(id);if(!v||!cLibraryAllowed()||databaseReferences(id))return;
    try{if(cLibraryEdit(next=>{databaseClearSimulation(next,id);next.variables=next.variables.filter(v=>v.id!==id);if(next.variableProposal?.variable===id)delete next.variableProposal;}))announce('已删除数值「'+v.name+'」的草稿，可撤销；未删除游戏数据。');}
    catch(error){announce('未删除：'+error.message);}
  }
  function databaseChangeDomain(v,domain){
    if(!domains[domain]||domain===v.domain)return;
    if(databaseReferences(v.id))return;
    if(model.variables.some(x=>x.id!==v.id&&x.domain===domain&&x.name===v.name)){announce('该分区已有同名数值，未改变分区');renderVariableInspector();return;}
    cLibraryEdit(next=>{databaseClearSimulation(next,v.id);next.variables.find(x=>x.id===v.id).domain=domain;next.dbDomain=domain;});
  }
  function databaseContext(target,x,y){
    const id=target.closest('[data-variable]')?.dataset.variable||(target.closest('#rf-inspector-content')?model.variableId:null),v=variable(id),items=[];
    if(v){model.variableId=id;renderVariableInspector();items.push(cMenuItem('database:edit','编辑数值 / 玩家查看权限',()=>{render();$('var-name')?.focus();}),cMenuItem('database:references','查看卡片引用位置',()=>{if(!databaseReferences(id))announce('没有真实卡片引用');}));
      items.push(cMenuItem('database:unbind','解除模拟玩家测试绑定',()=>cLibraryEdit(next=>{delete next.values[id];delete next.otherValues[id];}),!Object.hasOwn(model.values,id)&&!Object.hasOwn(model.otherValues,id)),{separator:true},{...cMenuItem('database:delete','删除数值草稿',()=>databaseDelete(id)),danger:true});}
    else items.push(cMenuItem('database:new','新增数值',()=>$('new-variable').click()));
    items.push({separator:true},...cBackupMenuItems());cContextMenu.show({items,x,y,origin:target,label:'数据库操作'});return true;
  }

  const databaseValues={catalog:null,pending:null,requested:false,message:'读取为只读操作。编辑和自动保存不会修改游戏。'};
  const databaseCanonical=id=>id.includes(':')?id.toLowerCase():'reality:'+id.toLowerCase();
  function renderDatabaseValues(){
    if(model.view!=='test')return;
    let panel=$('database-values');if(!panel){panel=document.createElement('section');panel.id='rf-database-values';panel.className='rf-inspector-section';$('c-game-test-panels').prepend(panel);}
    const cat=databaseValues.catalog,v=variable(model.variableId),proposal=model.variableProposal||{},p=proposal.variable===v?.id?proposal:{operation:'grant',player:cat?.self,value:v?.initial??0};
    const live=v&&cat?.definitions?.find(d=>d.id===databaseCanonical(v.id)),supported=v&&['player','world','item'].includes(v.domain);
    const player=p.player||cat?.self,bag=v?.domain==='world'?cat?.world:v?.domain==='item'?cat?.item:cat?.players?.find(row=>row.id===player)?.values;
    const effective=v?.domain==='world'?cat?.effectiveWorld:v?.domain==='item'?cat?.effectiveItem:cat?.players?.find(row=>row.id===player)?.effectiveValues;
    const id=live?.id,has=bag&&Object.hasOwn(bag,id);
    panel.innerHTML=`<div class="rf-section-title"><h3>实际游戏数值</h3><button data-db-values="read" ${databaseValues.pending?'disabled':''}>读取游戏数值</button></div><p class="rf-help">数据库编辑均为草稿。发布定义和查看权限不会自动给予数值，也不会删除草稿中已移除的游戏定义。</p><div class="rf-actions"><button data-db-values="publish" ${databaseValues.pending?'disabled':''}>发布数值库</button><button data-db-diagnostics>运行诊断…</button></div><p class="rf-help" role="status">${esc(databaseValues.message)}</p><label>选择数值<select data-db-selected-variable ${model.variables.length?'':'disabled'}>${model.variables.length?opts(model.variables.map(v=>[v.id,variableLabel(v.id)]),v?.id):'<option>先在数据库创建数值</option>'}</select></label>${supported?`<details data-db-operation ${proposal.variable===v.id?'open':''}><summary>给予 / 修改「${esc(v.name)}」</summary><p class="rf-help">先选择操作，再明确发布。${v.domain==='world'?'作用于当前所在世界。':v.domain==='item'?'作用于发布时主手物品。':'作用于选中的在线玩家。'}</p>${v.domain==='player'?`<label>目标玩家<select data-db-proposal="player">${opts([...(cat?.players||[]).map(row=>[row.id,row.name]),['all','当前在线全体玩家']],player)}</select></label>`:''}<label>操作<select data-db-proposal="operation">${opts([['grant','首次给予（已有则保留）'],['set','设置已有基础值'],['remove','移除数值绑定']],p.operation)}</select></label>${p.operation==='set'?`<label>新的基础值<input type="number" step="any" data-db-proposal="value" value="${esc(p.value??0)}"></label>`:''}<p class="rf-help">${!live?'此定义尚未发布。':has?`游戏基础值 ${bag[id]} · 当前生效 ${effective?.[id]??bag[id]}`:player==='all'?'逐个检查绑定；设置不会创建缺失数值。':'当前未绑定。'}${v.domain==='item'?' 手持：'+esc(cat?.held||'未读取'):''}</p><button data-db-publish-operation ${databaseValues.pending||!live?'disabled':''}>发布本次数值操作…</button></details>`:v?'<p class="rf-help">该分区请通过实际对象和规则进行联调。</p>':''}`;
    if(!databaseValues.requested){databaseValues.requested=true;requestDatabaseValues({operation:'read'});}
  }
  async function requestDatabaseValues(body){
    if(databaseValues.pending)return;
    const id=uid();databaseValues.pending={id};
    databaseValues.message=body.operation==='read'?'正在读取…':'正在发布；自动保存不会执行此操作…';renderDatabaseValues();
    if(body.operation!=='read'&&await persist()!==true){databaseValues.pending=null;databaseValues.message='草稿未安全保存，未发布。';renderDatabaseValues();return;}
    const data=await cEditorRequests.request('reality-database-values', {body}, {
      id,response:'reality-database-values-result',timeoutMessage:'未收到确认；请读取游戏状态核对，不会自动重试。'
    });
    if(databaseValues.pending?.id!==id)return;
    databaseValues.pending=null;if(data.ok)databaseValues.catalog=data.catalog;
    databaseValues.message=data.message;renderDatabaseValues();
  }
  window.addEventListener('message',event=>{
    if(event.source===parent&&event.data?.type==='reality-open-diagnostics-result')announce(event.data.message);
  });
  root.addEventListener('change',event=>{
    if(event.target.hasAttribute('data-db-selected-variable')){model.variableId=event.target.value;renderDatabaseValues();persist();return;}
    const field=event.target.dataset.dbProposal;if(!field)return;
    const v=variable(model.variableId);if(!v)return;
    const value=field==='value'?numberFrom(event.target):event.target.value;if(value===null)return;
    change(()=>{if(model.variableProposal?.variable!==v.id)model.variableProposal={variable:v.id,operation:'grant',player:databaseValues.catalog?.self,value:v.initial};model.variableProposal[field]=value;});
  });
  root.addEventListener('click',event=>{
    const b=event.target.closest('button');if(!b||b.disabled)return;
    if(b.dataset.dbValues==='read'){requestDatabaseValues({operation:'read'});return;}
    if(b.dataset.dbValues==='publish'){cLibraryDialog({title:'发布数值库到当前游戏？',message:'将应用定义和玩家查看权限。不会给予或清空玩家的实际数值；自动保存从不执行本操作。',confirm:'确认发布数值库',submit:()=>{requestDatabaseValues({operation:'publish'});}});return;}
    if(b.hasAttribute('data-db-publish-operation')){const v=variable(model.variableId);if(!v)return;const p=model.variableProposal?.variable===v.id?model.variableProposal:{operation:'grant',player:databaseValues.catalog?.self,value:v.initial};
      cLibraryDialog({title:'发布本次数值操作？',message:({grant:'首次给予',set:'设置已有基础值',remove:'移除绑定'})[p.operation]+'：'+v.name+'；目标：'+(v.domain==='player'?(p.player==='all'?'当前在线全体玩家':databaseValues.catalog?.players.find(row=>row.id===p.player)?.name||'所选玩家'):v.domain==='world'?'当前世界':'发布时主手物品')+(p.operation==='set'?'；基础值设为 '+p.value:'')+'。确认后才修改游戏。',confirm:'确认发布',danger:p.operation==='remove',submit:()=>{requestDatabaseValues({...p,variable:databaseCanonical(v.id)});}});return;}
    if(b.hasAttribute('data-db-diagnostics'))parent.postMessage({type:'reality-open-diagnostics'},'*');
  });
