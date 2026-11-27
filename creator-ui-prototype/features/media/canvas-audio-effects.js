  function cAudioScalarEditor(n,side){
    const k=RFAudioEffects.keys(side),field=(label,key,min,max)=>`<label>${label}<input type="number" step="any" min="${min}" max="${max}" value="${n[key]??''}" placeholder="原值" data-c-audio-number="${key}"></label>`;
    return `<div class="rf-media-grid">${field('音效增益（0–4）',k.gain,0,4)}${side==='Game'?'':field('变调（半音）',k.pitch,-12,12)}</div>`;
  }
  function cGameSoundDefaults(n){n.target??='actor';n.ref??='';n.voiceMode??='condition';n.voiceDuration??=10;n.mediaMode??='replace';n.mediaChannel??='game-sound';}
  function cGameSoundSummary(n){return n.mediaMode==='stop'?'撤销此声音控制通道':((n.voiceMode??'condition')==='timed'?(n.voiceDuration??10)+' 秒':'按条件维持')+' · '+(n.audioCategories??RFAudioEffects.defaultCategories).map(k=>RFAudioEffects.categories[k]??k).join('、');}
  function cGameSoundCategories(n){const selected=n.audioCategories??RFAudioEffects.defaultCategories;return '<fieldset><legend>覆盖声音类别</legend><div class="rf-media-grid">'+Object.entries(RFAudioEffects.categories).map(([key,label])=>`<label><input type="checkbox" data-c-audio-category="${key}" ${selected.includes(key)?'checked':''}>${esc(label)}</label>`).join('')+'</div>'+ (selected.includes('voice_chat')?`<label>语音覆盖方向<select data-c-field="audioVoiceDirection">${opts([['both','发言和收听'],['send','发言（麦克风输出）'],['receive','收听']],n.audioVoiceDirection??'both')}</select></label>`:'')+'<small>可多选；空间区域接范围卡。语音处理不改变静默权限，不强制开麦；发言效果会被听众听到。</small></fieldset>';}
  function cGameSoundEditor(n){
    return `<label>操作<select data-c-field="mediaMode">${opts([['replace','应用声音过滤'],['stop','撤销本通道控制']],n.mediaMode??'replace')}</select></label>`+
      (n.mediaMode==='stop'?'':`${cGameSoundCategories(n)}<label>持续方式<select data-c-field="voiceMode">${opts([['condition','按条件维持'],['timed','触发后计时']],n.voiceMode??'condition')}</select></label>${n.voiceMode==='timed'?cField('持续时间（秒）','voiceDuration',n.voiceDuration??10,'number'):''}${cAudioScalarEditor(n,'Game')}${cAudioEffectsEditor(n,'Game')}`)+
      cMediaPanel(n,'channel','控制通道',cField('规则内通道','mediaChannel',n.mediaChannel??'game-sound'))+
      cMediaFooter(n,'<p>作用于所选玩家听到的 MC 原版播放通道，包括沿用它的其他 Mod 声音；不接管独立音频设备。增益仍受原版各分类音量控制。</p><p>低通与高通使用 OpenAL 原生过滤，正在播放的声音也会更新；它与音频／语音的软件滤波听感可能略有差异。原版通道支持增益、低通和高通；回声、颤音、失真、变调在音频／BGM／视频及语音中使用。停止、条件失效或退出后恢复。</p>');
  }
  document.addEventListener('change',event=>{
    const el=event.target,key=el.dataset.cAudioCategory;
    if(!key||model.view!=='canvas'||!root.contains(el)||!el.closest('#rf-canvas-app'))return;
    const n=cCurrent();if(n?.effect!=='game_sound')return;event.stopImmediatePropagation();
    const selected=new Set(n.audioCategories??RFAudioEffects.defaultCategories);if(el.checked)selected.add(key);else selected.delete(key);
    try{const next={...n,audioCategories:[...selected]};RFAudioEffects.validateNode(next);el.setCustomValidity('');cCommit(()=>n.audioCategories=RFAudioEffects.selectedCategories(next));}
    catch(error){el.checked=!el.checked;el.setCustomValidity(error.message);el.reportValidity();}
  },true);
  document.addEventListener('change',event=>{
    const el=event.target,key=el.dataset.cAudioNumber;
    if(!key||!['mediaEffectGain','mediaPitch'].includes(key)||model.view!=='canvas'||!root.contains(el)||!el.closest('#rf-canvas-app'))return;
    const n=cCurrent();if(!['audio','bgm','video','game_sound'].includes(n?.effect))return;event.stopImmediatePropagation();
    const text=el.value.trim(),value=text?Number(text):null;
    try{if(el.validity.badInput)throw Error('请输入有效数值');RFAudioEffects.validateNode({...n,[key]:value});el.setCustomValidity('');cCommit(()=>{if(value==null)delete n[key];else n[key]=value;},true);}
    catch(error){el.setCustomValidity(error.message);el.reportValidity();}
  },true);
  function cAudioEffectsEditor(n,side){
    const key=RFAudioEffects.keys(side).effects,chain=n[key],game=side==='Game',heading={Input:'发言音效',Output:'收听音效',Media:'音轨处理',Game:'声音过滤'}[side];
    let effects=[];try{effects=chain==null?[]:RFAudioEffects.chain(chain).effects;}catch(error){return `<div data-voice-effects-side="${side}"><p>${esc(error.message)}</p><label>修正音效<select data-c-voice-preset="${side}">${opts([['custom','无效草稿'],['none','恢复原音'],['keep','不接管']],'custom')}</select></label><small data-voice-effect-error role="status"></small></div>`;}
    return `<div data-voice-effects-side="${side}"><strong>${heading}</strong><label>音效预设<select data-c-voice-preset="${side}">${opts([['custom',chain==null?'不接管':effects.length?'自定义音效':'原音'],['none','恢复原音'],['keep','不接管'],['underwater','水下感'],['radio',game?'无线电滤波':'无线电'],...(!game?[['echo','空旷回声'],['deep_water','深水闷声'],['telephone','电话'],['hall','大厅'],['robot','机械音'],['clear_voice','清晰人声']]:[])],'custom')}</select></label>`+
      effects.map((effect,index)=>`<div class="rf-media-effect"><div class="rf-media-grid"><label>音效 ${index+1}<select data-c-voice-effect-type="${index}">${opts(Object.entries(RFAudioEffects.specs).filter(([id])=>!game||['lowpass','highpass'].includes(id)).map(([id,s])=>[id,s.label]),effect.type)}</select></label><div><button type="button" data-c-voice-effect-up="${index}" ${index===0?'disabled':''}>上移</button><button type="button" data-c-voice-effect-remove="${index}">移除</button></div></div><div class="rf-media-grid">`+Object.entries(RFAudioEffects.specs[effect.type].params).map(([param,[label,min,max,fallback]])=>`<label>${esc(label)}<input type="number" step="any" min="${min}" max="${max}" value="${effect.parameters[param]??fallback}" data-c-voice-effect-param="${param}" data-effect-index="${index}"></label>`).join('')+'</div>'+(typeof cAudioAdvancedEditor==='function'?cAudioAdvancedEditor(effect,index):'')+'</div>').join('')+
      `<div class="rf-media-grid"><button type="button" data-c-voice-effect-add ${effects.length>=(game?2:16)?'disabled':''}>添加音效</button><button type="button" data-c-voice-effect-export>导出预设</button><label>导入预设<input type="file" accept=".json,.prfpset,.xml,application/json,application/xml" data-c-voice-effect-import></label></div><small data-voice-effect-error role="status"></small></div>`;
  }
  function cVoiceEffectsContext(el){
    if(model.view!=='canvas'||!root.contains(el)||!el.closest('#rf-canvas-app'))return null;
    const container=el.closest('[data-voice-effects-side]'),n=cCurrent();
    if(!container||!['voice','audio','bgm','video','game_sound'].includes(n?.effect))return null;const side=container.dataset.voiceEffectsSide;
    if(!['Input','Output','Media','Game'].includes(side))return null;return {container,n,side,key:RFAudioEffects.keys(side).effects};
  }
  function cVoiceEffectsError(container,error){const status=container.querySelector('[data-voice-effect-error]');if(status)status.textContent=error?.message??'';}
  document.addEventListener('change',async event=>{
    const el=event.target;
    if(!el.matches('[data-c-voice-preset],[data-c-voice-effect-type],[data-c-voice-effect-param],[data-c-voice-effect-import]'))return;
    const context=cVoiceEffectsContext(el);if(!context)return;event.stopImmediatePropagation();const {container,n,side,key}=context;
    try{
      cVoiceEffectsError(container,null);
      if(el.hasAttribute('data-c-voice-effect-import')){
        const file=el.files?.[0];if(!file)return;const pr=/\.(prfpset|xml)$/i.test(file.name);
        if(file.size>(pr?RFPrfpset.maxBytes:RFAudioEffects.maxBytes))throw Error(pr?'PR 预设不能超过 2 MiB':'音效预设不能超过 128 KiB');
        const source=await file.text();
        if(cCurrent()!==n||model.view!=='canvas'||!root.contains(el))return;
        if(pr){cPrImportOpen(context,source);return;}
        const preset=RFAudioEffects.parse(source);
        // Reading a file is asynchronous: never redirect it into a newly selected card or board.
        if(cCurrent()!==n||model.view!=='canvas'||!root.contains(el))return;
        const next=RFAudioEffects.apply(n,side,preset);if(n.effect==='voice')RFVoice.validate(next);else RFAudioEffects.validateNode(next);cCommit(()=>Object.assign(n,next));return;
      }
      if(el.hasAttribute('data-c-voice-preset')){
        if(el.value==='custom')return;
        if(el.value==='keep'){const keys=RFAudioEffects.keys(side);cCommit(()=>{for(const field of Object.values(keys))delete n[field];});return;}
        if(el.value==='none'){const keys=RFAudioEffects.keys(side);cCommit(()=>{n[key]={version:1,effects:[]};n[keys.gain]=1;n[keys.pitch]=0;});return;}
        const next=RFAudioEffects.apply(n,side,RFAudioEffects.builtin(el.value,side==='Game'));if(n.effect==='voice')RFVoice.validate(next);else RFAudioEffects.validateNode(next);cCommit(()=>Object.assign(n,next));return;
      }
      const chain=structuredClone(n[key]),index=Number(el.dataset.cVoiceEffectType??el.dataset.effectIndex);
      if(!chain?.effects[index])return;
      if(el.hasAttribute('data-c-voice-effect-type'))chain.effects[index]=RFAudioEffects.effect({type:el.value,parameters:{}});
      else {if(el.validity.badInput||el.value.trim()==='')throw Error('请填写音效参数');chain.effects[index].parameters[el.dataset.cVoiceEffectParam]=Number(el.value);}
      const checked=RFAudioEffects.makeChain(chain.effects,chain.version);if(n.effect!=='voice')RFAudioEffects.validateNode({...n,[key]:checked});cCommit(()=>n[key]=checked,!el.hasAttribute('data-c-voice-effect-type'));
    }catch(error){cVoiceEffectsError(container,error);}finally{if(el.hasAttribute('data-c-voice-effect-import'))el.value='';}
  },true);
  document.addEventListener('click',event=>{
    const el=event.target.closest('button');if(!el||!el.matches('[data-c-voice-effect-add],[data-c-voice-effect-remove],[data-c-voice-effect-up],[data-c-voice-effect-export]'))return;
    const context=cVoiceEffectsContext(el);if(!context)return;event.stopImmediatePropagation();const {container,n,side,key}=context;
    try{
      cVoiceEffectsError(container,null);
      if(el.hasAttribute('data-c-voice-effect-export')){
        const text=RFAudioEffects.exportPreset(n,side),url=URL.createObjectURL(new Blob([text],{type:'application/json'})),a=document.createElement('a');
        a.href=url;a.download=({Input:'voice-input',Output:'voice-output',Media:'media-audio',Game:'game-audio'}[side])+'.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);return;
      }
      const chain=structuredClone(n[key]??{version:1,effects:[]});
      if(el.hasAttribute('data-c-voice-effect-add'))chain.effects.push(RFAudioEffects.effect({type:side==='Game'&&chain.effects.some(e=>e.type==='lowpass')?'highpass':'lowpass',parameters:{}}));
      else if(el.hasAttribute('data-c-voice-effect-remove'))chain.effects.splice(Number(el.dataset.cVoiceEffectRemove),1);
      else {const i=Number(el.dataset.cVoiceEffectUp);if(i<1||i>=chain.effects.length)return;[chain.effects[i-1],chain.effects[i]]=[chain.effects[i],chain.effects[i-1]];}
      const checked=RFAudioEffects.makeChain(chain.effects,chain.version);if(n.effect!=='voice')RFAudioEffects.validateNode({...n,[key]:checked});cCommit(()=>n[key]=checked);
    }catch(error){cVoiceEffectsError(container,error);}
  },true);
