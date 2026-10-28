  // Backups are explicit immutable snapshots. Auto-save only writes the current draft.
  function cBackupTime(value){const date=new Date(value);return date.toLocaleString(undefined,{hour12:false})+'.'+String(date.getMilliseconds()).padStart(3,'0');}
  function cBackupMenuItems(){return [cMenuItem('backup:create','保存备份记录',()=>cCreateBackup()),cMenuItem('backup:list','按时间查看备份记录…',()=>cOpenBackups())];}
  async function cBackupRequest(body){
    const result = await cEditorRequests.request('reality-editor-backups', {body}, {
      response:'reality-editor-backups-result', timeoutMessage:'备份请求未确认，请刷新记录核对；未自动重试'
    });
    if(!result.ok)throw Error(result.message||'未完成备份操作');
    return result.receipt;
  }
  async function cCreateBackup(){
    if(!cLibraryAllowed())return false;
    if(cEditorRequests.count('reality-editor-backups-result')){announce('正在处理备份，请等待回执');return false;}
    try{if(await persist()!==true)return false;const result=await cBackupRequest({operation:'create'});announce('已保存备份记录 · '+cBackupTime(result.entry.createdAt)+'；未发布到游戏');return true;}
    catch(error){announce(error.message);return false;}
  }
  async function cOpenBackups(){
    if(!cLibraryAllowed())return;cHideMenu();root.querySelector('#rf-backups-dialog')?.remove();
    const dialog=document.createElement('dialog');dialog.id='rf-backups-dialog';dialog.setAttribute('aria-label','按时间查看草稿备份');
    dialog.innerHTML='<div class="rf-library-dialog-body"><h3>备份记录</h3><p>按保存时间从新到旧排列。恢复只改变草稿，不会发布到游戏；恢复前会另存当前草稿为备份。</p><div data-backup-list>正在读取…</div><div class="rf-actions"><button data-backup-refresh>刷新记录</button><button data-backup-close>关闭</button></div></div>';
    const list=dialog.querySelector('[data-backup-list]');
    async function refresh(){try{const {entries}=await cBackupRequest({operation:'list'});list.innerHTML=entries.map(row=>`<div class="rf-backup-row"><strong>${esc(cBackupTime(row.createdAt))}</strong><span>${Math.ceil(row.bytes/1024)} KB</span><button data-backup-restore="${esc(row.id)}">恢复为草稿…</button><button data-backup-download="${esc(row.id)}">下载</button></div>`).join('')||'<p>还没有手动备份记录。编辑时的自动保存不产生历史备份。</p>';}catch(error){list.textContent=error.message;}}
    let busy=false;
    dialog.addEventListener('click',async event=>{
      event.stopPropagation();const b=event.target.closest('button');if(!b||busy)return;
      if(b.hasAttribute('data-backup-close')){dialog.close();dialog.remove();return;}
      if(b.hasAttribute('data-backup-refresh')){await refresh();return;}
      const id=b.dataset.backupRestore||b.dataset.backupDownload;if(!id)return;busy=true;b.disabled=true;
      try{const {backup}=await cBackupRequest({operation:'read',backupId:id});
        if(b.dataset.backupDownload){const url=URL.createObjectURL(new Blob([JSON.stringify(backup,null,2)],{type:'application/json'})),a=document.createElement('a');a.href=url;a.download='reality-draft-'+id+'.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);}
        else {const next=clone(backup.state.privateContent.studio);validate(next);dialog.close();dialog.remove();
          cLibraryDialog({title:'恢复这份备份为草稿？',message:'先备份当前草稿，再恢复选中的记录。已发布内容和游戏数值保持不变。',confirm:'备份当前并恢复',submit:()=>{
            const confirm=root.querySelector('#rf-library-dialog-confirm'),modal=confirm.closest('dialog'),before=JSON.stringify(model);confirm.disabled=true;
            (async()=>{try{if(!await cCreateBackup())throw Error('当前草稿未完成备份，未恢复');if(!modal.isConnected){announce('已取消恢复；当前草稿的备份记录保留');return;}if(JSON.stringify(model)!==before)throw Error('等待期间草稿发生变化，请重新选择备份');snapshot();model=next;safeSelection();cSelected.clear();cSelectedEdge=null;cPending=null;render();if(await persist()!==true)throw Error('备份已载入当前页，但自动保存失败，请勿关闭');modal.close();modal.remove();announce('已恢复备份为草稿；未发布到游戏');}catch(error){modal.querySelector('[role=alert]').textContent=error.message;confirm.disabled=false;}})();return false;
          }});
        }
      }catch(error){announce('备份操作未完成：'+error.message);}finally{busy=false;b.disabled=false;}
    });
    dialog.addEventListener('cancel',()=>dialog.remove());root.append(dialog);dialog.showModal();await refresh();
  }
  root.addEventListener('click',event=>{if(event.target.closest('[data-editor-backups]'))cOpenBackups();});
