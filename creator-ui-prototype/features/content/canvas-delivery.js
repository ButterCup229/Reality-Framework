  let cDeliveryBusy=false;
  // The toolbar acts on the board. Later forms remain inside their entry's component.
  function cPhysicalEntries(board){return RFGraph.components(board).map(part=>RFGraph.componentEntry(part)).filter(entry=>entry&&['item','entity','block'].includes(entry.kind));}
  function cPlayerDisplayNotice(){const message=RFGraph.playerInventoryError(cBoard())||RFGraph.playerBehaviorError(cBoard())||RFGraph.playerDisplayError(cBoard());return message?`<p class="rf-c-error">发布限制：${esc(message)}。草稿仍可编辑和模拟；发布时整份拒绝，不会覆盖现有规则。</p>`:'';}
  document.addEventListener('click',async event=>{
    const button=event.target.closest('[data-c-deliver],[data-c-publish],[data-c-reload],[data-c-delivery-help]');
    if(!button||!root.contains(button))return;
    event.stopImmediatePropagation();
    if(button.hasAttribute('data-c-delivery-help')){$('c-inspector').innerHTML=cGameCoverage();return;}
    if(cWorkspaceMode==='test'){announce('草稿模拟区不执行发布或生成；请返回制作画板后再操作。');return;}
    if(typeof cInstanceSession!=='undefined'&&cInstanceSession){announce('当前是单实例工作副本，请使用实例应用按钮；结束实例编辑后才能发布模板或生成物品。');return;}
    if(cDeliveryBusy||databaseRules.pending)return;
    if(loadBlocked||cMigrationError){announce('原数据未就绪，不能发布或生成');return;}
    const authored=cBoard(),publish=!button.hasAttribute('data-c-deliver');
    if(authored.form==='ground'){
      announce('请回到物品手持入口发布完整内容；独立丢出流程随所属物品一起更新。');return;
    }
    const operation=!publish?'give':button.hasAttribute('data-c-reload')?'reload':cApplied(authored)?'withdraw':'apply';
    cDeliveryBusy=true;button.disabled=true;cSyncRuleControl();const boardId=authored.id;let completed=0,sent=false,total=0;
    try{
      let targets;
      if(operation==='withdraw')targets=cBoardApplicationRows(authored).map(row=>({entryId:row.entryId,operation}));
      else if(operation==='give'){
        const entries=cPhysicalEntries(authored);
        if(!entries.length)throw Error('当前画板没有可生成的物品或生物入口');
        targets=entries.map(entry=>{
          const row=cApplicationRow(authored,entry.id);
          if(!row||row.applied===false)throw Error(`请先应用「${entry.name||'未应用物品'}」；本次尚未生成任何物品`);
          return {entryId:entry.id,operation};
        });
      }else targets=RFGraph.components(authored).map(part=>{
        const entry=RFGraph.componentEntry(part);if(!entry||!['item','entity','block','world','player'].includes(entry.kind))throw Error('每条独立规则需要一个对象入口，请检查未连接或重复的入口');
        const executable=RFGraph.executable(part),chain=RFGraph.triggerChainIssues(executable)[0];if(chain)throw Error(chain.message);
        const displayError=RFGraph.playerInventoryError(executable)||RFGraph.playerBehaviorError(executable)||RFGraph.playerDisplayError(executable);if(displayError)throw Error(displayError);
        const row=cApplicationRow(authored,entry.id);return {entryId:entry.id,operation:operation==='reload'&&(!row||row.applied===false)?'apply':operation};
      });
      total=targets.length;if(!total)throw Error('当前画板没有可操作的规则');
      if(['apply','reload'].includes(operation)){
        if(!await persist(true))throw Error('草稿尚未成功保存，未发送应用请求');
      }
      announce(operation==='withdraw'?'正在撤销应用；实物和自身数据保留…':operation==='give'?'正在按已应用版本生成…':operation==='reload'?'正在校验并 Reload…':'正在校验并应用到游戏…');
      let message='';
      // 逐入口等待真实回执，完成数量可用于部分失败诊断；后续失败不重发已经成功的入口。
      for(const target of targets){
        const id=crypto.randomUUID();sent=true;
        const result = await cEditorRequests.request(publish?'reality-publish-content':'reality-give-content',
          {boardId,...target}, {id,response:'reality-give-result',
            timeoutMessage:publish?'发布回执超时，结果待确认；未自动重复提交。':'生成回执超时，请先检查游戏背包；未自动重复发放。'});
        if(!result.ok)throw Error(result.message);completed++;message=result.message;
      }
      await requestDatabaseRules();
      if(operation==='give'&&total>1)message=`已按已应用版本生成 ${completed} 件，每个独立物品／生物入口各 1 件，已放入背包；没有应用草稿改动`;
      if(publish&&total>1)message=operation==='withdraw'?'已撤销当前画板的全部规则；实物和自身数据保留':operation==='reload'?'已刷新当前画板的全部规则，原有规则的开关状态保持不变；新增规则默认关闭':'已应用当前画板的全部规则，点击开启即可运行';
      announce(message);cLibraryDialog({title:'操作完成',message,confirm:'知道了',submit:()=>{}});
    }catch(error){if(sent)await requestDatabaseRules();const message=(sent?`未全部完成（已完成 ${completed}/${total}，未自动重试）：`:'未完成：')+error.message;announce(message);cLibraryDialog({title:'操作未完成',message,confirm:'返回修改',submit:()=>{}});}finally{cDeliveryBusy=false;button.disabled=false;cSyncRuleControl();}
  },true);

  const cDeliveryLabelObserver=new MutationObserver(()=>{
    const give=root.querySelector('[data-c-deliver]'),publish=root.querySelector('[data-c-publish]'),reload=root.querySelector('[data-c-reload]');
    if(!give&&!publish)return;
    const b=cBoard(),entries=cPhysicalEntries(b),ground=b?.form==='ground';
    const applied=cApplied(b),busy=cDeliveryBusy||!!databaseRules.pending;
    if(give){const label=entries.length>1?'生成全部物品':entries[0]?.kind==='entity'?'生成刷怪蛋':'生成到手上',hidden=!entries.length||cWorkspaceMode==='test';if(give.textContent!==label)give.textContent=label;if(give.hidden!==hidden)give.hidden=hidden;give.disabled=busy||!entries.length||entries.some(entry=>{const row=cApplicationRow(b,entry.id);return !row||row.applied===false;})||ground;give.title='使用已应用版本，每个独立物品／生物入口各生成 1 件；后续变化形态不会额外生成';}
    if(publish){const label=applied?'撤销应用':'应用到游戏';if(publish.textContent!==label)publish.textContent=label;publish.disabled=busy||ground;publish.title=applied?'卸载当前画板的全部规则，保留草稿、实物及自身数据':'将当前画板的全部规则应用到游戏；不额外生成实物';}
    if(reload){reload.disabled=busy||!applied||ground;reload.hidden=cWorkspaceMode==='test';}
  });cDeliveryLabelObserver.observe(root,{childList:true,subtree:true});
