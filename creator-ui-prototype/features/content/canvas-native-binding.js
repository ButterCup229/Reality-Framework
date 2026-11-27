// References to actual native instances. These cards never enter template
// publication or item generation; the original Mod remains the item owner.
let cNativeBusy=false;
function cNativeBinding(){return cBoard()?.nativeBinding;}
function cNativeImport(receipt){
  if(!receipt?.selected)return;
  if(!/^[0-9a-f-]{36}$/i.test(receipt.id)||typeof receipt.sourceId!=='string'||typeof receipt.itemId!=='string')throw Error('实物绑定回执无效');
  if(!cLibraryAllowed())return;
  cCommit(()=>{
    let b=model.canvas.boards.find(board=>board.nativeBinding?.id===receipt.id);
    if(!b){
      const name=receipt.name||receipt.itemId,o=makeObject(uid(),name,'item');model.objects.push(o);
      b=cNewBoard(name,'item');b.ownerId=o.id;b.form='held';b.kind='item';
      const n=cNode('object',60,90);n.name=name;n.kind='item';n.props={};b.nodes=[n];model.canvas.boards.push(b);
    }
    b.nativeBinding=clone(receipt);model.canvas.boardId=b.id;model.objectId=b.ownerId;model.view='canvas';cSelected=new Set([b.nodes[0].id]);
  });
  announce('已建立实物对象卡；没有额外生成游戏物品。');
}
async function cNativeRequest(operation){
  const boardId=cBoard()?.id,bound=cNativeBinding();if(!bound||cNativeBusy)return;cNativeBusy=true;
  try{
    const body={kind:'native',operation,id:bound.id};
    const result=await cEditorRequests.request('reality-instance-request',{body},{response:'reality-instance-result',timeoutMessage:'绑定请求结果未确认；请重新读取，不自动重试。'});
    if(!result.ok)throw Error(result.message);if(!result.receipt?.selected||result.receipt.id!==bound.id)throw Error('回执不属于当前绑定，原卡保留');
    const target=model.canvas.boards.find(board=>board.id===boardId&&board.nativeBinding?.id===bound.id);
    if(!target)throw Error('原对象卡已被删除或改绑；服务端结果已保存，请重新选取实物');
    cCommit(()=>{target.nativeBinding=clone(result.receipt);});announce(result.message||'绑定已更新');
  }catch(error){announce(error.message);}finally{cNativeBusy=false;cInspector();}
}
const cNativeBaseContext=cCanvasContext;
cCanvasContext=function(){
  const b=cNativeBinding();if(!b)return cNativeBaseContext();
  return `<div class="rf-c-context"><button data-c-nav="library">← 内容库</button><strong>${esc(cBoard().name)}</strong><span>原生实物绑定</span><button data-native-read>重新读取绑定</button><button data-c-action="export">导出对象卡</button></div><p class="rf-help">这张卡引用现有实物，不生成副本，不把它替换成 Reality 物品。原 Mod 管理模型、容量、升级和操作。这里记录选中的实物身份；库存仍按原 Mod 与已有建筑卡设置运行。</p>`;
};
const cNativeBaseInspector=cInspector;
cInspector=function(){
  const b=cNativeBinding();if(!b)return cNativeBaseInspector();
  $('c-inspector').innerHTML=`<h3>选中的实物</h3><label>原生物品 ID<input readonly value="${esc(b.itemId)}"></label>${b.blockId?`<label>原生方块 ID<input readonly value="${esc(b.blockId)}"></label>`:''}<label>绑定 ID<input data-native-id readonly value="${esc(b.id)}"></label><label>原生身份<input readonly value="${esc(b.sourceId)}"></label><p>${b.portable?'手持与放置形态使用同一实物绑定；Q 丢出不会另建对象卡。':'当前绑定此实物；未知模组的私有拾取／变形流程需要适配。'}</p>`;
};
root.addEventListener('click',event=>{
  const button=event.target.closest('button');if(!button)return;
  if(button.hasAttribute('data-native-read')){event.stopImmediatePropagation();cNativeRequest('read');return;}
  if(cNativeBinding()&&button.matches('[data-c-publish],[data-c-reload],[data-c-deliver],[data-c-edit-ground],[data-c-workspace],[data-c-add],[data-c-mount]')){event.stopImmediatePropagation();announce('原生绑定不会生成或替换实物；此入口没有接管第三方物品的普通模板流程。');}
},true);
root.addEventListener('contextmenu',event=>{if(cNativeBinding()&&event.target.closest('.rf-c-main')){event.preventDefault();event.stopImmediatePropagation();}},true);
// Wait for the saved world draft before importing. Never overwrite a blocked
// load, an instance scratch workspace, or a different native binding.
async function cNativeInitial(){
  try{const result=await cEditorRequests.request('reality-current-context',{}, {response:'reality-current-context-result',timeout:12000,timeoutMessage:'未读取游戏选取目标'});if(!result.ok||!result.context?.nativeSelection)return;
    const selection=result.context.nativeSelection;
    let attempts=0;const apply=()=>{if(loadBlocked){if(++attempts<80)setTimeout(apply,250);return;}if(typeof cInstanceSession!=='undefined'&&cInstanceSession)return;
      if(selection.itemLocator){cInstanceRequest('read','item',selection.itemLocator);return;}
      cNativeImport(selection);};apply();
  }catch(error){console.warn('Native object selection:',error.message);}
}
setTimeout(cNativeInitial,0);
