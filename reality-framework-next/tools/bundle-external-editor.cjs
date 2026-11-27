// Packages the reviewed standalone editor with a server-backed save bridge.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),vm=require('node:vm');
const root=path.resolve(__dirname,'..');
let html=fs.readFileSync(path.join(root,'../creator-ui-prototype/index.html'),'utf8').replaceAll('\r\n','\n');
function replaceOnce(from,to){assert.equal(html.split(from).length,2,'Expected one occurrence: '+from.slice(0,80));html=html.replace(from,()=>to);}
// Only the outer host may call the local bridge. Keep the opaque editor frame isolated.
html=html.replace('connect-src blob: data:;',"connect-src 'self' blob: data:;");
replaceOnce('<script>(() => {\n  const frame', '<script>(async () => {\n  const frame');
const start=html.indexOf('  let storage = null;\n  let state = null;');
const end=html.indexOf('  const initialGlobals = {',start);assert.ok(start>0&&end>start);
html=html.slice(0,start)+`  const token=location.hash.slice(1)||sessionStorage.getItem('reality-editor-session')||'';
  if(token)sessionStorage.setItem('reality-editor-session',token);
  history.replaceState(null,'',location.pathname);
  const banner=document.createElement('div');
  banner.style.cssText='padding:8px 12px;background:#142d35;color:#d7f4ee;font:14px sans-serif;border-radius:6px;margin-bottom:8px';
  document.body.prepend(banner);
  banner.hidden=true;banner.setAttribute('role','alert');
  const update=text=>{banner.textContent=text;banner.hidden=!text;};
  async function api(method,body){
    const response=await fetch('/api/state',{method,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:body==null?undefined:JSON.stringify(body)});
    if(!response.ok)throw Error(await response.text()||'保存失败，请检查游戏连接');
    return response.json();
  }
  let remote;
  try{remote=await api('GET');}catch(error){update('无法读取世界草稿：'+error.message+'。请从游戏重新打开。');frame.remove();return;}
  let state=remote.state==null?null:parseState(JSON.stringify(remote.state));
  ${fs.readFileSync(path.join(root,'../creator-ui-prototype/features/workspace/draft-merge.cjs'),'utf8')}
  // Track the merge receipt actually seen by each queued page snapshot.
  const authoringBases=new Map([[0,state]]),authoringWrites=new Map();let authoringEpoch=0,newestReceivedEpoch=0;
  let revision=remote.revision,saveTail=Promise.resolve(),saveError=null,outstanding=0;
  const storage={};
  window.realityMediaGateway=async body=>{
    const run=async()=>{const response=await fetch('/api/media',{method:'PUT',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify(body)});if(!response.ok)throw Error(await response.text());return response.json();};
    const task=saveTail.then(run);saveTail=task.catch(()=>{});return task;
  };
  window.realitySkinPreviewGateway=async(body,signal)=>{const response=await fetch('/api/skin-preview',{method:'PUT',signal,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify(body)});if(!response.ok)throw Error(await response.text());return response.json();};
  window.realityObjectPreviewGateway=async(body,signal)=>{const response=await fetch('/api/render-preview',{method:'PUT',signal,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify(body)});if(!response.ok)throw Error(await response.text());return response.json();};
  window.realityYsmCatalogGateway=async()=>{const response=await fetch('/api/ysm-models',{headers:{Authorization:'Bearer '+token}});if(!response.ok)throw Error(await response.text());return response.json();};
  let databaseRulesBusy=false;
  let contextRead=null;
  window.addEventListener('message',async event=>{
    const data=event.data;
    if(event.source!==frame.contentWindow||data?.type!=='reality-current-context'||typeof data.id!=='string')return;
    const respond=(ok,context,message)=>frame.contentWindow.postMessage({type:'reality-current-context-result',id:data.id,ok,context,message},'*');
    try{
      if(!contextRead)contextRead=(async()=>{
        const response=await fetch('/api/context',{headers:{Authorization:'Bearer '+token},signal:AbortSignal.timeout(10000)});
        if(!response.ok)throw Error(await response.text());
        return response.json();
      })().finally(()=>{contextRead=null;});
      respond(true,await contextRead,'已读取当前维度');
    }catch(error){respond(false,null,'无法读取当前维度，请手动填写。'+error.message);}
  });
  window.addEventListener('message',async event=>{
    const data=event.data;if(event.source!==frame.contentWindow||data?.type!=='reality-database-rules'||typeof data.id!=='string')return;
    const respond=(ok,message,catalog)=>frame.contentWindow.postMessage({type:'reality-database-rules-result',id:data.id,ok,message,catalog},'*');
    if(databaseRulesBusy){respond(false,'正在处理规则开关，请刷新确认。');return;}
    const change=data.change;
    if(change!=null&&((typeof change.id==='string')===(typeof change.boardId==='string')||typeof change.enabled!=='boolean'||!Number.isSafeInteger(change.revision))){respond(false,'规则开关请求无效。');return;}
    databaseRulesBusy=true;const controller=new AbortController();const deadline=setTimeout(()=>controller.abort(),28000);
    try{
      const response=await fetch('/api/rules',{method:change?'PUT':'GET',signal:controller.signal,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:change?JSON.stringify({...(change.boardId!=null?{boardId:change.boardId}:{id:change.id}),enabled:change.enabled,revision:change.revision}):undefined});
      if(!response.ok)throw Error(await response.text());
      const catalog=await response.json();respond(true,change?'游戏运行状态已更新。':'已读取当前世界的实际规则状态。',catalog);
    }catch(error){respond(false,'未确认：'+error.message+'。请刷新确认实际状态，未自动重复提交。');}
    finally{clearTimeout(deadline);databaseRulesBusy=false;}
  });
  let valuesBusy=false,backupsBusy=false;
  window.addEventListener('message',async event=>{
    const data=event.data;if(event.source!==frame.contentWindow||typeof data?.id!=='string')return;
    const values=data.type==='reality-database-values',backups=data.type==='reality-editor-backups';if(!values&&!backups)return;
    const respond=(ok,message,result)=>frame.contentWindow.postMessage({type:data.type+'-result',id:data.id,ok,message,...(values?{catalog:result}:{receipt:result})},'*');
    const body=data.body,allowed=values?['read','publish','grant','set','remove']:['list','create','read'];
    if(!body||!allowed.includes(body.operation)){respond(false,'请求无效');return;}
    if(values?valuesBusy:backupsBusy){respond(false,'正在处理上一次操作，请等待回执');return;}
    const write=values?body.operation!=='read':body.operation==='create';
    if(write&&instanceActive){respond(false,'当前为单实例工作副本，请结束实例编辑后操作模板草稿');return;}
    if(values)valuesBusy=true;else backupsBusy=true;
    const controller=new AbortController(),deadline=setTimeout(()=>controller.abort(),28000);
    try{
      if(write){await saveTail;if(saveError)throw saveError;}
      if(controller.signal.aborted)throw Error('连接超时');
      const response=await fetch(values?'/api/variables':'/api/backups',{method:'PUT',signal:controller.signal,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({...body,revision})});
      if(!response.ok)throw Error(await response.text());const result=await response.json();respond(true,result.message||'操作完成',result);
    }catch(error){respond(false,'未确认：'+error.message+'；请刷新实际状态核对，未自动重试。');}
    finally{clearTimeout(deadline);if(values)valuesBusy=false;else backupsBusy=false;}
  });
  ${fs.readFileSync(path.join(__dirname,'editor-runtime-diagnostics.cjs'),'utf8')}
  const diagnosticsDialog=document.createElement('dialog');diagnosticsDialog.style.cssText='width:85%;max-width:1000px;max-height:85vh;overflow:auto;background:#20262c;color:#ecf2f5;border:1px solid #53616c;border-radius:10px';
  const diagnosticsClose=document.createElement('button');diagnosticsClose.textContent='关闭运行诊断';diagnosticsClose.onclick=()=>diagnosticsDialog.close();diagnosticsDialog.append(diagnosticsClose);document.body.append(diagnosticsDialog);
  const diagnostics=createRuntimeDiagnostics(document,diagnosticsClose,async()=>{
    const response=await fetch('/api/diagnostics',{method:'GET',headers:{Authorization:'Bearer '+token}});
    if(!response.ok)throw Error(await response.text()||'读取运行诊断失败');
    return response.json();
  },async body=>{
    const response=await fetch('/api/recovery',{method:'PUT',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({...body,revision})});
    if(!response.ok)throw Error(await response.text()||'等待处置未确认');return response.json();
  });
  window.addEventListener('message',event=>{if(event.source!==frame.contentWindow||event.data?.type!=='reality-open-diagnostics')return;diagnosticsDialog.showModal();if(diagnostics.panel.open)void diagnostics.refresh();else diagnostics.panel.open=true;});
  let instanceDirty=false,instanceBusy=false,instanceActive=false;
  window.addEventListener('beforeunload',event=>{if(outstanding||saveError||instanceDirty||instanceBusy||buildingBusy){event.preventDefault();event.returnValue='';}});
`+html.slice(end);
replaceOnce('channel.port1.addEventListener("message", (event) => {','channel.port1.addEventListener("message", async (event) => {');
const writeStart=html.indexOf('      let ok = false;\n      try {',html.indexOf('const token=location.hash'));
const writeEnd=html.indexOf('      channel.port1.postMessage({',writeStart);assert.ok(writeStart>0&&writeEnd>writeStart);
html=html.slice(0,writeStart)+`      let ok=false;
      outstanding++;
      const epoch=Number.isSafeInteger(data.authoringEpoch)?data.authoringEpoch:0;
      newestReceivedEpoch=Math.max(newestReceivedEpoch,epoch);authoringWrites.set(epoch,(authoringWrites.get(epoch)||0)+1);
      try {
        const next=parseState(data.state);
        const save=saveTail.then(async()=>{
          let receipt,merged;
          for(let attempt=0;attempt<3;attempt++){
            if(!authoringBases.has(epoch))throw Error('共同编辑回执已失效，请保留本页并重新读取草稿');
            merged=RFDraftMerge.merge(authoringBases.get(epoch),next,state);
            try{receipt=await api('PUT',{revision,state:merged});break;}
            catch(error){const latest=await api('GET');if(latest.revision===revision)throw error;revision=latest.revision;state=latest.state;if(attempt===2)throw Error('共同编辑保存较密集，请稍后再保存；当前修改保留');}
          }
          revision=receipt.revision;state=merged;authoringBases.set(epoch,next);saveError=null;
          if(JSON.stringify(merged)!==JSON.stringify(next)){const nextEpoch=++authoringEpoch;authoringBases.set(nextEpoch,merged);frame.contentWindow.postMessage({type:'reality-draft-merged',base:next,state:merged,epoch:nextEpoch},'*');}
          update((receipt.buildingNotices||[]).join('；'));
        });
        saveTail=save.catch(error=>{saveError=error;});
        await save;ok=true;
      }catch(error){saveError=error;update('未保存：'+error.message+' · 请先导出当前修改，勿直接关闭。');}
      finally{outstanding--;authoringWrites.set(epoch,authoringWrites.get(epoch)-1);for(const key of authoringBases.keys())if(key<newestReceivedEpoch&&!authoringWrites.get(key)){authoringBases.delete(key);authoringWrites.delete(key);}}
`+html.slice(writeEnd);
const deliveryStart=html.indexOf('  // RF_DELIVERY_HOST');
const deliveryEnd=html.indexOf('  const channel = new MessageChannel();',deliveryStart);
assert.ok(deliveryStart>0&&deliveryEnd>deliveryStart);
html=html.slice(0,deliveryStart)+`  let giving=false,buildingBusy=false;
  window.addEventListener('message',async event=>{
    const data=event.data;if(event.source!==frame.contentWindow||data?.type!=='reality-building-request'||typeof data.id!=='string')return;
    const body=data.body;
    const respond=(ok,message,receipt)=>frame.contentWindow.postMessage({type:'reality-building-result',id:data.id,ok,message,receipt,sceneId:body?.sceneId,cardId:body?.cardId,locateSide:body?.locateSide},'*');
    if(!body||!['read','locate','record','stop','capture','publish','reload','withdraw','enable','original','resume','clone','preview','preview_stop','delete','restore'].includes(body.operation)){respond(false,'未知建筑操作');return;}
    if(instanceActive||buildingBusy||instanceBusy||giving){respond(false,'请先结束实例编辑或等待上一项操作完成');return;}
    buildingBusy=true;const controller=new AbortController(),deadline=setTimeout(()=>controller.abort(),28000);
    try{
      // Reserve the same queue as autosave: a later layout save must not overtake
      // this request and invalidate its editor revision while it is in flight.
      const operation=saveTail.then(async()=>{
        if(saveError&&!['read','withdraw','enable','original','resume','stop','preview_stop','restore'].includes(body.operation))throw saveError;if(controller.signal.aborted)throw Error('建筑连接超时');
        const response=await fetch('/api/instance',{method:'PUT',signal:controller.signal,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({...body,kind:'building',revision})});
        if(!response.ok)throw Error(await response.text());return response.json();
      });
      saveTail=operation.then(()=>{},()=>{});
      const receipt=await Promise.race([operation,new Promise((resolve,reject)=>controller.signal.addEventListener('abort',()=>reject(Error('建筑连接超时')),{once:true}))]);respond(true,receipt.message,receipt);
    }catch(error){respond(false,'未确认：'+error.message+'。请读取游戏记录核对，未自动重试。');}
    finally{clearTimeout(deadline);buildingBusy=false;}
  });
  window.addEventListener('message',async event=>{
    const data=event.data;if(event.source!==frame.contentWindow)return;
    if(data?.type==='reality-instance-dirty'){instanceDirty=data.dirty===true;if(typeof data.active==='boolean')instanceActive=data.active;return;}
    if(data?.type!=='reality-instance-request'||typeof data.id!=='string'||!data.body||!['read','apply','restore'].includes(data.body.operation))return;
    const respond=(ok,message,receipt,uncertain=false)=>frame.contentWindow.postMessage({type:'reality-instance-result',id:data.id,ok,message,receipt,uncertain},'*');
    const kind=data.body.kind??'block';if(!['block','entity','item','native'].includes(kind)){respond(false,'不支持此类实例编辑；请选择主手物品、方块或生物');return;}
    if(instanceBusy||giving||buildingBusy){respond(false,'正在处理另一项请求，请等待回执');return;}
    instanceBusy=true;const controller=new AbortController();const deadline=setTimeout(()=>controller.abort(),28000);
    try{
      await Promise.race([saveTail,new Promise((resolve,reject)=>controller.signal.addEventListener('abort',()=>reject(Error('实例连接超时')),{once:true}))]);if(saveError)throw saveError;
      const response=await fetch('/api/instance',{method:'PUT',signal:controller.signal,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({...data.body,kind,revision})});
      if(!response.ok)throw Error(await response.text());
      const receipt=await response.json();respond(true,receipt.message,receipt);
    }catch(error){respond(false,controller.signal.aborted?'实例连接超时；工作副本保留，未自动重试，请重新读取确认结果':error.message,null,data.body.operation!=='read');}finally{clearTimeout(deadline);instanceBusy=false;}
  });
  window.addEventListener('message',async event=>{
    const data=event.data;
    if(event.source!==frame.contentWindow||!['reality-give-content','reality-publish-content'].includes(data?.type)||typeof data.id!=='string'||typeof data.boardId!=='string')return;
    const publish=data.type==='reality-publish-content';
    const respond=(ok,message)=>frame.contentWindow.postMessage({type:'reality-give-result',id:data.id,ok,message},'*');
    if(instanceActive){respond(false,'当前是单实例工作副本，不能发布模板或生成物品；请先结束实例编辑');return;}
    if(giving||instanceBusy||buildingBusy){respond(false,'正在发布、生成或处理实例，请等待上一次回执');return;}
    giving=true;
    try{
      await saveTail;if(saveError&&!['withdraw','give'].includes(data.operation)&&data.type!=='reality-give-content')throw saveError;
      const response=await fetch(publish?'/api/publish':'/api/give',{method:'PUT',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({revision,boardId:data.boardId,entryId:data.entryId,requestId:data.id,operation:data.operation||'apply'})});
      if(!response.ok)throw Error(await response.text());
      const receipt=await response.json();respond(true,receipt.message);
    }catch(error){respond(false,error.message);}finally{giving=false;}
  });
`+html.slice(deliveryEnd);
html=html.replace('保存样稿&lt;/button&gt;','保存世界草稿&lt;/button&gt;').replaceAll('独立 UI 样稿','世界编辑草稿')
 .replaceAll('样稿已保存；不会写入 Mod','世界草稿已保存；尚未发布到游戏').replaceAll('修改已保存到样稿','修改已保存到世界草稿')
 .replaceAll('超出本地保存容量','超出世界草稿容量');
html=html.replaceAll('仅编辑样稿数据','草稿保存至当前世界').replaceAll('不连接游戏或 Mod','修改自动保存草稿；应用到游戏后生效，建筑自动热更新');
const output=path.join(root,'versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html');
for(const match of html.matchAll(/<script>([\s\S]*?)<\/script>/g))new vm.Script(match[1]);
fs.mkdirSync(path.dirname(output),{recursive:true});fs.writeFileSync(output,html);
fs.copyFileSync(path.join(root,'../creator-ui-prototype/THREE-LICENSE.txt'),path.join(path.dirname(output),'THREE-LICENSE.txt'));
fs.copyFileSync(path.join(root,'../creator-ui-prototype/VANILLA-RESOURCES.txt'),path.join(path.dirname(output),'VANILLA-RESOURCES.txt'));
console.log('Packaged external editor with authenticated world draft storage.');
