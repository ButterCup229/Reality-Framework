  let cYsmCatalog={models:[],message:'从游戏打开编辑器后，可读取当前客户端已加载的 YSM 模型'},cYsmRequest=null;
  function cYsmCatalogEditor(p){return `<button type="button" data-c-ysm-refresh ${cYsmRequest?'disabled':''}>${cYsmRequest?'读取中…':'刷新游戏中的 YSM 模型'}</button>${cYsmCatalog.models.length?`<label>选择已加载模型<select data-player-skin="ysmModel"><option value="">请选择…</option>${p.ysmModel&&!cYsmCatalog.models.includes(p.ysmModel)?opts([[p.ysmModel,p.ysmModel+'（当前目录未加载，保留）']],p.ysmModel):''}${opts(cYsmCatalog.models.map(id=>[id,id]),p.ysmModel||'')}</select></label>`:''}<p class="rf-help">${esc(cYsmCatalog.message)}</p>`;}
  document.addEventListener('click',async event=>{
    const el=event.target.closest('[data-c-ysm-refresh]');if(!el||!root.contains(el))return;
    event.stopImmediatePropagation();if(cYsmRequest)return;
    const id=crypto.randomUUID();cYsmRequest={id};cInspector();
    const d=await cEditorRequests.request('reality-ysm-models', {}, {
      id,response:'reality-ysm-models-result',timeout:28000,timeoutMessage:'读取超时；保留已选模型，可稍后刷新'
    });
    if(cYsmRequest?.id!==id)return;cYsmRequest=null;
    if(d.timeout)cYsmCatalog.message=d.message;
    else cYsmCatalog=d.ok&&Array.isArray(d.catalog?.models)?{models:d.catalog.models.filter(v=>typeof v==='string'),message:d.catalog.message||'已读取'}:{models:[],message:d.message||'未读取到模型目录'};
    cInspector();
  },true);
