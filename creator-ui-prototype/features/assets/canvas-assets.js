  const cAssetBudget=1_450_000;
  let cAssetKind=null,cAssetTarget=null,cAssetBusy=false,cAssetMessage='',cAssetDrawQueue=Promise.resolve();
  const cAssetViews=new Map();
  let cAnimationTimer=null,cAnimationState=null;
  const cAssetVisible=new Set(),cAssetObserved=new Set(),cAssetRequests=new WeakMap();
  function cAssetActive(canvas){return canvas.isConnected&&!document.hidden&&cAssetVisible.has(canvas);}
  function cAssetAnimate(){
    clearTimeout(cAnimationTimer);cAnimationTimer=null;const s=cAnimationState;if(!s)return;if(!s.canvas.isConnected){cAnimationState=null;return;}if(!cAssetActive(s.canvas))return;
    cAnimationTimer=setTimeout(()=>{cAnimationTimer=null;if(!cAssetActive(s.canvas))return;cAssetViews.set(s.canvas,{...(cAssetViews.get(s.canvas)||{}),animationTime:(performance.now()-s.start)/1000});cDrawAsset(s.canvas);cAssetDrawQueue.finally(()=>{if(cAnimationState===s)cAssetAnimate();});},100);
  }
  function cModelAnimationEditor(n){
    const modelAsset=cAsset(n.props?.modelAsset);if(!modelAsset){const skin=cAsset(n.props?.textureAsset);return skin?.animation&&n.kind!=='entity'?'<button data-model-play>播放 / 暂停动画贴图</button><p>画板仅显示首帧；游戏使用完整循环，按 20 tick / 秒计时。</p>':'';}
    let clips;try{clips=RFAssetViewer.clips(modelAsset);}catch{return '';}
    if(!clips.length)return '';
    return `<h4>模型动画</h4><label>此对象循环播放<select data-asset-prop="modelAnimation">${opts([['-1','静态绑定姿态'],...clips.map(c=>[String(c.index),c.name])],String(n.props.modelAnimation??0))}</select></label><label>游戏采样率（帧 / 秒）<input data-asset-prop="animationRate" type="number" min="1" max="20" step="1" value="${n.props.animationRate??20}"></label><button data-model-play>播放 / 暂停右栏预览</button><p>每个对象卡可选择不同片段；切换对象即可切换动画。动画只改变外观、不修改真实身体。游戏按世界时钟循环，同模型共享烘焙帧，不每 tick 重建方块区块。单片段最多 120 采样帧、98304 顶点帧，超出会提示简化，不会截掉后半段。</p>`;
  }
  document.addEventListener('click',event=>{
    if(!event.target.closest('[data-model-play]'))return;
    const native=root.querySelector('#rf-c-inspector [data-skin-play]');if(native){native.click();return;}
    if(cAnimationState){clearTimeout(cAnimationTimer);cAnimationTimer=null;cAnimationState=null;return;}
    const canvas=root.querySelector('canvas[data-preview-interactive][data-asset-model]:not([data-asset-model="vanilla"])');if(!canvas)return;
    cAnimationState={canvas,start:performance.now()};cAssetAnimate();
  });
  const cEntityLayerNames={armorOuter:'盔甲外层',armorInner:'盔甲腿部内层',biome:'村民地区服装',profession:'村民职业服装',badge:'村民等级徽章',wool:'羊毛',collar:'项圈',saddle:'鞍',eyes:'发光眼睛'};
  function cEntityLayerSupported(entity,layer){
    const key=entity?.includes(':')?entity:'minecraft:'+entity;
    const groups={biome:['villager','zombie_villager'],profession:['villager','zombie_villager'],badge:['villager','zombie_villager'],wool:['sheep'],collar:['cat','wolf'],saddle:['pig','strider'],eyes:['spider','cave_spider','enderman','phantom','ender_dragon'],armorOuter:['zombie','husk','drowned','zombie_villager','skeleton','stray','bogged','wither_skeleton','piglin','piglin_brute','zombified_piglin','giant','armor_stand']};
    return (groups[layer==='armorInner'?'armorOuter':layer]||[]).some(x=>'minecraft:'+x===key);
  }
  function cEntityLayerEditor(n){
    if(n.kind!=='entity')return '';
    const textures=cAssets().filter(a=>a.kind==='texture');
    const layers=Object.keys(cEntityLayerNames).filter(k=>n.props?.['layerTexture_'+k]||!n.props?.modelAsset&&cEntityLayerSupported(n.props?.appearance,k));
    if(!layers.length)return '';
    return `<details><summary>原生模型附加层贴图</summary><p>每层独立选图，留空沿用原版；不会把装备一起染成主体贴图。只替换已经存在的层，不会凭空增加装备、羊毛、鞍或职业。沿用该层 UV 和原生染色。</p>${layers.map(k=>`<label>${esc(cEntityLayerNames[k])}<select data-asset-prop="layerTexture_${k}">${opts([['','沿用原版'],...textures.map(a=>[a.id,a.name])],n.props?.['layerTexture_'+k]||'')}</select>${n.props?.modelAsset||!cEntityLayerSupported(n.props?.appearance,k)?'<small role="alert">此模型不支持该层，请清空后发布。</small>':''}</label>`).join('')}</details>`;
  }
  function cAssets(){return model.assets||[];}
  function cAsset(id){return cAssets().find(a=>a.id===id);}
  function cAssetGameLabel(asset,target){
    if(asset?.kind==='texture'&&/^data:image\/(png|jpeg);base64,/.test(asset.data)){
      if(!target)return '可发布物品 / 普通方块 / 生物主体贴图';
      if(target.kind==='item')return '可发布普通物品贴图';
      if(target.kind==='block')return '可发布方块贴图（含已支持的原生特殊类别）';
      if(target.kind==='entity')return '可发布生物主体贴图（沿目标模型 UV）';
      if(target.kind==='player'||target.type==='effect'&&target.effect==='appearance')return '可发布 64 × 64 玩家皮肤';
      return '仅草稿 / 预览（当前对象不支持）';
    }
    if(asset?.kind==='model')return asset.animations?'动画模型可发布（需通过采样容量校验）':'静态 GLB / glTF 可发布（需通过网格校验）';
    if(asset?.kind==='texture'&&/^data:image\/webp;base64,/.test(asset.data))return '旧 WebP 草稿 · 可显式转 PNG';
    return '仅草稿 / 预览（发布尚未接通）';
  }
  function cAssetGameNotice(n){
    const props=n.props||{},skin=cAsset(props.textureAsset);
    if(props.modelAsset){
      if(!['item','block','entity'].includes(n.kind))return '此对象的 GLB / glTF 模型仍仅草稿 / 预览，发布会整份拒绝。';
      const mesh=cAsset(props.modelAsset);if(!mesh)return '所选模型已缺失，发布会整份拒绝。';
      return '静态 GLB / glTF 模型已接通发布、客户端下载和原生绘制路径：支持三角面、基础颜色与 PNG / JPEG、顶点色、UV、旋转及缩放。最长边归一化为 1 个方块单位（再乘外观缩放）；生物脚底对齐，其余对象居中。最多 8192 个三角面、16 个材质、UV 限 0..1；支持节点／骨骼动画循环（每顶点 4 权重，LINEAR / STEP / CUBICSPLINE）；形变、压缩扩展及法线／PBR 贴图尚不支持，遇到这些配置会整份拒绝，不静默删减。生物自定义模型不套用原生装备／职业／幼年骨骼挂点。缺失或下载失败回退原外观。外观不改身份、速度、数值和碰撞；实际画面与双客户端仍待集中验收。';
    }
    if(props.textureAsset&&!skin)return '所选贴图已缺失，发布会拒绝；请重新选择素材。草稿可以继续编辑。';
    if(skin&&n.kind==='player')return '64 × 64 自定义玩家皮肤已接通条件显示与事件效果，可选宽臂或细臂；下载缺失时回退玩家原皮肤，披风／鞘翅和真实身份保持不变。';
    if(skin&&!['item','block','entity'].includes(n.kind))return '玩家、世界及其他未支持对象的自定义贴图目前仅用于草稿 / 预览，发布到游戏会整份拒绝。';
    if(skin&&!/^data:image\/(png|jpeg);base64,/.test(skin.data))return '这份旧 WebP 尚未转换，直接发布到游戏会拒绝。请在素材库点击“转为 PNG”；静态或无限循环动画均保留素材 ID 和所有引用。新导入的静态 WebP 会自动转换。';
    if(skin&&n.kind==='block')return 'PNG / JPEG 普通方块贴图已接入游戏：在当前方块对象生效时，用同一张图替换目标模型的各面贴图，沿用目标几何、UV、光照和透明类型；保留图片原色，不额外叠加草 / 树叶的生物群系染色。透明贴图不会自动把不透明方块变成玻璃。箱子、潜影盒、床、告示牌／悬挂告示牌和钟支持按各自原生 UV 换肤；其他特殊类别会明确拒绝。手持物品与放置方块各自选择贴图，不自动继承；单独生成这个方块到手上时，载体使用此方块贴图。客户端尚未下载或加载错误时回退目标原外观，不改变功能、碰撞和掉落。';
    if(skin&&n.kind==='entity')return 'PNG / JPEG 生物主体贴图已接入游戏：当前对象生效时替换目标生物的主体贴图，沿用目标原生模型的 UV 与动作；请按该生物的 UV 排布绘制。装备、村民职业服装、羊毛等独立渲染层保留，不会一并染成这张图。客户端尚未下载或加载错误时回退目标原外观，不改变真实身份、移动速度、生命、碰撞或掉落，也不替换刷怪蛋图标。本地已收录的原版生物可静态预览，其他目标只显示平面贴图；网页不播放游戏动作，不代表游戏画面已验收。静态 GLB / glTF 另走自定义网格路径，不沿用原生模型动作；第三方特殊渲染器需另行确认兼容。';
    if(skin)return 'PNG / JPEG 普通物品贴图已接入游戏：用于当前对象卡的背包、手持和对应地面表现，优先于原版手持外观。独立丢出流程使用自己的对象卡贴图；沿用手持时继承手持贴图。客户端尚未下载或加载错误时，回退对应的原版 / 已注册外观。不会改变功能、碰撞和掉落，也不会自动替换放置后的方块贴图。';
    return '普通物品和普通方块可发布 PNG / JPEG 自定义贴图，手持与放置对象分别配置、不自动继承；支持箱子、潜影盒、床、告示牌和钟的原生 UV 换肤。生物可发布沿目标模型 UV 的主体贴图，保留装备、职业服装等独立层；不改变模型或动作。新导入的静态 WebP 自动转 PNG，旧 WebP 可在素材库显式转换。静态 GLB / glTF 模型已接通物品、方块和生物的发布路径；已支持节点／骨骼动画循环；形变仍会明确拒绝。玩家 64 × 64 自定义皮肤已接通；世界自定义贴图仍仅草稿。';
  }
  function cValidateAssets(candidate){
    if(candidate.assets===undefined)return;
    if(!Array.isArray(candidate.assets)||candidate.assets.length>48||JSON.stringify(candidate.assets).length>cAssetBudget)throw Error('素材库容量无效');
    const ids=new Set();for(const a of candidate.assets){if(!a||typeof a.id!=='string'||ids.has(a.id)||typeof a.name!=='string'||a.name.length>160||!['texture','model'].includes(a.kind)||typeof a.data!=='string'||!(a.kind==='texture'?/^data:image\/(png|jpeg|webp);base64,[A-Za-z0-9+/]+={0,2}$/:/^data:application\/octet-stream;base64,[A-Za-z0-9+/]+={0,2}$/).test(a.data))throw Error('素材格式无效');ids.add(a.id);}
  }
  function cAssetData(bytes,mime){let raw='';const array=new Uint8Array(bytes);for(let i=0;i<array.length;i+=8192)raw+=String.fromCharCode(...array.subarray(i,i+8192));return `data:${mime};base64,${btoa(raw)}`;}
  function cAssetCheckNext(next){
    cValidateAssets({...model,assets:next});
    if(new TextEncoder().encode(JSON.stringify({...model,assets:next})).length>1_850_000)throw Error('项目与素材合计超过当前草稿容量，请删除未使用素材或缩小文件；本次未更改');
  }
  async function cConvertWebpAsset(id){
    const original=cAsset(id),draft=model;
    if(cAssetBusy||original?.kind!=='texture'||!/^data:image\/webp;base64,/.test(original.data))return;
    const source=original.data;cAssetBusy=true;cAssetMessage='正在将 WebP 转为 PNG／动画帧图集…';cRenderAssetLibrary();
    try{
      const result=await RFTextureImport.normalize(source),current=cAsset(id);
      if(model!==draft||!current||current.data!==source)throw Error('转换期间草稿或素材已更改，请重新选择；未覆盖现有内容');
      const next=cAssets().map(a=>a.id===id?{...a,data:result.data,width:result.width,height:result.height,...(result.animation?{animation:result.animation}:{})}:a);
      cAssetCheckNext(next);snapshot();model.assets=next;persist(true);
      cAssetMessage='已转为 PNG，保留原素材 ID、名称和所有引用。普通物品 / 方块及生物主体贴图可发布；各对象的模型／UV 与容量约束保持不变。';
    }catch(error){cAssetMessage='未转换：'+error.message;}
    finally{cAssetBusy=false;cRenderAssetLibrary();}
  }
  async function cImportAssetFiles(files){
    if(cAssetBusy||!files.length)return;const draft=model;cAssetBusy=true;cAssetMessage='正在读取和检查素材…';cRenderAssetLibrary();
    try{
      const pending=[],used=new Set(),models=files.filter(f=>/\.(glb|gltf)$/i.test(f.name));
      let pixels=0,converted=0;
      const reserve=(width,height)=>{RFTextureImport.dimensions(width,height);pixels+=width*height;if(pixels>RFTextureImport.limits.totalPixels)throw Error('本次贴图解码总像素过多，请分批导入');};
      // All files are committed together only after every selected asset is valid.
      for(const file of models){if(file.size>1_200_000)throw Error(file.name+' 超过本版 1.2 MB 单文件容量');
        const source=await file.arrayBuffer();
        if(/\.gltf$/i.test(file.name)){const doc=JSON.parse(new TextDecoder().decode(source));for(const part of [...doc.buffers||[],...doc.images||[]])if(part.uri&&!part.uri.startsWith('data:'))used.add(RFAssetViewer.companionFile(part.uri,files));}
        const bytes=await RFAssetViewer.prepare(source,files);const a={id:uid(),kind:'model',name:file.name.slice(0,160),data:cAssetData(bytes,'application/octet-stream')};
        if(a.data.length>cAssetBudget)throw Error('模型及配套文件超过本版草稿容量，请精简素材');
        const info=await RFAssetViewer.inspect(a);a.animations=info.animations;a.dimensions=info.dimensions;pending.push(a);
      }
      for(const file of files.filter(f=>/\.(png|jpe?g|webp)$/i.test(f.name)&&!used.has(f))){
        if(file.size>1_000_000)throw Error(file.name+' 超过本版贴图容量（1 MB）');
        const mime=/\.png$/i.test(file.name)?'image/png':/\.webp$/i.test(file.name)?'image/webp':'image/jpeg';
        const bytes=await file.arrayBuffer();let data,width,height,animation;
        if(mime==='image/webp'){
          const info=RFTextureImport.inspect(bytes),size=info.animated?RFTextureImport.sheetDimensions(info):info;reserve(size.width,size.height);
          ({data,width,height,animation}=await RFTextureImport.normalize(bytes));converted++;
        }else{
          data=cAssetData(bytes,mime);const img=new Image();
          try{img.src=data;await img.decode();width=img.naturalWidth;height=img.naturalHeight;reserve(width,height);}finally{img.src='';}
        }
        pending.push({id:uid(),kind:'texture',name:file.name.replace(/\.webp$/i,'.png').slice(0,160),data,width,height,...(animation?{animation}:{})});
      }
      const unsupported=files.filter(f=>!models.includes(f)&&!used.has(f)&&!(/\.(png|jpe?g|webp)$/i.test(f.name)));
      if(unsupported.length)throw Error('暂不支持：'+unsupported.map(f=>f.name).join('、')+'。模型请选择 GLB / glTF；bin 需与引用它的 glTF 一起选择。');
      if(!pending.length)throw Error('没有找到可导入的素材');
      if(model!==draft)throw Error('读取期间已切换草稿；本次未导入');
      const next=[...cAssets()];let added=0;for(const a of pending)if(!next.some(x=>x.kind===a.kind&&x.data===a.data&&JSON.stringify(x.animation)===JSON.stringify(a.animation))){next.push(a);added++;}
      cAssetCheckNext(next);
      snapshot();model.assets=next;persist(true);cAssetMessage=(added?`已导入 ${added} 份素材。选择“用于当前对象”即可在主卡预览。`:'相同素材已经存在，未重复导入')+(converted?` ${converted} 份 WebP 已转为 PNG／帧图集（保留透明度、不缩放）。`:'');
    }catch(error){cAssetMessage='未导入：'+error.message;}
    finally{cAssetBusy=false;cRenderAssetLibrary();}
  }
  function cAssetUsage(id){return (model.canvas?.boards||[]).flatMap(b=>b.nodes.filter(n=>n.type==='object'&&[n.props?.modelAsset,n.props?.textureAsset,...Object.entries(n.props||{}).filter(([k])=>k.startsWith('layerTexture_')).map(([,v])=>v)].includes(id)||n.type==='effect'&&n.effect==='appearance'&&n.textureAsset===id||n.peekSurface?.modelAsset===id&&(n.ability==='peek'||n.effect==='peek')||['appearance','model','texture'].includes(n.ability)&&Object.values(n.params||{}).includes(id)).map(n=>b.name+' / '+n.name));}
  function cAssetPreview(n,large=false,context=null){context??=n.props?.previewPlace==='hand'?'held':'inventory';n=cAppearanceObject(n,context);if(n.kind==='player')return cPlayerSkinPreview(n,large);const native=cGameObjectPreview(n,large,context);if(native)return native;const mesh=cAsset(n.props?.modelAsset),skin=cAsset(n.props?.textureAsset);if(!mesh&&!skin)return cVanillaPreview(n,large,context);
    const entitySkin=!mesh&&skin&&n.kind==='entity';
    if(entitySkin){try{RFAssetViewer.vanillaInfo(cVanillaResource(n)||'',n.kind,n.props?.previewVariant);return cVanillaPreview(n,large,context);}catch{}}
    return `<div class="rf-asset-preview ${large?'large':''}" data-asset-node="${esc(n.id)}">${mesh||skin?.animation?`<canvas data-asset-model="${esc(mesh?.id||skin.id)}" data-asset-skin="${esc(mesh?skin?.id||'':'')}" data-asset-node="${esc(n.id)}" data-appearance-context="${context}" width="400" height="260" aria-label="${esc(n.name)}模型预览" ${large?'data-preview-interactive tabindex="0"':'data-preview-static'}></canvas>${large?'<span class="rf-asset-caption">拖动旋转 · 滚轮缩放</span>':''}`:`<img src="${skin.data}" alt="${esc(skin.name)}${entitySkin?'平面贴图':'材质'}预览" draggable="false">`}<span class="rf-asset-label">${esc(mesh?.name||skin.name)}${entitySkin?' · 平面贴图':''}</span></div>${entitySkin&&large?'<p>当前目标未接入本地生物模型预览，仅显示平面贴图，不代表目标 UV 映射、动作或游戏效果。该限制不会阻止 PNG / JPEG 主体贴图发布；游戏兼容性仍需确认。</p>':''}`;
  }
  function cOpenAssetLibrary(target,kind=null){cAssetKind=kind;cAssetTarget=target||null;cAssetMessage='';let dialog=$('asset-library');if(!dialog){dialog=document.createElement('dialog');dialog.id='rf-asset-library';dialog.setAttribute('aria-label','素材库');root.append(dialog);}cRenderAssetLibrary();if(!dialog.open)dialog.showModal();}
  function cRenderAssetLibrary(){const dialog=$('asset-library');if(!dialog)return;const target=(model.canvas?.boards||[]).flatMap(b=>b.nodes).find(n=>n.id===cAssetTarget);
    const kind=target?.type==='function'&&['appearance','model','texture'].includes(target.ability)?(target.ability==='appearance'?cAssetKind:target.ability):null;
    const choices=cAssets().filter(a=>!kind||a.kind===kind);
    const owner=target?.type==='function'?(model.canvas?.boards||[]).flatMap(b=>b.nodes).find(n=>n.id===target.parentId):target;
    dialog.innerHTML=`<header><h2>素材库${kind?kind==='model'?' · 模型':' · 贴图':''}</h2><button data-asset-close>返回编辑</button></header><p>导入自己的贴图和模型；glTF 请连同 bin、贴图一起选择。也可以将文件拖到下方区域。</p><div class="rf-asset-drop" data-asset-drop><label class="rf-asset-import">${cAssetBusy?'正在处理…':'＋ 导入素材'}<input id="rf-asset-files" type="file" accept=".png,.jpg,.jpeg,.webp,.glb,.gltf,.bin" multiple ${cAssetBusy?'disabled':''}></label><span>PNG / JPEG / WebP · GLB / glTF 2.0</span></div><p class="rf-help">游戏已接入 PNG / JPEG 普通物品和普通方块贴图，以及生物主体贴图。物品按当前对象用于背包、手持或地面表现；方块在自己的对象卡配置，同一图覆盖目标模型各面，沿用几何、UV、光照和透明类型，图片不额外叠加生物群系染色。手持与放置贴图不自动继承。生物沿目标原生模型 UV 与动作，仅替换主体，保留装备、职业服装等独立层；图片需按该生物 UV 绘制。网页仅对已收录原版模型提供静态预览，其余目标显示平面贴图；不代表第三方特殊渲染已兼容。静态 WebP 导入时自动转 PNG，旧 WebP 可点击转换，无限循环动画 WebP 会转为 PNG 帧图集（最多 120 帧，时间按游戏 tick 对齐，最快 20 帧 / 秒），不是截取首帧。箱子、潜影盒、床、告示牌和钟可换肤，需按原生 UV 制图；世界自定义贴图仍仅草稿 / 预览；玩家 64 × 64 自定义皮肤已接通。静态 GLB / glTF 已接通发布，最多 8192 个三角面、16 材质，UV 限 0..1。节点／骨骼动画可选片段循环；形变、压缩或 PBR 扩展会整份拒绝，未静默省略。导入不等于发布，也不代表实际游戏画面已验收。</p><p class="rf-help">草稿素材库最多 48 份、合计约 1.4 MB（含编码）；单张贴图转换前后均最大 1 MB、4096 × 4096；一次导入最多约 6700 万像素，PNG 编码变大时会整批拒绝，不自动压缩或缩放。发布还会校验真实格式与透明边界复杂度。较大模型请精简；动画在右栏预览；游戏按世界时钟循环选中片段，模型预算会单独校验。</p><p role="status" id="rf-asset-message">${esc(cAssetMessage)}</p><p>已用 ${(JSON.stringify(cAssets()).length/1024).toFixed(0)} / ${Math.floor(cAssetBudget/1024)} KB${target?' · 当前对象：'+esc(target.name):''}</p><div class="rf-asset-grid">${choices.map(a=>{const refs=cAssetUsage(a.id);return `<article><div class="rf-asset-thumb">${a.kind==='texture'&&!a.animation?`<img src="${a.data}" alt="${esc(a.name)}">`:`<canvas data-asset-model="${esc(a.id)}" data-preview-static width="400" height="260" aria-label="${esc(a.name)}模型预览"></canvas>`}</div><strong>${esc(a.name)}</strong><small>${a.kind==='texture'?`贴图 · ${a.width} × ${a.height}${a.animation?' · '+a.animation.ticks.length+' 帧':''}`:`模型 · 静态预览${a.animations?' · 含 '+a.animations+' 段动画':''}`}</small><small>${esc(cAssetGameLabel(a,owner))}</small>${a.kind==='texture'&&/^data:image\/webp;base64,/.test(a.data)?`<button data-asset-convert="${esc(a.id)}" ${cAssetBusy?'disabled':''}>转为 PNG（保留引用）</button>`:''}${target?`<button data-asset-use="${esc(a.id)}">${kind==='model'?'用作模型':kind==='texture'?'用作贴图':'用于当前对象'}</button>`:''}<details><summary>使用位置（${refs.length}）</summary>${refs.map(x=>`<p>${esc(x)}</p>`).join('')||'未被引用'}</details><button data-asset-delete="${esc(a.id)}" ${refs.length||cAssetBusy?'disabled':''}>删除${refs.length?'（正在使用）':''}</button></article>`;}).join('')||'<p>还没有此类素材。</p>'}</div>`;
  }
  function cAssetChange(el){if(!el.hasAttribute('data-asset-prop'))return false;const n=cAppearanceOwner(cCurrent());if(n?.type!=='object')return true;const key=el.dataset.assetProp;let value=el.type==='number'?numberFrom(el):el.value;if(value===null)return true;if(key==='modelAnimation')value=Number(value);else if(el.type!=='number'&&value&&!cAsset(value)){announce('素材不存在');return true;}cCommit(()=>n.props[key]=value,true);cInspector();return true;}
  document.addEventListener('click',event=>{const b=event.target.closest('[data-asset-library],[data-asset-close],[data-asset-use],[data-asset-delete],[data-asset-convert]');if(!b||!root.contains(b))return;event.stopImmediatePropagation();
    if(b.hasAttribute('data-asset-library')){cOpenAssetLibrary(b.dataset.assetLibrary,b.dataset.assetKind||null);return;}if(b.hasAttribute('data-asset-close')){$('asset-library').close();render();return;}
    if(b.dataset.assetUse){const a=cAsset(b.dataset.assetUse),n=(model.canvas?.boards||[]).flatMap(b=>b.nodes).find(n=>n.id===cAssetTarget);if(!a||!n)return;if(n.kind==='player'&&a.kind!=='texture'){cAssetMessage='这里导入标准皮肤图片；YSM 模型请通过 YSM 自己的模型库安装';cRenderAssetLibrary();return;}snapshot();try{if(cApplyAppearanceAsset(n,a)){}else if(n.type==='effect'&&n.effect==='appearance'){if(a.kind!=='texture'){cAssetMessage='玩家皮肤只能使用贴图';cRenderAssetLibrary();return;}n.skinSource='custom';delete n.skinPlayer;n.textureAsset=a.id;delete n.ysmModel;delete n.ysmTexture;}else{n.props[a.kind==='model'?'modelAsset':'textureAsset']=a.id;if(n.kind==='player'){n.props.skinSource='custom';delete n.props.skinPlayer;delete n.props.ysmModel;delete n.props.ysmTexture;}}}catch(error){cAssetMessage=error.message;cRenderAssetLibrary();return;}persist(true);$('asset-library').close();render();cSelected=new Set([n.id]);cInspector();return;}
    if(b.dataset.assetConvert){cConvertWebpAsset(b.dataset.assetConvert);return;}
    if(!cAssetBusy&&b.dataset.assetDelete&&!cAssetUsage(b.dataset.assetDelete).length){snapshot();model.assets=cAssets().filter(a=>a.id!==b.dataset.assetDelete);persist();cRenderAssetLibrary();}
  },true);
  document.addEventListener('change',event=>{if(event.target.id==='rf-asset-files'){event.stopImmediatePropagation();cImportAssetFiles([...event.target.files]);}},true);
  root.addEventListener('dragover',event=>{if(event.target.closest('[data-asset-drop]'))event.preventDefault();});root.addEventListener('drop',event=>{if(event.target.closest('[data-asset-drop]')){event.preventDefault();cImportAssetFiles([...event.dataTransfer.files]);}});
  function cDrawAsset(canvas){const vanilla=canvas.dataset.assetModel==='vanilla';let n=cAppearanceObject((model.canvas?.boards||[]).flatMap(b=>b.nodes).find(n=>n.id===canvas.dataset.assetNode),canvas.dataset.appearanceContext||'inventory');if(n?.type==='effect'&&n.effect==='appearance')n={...n,type:'object',kind:'player',props:n};const asset=vanilla&&n?cVanillaAsset(n):cAsset(canvas.dataset.assetModel);if(!asset)return;const view=cAssetViews.get(canvas)||{};const body=n?.kind==='entity'?cEntityBody(n):null;const options={...(asset.kind==='texture'?{yaw:0,pitch:0}:{}),...view,animation:Number(n?.props?.modelAnimation??0),visualScale:n?.props?.visualScale??1,entity: n?.kind==='entity',body:cShowEntityBody&&canvas.hasAttribute('data-preview-interactive')&&body?.mode==='custom'?body:null,rx:(n?.props?.rotationX||0)*Math.PI/180,ry:(n?.props?.rotationY||0)*Math.PI/180,rz:(n?.props?.rotationZ||0)*Math.PI/180};
    const peek=canvas.dataset.peekFunction?cBoard()?.nodes.find(x=>x.id===canvas.dataset.peekFunction):null;if(peek&&(peek.ability==='peek'||peek.effect==='peek')){const context=cPeekSurfaceContext(peek);options.peekParts=context.stale?[]:peek.peekSurface?.parts||[];}
    const request={};cAssetRequests.set(canvas,request);
    cAssetDrawQueue=cAssetDrawQueue.then(async()=>{if(!cAssetActive(canvas)||cAssetRequests.get(canvas)!==request)return;await RFAssetViewer.draw(canvas,asset,cAsset(canvas.dataset.assetSkin),options);if(canvas.hasAttribute('data-preview-static')&&canvas.isConnected){const img=document.createElement('img');img.src=canvas.toDataURL('image/png');img.alt=canvas.getAttribute('aria-label')||'对象外观';img.draggable=false;img.dataset.previewReady='true';img.dataset.previewStatic='';if(canvas.dataset.assetNode)img.dataset.assetNode=canvas.dataset.assetNode;canvas.replaceWith(img);}}).catch(error=>{if(canvas.isConnected){const msg=document.createElement('span');msg.className='rf-asset-error';msg.textContent='无法预览：'+error.message;canvas.replaceWith(msg);}});
  }
  const cAssetVisibility=new IntersectionObserver(entries=>{for(const e of entries){if(e.isIntersecting){cAssetVisible.add(e.target);cDrawAsset(e.target);}else cAssetVisible.delete(e.target);}cAssetAnimate();});
  const cAssetSeen=new WeakSet();new MutationObserver(()=>{for(const canvas of root.querySelectorAll('canvas[data-asset-model]'))if(!cAssetSeen.has(canvas)){cAssetSeen.add(canvas);cAssetObserved.add(canvas);cAssetVisibility.observe(canvas);}for(const el of cAssetObserved)if(!el.isConnected){cAssetVisibility.unobserve(el);cAssetObserved.delete(el);cAssetVisible.delete(el);cAssetViews.delete(el);}if(cAnimationState&&!cAnimationState.canvas.isConnected){clearTimeout(cAnimationTimer);cAnimationTimer=null;cAnimationState=null;}}).observe(root,{childList:true,subtree:true});
  let cAssetDrag=null;
  document.addEventListener('pointerdown',event=>{const canvas=event.target.closest('#rf-c-inspector canvas[data-preview-interactive]');if(!canvas||event.button!==0)return;event.preventDefault();event.stopImmediatePropagation();const view=cAssetViews.get(canvas)||{yaw:.6,pitch:.25,zoom:1};cAssetViews.set(canvas,view);cAssetDrag={canvas,x:event.clientX,y:event.clientY,...view};canvas.setPointerCapture(event.pointerId);},true);
  // Orbit the camera opposite horizontal dragging so the visible model follows the hand.
  // Screen Y points down; increasing camera elevation already makes the near face follow a downward drag.
  document.addEventListener('pointermove',event=>{if(!cAssetDrag)return;event.stopImmediatePropagation();const d=cAssetDrag;cAssetViews.set(d.canvas,{yaw:d.yaw-(event.clientX-d.x)*.01,pitch:Math.max(-1.4,Math.min(1.4,d.pitch+(event.clientY-d.y)*.01)),zoom:d.zoom});cDrawAsset(d.canvas);},true);
  for(const type of ['pointerup','pointercancel'])document.addEventListener(type,event=>{if(cAssetDrag){event.stopImmediatePropagation();cAssetDrag=null;}},true);
  document.addEventListener('wheel',event=>{const canvas=event.target.closest('#rf-c-inspector canvas[data-preview-interactive]');if(!canvas)return;event.preventDefault();event.stopImmediatePropagation();const view=cAssetViews.get(canvas)||{yaw:.6,pitch:.25,zoom:1};view.zoom=Math.max(.4,Math.min(2,view.zoom*(event.deltaY>0?.9:1.1)));cAssetViews.set(canvas,view);cDrawAsset(canvas);},{capture:true,passive:false});
  document.addEventListener('visibilitychange',()=>{if(document.hidden){clearTimeout(cAnimationTimer);cAnimationTimer=null;cAssetDrag=null;}else{for(const canvas of cAssetVisible)cDrawAsset(canvas);cAssetAnimate();}});
  window.addEventListener('pagehide',()=>{clearTimeout(cAnimationTimer);cAnimationTimer=null;RFAssetViewer.clear();});window.addEventListener('pageshow',()=>{for(const canvas of cAssetVisible)cDrawAsset(canvas);cAssetAnimate();});
