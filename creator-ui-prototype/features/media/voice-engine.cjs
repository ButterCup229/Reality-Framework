const RFVoice=(()=>{
  const audio=typeof RFAudioEffects!=='undefined'?RFAudioEffects:require('./audio-effects.cjs');
  const fields=['voiceMode','voiceDuration','mediaMode','mediaChannel','voiceSend','voiceReceive','voiceDistance','voiceWhisperDistance','voiceInputGain','voiceOutputGain','voiceInputPitch','voiceOutputPitch','voiceInputEffects','voiceOutputEffects','voiceGroupMode','voiceGroupName','voiceGroupType','voiceLockGroup','voiceSendTo','voiceReceiveFrom'];
  const active=n=>n?.type==='effect'&&n.effect==='voice'&&!n.emptyEffect;
  const continuous=n=>active(n)&&(n.voiceMode||'condition')==='condition'&&n.mediaMode!=='stop';
  function validate(n){
    for(const k of ['voiceInputEffects','voiceOutputEffects'])if(n[k]!=null)audio.chain(n[k]);
    const choice=(key,fallback,values)=>{if(!values.includes(n[key]??fallback))throw Error('语音控制选项无效：'+key);};
    choice('voiceMode','condition',['condition','timed']);choice('mediaMode','replace',['replace','stop']);
    choice('voiceSend','keep',['keep','allow','deny']);choice('voiceReceive','keep',['keep','allow','deny']);
    choice('voiceGroupMode','keep',['keep','join','leave']);choice('voiceGroupType','NORMAL',['NORMAL','OPEN','ISOLATED']);
    if(!['actor','target'].includes(n.target)||! /^[A-Za-z0-9_.-]{1,64}$/.test(n.mediaChannel||'voice'))throw Error('语音控制需要实际玩家和有效通道');
    if(!Number.isFinite(n.voiceDuration??10)||(n.voiceDuration??10)<=0||(n.voiceDuration??10)>86400)throw Error('语音持续时间应大于 0 且不超过 86400 秒');
    for(const [k,max]of [['voiceDistance',3.4028234663852886e38],['voiceWhisperDistance',3.4028234663852886e38],['voiceInputGain',4],['voiceOutputGain',4]])if(n[k]!=null&&(!Number.isFinite(n[k])||n[k]<0||n[k]>max))throw Error('语音参数超出范围：'+k);
    for(const k of ['voiceInputPitch','voiceOutputPitch'])if(n[k]!=null&&(!Number.isFinite(n[k])||n[k]<-12||n[k]>12))throw Error('语音变调应为 -12 至 12 半音：'+k);
    if(n.voiceLockGroup!==undefined&&typeof n.voiceLockGroup!=='boolean')throw Error('锁定群组必须是开关');
    if(n.voiceLockGroup&&(n.voiceGroupMode||'keep')==='keep')throw Error('锁定群组需要选择加入或离开群组');
    const name=n.voiceGroupName??'';if(typeof name!=='string'||name.length>64||/[\u0000-\u001f\u007f-\u009f]/.test(name)||n.voiceGroupMode==='join'&&!name.trim())throw Error('加入规则语音组需要填写有效名称（最多 64 字）');
    for(const k of ['voiceSendTo','voiceReceiveFrom']){const raw=n[k]??'';if(typeof raw!=='string'||raw.length>1400)throw Error('语音名单过长');const ids=raw.trim()?raw.trim().split(/[\s,，;；]+/):[];if(ids.length>32||ids.some(x=>!/^([A-Za-z0-9_]{1,16}|[0-9a-fA-F]{32}|[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})$/.test(x)))throw Error('语音名单请填写玩家名或 UUID，最多 32 名，以逗号、空格或换行分隔');}
  }
  return {active,continuous,validate,signature:n=>JSON.stringify(fields.map(k=>n[k]))};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFVoice;
