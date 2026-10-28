  const cContextMenu=RFContextMenu.create(root);
  function cHideMenu(){cContextMenu.close();}
  function cMenuItem(id,label,run,disabled=false){return {id,label,run,disabled};}
  function cCanvasMenu(target,x,y){
    const board=cBoard();if(model.view!=='canvas'||!board)return;
    if(board.inheritBoardId){
      cContextMenu.show({x,y,origin:target,label:'沿用手持流程',items:[
        cMenuItem('edit-held','编辑沿用的手持流程',()=>cOpenBoard(board.inheritBoardId)),
        cMenuItem('independent-ground','改为独立地面变化',()=>$('c-inspector')?.querySelector('[data-c-action="independent-ground"]')?.click())
      ]});return;
    }
    const card=target.closest('[data-c-node]'),edge=target.closest('[data-c-edge],[data-c-rewire]');
    cSelectedSubcard=null;if(card)cRememberSubcard(target);
    if(card){cSelectedEdge=null;if(!cSelected.has(card.dataset.cNode))cSelected=new Set([card.dataset.cNode]);}
    else if(edge){cSelectedEdge=edge.dataset.cEdge||edge.dataset.cRewire;cSelected.clear();}
    else{cSelectedEdge=null;cSelected.clear();}
    cRefreshSelection();cWires();cInspector();
    const r=$('canvas-stage').getBoundingClientRect(),camera=board.camera,point={x:(x-r.left-camera.x)/camera.zoom,y:(y-r.top-camera.y)/camera.zoom};
    const toolbar=action=>$('canvas-app')?.querySelector(`[data-c-action="${action}"]`)?.click(),items=[];
    if(card){
      items.push(cMenuItem('copy','复制选中 · Ctrl+C',()=>cCopy()),cMenuItem('duplicate','复制一份',()=>{cCopy();cPaste();}));
      if(cSelected.size===1)items.push(cMenuItem('rename-card','重命名卡片',()=>{const input=$('c-inspector')?.querySelector('[data-c-effect-name],[data-c-field="name"]');if(input?.closest('details'))input.closest('details').open=true;input?.focus();input?.select();}));
      if(board.nodes.some(n=>cSelected.has(n.id)&&['object','trigger','check','effect','random'].includes(n.type)))items.push(cMenuItem('collapse','折叠 / 展开子卡',()=>cCommit(()=>{for(const n of board.nodes.filter(n=>['object','trigger','check','effect','random'].includes(n.type)&&cSelected.has(n.id)))n.childrenCollapsed=!cChildrenFolded(n);})));
      if(cSelected.size===1&&cCurrent()?.type==='effect'&&RFEffectGroups.family(cCurrent()))items.push(cMenuItem('same-output',RFEffectGroups.family(cCurrent())==='media'?'添加视听子卡':'添加效果／行为',()=>cEffectAddMenu(cCurrent(),card)));
      if(cSelected.size===1&&cCurrent()?.effectHostId)items.push(cMenuItem('detach-effect','取下此效果，单独连接',()=>$('c-inspector')?.querySelector('[data-c-effect-detach]')?.click()));
    }
    if(card||edge)items.push({...cMenuItem('delete',edge?'删除这条连线 · Delete':'删除选中卡片 · Delete',()=>toolbar('delete')),danger:true});
    if(!edge)items.push(cMenuItem('paste','在此粘贴卡片 · Ctrl+V',()=>cPaste(cClip,point),!cClip));
    if(!card&&!edge){items.push({separator:true});for(const [key,name] of Object.entries(cTypes).filter(([key])=>key!=='function'))items.push(cMenuItem('add:'+key,'添加'+name,()=>{const n=cNode(key,point.x,point.y);cCommit(()=>{board.nodes.push(n);cSelected=new Set([n.id]);});}));}
    items.push({separator:true},cMenuItem('select-all','选中全部卡片 · Ctrl+A',()=>{cSelectedEdge=null;cSelected=new Set(board.nodes.map(n=>n.id));cDraw();cInspector();},!board.nodes.length),cMenuItem('fit','查看全图',()=>cFit()),cMenuItem('reset','恢复 100% 缩放',()=>toolbar('reset')),cMenuItem('undo','撤销上一步 · Ctrl+Z',()=>$('undo').click(),!history.length),{separator:true},...cBackupMenuItems());
    cContextMenu.show({items,x,y,origin:card?.querySelector('[data-c-select]')||target,label:edge?'连线操作':card?'卡片操作':'画板操作'});
  }
  function cOpenContext(target,x,y){
    if(!root.contains(target)||target.closest('input,textarea,select,[contenteditable="true"],dialog'))return false;
    if(target.closest('#rf-canvas-stage')&&model.view==='canvas'){cCanvasMenu(target,x,y);return true;}
    if(target.closest('#rf-b-canvas-stage')&&model.view==='buildings'){bCanvasMenu(target,x,y);return true;}
    if(model.view==='database'&&target.closest('#rf-database-view,#rf-inspector-content'))return databaseContext(target,x,y);
    if(cLibraryContext(target,x,y))return true;
    if(target.closest('.rf-topbar')||target.closest('#rf-save')){cContextMenu.show({x,y,origin:target,items:cBackupMenuItems(),label:'草稿备份'});return true;}
    return false;
  }
  root.addEventListener('contextmenu',event=>{if(cOpenContext(event.target,event.clientX,event.clientY))event.preventDefault();});
  root.addEventListener('keydown',event=>{
    if(event.key!=='ContextMenu'&&!(event.shiftKey&&event.key==='F10'))return;
    const rect=event.target.getBoundingClientRect();if(cOpenContext(event.target,rect.left+12,rect.bottom)){event.preventDefault();event.stopImmediatePropagation();}
  });
