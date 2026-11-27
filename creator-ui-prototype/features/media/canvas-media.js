  const cMediaPending=new Map();let cMediaBusy=false;
  function cMediaRequest(operation,body){return new Promise((resolve,reject)=>{const id=crypto.randomUUID(),timer=setTimeout(()=>{cMediaPending.delete(id);reject(Error('媒体请求超时，未自动重复上传'));},120000);cMediaPending.set(id,{resolve,reject,timer});parent.postMessage({type:'reality-media-request',id,operation,body},'*');});}
  window.addEventListener('message',event=>{const d=event.data;if(event.source!==parent||d?.type!=='reality-media-result')return;const p=cMediaPending.get(d.id);if(!p)return;cMediaPending.delete(d.id);clearTimeout(p.timer);d.ok?p.resolve(d.receipt):p.reject(Error(d.message));});
  function cMediaDefaults(n){if(n.effect==='scene_entry'){if(!['actor','target'].includes(n.target))n.target='actor';n.sceneMode??='replace';n.sceneAnimation??='';return;}const bgm=n.effect==='bgm',control=n.effect==='media_control';if(!['actor','target','observer'].includes(n.target))n.target='actor';n.mediaMode??=control?'stop':'replace';if(control&&!['pause','resume','stop'].includes(n.mediaMode))n.mediaMode='stop';n.mediaChannel??=bgm?'bgm':'main';n.mediaVolume??=1;n.mediaLoop??=bgm;n.mediaGroup??=bgm||control?'':'card';n.mediaRepeat??=bgm?'ignore':'restart';n.mediaFadeIn??=0;n.mediaFadeOut??=0;n.mediaX??=0;n.mediaY??=0;n.mediaWidth??=100;n.mediaHeight??=100;n.mediaOpacity??=1;n.mediaFit??=n.effect==='animation'?'contain':'cover';if(n.effect==='animation'){n.mediaVolume=0;n.animationAnchor??='center';n.animationX??=0;n.animationY??=0;}n.mediaDuration??=5;n.ref='';}
  function cMediaChangeType(n,next){
    if(n.effect===next)return;
    if(!['audio','bgm','video','game_sound'].includes(next))for(const key of ['mediaEffects','mediaEffectGain','mediaPitch'])delete n[key];
    const kind=effect=>effect==='bgm'?'audio':effect==='animation'?'video':effect==='screen'&&n.screenType==='image'?'image':effect;
    if(kind(n.effect)!==kind(next))for(const key of ['mediaResource','mediaHash','mediaName','mediaSeconds'])delete n[key];
    if(next==='bgm')Object.assign(n,{mediaMode:'replace',mediaChannel:'bgm',mediaLoop:true,mediaRepeat:'ignore',mediaGroup:''});
    else if(['audio','video','animation','scene_entry','image'].includes(next))Object.assign(n,{mediaMode:'replace',mediaChannel:'main',mediaLoop:false,mediaRepeat:'restart',mediaGroup:'card'});
    else if(next==='media_control')Object.assign(n,{mediaMode:'stop',mediaGroup:''});
    else if(next==='game_sound')Object.assign(n,{mediaMode:'replace',mediaChannel:'game-sound'});
    else if(next==='voice')Object.assign(n,{mediaMode:'replace',mediaChannel:'voice'});
  }
  // Only called while creating/selecting a new subcard type; never migrates existing author drafts.
  function cMediaEventDefaults(n,owner=n){
    if(!['screen','voice','game_sound'].includes(n.effect))return;const board=cBoard(),todo=[owner.effectHostId||owner.id],seen=new Set();let event=false;
    while(todo.length){const id=todo.pop();if(seen.has(id))continue;seen.add(id);const node=board.nodes.find(v=>v.id===id);if(node?.type==='function'||node?.type==='trigger'&&(node.event!=='sustain'||node.events?.length)){event=true;break;}for(const edge of board.edges)if(edge.to===id)todo.push(edge.from);}
    n[n.effect==='screen'?'screenMode':'voiceMode']=event?'timed':'condition';
  }
  function cMediaSummary(n,withName=false){if(n.effect==='scene_entry')return n.sceneMode==='stop'?'停止本来源演出':'播放 '+(n.sceneAnimation||'未填写动画 ID');const control=n.effect==='media_control',bgm=n.effect==='bgm',mode=n.mediaMode||(control?'stop':'replace'),channel=n.mediaChannel||(bgm?'bgm':'main');return (withName&&!['stop','pause','resume'].includes(mode)?(n.mediaName||'未选择素材')+' · ':'')+({overlay:'叠加',replace:'覆盖',queue:'延续排队',stop:'停止通道',pause:'暂停通道',resume:'继续播放'}[mode]||'未知方式')+' · '+channel+(bgm&&(n.mediaLoop??true)?' · 循环':'');}
  function cMediaEffectEditor(n){
    return `<div class="rf-media-editor"><label>作用玩家<select data-c-field="target">${opts(cEffectTargets(n),n.target)}</select></label>${n.effect==='game_sound'?cGameSoundEditor(n):n.effect==='screen'?cScreenEditor(n):n.effect==='voice'?cVoiceEditor(n):cMediaEditor(n)}</div>`;
  }
  function cMediaTypeEditor(n){
    const types=[['audio','音频'],['bgm','背景音乐 BGM'],['video','视频'],['animation','动画'],['scene_entry','场景演出'],['image','图片'],['media_control','播放控制'],['voice','语音控制'],['game_sound','游戏声音过滤'],['screen','屏幕效果']];
    return `<label class="rf-media-type">子卡类型<select data-c-media-type="${n.id}">${opts(types,n.effect)}</select></label>`;
  }
  function cMediaFooter(n,help){
    return cMediaPanel(n,'help','使用说明',help,'',true);
  }
  document.addEventListener('change',event=>{
    const id=event.target.dataset.cMediaType;if(!id||!root.contains(event.target))return;event.stopImmediatePropagation();
    const n=cBoard().nodes.find(n=>n.id===id),next=event.target.value;if(!n||!['audio','bgm','video','animation','scene_entry','image','media_control','voice','screen','game_sound'].includes(next))return;
    cCommit(()=>{cMediaChangeType(n,next);n.effect=next;cInitEffect(n);cMediaEventDefaults(n,cEffectHost(n));});
  },true);
  function cMediaPanel(n,id,title,body,summary='',help=false){
    const key=cBoard().id+':'+n.id+':media:'+id,open=typeof cEffectOpenDetails!=='undefined'&&cEffectOpenDetails.has(key);
    return `<details class="rf-media-panel${help?' rf-c-effect-help':''}" data-c-media-panel="${id}" data-c-effect-detail="${esc(key)}" ${open?'open':''}><summary><span>${esc(title)}</span>${summary?`<small>${esc(summary)}</small>`:''}</summary><div class="rf-media-panel-body">${body}</div></details>`;
  }
  function cMediaAssetFields(n,kind){
    return `<section class="rf-media-asset"><div class="rf-media-asset-name">${esc(n.mediaName||'未选择素材')}${kind!=='image'&&n.mediaSeconds?`<small>${n.mediaSeconds.toFixed(2)} 秒</small>`:''}</div><div class="rf-actions"><button data-c-media-import="${n.id}" ${cMediaBusy?'disabled':''}>${n.mediaHash?'更换':'导入'}${kind==='image'?'图片':kind==='video'?'视频':kind==='animation'?'动画':'音频'}</button>${n.mediaHash?`<button data-c-media-preview="${n.id}">预览</button>`:''}</div><span data-c-media-progress role="status"></span>${n.mediaHash?cMediaPanel(n,'asset-tools','素材管理',`<div class="rf-actions"><button data-c-media-export="${n.id}">导出媒体包</button><button data-c-media-clear="${n.id}">清空素材</button></div>`):''}</section>`;
  }
  function cMediaVisualFields(n,opacity=false){
    const full=(n.mediaX??0)===0&&(n.mediaY??0)===0&&(n.mediaWidth??100)===100&&(n.mediaHeight??100)===100;
    return cMediaPanel(n,'layout','画面布局',`<button data-c-media-fullscreen="${n.id}">恢复全屏</button><div class="rf-media-grid">${cField('左侧 %','mediaX',n.mediaX??0,'number')}${cField('顶部 %','mediaY',n.mediaY??0,'number')}${cField('宽度 %','mediaWidth',n.mediaWidth??100,'number')}${cField('高度 %','mediaHeight',n.mediaHeight??100,'number')}</div>${opacity?cField('透明度（0–1）','mediaOpacity',n.mediaOpacity??1,'number'):''}<label>画面适应<select data-c-field="mediaFit">${opts([['contain','完整显示'],['cover','铺满并裁剪'],['stretch','拉伸铺满']],n.mediaFit||'cover')}</select></label>`,full?'全屏':`${n.mediaWidth??100}% × ${n.mediaHeight??100}%`);
  }
  function cMediaEditor(n){
    if(n.effect==='scene_entry')return `<label>演出动作<select data-c-field="sceneMode">${opts([['replace','播放'],['stop','停止本来源的演出']],n.sceneMode||'replace')}</select></label>${n.sceneMode==='stop'?'':cField('SceneEntry 动画 ID','sceneAnimation',n.sceneAnimation||'')}<p class="rf-help">填写 shot/发布名称 或 clip/片段目录，例如 clip/lantern-house-native。参与者需要安装 SceneEntry 并准备相同动画资源。每名玩家同时播放一个主镜头，Esc 可结束演出。</p>`;
    const animation=n.effect==='animation',video=n.effect==='video',picture=n.effect==='image',visual=video||picture||animation,bgm=n.effect==='bgm',control=n.effect==='media_control',mode=n.mediaMode||(control?'stop':'replace'),stopped=['stop','pause','resume'].includes(mode);
    const controls=[['pause','暂停'],['resume','继续'],['stop','停止']],modes=control?controls:[['overlay','叠加'],['replace','覆盖'],['queue','延续排队'],...controls],channel=n.mediaChannel||(bgm?'bgm':'main'),sync=n.mediaGroup??'';
    const playback=`<label>${control?'控制方式':'播放方式'}<select data-c-field="mediaMode">${opts(modes,mode)}</select></label>`;
    const channelField=cField('播放通道','mediaChannel',channel);
    let html=stopped?playback+channelField+(mode==='stop'?cField('停止淡出（秒）','mediaFadeOut',n.mediaFadeOut??0,'number'):''):
      cMediaAssetFields(n,animation?'animation':picture?'image':video?'video':'audio')+playback+(animation?'':picture?cField('显示时长（秒）','mediaDuration',n.mediaDuration??5,'number'):cField('音量（0–1）','mediaVolume',n.mediaVolume??1,'number'))+
      `<label class="rf-check"><input type="checkbox" data-c-field="mediaLoop" ${(n.mediaLoop??bgm)?'checked':''}>循环播放</label>`+
      cMediaPanel(n,'channel','通道与同步',channelField+`<label>同步方式<select data-c-field="mediaGroup">${opts([['card','同卡同通道整组同步'],['','独立轨道']],sync)}</select></label><label>重复触发<select data-c-field="mediaRepeat">${opts([['restart','按播放方式执行'],['ignore','播放或排队时忽略'],['queue','播放时排到后面']],n.mediaRepeat||(bgm?'ignore':'restart'))}</select></label>`,channel+(sync==='card'?' · 整组同步':' · 独立轨道'))+
      (!picture&&!animation?cMediaPanel(n,'audio-effects','音效处理',cAudioScalarEditor(n,'Media')+cAudioEffectsEditor(n,'Media'),n.mediaEffects?'已设置':'原音'):'')+
      (animation?cAnimationLayoutFields(n):visual?cMediaVisualFields(n,true):'')+
      cMediaPanel(n,'fade','渐入渐出',`<div class="rf-media-grid">${cField('渐入（秒）','mediaFadeIn',n.mediaFadeIn??0,'number')}${cField('渐出（秒）','mediaFadeOut',n.mediaFadeOut??0,'number')}</div>`,`${n.mediaFadeIn??0}s / ${n.mediaFadeOut??0}s`)+
      (['audio','bgm'].includes(n.effect)?cMediaPanel(n,'audio-preprocess','导入音频预处理',cField('语速（0.5–2 倍，保持音高）','mediaImportSpeed',n.mediaImportSpeed??1,'number')+'<small>修改后重新导入音频；预处理生成新的时长和素材。实时语音不使用变速排队。</small>'):'')+
      (animation?cAnimationImportFields(n):video?cMediaPanel(n,'import','视频导入质量',`<div class="rf-media-grid"><label>最大宽度<select data-c-field="mediaImportWidth">${opts([[320,'320'],[640,'640'],[960,'960'],[1280,'1280']],n.mediaImportWidth||640)}</select></label><label>采样帧率<select data-c-field="mediaImportFps">${opts([[5,'5'],[10,'10'],[15,'15'],[24,'24'],[30,'30']],n.mediaImportFps||15)}</select></label></div><label class="rf-check"><input type="checkbox" data-c-field="mediaImportSound" ${n.mediaImportSound!==false?'checked':''}>导入音轨</label><label class="rf-check"><input type="checkbox" data-c-field="mediaImportAlpha" ${n.mediaImportAlpha?'checked':''}>保留透明画面</label>`,`${n.mediaImportWidth||640}px · ${n.mediaImportFps||15}fps`):'');
    return html+cMediaFooter(n,
      `${bgm?'<p><strong>BGM：</strong>默认使用 bgm 通道、循环播放，同曲重复触发不重播。播放控制子卡填写 bgm 即可控制它。</p>':''}`+
      `<p><strong>播放：</strong>叠加可同时播放；覆盖停止同通道旧内容并清空队列；延续等待当前内容结束。循环播放停止前不会轮到队列。暂停保留位置，继续从原位置播放，停止清空通道和队列。</p><p><strong>通道与同步：</strong>同卡同步需通道、播放方式和重复策略一致，音频等首张画面就绪再启动。独立轨道保留跨类型先后队列。不同规则互不覆盖；物品／方块／生物事件共用 objects 来源，请用不同通道隔开。通道名使用字母、数字、下划线、点或横线，最多 64 字符。</p><p><strong>音量与画面：</strong>音频受 O 面板视听音量及 MC 主音量控制。视频和图片不阻止玩家操作。渐入渐出为 0–60 秒；停用规则或退出服务器立即清理。左侧、顶部、宽度和高度固定在玩家屏幕；完整显示保留画布比例与透明留白。恢复全屏会重置位置、大小和适应方式。</p><p><strong>素材：</strong>图片支持 PNG／JPG／WebP（最大 1920×1080），视频支持 MP4／WebM；透明动画支持多选 PNG 序列、GIF、动态 WebP 和 APNG。PNG 按文件名数字顺序播放，所有帧保留完整透明画布，位置不会随每帧内容移动。导入质量仅作用于下一次导入；透明视频使用 PNG 帧，体积更大。单段最多 180 秒、转换后 10 MiB；最多 8 段活跃、32 段排队、8 段淡出尾部。只保存草稿不会播放，导出项目时需保留媒体包。</p>`);
  }

  function cAnimationLayoutFields(n){
    const anchors=[['top_left','左上'],['top','上方居中'],['top_right','右上'],['left','左侧居中'],['center','屏幕中心'],['right','右侧居中'],['bottom_left','左下'],['bottom','底部居中'],['bottom_right','右下']];
    return `<section class="rf-media-animation-layout"><h4>动画大小</h4><div class="rf-media-grid">${cField('宽度（屏幕像素）','animationWidth',n.animationWidth??512,'number')}${cField('高度（屏幕像素）','animationHeight',n.animationHeight??512,'number')}</div><h4>动画位置</h4><label>屏幕锚点<select data-c-field="animationAnchor">${opts(anchors,n.animationAnchor||'center')}</select></label><div class="rf-media-grid">${cField('水平偏移（像素）','animationX',n.animationX??0,'number')}${cField('垂直偏移（像素）','animationY',n.animationY??0,'number')}</div>${cField('透明度（0–1）','mediaOpacity',n.mediaOpacity??1,'number')}<p class="rf-help">正偏移向右／向下，负偏移向左／向上。每帧按同一完整画布定位，透明留白参与布局。</p></section>`;
  }
  function cAnimationImportFields(n){
    return cMediaPanel(n,'import','动画导入质量',`<div class="rf-media-grid"><label>最大导入宽度<select data-c-field="mediaImportWidth">${opts([[320,'320'],[640,'640'],[960,'960'],[1280,'1280']],n.mediaImportWidth||640)}</select></label><label>采样／序列帧率<select data-c-field="mediaImportFps">${opts([[5,'5'],[10,'10'],[15,'15'],[24,'24'],[30,'30']],n.mediaImportFps||15)}</select></label></div><p>支持 GIF、动态 WebP、APNG，或一次选择整组 PNG 帧。PNG 按文件名数字顺序播放。导入质量作用于素材，屏幕大小在上方单独设置。</p>`,`${n.mediaImportWidth||640}px · ${n.mediaImportFps||15}fps`);
  }

  function cMediaNode(id){return cBoard().nodes.find(n=>n.id===id&&(['audio','video','animation','scene_entry','image','bgm'].includes(n.effect)||n.effect==='screen'&&n.screenType==='image'));}
  document.addEventListener('click',async event=>{
    const el=event.target.closest('[data-c-media-import],[data-c-media-export],[data-c-media-preview],[data-c-media-clear],[data-c-media-fullscreen]');if(!el||!root.contains(el))return;event.stopImmediatePropagation();
    const n=cMediaNode(el.dataset.cMediaImport||el.dataset.cMediaExport||el.dataset.cMediaPreview||el.dataset.cMediaClear||el.dataset.cMediaFullscreen);if(!n)return;
    if(el.hasAttribute('data-c-media-fullscreen')){cCommit(()=>Object.assign(n,{mediaX:0,mediaY:0,mediaWidth:100,mediaHeight:100,mediaFit:'cover'}));return;}
    if(el.hasAttribute('data-c-media-clear')){cCommit(()=>{for(const k of ['mediaResource','mediaHash','mediaName','mediaSeconds'])delete n[k];});return;}
    if(el.hasAttribute('data-c-media-export')||el.hasAttribute('data-c-media-preview')){try{await cMediaRequest(el.hasAttribute('data-c-media-export')?'export':'preview',{hash:n.mediaHash,name:n.mediaName||'media'});}catch(e){announce(e.message);}return;}
    if(cMediaBusy)return;const animation=n.effect==='animation';const picker=document.createElement('input');picker.type='file';picker.multiple=animation;picker.accept=animation?'.png,.gif,.webp,.apng,.rfmedia':n.effect==='image'||n.effect==='screen'?'.png,.jpg,.jpeg,.webp,.rfmedia':n.effect==='video'?'.mp4,.webm,.rfmedia':'.mp3,.wav,.ogg,.flac,.m4a,.rfmedia';picker.addEventListener('change',async()=>{
      if(!picker.files[0])return;const board=cBoard(),effect=n.effect,kind=effect==='screen'?'image':effect==='bgm'?'audio':effect==='animation'?'video':effect,progress=text=>{const label=root.querySelector('[data-c-media-progress]');if(label)label.textContent=text;};cMediaBusy=true;el.disabled=true;
      try{const file=picker.files[0];const media=animation&&!/\.rfmedia$/i.test(file.name)?await RFMediaAnimationImport.encode(picker.files,{width:Number(n.mediaImportWidth||640),fps:Number(n.mediaImportFps||15),progress}):await RFMediaImport.encode(file,kind,{width:Number(n.mediaImportWidth||640),fps:Number(n.mediaImportFps||15),sound:n.mediaImportSound!==false,alpha:!!n.mediaImportAlpha,speed:kind==='audio'?Number(n.mediaImportSpeed??1):1,progress});progress('正在保存媒体草稿…');
        const receipt=await cMediaRequest('store',{buffer:media.buffer,name:file.name,kind});if(cBoard()!==board||!board.nodes.includes(n)||n.effect!==effect||effect==='screen'&&n.screenType!=='image')throw Error('编辑对象已变化；素材已保存，但未替换原卡片');
        cCommit(()=>Object.assign(n,{mediaHash:receipt.hash,mediaResource:receipt.resource,mediaName:file.name.slice(0,160),mediaSeconds:media.seconds,...(animation?{mediaFit:'contain',mediaVolume:0,animationWidth:n.animationWidth??media.width,animationHeight:n.animationHeight??media.height}:{} )}));announce('媒体已导入草稿；上传到游戏后才供规则使用');
      }catch(e){announce('未导入：'+e.message);progress(e.message);}finally{cMediaBusy=false;el.disabled=false;root.querySelectorAll('[data-c-media-import]').forEach(button=>button.disabled=false);}
    },{once:true});picker.click();
  },true);
