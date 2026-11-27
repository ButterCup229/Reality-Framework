// Screen overlays share graph semantics, but never a media queue or gameplay control.
const RFScreen=(()=>{
  const audio=typeof RFAudioEffects!=='undefined'?RFAudioEffects:require('./audio-effects.cjs');
  const voice=typeof RFVoice!=='undefined'?RFVoice:require('./voice-engine.cjs');
  const active=n=>n?.type==='effect'&&n.effect==='screen'&&!n.emptyEffect;
  const continuous=n=>active(n)&&(n.screenMode||'condition')==='condition'||voice.continuous(n)||audio.continuous(n);
  const fields=['screenType','screenMode','screenDriver','screenIntensity','screenSource','screenRef','screenInputFrom','screenInputTo','screenStrengthFrom','screenStrengthTo','screenColor','screenFilterColor','screenSaturation','screenEdge','screenMotion','screenPeriod','screenAmplitude','screenFadeIn','screenFadeOut','screenDuration','mediaResource','mediaHash','mediaX','mediaY','mediaWidth','mediaHeight','mediaFit'];
  function ancestors(b,id){const found=new Set(),queue=[id];while(queue.length){const at=queue.pop();if(found.has(at))continue;found.add(at);for(const e of b.edges)if(e.to===at)queue.push(e.from);}return b.nodes.filter(n=>found.has(n.id));}
  function issue(b){
    for(const n of b.nodes.filter(n=>active(n)||voice.active(n)||audio.active(n))){
      if(n.effect==='screen'&&n.screenDriver==='value'&&!n.screenRef)return '屏幕效果尚未选择强度关联数值';
      if(n.effect==='screen'&&n.screenType==='image'&&!n.mediaHash)return '屏幕效果尚未导入透明图片';
      if(continuous(n)&&ancestors(b,n.id).some(p=>p.type==='function'||p.type==='trigger'&&(p.event!=='sustain'||p.events)))return '持续视听效果按条件维持时只接持续检查；动作之后显示一段时间请选“触发后计时”';
    }return null;
  }
  function materialize(b){
    if(!b?.nodes?.some(continuous))return b;
    const copy={...b,nodes:b.nodes.map(n=>({...n})),edges:b.edges.map(e=>({...e}))};
    for(const n of copy.nodes.filter(continuous)){
      if(!copy.edges.some(e=>e.to===n.id))continue;
      if(ancestors(copy,n.id).some(p=>p.type==='trigger'||p.type==='function'))continue;
      let id=n.id+(n.effect==='voice'?'_voice_sustain':'_screen_sustain');while(copy.nodes.some(p=>p.id===id))id+='_';
      copy.nodes.push({id,type:'trigger',name:n.effect==='voice'?'语音控制持续检查':'屏幕效果持续检查',event:'sustain',x:n.x,y:n.y});
      for(const e of copy.edges)if(e.to===n.id)e.to=id;
      copy.edges.push({id:id+'_out',from:id,to:n.id,port:'next'});
    }return copy;
  }
  function validate(n,ref){
    const choice=(key,fallback,values)=>{if(!values.includes(n[key]??fallback))throw Error('屏幕效果选项无效：'+key);};
    choice('screenType','vignette',['vignette','image','filter']);choice('screenMode','condition',['condition','timed']);choice('screenDriver','fixed',['fixed','value']);choice('screenMotion','none',['none','breathe','pulse']);choice('mediaFit','cover',['contain','cover','stretch']);
    if(n.screenType==='filter'){
      const saturation=n.screenSaturation??0;
      if(!Number.isFinite(saturation)||saturation<0||saturation>2||!/^#[a-f0-9]{6}$/i.test(n.screenFilterColor??'#ffffff'))throw Error('滤镜需要有效色调和 0–2 的目标饱和度');
    }
    if(!['actor','target'].includes(n.target)||!/^#[a-f\d]{6}$/i.test(n.screenColor||'#000000'))throw Error('屏幕效果需要实际玩家与有效颜色');
    for(const [key,fallback,min,max]of [['screenIntensity',.35,0,1],['screenStrengthFrom',0,0,1],['screenStrengthTo',1,0,1],['screenEdge',20,.001,50],['screenPeriod',4,.1,3600],['screenAmplitude',.2,0,1],['screenFadeIn',.4,0,60],['screenFadeOut',.8,0,60],['screenDuration',5,.001,86400],['mediaX',0,0,100],['mediaY',0,0,100],['mediaWidth',100,.01,100],['mediaHeight',100,.01,100]]){const value=n[key]??fallback;if(!Number.isFinite(value)||value<min||value>max)throw Error('屏幕效果参数超出范围：'+key);}
    for(const key of ['screenInputFrom','screenInputTo'])if(n[key]!==undefined&&!Number.isFinite(n[key]))throw Error('数值映射端点必须为有限数值');
    if(n.screenDriver==='value'&&((n.screenInputFrom??0)===(n.screenInputTo??100)||n.screenRef&&!ref(n.screenRef,n.screenSource||'actor')))throw Error('数值映射端点不能相同，数值必须属于选定分区');
    if(n.mediaHash&&(!/^[a-f0-9]{64}$/.test(n.mediaHash)||n.mediaResource!=='reality:media/'+n.mediaHash+'.rfm'))throw Error('屏幕图片引用无效');
  }
  function strength(n,value){
    if(n.screenDriver!=='value')return n.screenIntensity??.35;if(!Number.isFinite(value))return 0;
    const from=n.screenInputFrom??0,to=n.screenInputTo??100;let t=(value-from)/(to-from);if(!Number.isFinite(t))t=(value/2-from/2)/(to/2-from/2);
    return (n.screenStrengthFrom??0)+Math.max(0,Math.min(1,t))*((n.screenStrengthTo??1)-(n.screenStrengthFrom??0));
  }
  return {active,continuous,issue,materialize,validate,strength,signature:n=>JSON.stringify(fields.map(k=>n[k]))};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFScreen;
