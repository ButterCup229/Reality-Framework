function cAudioAdvancedEditor(effect,index){
  const eligible=RFAudioEffects.automatable[effect.type]??[],curves=effect.automation??{};
  const ir=effect.type==='convolution'?`<label>IR 脉冲响应 WAV<input type="file" accept=".wav,audio/wav" data-c-ir-file="${index}"></label><small>${effect.impulse?.pcm16==='/38='?'当前为单位脉冲；导入 IR 后获得对应混响':`IR：${Math.round((effect.impulse?.pcm16.length??0)*.75/2)} 个采样`}。导入保存为单声道 22050 Hz PCM16，最长约 1.48 秒。</small>`:'';
  if(!eligible.length)return ir;
  return ir+`<details><summary>参数关键帧（按播放时间，线性插值）</summary><div data-c-automation-index="${index}">`+
    Object.entries(curves).map(([key,points])=>`<fieldset data-c-curve="${key}"><legend>${esc(RFAudioEffects.specs[effect.type].params[key][0])}</legend>`+points.map((p,i)=>`<div class="rf-media-grid"><label>时间（秒）<input type="number" min="0" max="1800" step="any" value="${p.seconds}" data-c-point-time="${i}"></label><label>数值<input type="number" step="any" value="${p.value}" data-c-point-value="${i}"></label><button type="button" data-c-point-remove="${i}">删除关键帧</button></div>`).join('')+`<button type="button" data-c-point-add>添加关键帧</button><button type="button" data-c-curve-remove>移除曲线</button></fieldset>`).join('')+
    `<label>新增曲线<select data-c-curve-pick>${opts(eligible.filter(k=>!curves[k]).map(k=>[k,RFAudioEffects.specs[effect.type].params[k][0]]),'')}</select></label><button type="button" data-c-curve-add ${eligible.every(k=>curves[k])?'disabled':''}>添加曲线</button><small>首帧前保持第一个值，末帧后保持最后一个值。停止／重开会重新计时。</small></div></details>`;
}
document.addEventListener('change',async event=>{
  const el=event.target;if(!el.matches('[data-c-ir-file],[data-c-point-time],[data-c-point-value]'))return;
  const context=cVoiceEffectsContext(el);if(!context)return;event.stopImmediatePropagation();const {n,key,container}=context;
  try{
    const chain=structuredClone(n[key]);
    if(el.hasAttribute('data-c-ir-file')){
      const file=el.files?.[0];if(!file)return;if(file.size>4*1024*1024)throw Error('IR WAV 需小于 4 MiB');
      const prior=JSON.stringify(n[key]),index=Number(el.dataset.cIrFile),impulse=RFAudioPreprocess.readWave(await file.arrayBuffer());
      if(cCurrent()!==n||!root.contains(el)||JSON.stringify(n[key])!==prior)throw Error('原卡片已变化，请重新导入 IR');
      chain.effects[index].impulse=impulse;
    }else{
      if(el.value.trim()===''||el.validity.badInput)throw Error('请填写有效数值');
      const group=el.closest('[data-c-automation-index]'),field=el.closest('[data-c-curve]');
      const points=chain.effects[Number(group.dataset.cAutomationIndex)].automation[field.dataset.cCurve];
      const time=el.hasAttribute('data-c-point-time');points[Number(time?el.dataset.cPointTime:el.dataset.cPointValue)][time?'seconds':'value']=Number(el.value);
    }
    const checked=RFAudioEffects.makeChain(chain.effects,chain.version);cCommit(()=>n[key]=checked);cVoiceEffectsError(container,null);
  }catch(error){cVoiceEffectsError(container,error);}finally{if(el.hasAttribute('data-c-ir-file'))el.value='';}
},true);
document.addEventListener('click',event=>{
  const el=event.target.closest('button');if(!el?.matches('[data-c-curve-add],[data-c-curve-remove],[data-c-point-add],[data-c-point-remove]'))return;
  const context=cVoiceEffectsContext(el);if(!context)return;event.stopImmediatePropagation();const {n,key,container}=context;
  try{
    const group=el.closest('[data-c-automation-index]'),field=el.closest('[data-c-curve]'),chain=structuredClone(n[key]),effect=chain.effects[Number(group.dataset.cAutomationIndex)];
    effect.automation??={};
    if(el.hasAttribute('data-c-curve-add')){const p=group.querySelector('[data-c-curve-pick]').value;if(!p)return;effect.automation[p]=[{seconds:0,value:effect.parameters[p]},{seconds:1,value:effect.parameters[p]}];}
    else{const p=field.dataset.cCurve,points=effect.automation[p];if(el.hasAttribute('data-c-curve-remove'))delete effect.automation[p];else if(el.hasAttribute('data-c-point-add'))points.push({seconds:points.at(-1).seconds+1,value:points.at(-1).value});else{points.splice(Number(el.dataset.cPointRemove),1);if(!points.length)delete effect.automation[p];}}
    if(!Object.keys(effect.automation).length)delete effect.automation;
    const checked=RFAudioEffects.makeChain(chain.effects,chain.version);cCommit(()=>n[key]=checked);cVoiceEffectsError(container,null);
  }catch(error){cVoiceEffectsError(container,error);}
},true);
