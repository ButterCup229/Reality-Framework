  // All library mutations go through a validated copy and the existing undo/save path.
  function cLibraryAllowed(){
    if(typeof cInstanceSession!=='undefined'&&cInstanceSession){announce('请先结束单实例编辑，再操作模板内容库。');return false;}
    if(loadBlocked||cMigrationError){announce('原草稿尚未安全读取，未修改内容库。请先导出备份。');return false;}
    if(cScriptBusy){announce('正在执行模拟，请稍后操作内容库。');return false;}return true;
  }
  function cLibraryEdit(operation){
    if(!cLibraryAllowed())return false;const next=clone(model);operation(next);validate(next);
    if(new TextEncoder().encode(JSON.stringify(savedState(next))).length>1900000)throw Error('操作后会超出保存容量，未修改原草稿。请先导出备份并整理内容或素材。');
    cCommit(()=>{model=next;cSelected.clear();cSelectedEdge=null;cPending=null;});return true;
  }
  function cExportLibrary(){
    const blob=new Blob([JSON.stringify({format:'reality-original-studio',studio:model},null,2)],{type:'application/json'}),link=document.createElement('a'),url=URL.createObjectURL(blob);
    link.href=url;link.download='reality-studio-backup.json';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
  }
  function cLibraryDialog({title,message,value,choices,contentTypes,confirm='保存',danger=false,submit}){
    cHideMenu();root.querySelector('#rf-library-dialog')?.remove();
    const dialog=document.createElement('dialog');dialog.id='rf-library-dialog';dialog.setAttribute('aria-labelledby','rf-library-dialog-title');
    dialog.innerHTML=`<div class="rf-library-dialog-body"><h3 id="rf-library-dialog-title">${esc(title)}</h3><p>${esc(message||'')}</p>${choices?`<label>目标文件夹<select id="rf-library-dialog-input">${opts(choices,value)}</select></label>`:value!==undefined?`<label>名称<input id="rf-library-dialog-input" maxlength="80" value="${esc(value)}" required></label>`:''}<p class="rf-danger" role="alert" id="rf-library-dialog-error"></p><div class="rf-actions"><button type="button" data-library-dialog-cancel>取消</button>${danger?'<button type="button" data-library-dialog-backup>先导出全部草稿</button>':''}<button type="button" id="rf-library-dialog-confirm" class="${danger?'rf-danger':'rf-primary'}">${esc(confirm)}</button></div></div>`;
    if(contentTypes){
      const label=document.createElement('label');label.innerHTML='类型<select id="rf-new-kind">'+opts(contentTypes,'item')+'</select>';
      const name=dialog.querySelector('#rf-library-dialog-input');name.id='rf-new-name';name.maxLength=30;
      name.closest('label').before(label);dialog.querySelector('#rf-library-dialog-confirm').id='rf-create-confirm';
      label.querySelector('select').addEventListener('change',event=>{if(!name.value.trim()||contentTypes.some(([kind])=>name.value==='新'+domains[kind]))name.value='新'+domains[event.target.value];});
    }
    const previous=document.activeElement,close=()=>{dialog.close();dialog.remove();if(previous?.isConnected)previous.focus({preventScroll:true});};
    // The editor iframe intentionally forbids HTML form submission. Run local
    // commands explicitly; do not weaken the sandbox just to submit a dialog.
    const accept=()=>{const input=dialog.querySelector('#rf-library-dialog-input,#rf-new-name');if(input&&!input.reportValidity())return;try{if(submit(input?.value,dialog.querySelector('#rf-new-kind')?.value)!==false)close();}catch(error){dialog.querySelector('[role=alert]').textContent=error.message;}};
    dialog.addEventListener('click',event=>{event.stopPropagation();if(event.target.closest('[data-library-dialog-cancel]'))close();else if(event.target.closest('[data-library-dialog-backup]'))cExportLibrary();else if(event.target.closest('#rf-library-dialog-confirm,#rf-create-confirm'))accept();});
    dialog.addEventListener('keydown',event=>{event.stopPropagation();if(event.key==='Enter'&&event.target.matches('input')){event.preventDefault();accept();}});
    dialog.addEventListener('cancel',event=>{event.preventDefault();close();});
    root.append(dialog);dialog.showModal();const focus=danger?dialog.querySelector('[data-library-dialog-cancel]'):dialog.querySelector('#rf-library-dialog-input,#rf-new-name');focus?.focus();focus?.select?.();
  }
  function cLibraryNew(folder,section=cCollectionView()){
    if(!cLibraryAllowed())return;const field=cCollectionFolder(section);folder??=model[field];model[field]=folder==='all'?'':folder??'';model.view=section;render();if(section==='building-library'){cLibraryDialog({title:'新建建筑',value:'新建筑',message:'在建筑区创建空白建筑画板；范围内默认空气。',confirm:'创建建筑',submit:name=>bNewScene(name.trim()||'新建筑')});return;}
    cLibraryDialog({title:'新建内容',value:'新物品',contentTypes:[['item','物品'],['block','方块'],['entity','生物'],['world','世界 / 全局规则'],['player','玩家 / 玩家效果']],message:'选择类型和名称，在当前文件夹创建画板；不会自动应用到游戏。',confirm:'创建内容',submit:(name,kind)=>cCreateLibraryContent(kind,name)});
  }
  function cLibraryAction(action,key){
    if(!cLibraryAllowed())return;
    try{
      const row=RFLibrary.entry(model,key),section=RFLibrary.sectionOf(key);
      if(row.kind==='building'){
        if(action==='open'){bOpen(row.id);return;}
        if(action==='duplicate'){bDuplicateScene(row.id);return;}
        if(action==='delete'){cLibraryDialog({title:'删除建筑「'+row.name+'」？',message:'删除建筑画板及其已保存内容，并立即停止已上传的建筑显示；退出编辑覆盖，恢复真实世界。不会删除真实世界方块或原有箱子库存，其他未上传修改不会被发布。',confirm:'删除建筑并停止作用',danger:true,submit:()=>bDeleteCards(row.id,[],true)});return;}
      }
      if(action==='open'){const id=row.id||cObjectBoard(model.objects.find(o=>'object:'+o.id===key),row.kind==='item'?'held':'base').id;cOpenBoard(id);return;}
      if(action==='rename'){cLibraryDialog({title:'重命名内容',value:row.name,message:'修改内容名称，不会更换模板身份。',submit:value=>cLibraryEdit(next=>RFLibrary.rename(next,key,value))});return;}
      if(action==='move'){cLibraryDialog({title:'移动「'+row.name+'」',choices:[['','未归档'],...cFolders(section).map(f=>[f.id,f.name])],value:model.canvas.folderAssignments?.[key]||'',message:'只改变文件夹归属，保留卡片、连线和内容身份。',submit:value=>cLibraryEdit(next=>{RFLibrary.move(next,key,value);next[cCollectionFolder(section)]=value;next.view=section;})});return;}
      if(action==='duplicate'){let copied;if(cLibraryEdit(next=>{copied=RFLibrary.duplicate(next,key,uid);next.libraryFolder=next.canvas.folderAssignments?.[copied.key]||'';next.view='library';}))announce('已复制整份内容，手持／地面与内部连线保留，计时与事件进度重置，数值保留；未发布到游戏。');return;}
      if(action==='delete'){
        const plan=RFLibrary.deletion(model,key);if(plan.dependents.length)throw Error('仍被这些流程引用，未删除：'+plan.dependents.join('、'));
        cLibraryDialog({title:'删除「'+row.name+'」的草稿？',message:`将移除这份内容及其 ${plan.boardIds.length} 张关联画板（包括手持／地面流程）。不会删除数据库或共享素材，也不会删除已生成物品、已放置方块或已发布规则；已发布规则需要另外停用。当前页面可点“撤销”恢复，刷新或关闭后不能撤销。`,confirm:'确认删除草稿',danger:true,submit:()=>cLibraryEdit(next=>RFLibrary.remove(next,key))});
      }
    }catch(error){announce('未完成：'+error.message);}
  }
  function cFolderAction(action,id=model[cCollectionFolder()]){
    if(!cLibraryAllowed())return;const section=cCollectionView(),folder=cFolders().find(f=>f.id===id);
    if(action==='new'||action==='rename'){
      if(action==='rename'&&!folder)return;
      cLibraryDialog({title:action==='new'?'新建文件夹':'重命名文件夹',value:folder&&action==='rename'?folder.name:'新文件夹',submit:name=>cLibraryEdit(next=>{const newId=action==='new'?uid():id;RFLibrary.folder(next,action==='new'?'create':'rename',{id:action==='new'?undefined:id,name,newId,section});next[cCollectionFolder(section)]=newId;next.view=section;})});return;
    }
    if(action==='delete'&&folder)cLibraryDialog({title:'删除文件夹「'+folder.name+'」？',message:'只删除文件夹，里面的内容全部移至“未归档”，不会删除任何项目。当前页面可以撤销。',confirm:'删除文件夹，保留内容',danger:true,submit:()=>cLibraryEdit(next=>{RFLibrary.folder(next,'delete',{id});next[cCollectionFolder(section)]='';next.view=section;})});
  }
  function cLibraryContext(target,x,y){
    const content=target.closest('[data-c-content-key]'),folder=target.closest('[data-c-folder]')||target.closest('[data-c-folder-row]')?.querySelector('[data-c-folder]');
    if(!content&&!folder&&!target.closest('#rf-library-list,#rf-building-list,.rf-content-grid'))return false;
    if(!cLibraryAllowed())return true;const items=[];
    if(content){
      const key=content.dataset.cContentKey;for(const [action,label] of [['open','打开画板'],['rename','重命名'],['duplicate','复制一份'],['move','移动到文件夹…']])items.push(cMenuItem('content:'+action,label,()=>cLibraryAction(action,key)));
      items.push({separator:true},{...cMenuItem('content:delete',key.startsWith('building:')?'删除建筑并停止作用…':'删除项目草稿…',()=>cLibraryAction('delete',key)),danger:true});
    }else if(folder){
      const id=folder.dataset.cFolder;items.push(cMenuItem('folder:open','打开文件夹',()=>{model[cCollectionFolder()]=id;model.view=cCollectionView();render();persist();}),cMenuItem('folder:new-content',cCollectionView()==='building-library'?'在这里新建建筑':'在这里新建内容',()=>cLibraryNew(id)));
      if(id&&id!=='all')items.push(cMenuItem('folder:rename','重命名文件夹',()=>cFolderAction('rename',id)),{...cMenuItem('folder:delete','删除文件夹，保留内容…',()=>cFolderAction('delete',id)),danger:true});
    }else items.push(cMenuItem('library:new-content',cCollectionView()==='building-library'?'新建建筑':'新建内容',()=>cLibraryNew()),cMenuItem('library:new-folder','新建文件夹',()=>cFolderAction('new')));
    items.push({separator:true},...cBackupMenuItems(),cMenuItem('library:import','导入配置…',()=>cOpenImport()),cMenuItem('library:export','导出全部草稿备份',()=>cExportLibrary()),cMenuItem('library:undo','撤销上一步 · Ctrl+Z',()=>$('undo').click(),!history.length));
    cContextMenu.show({items,x,y,origin:target.closest('button')||content||folder,label:content?'内容项目操作':folder?'文件夹操作':'内容库操作'});return true;
  }
  document.addEventListener('click',event=>{
    const button=event.target.closest('button');if(!button||!root.contains(button)||button.disabled)return;
    if(button.hasAttribute('data-c-content-menu')){event.stopImmediatePropagation();const rect=button.getBoundingClientRect();cLibraryContext(button,rect.left,rect.bottom);}
    else if(button.hasAttribute('data-c-library-action')){event.stopImmediatePropagation();cLibraryAction(button.dataset.cLibraryAction,button.closest('[data-c-content-key]').dataset.cContentKey);}
    else if(button.hasAttribute('data-c-folder-action')){event.stopImmediatePropagation();cFolderAction(button.dataset.cFolderAction);}
  },true);
  document.addEventListener('keydown',event=>{
    if(!['library','building-library'].includes(model.view)||event.target.closest('input,textarea,select,[contenteditable="true"],dialog')||cContextMenu.isOpen())return;
    if((event.ctrlKey||event.metaKey)&&event.key.toLowerCase()==='z'){event.preventDefault();$('undo').click();}
  });
