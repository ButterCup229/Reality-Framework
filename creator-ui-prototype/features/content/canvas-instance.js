  // A physical item, block or entity is edited in a disposable, isolated workspace. Nothing here calls
  // the world draft save API, publishes its template, or automatically retries a mutation.
  let cInstanceSession=null,cInstanceBusy=false;
  let cParkedInstance=null,cKeepSidebar=false;
  // The instance owns the canvas. The library stays on the saved world and its normal navigation.
  function cInstanceSidebar(){
    const button=$('instance-resume'),session=cInstanceSession||cParkedInstance?.session;
    button.hidden=!session;
    if(session){
      button.textContent=(cInstanceSession?'当前实物 · ':'返回实物画板 · ')+(session.name||'选中的实物');
      button.setAttribute('aria-pressed',String(!!cInstanceSession));
    }
    return !!cInstanceSession||cKeepSidebar;
  }
  function cParkInstance(){
    const session=cInstanceSession;
    if(!session||cInstanceBusy)return;
    cParkedInstance={session,working:model,history,selected:new Set(cSelected),selectedEdge:cSelectedEdge,dirty:cInstanceDirty()};
    model=session.original;history=session.history;cInstanceSession=null;cInstanceResetSelection();
    cSelected=new Set(session.selected);cSelectedEdge=session.selectedEdge;
    root.classList.remove('rf-instance-workspace','rf-instance-no-source');root.classList.add('rf-instance-parked');
    // Keep the clicked sidebar element attached until its ordinary handler has run.
    cKeepSidebar=true;
    try{render();}finally{cKeepSidebar=false;}
    parent.postMessage({type:'reality-instance-dirty',active:false,dirty:cParkedInstance.dirty},'*');
  }
  async function cResumeInstance(){
    const parked=cParkedInstance;
    if(!parked||cInstanceBusy)return;
    cInstanceBusy=true;root.inert=true;
    try{
      if(!await persist(true)){announce('世界草稿尚未保存，请重试返回实物画板。');return;}
      const session=parked.session;
      Object.assign(session,{original:model,history,selected:new Set(cSelected),selectedEdge:cSelectedEdge});
      model=parked.working;history=parked.history;cInstanceSession=session;cParkedInstance=null;
      cInstanceResetSelection();cSelected=parked.selected;cSelectedEdge=parked.selectedEdge;cFitted.add(cBoard().id);
      root.classList.remove('rf-instance-parked');root.classList.add('rf-instance-workspace');root.classList.toggle('rf-instance-no-source',!session.editable);
      render();cInstanceSave();
    }finally{cInstanceBusy=false;root.inert=false;}
  }
  function cInstanceKind(receipt){return receipt?.kind??'block';}
  function cInstanceApplyLabel(kind=cInstanceSession?.kind){return kind==='item'?(cInstanceSession?.wholeStack&&cInstanceSession.count>1?'仅应用到这一叠':'仅应用到这一件'):kind==='entity'?'仅应用到这只生物':'仅应用到此方块';}
  function cInstanceInheritanceLabel(receipt=cInstanceSession){return typeof receipt?.inheritanceLabel==='string'&&receipt.inheritanceLabel.trim()?receipt.inheritanceLabel.trim():'当前模板';}
  function cInstanceDocument(){
    if(cInstanceSession?.kind==='item'){
      const s=cInstanceSession,ids=[s.rootBoardId,...(s.groundBoardId?[s.groundBoardId]:[])];
      const boards=ids.map(id=>{const board=model.canvas.boards.find(b=>b.id===id);if(!board)throw Error('物品工作副本缺少原手持或地面画板，未提交残缺配置');const copy=clone(board);if(s.sourceOwnerId==null)delete copy.ownerId;else copy.ownerId=s.sourceOwnerId;if(id===s.rootBoardId){if(s.sourceRootForm==null)delete copy.form;else copy.form=s.sourceRootForm;}return copy;});
      return {privateContent:{studio:{variables:clone(model.variables),assets:clone(model.assets||[]),canvas:{boards}}}};
    }
    const board=clone(cBoard());delete board.ownerId;
    return {privateContent:{studio:{variables:clone(model.variables),assets:clone(model.assets||[]),canvas:{boards:[board]}}}};
  }
  function cInstanceDirty(){return !!cInstanceSession?.editable&&JSON.stringify(cInstanceDocument())!==cInstanceSession.baseline;}
  function cInstanceSave(explicit=false){
    if(cInstanceSession?.discardPrompt&&cInstanceSession.discardPrompt.content!==JSON.stringify(cInstanceDocument()))cInstanceSession.discardPrompt=null;
    parent.postMessage({type:'reality-instance-dirty',active:!!cInstanceSession,dirty:cInstanceDirty()},'*');
    if(explicit)announce('这是单实例工作副本，未写入模板草稿。点击“'+cInstanceApplyLabel()+'”才能生效；离开前可导出副本。');
    return Promise.resolve(true);
  }
  function cInstanceResetSelection(){cSelected.clear();cSelectedEdge=null;cPending=null;cLastResult='';cMigrationError=null;cFitted.clear();}
  function cInstanceModel(receipt){
    const next=clone(initial),source=receipt.editable?receipt.document?.privateContent?.studio:null,kind=cInstanceKind(receipt),item=kind==='item';
    if(receipt.editable&&!source)throw Error('实例缺少对应版本的作者源，未用模板草稿替代');
    const authored=source?.canvas?.boards;
    if(source&&(!Array.isArray(authored)||authored.length<1||authored.length>(item?2:1)))throw Error(item?'物品实例作者源只能包含原手持画板及关联地面画板':'实例作者源必须只有一套真实流程');
    let board=item?(receipt.boardId?authored?.find(b=>b?.id===receipt.boardId):authored?.find(b=>b?.form!=='ground')):authored?.[0],ground=null;
    if(receipt.editable&&!board)throw Error('实例缺少对应版本的作者画板，未生成替代配置');
    if(item&&board){
      if(board.form==='ground'||authored.filter(b=>b?.form!=='ground').length!==1)throw Error('物品实例缺少唯一手持入口，未用地面画板代替');
      ground=authored.find(b=>b!==board)||null;
      if(ground&&(ground.form!=='ground'||!board.ownerId||ground.ownerId!==board.ownerId||ground.id===board.id||ground.inheritBoardId&&ground.inheritBoardId!==board.id))throw Error('物品地面画板不属于当前手持入口，未借用其他内容');
    }
    const boardKinds=new Map();
    for(const selected of [board,ground].filter(Boolean)){
      if(!Array.isArray(selected.nodes)||!Array.isArray(selected.edges))throw Error('实例作者源画板格式不符，原工作副本保留');
      if(selected===ground&&ground.inheritBoardId){boardKinds.set(selected,'item');continue;}
      const entries=selected.nodes.filter(node=>node.type==='object'&&node.entry!==false&&!node.phaseStart&&!selected.edges.some(edge=>edge.to===node.id));
      // kind:item identifies a physical stack; a standalone block board also produces one.
      // Old board.kind metadata must not override the actual authoring entry.
      const allowed=item?(selected===ground?['item']:['item','block']):[kind];
      if(entries.length!==1||!allowed.includes(entries[0].kind))throw Error('实例作者源入口类型不符，原工作副本保留');
      boardKinds.set(selected,entries[0].kind);
    }
    const owner=item&&board?.ownerId?board.ownerId:'__instance-editor',authorKind=boardKinds.get(board)||kind;
    const placeholder=makeObject(owner,item?'当前主手这一件':kind==='entity'?'当前生物实例':'当前方块实例',authorKind);
    const rootForm=item?(board?.form||(authorKind==='item'?'held':'base')):'base';
    placeholder.forms[rootForm]??=clone(placeholder.forms[authorKind==='item'?'held':'base']);
    if(ground){placeholder.forms.held??=clone(placeholder.forms[rootForm]);placeholder.forms.ground??=makeObject(owner,'','item').forms.ground;}
    next.objects=[placeholder];next.objectId=placeholder.id;next.form=rootForm;next.stateId='base';next.rules=[];next.playerEffects=[];next.values={};next.otherValues={};next.assets=clone(source?.assets||[]);
    next.variables=clone(source?.variables||[]);next.view='canvas';next.sourceItemId=null;next.sourceStateId=null;
    if(!board)board={id:item&&receipt.boardId?receipt.boardId:'unavailable-source',name:'此实例缺少作者源',kind:authorKind,form:next.form,nodes:[],edges:[],values:{}};
    const boards=[board,...(ground?[ground]:[])].map((raw,index)=>{
      const selected=clone(raw);selected.kind=boardKinds.get(raw)||authorKind;selected.ownerId=owner;selected.form=index?'ground':next.form;selected.camera??={x:20,y:20,zoom:.72};selected.values??={};
      for(const [i,node] of selected.nodes.entries()){if(!Number.isFinite(node.x))node.x=30+(i%3)*290;if(!Number.isFinite(node.y))node.y=40+Math.floor(i/3)*240;node.name??=node.type;}
      for(const [i,edge] of selected.edges.entries())edge.id??='instance-edge-'+i;
      return selected;
    });
    next.canvas=RFProject.canvas(boards);next.version=RFProject.VERSION;
    next.density=model.density;next.layout=model.layout;
    return next;
  }
  function cInstanceAccept(receipt,expectedKind,operation){
    const kind=cInstanceKind(receipt),locator=receipt?.locator,dimension=kind==='block'?locator?.dimension:receipt?.dimension;
    const nonempty=value=>typeof value==='string'&&value.length>0;
    const invalidLocator=kind==='item'?(!nonempty(locator?.token)||!nonempty(locator?.template)||!nonempty(locator?.player)||!Number.isSafeInteger(locator?.slot)||locator.slot<0):kind==='entity'?(!nonempty(locator?.instance)||!nonempty(locator?.template)):typeof locator?.position!=='string';
    const invalidItem=kind==='item'&&((receipt.editable&&!nonempty(receipt.boardId))||(receipt.boardId!=null&&!nonempty(receipt.boardId))||!Number.isSafeInteger(receipt.count)||receipt.count<1);
    if(!receipt||!['block','entity','item'].includes(kind)||!locator||!Number.isSafeInteger(receipt.revision)||receipt.revision<0||!nonempty(receipt.effectiveHash)||typeof receipt.editable!=='boolean'||(kind!=='item'&&!nonempty(dimension))||invalidLocator||invalidItem)throw Error('实例回执无效；原编辑内容保留');
    if(expectedKind&&kind!==expectedKind)throw Error('实例回执类型不符；没有替换当前工作副本');
    if(cInstanceSession){
      const s=cInstanceSession,same=kind===s.kind&&(kind==='item'?['token','template','player','slot'].every(key=>locator[key]===s.locator[key]):kind==='entity'?locator.instance===s.locator.instance&&locator.template===s.locator.template:JSON.stringify(locator)===JSON.stringify(s.locator));
      if(!same)throw Error('实例回执属于另一目标；没有替换当前工作副本');
      if(kind==='entity'&&dimension!==s.dimension)throw Error('这只生物已跨维度，请结束实例编辑并重新对准它读取；当前副本保留');
    }
    const next=cInstanceModel(receipt);
    if(!cInstanceSession)cInstanceSession={original:model,history,selected:new Set(cSelected),selectedEdge:cSelectedEdge};
    const rootBoardId=next.canvas.boardId,sourceRoot=receipt.document?.privateContent?.studio?.canvas?.boards?.find(b=>b?.id===rootBoardId);
    Object.assign(cInstanceSession,{...clone(receipt),kind,dimension,inheritanceLabel:cInstanceInheritanceLabel(receipt),rootBoardId,authorBoardId:kind==='item'?receipt.boardId??null:null,groundBoardId:next.canvas.boards.find(b=>b.form==='ground')?.id||null,sourceOwnerId:kind==='item'?sourceRoot?.ownerId??null:null,sourceRootForm:kind==='item'?sourceRoot?.form??null:null,uncertain:false,discardPrompt:null});
    model=next;history=[];cInstanceResetSelection();root.classList.add('rf-instance-workspace');root.classList.toggle('rf-instance-no-source',!receipt.editable);
    cFitted.add(cBoard().id);render();if(typeof cFit==='function')cFit();cInstanceSession.baseline=JSON.stringify(cInstanceDocument());cInstanceSave();
    announce(operation==='restore'&&cInstanceInheritanceLabel()!=='当前模板'?'已恢复继承'+cInstanceInheritanceLabel()+'；保留此实例的实际状态。'+(receipt.warning?' '+receipt.warning:''):receipt.message);
  }
  function cInstanceClose(){
    if(!cInstanceSession)return;
    if(!cInstanceConfirmDiscard('close'))return;
    const previous=cInstanceSession;model=previous.original;history=previous.history;cInstanceSession=null;cInstanceResetSelection();cSelected=previous.selected;cSelectedEdge=previous.selectedEdge;root.classList.remove('rf-instance-workspace','rf-instance-no-source');render();parent.postMessage({type:'reality-instance-dirty',active:false,dirty:false},'*');announce('已返回原模板草稿；没有用实例内容覆盖它。');
  }
  function cInstanceConfirmDiscard(operation){
    if(!cInstanceDirty())return true;
    const content=JSON.stringify(cInstanceDocument()),pending=cInstanceSession.discardPrompt;
    if(pending?.operation===operation&&pending.content===content){cInstanceSession.discardPrompt=null;return true;}
    cInstanceSession.discardPrompt={operation,content};
    announce(operation==='close'?'此工作副本有未应用修改。可先导出；再次点击“结束实例编辑”将丢弃这份副本，模板草稿不受影响。':operation==='restore'?'恢复继承会放弃未应用修改，并让此实例使用'+cInstanceInheritanceLabel()+'。可先导出；再次点击“恢复继承'+cInstanceInheritanceLabel()+'”以确认。':'重新读取会放弃未应用修改。可先导出；再次点击“重新读取原实例”以确认。');return false;
  }
  async function cInstanceRequest(operation,requestedKind,selectedLocator){
    if(cInstanceBusy||cDeliveryBusy)return;
    if(cParkedInstance){announce('先返回正在编辑的实物画板，再选择其他实例。');return;}
    if(loadBlocked||cMigrationError){announce('原数据未就绪，请先处理读取错误');return;}
    if(operation==='close'){cInstanceClose();return;}
    if(!['read','apply','restore'].includes(operation))return;
    const kind=requestedKind??cInstanceSession?.kind??'block';
    if(!['block','entity','item'].includes(kind)){announce('不支持此类实例编辑');return;}
    if(cInstanceSession&&kind!==cInstanceSession.kind){announce('请先结束当前实例编辑，再选择另一目标；工作副本没有替换。');return;}
    if(operation==='apply'&&(!cInstanceSession?.editable||cInstanceSession.uncertain))return;
    if(operation==='restore'&&(!cInstanceSession||cInstanceSession.uncertain))return;
    if(operation==='read'&&!cInstanceConfirmDiscard('read'))return;
    if(operation==='restore'&&!cInstanceConfirmDiscard('restore'))return;
    cInstanceBusy=true;root.inert=true;
    try{
      if(!cInstanceSession&&!await persist(true))throw Error('原模板草稿尚未保存，未开始实例编辑');
      const body={operation,kind};
      if(selectedLocator&&operation==='read'&&!cInstanceSession)body.locator=clone(selectedLocator);
      if(cInstanceSession){if(cInstanceSession.dimension!==undefined)body.dimension=cInstanceSession.dimension;body.locator=clone(cInstanceSession.locator);body.expectedRevision=cInstanceSession.revision;body.expectedHash=cInstanceSession.effectiveHash;if(kind==='item'&&cInstanceSession.authorBoardId)body.boardId=cInstanceSession.authorBoardId;}
      if(operation==='apply')body.document=cInstanceDocument();
      const id=crypto.randomUUID();
      const result = await cEditorRequests.request('reality-instance-request', {body}, {
        id, response:'reality-instance-result', uncertain:operation!=='read',
        timeoutMessage:'实例回执超时，未自动重试。先重新读取原实例，再决定是否应用。'
      });
      if(!result.ok){if(result.uncertain&&cInstanceSession)cInstanceSession.uncertain=true;throw Error(result.message);}
      try{cInstanceAccept(result.receipt,kind,operation);}catch(error){if(operation!=='read'&&cInstanceSession)cInstanceSession.uncertain=true;throw error;}
    }catch(error){if(cInstanceSession){cInstanceSession.discardPrompt=null;render();}announce('未完成：'+error.message+'。当前工作副本仍保留。');}
    finally{root.inert=false;cInstanceBusy=false;}
  }
  function cInstanceOpenBoard(id){
    const s=cInstanceSession;if(!s||cInstanceBusy)return;
    if(s.kind!=='item'||typeof id!=='string'||![s.rootBoardId,s.groundBoardId].includes(id)){announce('只能切换本物品副本的手持和地面画板；其他内容请先结束实例编辑。');return;}
    const board=model.canvas.boards.find(b=>b.id===id);if(!board){announce('原实例画板缺失，未创建替代流程。');return;}
    model.canvas.boardId=id;model.view='canvas';model.objectId=board.ownerId;model.form=board.form;cSelected.clear();cSelectedEdge=null;cPending=null;cLastResult='';render();cInstanceSave();
  }
  // World library rows may materialize missing template forms. Never build those rows from an instance.
  const cInstanceNormalLibraryItems=cLibraryItems;
  cLibraryItems=function(){return cInstanceSession?'':cInstanceNormalLibraryItems();};
  const cInstanceNormalOwnerBoard=cOwnerBoard;
  cOwnerBoard=function(board=cBoard()){
    const s=cInstanceSession;
    if(s?.kind==='item'&&[s.rootBoardId,s.groundBoardId].includes(board?.id))return model.canvas.boards.find(b=>b.id===s.rootBoardId)||board;
    return cInstanceNormalOwnerBoard(board);
  };
  const cInstanceNormalContext=cCanvasContext;
  cCanvasContext=function(){
    if(!cInstanceSession)return cInstanceNormalContext();
    const s=cInstanceSession,item=s.kind==='item',entity=s.kind==='entity',inheritance=cInstanceInheritanceLabel(),coordinates=[s.x,s.y,s.z].every(Number.isFinite)?` [${s.x}, ${s.y}, ${s.z}]`:'';
    const title=item?(s.wholeStack&&s.count>1?'主手这一叠 · ':'主手这一件 · ')+esc(s.name||'未命名物品'):(entity?'生物':'方块')+' · '+esc(s.dimension)+coordinates;
    const details=item&&s.wholeStack?'应用到 F8 选中的这一件或整叠物品。换槽、更换物品或数量改变后，需要重新选择。':item?'读取不拆堆叠、不改原物品。应用时只独立修改这一件：堆叠大于 1 时分出一件，需要背包空位；保留自身数值、耐久和已有进度，不改其他同模板物品。读取后锁定原主手目标，换手、换槽或物品被替换后请结束编辑再重选。恢复继承不重置实际状态。有真实数值、计时、耐久或待执行效果时不强行合堆；仅因单件编辑分开的无状态物品，可恢复正常堆叠规则。':entity?'只修改这一只生物，不改其他同模板生物；保留生命、自身数值和已有进度。新增数值只登记定义，不自动给予。共享身体设置对观看这只生物的所有玩家一致。它走动后仍是同一目标；跨维度后须结束编辑、重新对准读取。':'只修改这个真实方块的配置，不复制或重置它的数值、箱内库存、耐久和已有进度。';
    const tabs=item&&s.editable?`<div class="rf-form-tabs" aria-label="这一件物品的关联画板"><button data-c-instance-board="${esc(s.rootBoardId)}" aria-pressed="${cBoard().id===s.rootBoardId}">${model.canvas.boards.find(b=>b.id===s.rootBoardId)?.kind==='block'?'来源方块画板':'背包 / 手持'}</button>${s.groundBoardId?`<button data-c-instance-board="${esc(s.groundBoardId)}" aria-pressed="${cBoard().id===s.groundBoardId}">丢在地上</button>`:'<span>当前没有独立地面画板，丢出沿用原有表现。</span>'}</div>`:'';
    const inheritanceStatus=inheritance==='当前模板'?(s.mode==='override'?'独立配置 · 不随模板更新':'继承模板'):(s.mode==='override'?'独立配置 · 覆盖':'继承')+esc(inheritance);
    return `<div class="rf-c-context"><strong>单实例编辑 · ${title}</strong><span>${inheritanceStatus} · 修订 ${s.revision}${item?' · 上次读取 '+s.count+' 件':''}</span><button data-c-instance="apply" ${!s.editable||s.uncertain?'disabled':''}>${cInstanceApplyLabel(s.kind)}</button><button data-c-instance="restore" ${s.uncertain?'disabled':''}>恢复继承${esc(inheritance)}</button><button data-c-instance="read">重新读取原实例</button><button data-c-action="export">导出工作副本</button><button data-c-instance="close">结束实例编辑</button></div>${tabs}<p class="rf-help">${details}${inheritance==='放置时的物品配置'?' 继承来源是放置时保存的物品配置，不随公共模板更新。':''} 此工作副本不写回模板草稿，应用失败或冲突时保留；离开前可导出，不要直接刷新。${s.uncertain?'上次写入结果待确认，请先重新读取。':''}${!s.editable?esc(s.sourceNotice||'缺少对应版本的作者源，不借用当前模板重建；仍可恢复继承。'):''}${s.warning?' '+esc(s.warning):''}</p>`;
  };
  // Capture ahead of the existing document-level authoring handlers. The ordinary template
  // workflow cannot accidentally publish a single-instance scratch document.
  window.addEventListener('click',event=>{
    const button=event.target.closest?.('button');if(!button||!root.contains(button))return;
    if(button.id==='rf-instance-resume'){event.stopImmediatePropagation();cResumeInstance();return;}
    if(cInstanceSession&&button.closest('.rf-library')){if(cInstanceBusy){event.stopImmediatePropagation();return;}cParkInstance();return;}
    if(button.hasAttribute('data-c-instance')){event.stopImmediatePropagation();if(!button.disabled)cInstanceRequest(button.dataset.cInstance,button.dataset.cInstanceKind);return;}
    if(!cInstanceSession)return;
    if(['data-c-instance-board','data-c-open-board','data-c-board','data-c-object-form'].some(attribute=>button.hasAttribute(attribute))){
      event.stopImmediatePropagation();if(button.disabled)return;
      const form=button.dataset.cObjectForm,id=button.dataset.cInstanceBoard??button.dataset.cOpenBoard??button.dataset.cBoard??(form==='ground'?cInstanceSession.groundBoardId:form==='held'||form==='base'?cInstanceSession.rootBoardId:null);cInstanceOpenBoard(id);return;
    }
    if(button.closest('.rf-library')||button.hasAttribute('data-c-publish')||button.hasAttribute('data-c-deliver')||button.hasAttribute('data-c-nav')||button.hasAttribute('data-c-new-content')||['enter','database'].includes(button.dataset.cAction)){
      event.stopImmediatePropagation();announce('当前是单实例工作副本；请先结束实例编辑再操作内容库或发布模板。');
    }
  },true);
  window.addEventListener('contextmenu',event=>{if(cInstanceSession&&!cInstanceBusy&&event.target.closest?.('.rf-library'))cParkInstance();},true);
  window.addEventListener('beforeunload',event=>{if(cInstanceDirty()||cParkedInstance?.dirty||cInstanceBusy){event.preventDefault();event.returnValue='';}});
