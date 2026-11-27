  // Ephemeral UI state: never serialized into the author's draft or sent to the game.
  let cDiagnosticState=null;
  function cDiagnosticTitle(mark){return (mark.role==='direct'?'卡片问题：':'相关流程：')+mark.messages.join('\n');}
  function cPaintDiagnosticElement(el,mark){
    el.classList.remove('rf-c-conflict','rf-c-possible','rf-c-conflict-route');
    if(el.hasAttribute('data-c-diagnostic-title')){el.removeAttribute('title');el.removeAttribute('data-c-diagnostic-title');}
    if(!mark)return;
    el.classList.add(mark.kind==='error'?'rf-c-conflict':'rf-c-possible');
    if(mark.role!=='direct')el.classList.add('rf-c-conflict-route');
    el.setAttribute('title',cDiagnosticTitle(mark));
    el.setAttribute('data-c-diagnostic-title','');
  }
  function cPaintDiagnostics(){
    if(!cDiagnosticState)return;
    for(const el of $('c-nodes').querySelectorAll('[data-c-node],[data-c-effect-select]')){
      const id=el.dataset.cNode||el.dataset.cEffectSelect,mark=cDiagnosticState.nodeMarks.get(id);
      cPaintDiagnosticElement(el,mark);
      if(mark&&el.dataset.cNode){
        const head=el.querySelector(':scope > .rf-c-node-head');if(!head)continue;
        const badge=document.createElement('span');badge.className='rf-c-conflict-badge';
        badge.textContent=mark.kind==='error'?(mark.role==='direct'?'冲突':'流程问题'):'待核对';head.append(badge);
      }
    }
  }
  function cDiagnosticWire(edge){
    const mark=cDiagnosticState?.edgeMarks.get(edge.id);
    return mark?{className:mark.kind==='error'?'conflict-wire':'possible-wire',title:cDiagnosticTitle(mark)}:{className:'',title:'点击选中，Delete 删除；可拖末端改接'};
  }
  function cDiagnostics(){
    const issues=cDiagnosticState?.issues||[];
    $('c-conflicts').innerHTML=issues.length?issues.map((i,index)=>{
      const ids=i.nodeIds;
      return `<div class="rf-c-issue ${i.kind}"><strong>${{error:'冲突',possible:'待核对',resolved:'优先级处理',orphan:'未连接'}[i.kind]||'提示'}</strong> ${esc(i.message)}<div class="rf-c-issue-targets">${ids.map(id=>`<button type="button" data-c-diagnostic="${index}" data-c-diagnostic-node="${esc(id)}">定位：${esc(cBoard().nodes.find(n=>n.id===id)?.name||'相关卡片')}</button>`).join('')}</div>${i.flowOnly?'<small>这是流程级提示，尚未定位到具体卡片；不标记整条流程。</small>':''}</div>`;
    }).join(''):'<div class="rf-help">当前可分析的连接未发现冲突。范围重叠不等于冲突；争用同一属性才提示。</div>';
  }
  function cInspector(){
    cInspectorContent();
    cPaintInspectorDiagnostics();
  }
  function cPaintInspectorDiagnostics(){
    const box=$('c-inspector');if(!box||!cDiagnosticState)return;
    box.querySelectorAll('.rf-c-diagnostic-detail').forEach(el=>el.remove());
    for(const row of box.querySelectorAll('[data-c-effect-row]'))cPaintDiagnosticElement(row,cDiagnosticState.nodeMarks.get(row.dataset.cEffectRow));
    const mark=cSelectedEdge?cDiagnosticState.edgeMarks.get(cSelectedEdge):cDiagnosticState.nodeMarks.get(cCurrent()?.id);
    if(mark){const notice=document.createElement('div');notice.className='rf-c-diagnostic-detail '+(mark.kind==='error'?'rf-c-conflict':'rf-c-possible');notice.setAttribute('role','note');notice.textContent=cDiagnosticTitle(mark);box.prepend(notice);}
  }
  function cFocusDiagnostic(index,id){
    const issue=cDiagnosticState?.issues[index],n=cBoard().nodes.find(n=>n.id===id);if(!issue||!n)return;
    cSelectedEdge=null;cSelectedSubcard=null;cPending=null;cSelected=new Set([id]);
    if(n.effectHostId||n.type==='effect'){
      cEffectExpanded=id;cEffectEditorKey=cBoard().id+':'+id;
      cSelectedSubcard={owner:n.effectHostId||id,kind:'effect',id};
    }else if(n.parentId)cSelectedSubcard={owner:n.parentId,kind:'function',id};
    // Focus uses the visible shell's geometry; hidden children's old x/y are not their layout.
    let shell=n;const visited=new Set();
    while((shell.effectHostId||shell.parentId)&&!visited.has(shell.id)){visited.add(shell.id);const parent=cBoard().nodes.find(x=>x.id===(shell.effectHostId||shell.parentId));if(!parent)break;shell=parent;}
    const camera=cBoard().camera;camera.x=50-shell.x*camera.zoom;camera.y=50-shell.y*camera.zoom;
    cDraw();cInspector();cCamera();
    $('c-notice').textContent=issue.message;
    $('canvas-stage').focus({preventScroll:true});
  }
