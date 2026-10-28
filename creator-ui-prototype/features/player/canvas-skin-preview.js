  // One outstanding pull request. No server stream: no visible preview means no renders.
  const cSkinImages=new Map(),cSkinViews=new Map(),cSkinJobs=new Map(),cSkinSeen=new WeakSet(),cSkinObserved=new Set(),cSkinVisible=new Set(),cSkinTimers=new Map();
  let cSkinPending=null,cSkinDrag=null,cPreviewNative=false;
  const cSkinAssetVersions=new Map();let cSkinAssetSequence=0;
  function cSkinAssets(request){
    if(!request.kind)return {assets:[],versions:[]};
    const ids=new Set(Object.entries(request.props||{}).filter(([k])=>k.endsWith('Asset')||k.startsWith('layerTexture_')).map(([,v])=>v));
    const assets=cAssets().filter(a=>ids.has(a.id)),versions=assets.map(a=>{
      const {data,...meta}=a,metadata=JSON.stringify(meta),old=cSkinAssetVersions.get(a.id);
      if(!old||old.data!==data||old.metadata!==metadata)cSkinAssetVersions.set(a.id,{data,metadata,version:++cSkinAssetSequence});
      return [a.id,cSkinAssetVersions.get(a.id).version];
    });
    while(cSkinAssetVersions.size>128)cSkinAssetVersions.delete(cSkinAssetVersions.keys().next().value);
    return {assets,versions};
  }
  function cSkinPreviewRequest(n){
    const p=n.type==='object'?n.props:n,source=p?.skinSource||'original';if(source==='custom'||p?.textureAsset)return null;
    if(n.type!=='object'&&!['target','actor','observer'].includes(n.target))return null;
    const owner=n.type==='object'?n:cBoard()?.nodes.find(x=>x.type==='object'&&x.kind==='player'&&x.entry);
    return {source,player:source==='fixed_player'?p.skinPlayer||'':owner?.playerId||'',model:p?.ysmModel||'',texture:p?.ysmTexture||'default'};
  }
  function cGameObjectPreview(n,large=false,context='inventory'){
    if(!cPreviewNative||!n||!['item','block','entity','player'].includes(n.kind))return '';
    const p=n.props||{},request={kind:n.kind,resource:cVanillaResource(n)||'',variant:p.previewVariant||'',context,props:{}};
    for(const key of ['modelAsset','textureAsset','skinModel','modelAnimation','animationRate','visualScale','rotationX','rotationY','rotationZ'])if(p[key]!=null)request.props[key]=p[key];
    for(const key of Object.keys(p))if(key.startsWith('layerTexture_')||key.startsWith('entityGear_')||['entityAge','entityBiome','entityProfession','entityProfessionLevel'].includes(key))request.props[key]=p[key];
    return cNativePreviewMarkup(request,large);
  }
  function cNativePreviewMarkup(request,large){return `<div class="rf-skin-preview ${large?'large':''}" data-c-skin-preview="${esc(JSON.stringify(request))}" ${large?'data-skin-interactive tabindex="0" aria-label="游戏渲染预览，拖动旋转、滚轮缩放"':''}><img alt="MC 原生渲染预览" draggable="false" hidden><span data-skin-status>正在读取游戏预览…</span>${large?'<div class="rf-skin-preview-tools"><button type="button" data-skin-refresh>刷新</button><button type="button" data-skin-reset>重置视角</button><button type="button" data-skin-play aria-pressed="false">播放动态</button></div><small>静态按需出图 · 拖动旋转 · 滚轮缩放</small>':''}</div>`;}
  function cGameSkinPreview(n,large=false){const request=cSkinPreviewRequest(n);return request?cNativePreviewMarkup(request,large):'';}
  function cSkinView(el){return el.hasAttribute('data-skin-interactive')?cSkinViews.get(el.dataset.cSkinPreview)||{yaw:25,pitch:8,zoom:1}:{yaw:25,pitch:8,zoom:1};}
  function cSkinActive(el){if(document.hidden||!el.isConnected||!cSkinVisible.has(el))return false;const r=el.getBoundingClientRect();return r.width>0&&r.height>0&&r.bottom>0&&r.right>0&&r.top<innerHeight&&r.left<innerWidth;}
  function cSkinShow(el,result){if(!cSkinActive(el))return;const img=el.querySelector('img'),status=el.querySelector('[data-skin-status]');if(result.ready&&/^data:image\/png;base64,[A-Za-z0-9+/=]+$/.test(result.image||'')){img.src=result.image;img.hidden=false;el.classList.add('ready');}status.textContent=result.message||'未生成预览';el.title=result.message||'';}
  function cSkinSchedule(el,delay,attempt=0,poll=false){clearTimeout(cSkinTimers.get(el));cSkinTimers.set(el,setTimeout(()=>{cSkinTimers.delete(el);if(cSkinActive(el))cSkinEnqueue(el,false,attempt,poll);},delay));}
  function cSkinEnqueue(el,force=false,attempt=0,poll=false){
    if(!cSkinActive(el))return;const request={...JSON.parse(el.dataset.cSkinPreview),...cSkinView(el)},content=cSkinAssets(request),key=JSON.stringify({...request,assetVersions:content.versions});if(el.dataset.skinRequest!==key)delete el.dataset.skinRevision;el.dataset.skinRequest=key;
    if(request.kind)request.assets=content.assets.map(a=>({...a}));
    if(force){cSkinImages.delete(key);delete el.dataset.skinRevision;}const cached=!poll&&!request.animated&&cSkinImages.get(key);if(cached){cSkinShow(el,cached);if(cached.revision)el.dataset.skinRevision=cached.revision;if(el.hasAttribute('data-skin-interactive')&&!request.kind)cSkinSchedule(el,1000,0,true);return;}
    cSkinJobs.set(el,{el,request,key,attempt});cSkinPump();
  }
  function cSkinPump(){
    if(cSkinPending||document.hidden)return;
    for(const [el,job]of cSkinJobs){cSkinJobs.delete(el);if(!cSkinActive(el))continue;
      const id=crypto.randomUUID();cSkinPending={...job,id,started:performance.now(),timer:setTimeout(()=>cSkinFinish({ready:false,pending:false,image:'',message:'游戏预览超时，请刷新重试'}),26000)};
      const request={...job.request,known:el.dataset.skinRevision||''};
      parent.postMessage({type:request.kind?'reality-render-preview':'reality-skin-preview',id,request},'*');break;
    }
  }
  function cSkinFinish(result){
    const job=cSkinPending;if(!job)return;clearTimeout(job.timer);cSkinPending=null;
    if(result.pending&&job.attempt>=80)result={...result,pending:false,message:'游戏资源尚未就绪，请稍后刷新'};
    const current=cSkinActive(job.el)&&job.el.dataset.skinRequest===job.key;
    if(result.ready&&result.image&&!job.request.animated){cSkinImages.set(job.key,result);while(cSkinImages.size>48)cSkinImages.delete(cSkinImages.keys().next().value);}
    if(current){cSkinShow(job.el,result);if(result.revision)job.el.dataset.skinRevision=result.revision;}
    if(current&&result.pending)cSkinSchedule(job.el,150,job.attempt+1);
    else if(current&&result.ready&&cSkinView(job.el).animated)cSkinSchedule(job.el,Math.max(0,50-(performance.now()-job.started)));
    else if(current&&result.ready&&!job.request.kind&&job.el.hasAttribute('data-skin-interactive'))cSkinSchedule(job.el,1000,0,true);
    cSkinPump();
  }
  function cSkinCancel(el){clearTimeout(cSkinTimers.get(el));cSkinTimers.delete(el);cSkinJobs.delete(el);if(cSkinPending?.el===el){parent.postMessage({type:'reality-preview-cancel',id:cSkinPending.id},'*');clearTimeout(cSkinPending.timer);cSkinPending=null;cSkinPump();}}
  window.addEventListener('message',event=>{const d=event.data;if(event.source!==parent)return;if(d?.type==='reality-preview-capabilities-result'){if(cPreviewNative!==Boolean(d.native)){cPreviewNative=Boolean(d.native);render();}return;}if(!['reality-skin-preview-result','reality-render-preview-result'].includes(d?.type)||d.id!==cSkinPending?.id)return;cSkinFinish(d.ok?d.preview:{ready:false,pending:false,image:'',message:d.message});});
  parent.postMessage({type:'reality-preview-capabilities'},'*');
  const cSkinVisibility=new IntersectionObserver(entries=>{for(const entry of entries){if(entry.isIntersecting){cSkinVisible.add(entry.target);cSkinEnqueue(entry.target);}else{cSkinVisible.delete(entry.target);cSkinCancel(entry.target);}}});
  new MutationObserver(()=>{for(const el of cSkinObserved)if(!el.isConnected){cSkinVisibility.unobserve(el);cSkinObserved.delete(el);cSkinVisible.delete(el);cSkinCancel(el);}for(const el of root.querySelectorAll('[data-c-skin-preview]'))if(!cSkinSeen.has(el)){cSkinSeen.add(el);cSkinObserved.add(el);cSkinVisibility.observe(el);const button=el.querySelector('[data-skin-play]');if(button&&cSkinView(el).animated){button.textContent='暂停动态';button.setAttribute('aria-pressed','true');}}}).observe(root,{childList:true,subtree:true});
  document.addEventListener('pointerdown',event=>{const el=event.target.closest('#rf-c-inspector [data-skin-interactive]');if(!el||event.button!==0||event.target.closest('button'))return;event.preventDefault();event.stopImmediatePropagation();cSkinDrag={el,x:event.clientX,y:event.clientY,...cSkinView(el)};el.setPointerCapture(event.pointerId);},true);
  document.addEventListener('pointermove',event=>{if(!cSkinDrag)return;event.stopImmediatePropagation();const d=cSkinDrag;let yaw=(d.yaw+(event.clientX-d.x)*.6)%360;if(yaw>180)yaw-=360;if(yaw< -180)yaw+=360;cSkinViews.set(d.el.dataset.cSkinPreview,{...cSkinView(d.el),yaw,pitch:Math.max(-80,Math.min(80,d.pitch-(event.clientY-d.y)*.4)),zoom:d.zoom});while(cSkinViews.size>48)cSkinViews.delete(cSkinViews.keys().next().value);cSkinEnqueue(d.el);},true);
  for(const type of ['pointerup','pointercancel'])document.addEventListener(type,event=>{if(!cSkinDrag)return;event.stopImmediatePropagation();cSkinEnqueue(cSkinDrag.el);cSkinDrag=null;},true);
  document.addEventListener('wheel',event=>{const el=event.target.closest('#rf-c-inspector [data-skin-interactive]');if(!el)return;event.preventDefault();event.stopImmediatePropagation();const view={...cSkinView(el)};view.zoom=Math.max(.2,Math.min(3,view.zoom*(event.deltaY>0?.9:1.1)));cSkinViews.set(el.dataset.cSkinPreview,view);cSkinEnqueue(el);},{capture:true,passive:false});
  document.addEventListener('click',event=>{const button=event.target.closest('[data-skin-refresh],[data-skin-reset],[data-skin-play]');if(!button||!root.contains(button))return;event.stopImmediatePropagation();const el=button.closest('[data-c-skin-preview]');if(button.hasAttribute('data-skin-reset'))cSkinViews.delete(el.dataset.cSkinPreview);if(button.hasAttribute('data-skin-play')){const view={...cSkinView(el),animated:!cSkinView(el).animated};cSkinViews.set(el.dataset.cSkinPreview,view);button.textContent=view.animated?'暂停动态':'播放动态';button.setAttribute('aria-pressed',String(view.animated));}cSkinCancel(el);cSkinEnqueue(el,true);},true);
  document.addEventListener('visibilitychange',()=>{if(document.hidden){for(const el of cSkinObserved)cSkinCancel(el);cSkinDrag=null;}else{cSkinImages.clear();for(const el of cSkinVisible)cSkinEnqueue(el);}});
  window.addEventListener('pagehide',()=>{for(const el of cSkinObserved)cSkinCancel(el);cSkinImages.clear();cSkinViews.clear();cSkinAssetVersions.clear();});
  window.addEventListener('pageshow',()=>{for(const el of cSkinVisible)cSkinEnqueue(el);});
