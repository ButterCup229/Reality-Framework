  // Reuses the authenticated draft save bridge. Import never calls publish/give/rule APIs.
  function cExportConfig(){
    const blob=new Blob([JSON.stringify(RFStudioTransfer.exportConfig(model),null,2)],{type:'application/json'}),link=document.createElement('a'),url=URL.createObjectURL(blob);
    link.href=url;link.download='reality-canvas.json';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
  }
  function cOpenImport(){
    if(!cLibraryAllowed())return;cHideMenu();root.querySelector('#rf-import-dialog')?.remove();
    const dialog=document.createElement('dialog');dialog.id='rf-import-dialog';dialog.setAttribute('aria-label','导入配置');
    dialog.innerHTML='<div class="rf-library-dialog-body"><h3>导入配置</h3><p>合并到当前草稿，保留文件中没有的现有内容。不会自动上传、启动规则、给予物品或修改实际玩家数值。</p><label>选择配置文件<input type="file" accept=".json,application/json" data-import-file></label><small>支持导出配置、全部草稿备份和下载的备份记录；最多 8 MB，合并后的草稿仍需符合保存容量。</small><div data-import-preview></div><label class="rf-check" data-import-overwrite-label hidden><input type="checkbox" data-import-overwrite>确认替换以上同 ID 的草稿内容</label><p role="alert" data-import-error></p><div class="rf-actions"><button type="button" data-import-cancel>取消</button><button type="button" class="rf-primary" data-import-apply disabled>合并到草稿</button></div></div>';
    const fileInput=dialog.querySelector('[data-import-file]'),preview=dialog.querySelector('[data-import-preview]'),error=dialog.querySelector('[data-import-error]'),overwrite=dialog.querySelector('[data-import-overwrite]'),overwriteLabel=dialog.querySelector('[data-import-overwrite-label]'),apply=dialog.querySelector('[data-import-apply]'),cancel=dialog.querySelector('[data-import-cancel]');
    let prepared=null,baseline='',generation=0,busy=false,applied=false;
    const close=()=>{if(busy)return;generation++;dialog.close();dialog.remove();};
    const update=()=>{apply.disabled=!prepared||busy||applied||prepared.changes.length>0&&!overwrite.checked;};
    fileInput.addEventListener('change',async()=>{
      const mine=++generation;prepared=null;apply.disabled=true;overwrite.checked=false;overwriteLabel.hidden=true;preview.textContent='';error.textContent='';const file=fileInput.files[0];if(!file)return;
      try{
        if(file.size>RFStudioTransfer.MAX_FILE_BYTES)throw Error('文件超过 8 MB，未读取配置');
        const incoming=RFStudioTransfer.parse(await file.text());if(mine!==generation||!dialog.isConnected)return;
        const plan=RFStudioTransfer.plan(model,incoming);validate(plan.next);
        if(new TextEncoder().encode(JSON.stringify(savedState(plan.next))).length>1900000)throw Error('合并后超过草稿保存容量；请减少内容或素材，原草稿未修改');
        prepared=plan;baseline=JSON.stringify(model);const s=plan.stats;
        preview.innerHTML=`<p>新增 ${s.added} 项 · 替换 ${s.replaced} 项 · 相同 ${s.unchanged} 项</p><p>包含 ${incoming.canvas.boards.length} 张画板、${incoming.variables.length} 项数值定义、${incoming.assets.length} 份素材。保留手持／丢出流程及内部引用，重置模拟进度。</p>${plan.changes.length?`<details open><summary>同 ID 的差异（${plan.changes.length}）</summary><ul>${plan.changes.map(c=>`<li>${esc(c.label)}：${esc(c.name)} <small>(${esc(c.id)})</small></li>`).join('')}</ul></details>`:''}`;
        overwriteLabel.hidden=!plan.changes.length;update();
      }catch(e){if(mine===generation&&dialog.isConnected){error.textContent='未导入：'+e.message;prepared=null;update();}}
    });
    overwrite.addEventListener('change',update);
    dialog.addEventListener('click',async event=>{
      event.stopPropagation();if(event.target.closest('[data-import-cancel]')){close();return;}if(!event.target.closest('[data-import-apply]')||apply.disabled)return;
      if(!cLibraryAllowed())return;
      if(JSON.stringify(model)!==baseline){prepared=null;update();error.textContent='当前草稿已变化，请重新选择文件核对差异；尚未导入';return;}
      busy=true;update();fileInput.disabled=true;overwrite.disabled=true;cancel.disabled=true;
      try{
        validate(prepared.next);snapshot();model=prepared.next;applied=true;safeSelection();cSelected.clear();cSelectedSubcard=null;cSelectedEdge=null;cPending=null;cDraftEditing=null;cConditionEditing=null;cTriggerEditing=null;cSkinEditing=null;cEffectExpanded=null;cLastResult='';cFitted.clear();render();
        if(await persist(true)!==true)throw Error('配置已载入当前页面，但保存尚未确认；请勿关闭，可导出配置保留修改');
        busy=false;close();announce('配置已合并并保存为草稿；未上传到游戏。需要生效时请打开内容并点击“上传到游戏”。');
      }catch(e){error.textContent=e.message;cancel.textContent=applied?'保留当前页面并关闭':'取消';}
      finally{busy=false;cancel.disabled=false;if(!applied){fileInput.disabled=false;overwrite.disabled=false;}update();}
    });
    dialog.addEventListener('keydown',event=>event.stopPropagation());
    dialog.addEventListener('cancel',event=>{event.preventDefault();close();});root.append(dialog);dialog.showModal();fileInput.focus();
  }
  document.addEventListener('click',event=>{const button=event.target.closest('[data-c-import]');if(!button||!root.contains(button))return;event.stopImmediatePropagation();cOpenImport();},true);
