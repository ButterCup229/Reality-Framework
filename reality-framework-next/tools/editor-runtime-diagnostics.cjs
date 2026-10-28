/* Manual snapshots plus explicit, whole-group abandonment. Never offer replay or refunds. */
function createRuntimeDiagnostics(document,anchor,load,recover=null){
  const make=(tag,text)=>{const node=document.createElement(tag);if(text!==undefined)node.textContent=text;return node;};
  const panel=make('details');panel.style.cssText='padding:8px;color:inherit;font:14px sans-serif';
  const title=make('summary','运行等待诊断 / 安全处置');
  const scope=make('p','范围：物品／方块／生物已经接受的延迟，以及连续流程中的等待记录。读取与刷新只读，不自动轮询。可明确放弃本次整个等待：先备份，再停止本组剩余分支；不重放、不撤回已有输出、不退款。全局规则请在上方规则列表先停用，核对日志再重新启用；本面板不假装列出所有全局进度。');
  const refreshButton=make('button','读取运行状态');refreshButton.type='button';
  const copyButton=make('button','显示可复制报告');copyButton.type='button';copyButton.disabled=true;
  const message=make('p','尚未读取。');message.setAttribute('role','status');
  const list=make('div');list.style.cssText='max-height:420px;overflow:auto';
  const report=make('textarea');report.hidden=true;report.readOnly=true;report.rows=8;report.style.cssText='width:100%;box-sizing:border-box';report.setAttribute('aria-label','只读运行诊断报告，可全选复制');
  panel.append(title,scope,refreshButton,copyButton,message,list,report);anchor.after(panel);
  const names={item:'物品',block:'方块',entity:'生物'},statuses={PENDING:'等待中',READY:'已到期 · 等下一次真实事件',CANCELLED:'已取消 · 不再继续旧步骤',FAILED:'失败记录',EXECUTING:'结果不确定 · 已冻结'};
  let busy=false;
  function render(data){
    list.replaceChildren();report.value='Reality 物理延迟诊断（只读快照；不是完整运行日志）\n'+JSON.stringify(data,null,2);copyButton.disabled=false;
    if(!data.available){message.textContent='诊断运行器未就绪，不能据此判断没有等待；请查看服务端日志。';return;}
    message.textContent='读取时游戏 tick '+data.tick+' · 共 '+data.total+' 条：等待 '+data.pending+'，失败 '+data.failed+'，结果不确定 '+data.uncertain+(data.omitted?'。仅显示前 '+data.rows.length+' 条，另有 '+data.omitted+' 条未列出，优先显示异常。':'。')+' 这是分支记录数，不是物品或点击次数。';
    if(!data.total)list.append(make('p','这份物理延迟队列目前为空；不代表所有类型的规则都没有等待。'));
    for(const row of data.rows){
      const entry=make('article');entry.style.cssText='padding:8px;border-bottom:1px solid #8885';
      entry.append(make('strong',(names[row.source]||row.source)+' · '+(statuses[row.status]||row.status)+(row.destroyed?' · 原来源已确认销毁':'')),make('p',row.reason),make('p','剩余 '+row.remainingTicks+' tick · 创建 '+row.created+' · 到期 '+row.due));
      const identity=make('details');identity.append(make('summary','查看来源与玩家身份'));
      const participant=row.participantState==='legacy_unknown'?'旧记录未明确':row.participantState==='none'?'无玩家参与':row.participantState==='item_owner'?'按原件独占，不按玩家拆分':row.participant||'无';
      identity.append(make('pre','记录：'+row.id+'\n模板：'+row.blueprint+'\n入口：'+row.program+'\n原件：'+row.instance+'\n维度：'+row.dimension+'\n参与者：'+participant+'\n原发起者：'+(row.actor||'无')+'\n原接收者：'+(row.target||'无独立目标')));entry.append(identity);list.append(entry);
      if(recover&&row.recoveryToken){
        const action=make('details');action.append(make('summary','放弃本次整个等待（'+row.groupBranches+' 个分支）'));
        action.append(make('p','不会补发、退款或撤回已生效输出。结果不确定时，请先检查当前游戏数值和服务端日志；同组其他分支也一起停止。备份只供核对，不能直接重放。'));
        const reason=make('input');reason.type='text';reason.maxLength=240;reason.placeholder='填写本次处置原因';reason.setAttribute('aria-label','处置原因');
        const checkbox=make('input');checkbox.type='checkbox';const label=make('label');label.append(checkbox,make('span','我确认放弃本次等待，不重放、不退款'));
        const submit=make('button','备份并放弃本次等待');submit.type='button';submit.disabled=true;
        const valid=()=>{submit.disabled=busy||!checkbox.checked||!reason.value?.trim();};checkbox.onchange=valid;reason.oninput=valid;
        submit.onclick=async()=>{
          if(busy||!checkbox.checked||!reason.value?.trim())return;busy=true;submit.disabled=true;refreshButton.disabled=true;
          try{const result=await recover({task:row.id,token:row.recoveryToken,reason:reason.value.trim(),confirm:true});render(await load());message.textContent+=' 已放弃 '+result.branches+' 个分支；备份：'+result.archive+'。';}
          catch(error){list.replaceChildren();copyButton.disabled=true;report.value='';report.hidden=true;message.textContent='处置未确认：'+error.message+'。不会自动重试；请手动重新读取当前队列，不能根据超时判断有没有生效。';}
          finally{busy=false;refreshButton.disabled=false;}
        };
        action.append(reason,label,submit);entry.append(action);
      }
    }
  }
  async function refresh(){
    if(busy)return;busy=true;refreshButton.disabled=true;copyButton.disabled=true;message.textContent='正在读取，只读查询不会执行任务…';
    try{render(await load());}catch(error){list.replaceChildren();report.value='';report.hidden=true;copyButton.disabled=true;message.textContent='未读取：'+error.message+'。之前的结果已撤下；请检查游戏连接与创作权限。';}
    finally{busy=false;refreshButton.disabled=false;}
  }
  refreshButton.onclick=refresh;copyButton.onclick=()=>{report.hidden=!report.hidden;if(!report.hidden){report.focus();report.select();}};
  panel.addEventListener('toggle',()=>{if(panel.open)void refresh();});
  return {panel,refresh,message,list,report,refreshButton,copyButton};
}
if(typeof module!=='undefined'&&module.exports)module.exports=createRuntimeDiagnostics;
