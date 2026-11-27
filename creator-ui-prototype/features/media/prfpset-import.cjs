// Data-only PR import. Never execute plugin binaries, XML entities or embedded expressions.
// Real files store normalized parameters and alternate channel layouts. Preserve both
// in the report; never interpret 0.25 Hz or concatenate mono/stereo/5.1 variants.
const RFPrfpset=(()=>{
  const audio=typeof module!=='undefined'&&module.exports?require('./audio-effects.cjs'):RFAudioEffects;
  const maxBytes=2*1024*1024,maxNodes=50000;
  function fail(message){throw Error('PR 预设：'+message);}
  function decode(text){
    if(/&(?!amp;|lt;|gt;|quot;|apos;|#\d+;|#x[0-9a-fA-F]+;)/.test(text))fail('未知 XML 实体');
    return text.replace(/&(amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);/g,(_,value)=>{
      if(value[0]!=='#')return {amp:'&',lt:'<',gt:'>',quot:'"',apos:"'"}[value];
      const n=value[1]==='x'?parseInt(value.slice(2),16):Number(value.slice(1));
      if(!(n===9||n===10||n===13||n>=32&&n<=0xd7ff||n>=0xe000&&n<=0xfffd||n>=0x10000&&n<=0x10ffff))fail('无效 XML 字符');
      return String.fromCodePoint(n);
    });
  }
  function xml(text){
    if(typeof text!=='string'||new TextEncoder().encode(text).length>maxBytes)fail('文件不能超过 2 MiB');
    text=text.replace(/^\uFEFF/,'');
    if(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/.test(text)||/<!DOCTYPE|<!ENTITY/i.test(text))fail('不允许外部实体或文档声明');
    const root={name:'#document',children:[],text:''},stack=[root];let at=0,nodes=0;
    const token=/<!--[\s\S]*?-->|<\?xml\s[\s\S]*?\?>|<!\[CDATA\[[\s\S]*?\]\]>|<\/[A-Za-z_][\w.:-]*\s*>|<[A-Za-z_][\w.:-]*(?:\s+[A-Za-z_][\w.:-]*\s*=\s*(?:"[^"<]*"|'[^'<]*'))*\s*\/?>|[^<]+/gy;
    while(at<text.length){
      token.lastIndex=at;const m=token.exec(text);if(!m)fail('XML 结构无效');at=token.lastIndex;const s=m[0],parent=stack.at(-1);
      if(s.startsWith('<!--')){if(s.slice(4,-3).includes('--'))fail('无效 XML 注释');continue;}
      if(s.startsWith('<?')){if(m.index!==0)fail('XML 声明位置错误');continue;}
      if(s.startsWith('<![CDATA[')){if(stack.length===1)fail('根外数据');parent.text+=s.slice(9,-3);continue;}
      if(s.startsWith('</')){if(stack.length<2||parent.name!==s.slice(2,-1).trim())fail('标签不匹配');stack.pop();continue;}
      if(!s.startsWith('<')){if(stack.length===1&&s.trim())fail('根外数据');parent.text+=decode(s);continue;}
      if(++nodes>maxNodes||stack.length>32)fail('XML 结构过大或嵌套过深');
      const name=s.match(/^<([\w.:-]+)/)[1],attrs=Object.create(null);
      for(const a of s.matchAll(/([\w.:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)){
        if(Object.hasOwn(attrs,a[1]))fail('重复 XML 属性');attrs[a[1]]=decode(a[2]??a[3]);
      }
      const node={name,attrs,text:'',children:[]};parent.children.push(node);if(!s.endsWith('/>'))stack.push(node);
    }
    if(stack.length!==1||root.children.length!==1||root.children[0].name!=='PremiereData'||root.children[0].attrs.Version!=='3')fail('需要 PremiereData 版本 3');
    return root.children[0];
  }
  function child(n,name){const a=n?.children.filter(c=>c.name===name)??[];if(a.length>1)fail('重复字段 '+name);return a[0];}
  function text(n,name){const c=child(n,name);if(c?.children.length)fail('字段不是文本 '+name);return c?.text.trim()??'';}
  function indexed(n,name){
    const list=n?.children.filter(c=>c.name===name)??[],seen=new Set();
    return list.map(c=>{const i=c.attrs.Index;if(!/^\d+$/.test(i)||seen.has(Number(i)))fail('无效或重复的顺序索引');seen.add(Number(i));return c;}).sort((a,b)=>Number(a.attrs.Index)-Number(b.attrs.Index));
  }
  function bool(v){if(!['true','false',''].includes(v))fail('布尔字段无效');return v==='true';}
  function parameter(n,index){
    const start=text(n,'StartKeyframe'),parts=start.split(','),current=text(n,'CurrentValue'),keyframes=text(n,'Keyframes');
    const value=parts.length>1?parts[1]:current;
    const numeric=/^[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:e[+-]?\d+)?$/i.test(value)?Number(value):null;
    return {index,name:text(n,'Name'),value:numeric!==null&&Number.isFinite(numeric)?numeric:value,
      unit:text(n,'UnitsString'),rangeLocked:bool(text(n,'RangeLocked')),inverted:bool(text(n,'IsInverted')),
      automated:bool(text(n,'IsTimeVarying'))||keyframes.length>0,startKeyframe:start,currentValue:current,keyframes};
  }
  function inspect(source){
    const root=xml(source),objects=new Map();
    for(const n of root.children){if(n.attrs.ObjectID===undefined)continue;
      const id=n.attrs.ObjectID;if(!/^\d{1,10}$/.test(id)||objects.has(id))fail('对象 ID 无效或重复');objects.set(id,n);
    }
    const ref=(n,name)=>{const target=n?.attrs.ObjectRef,result=objects.get(target);if(!result||name&&result.name!==name)fail('对象引用缺失或类型错误 '+(target??''));return result;};
    const labels=new Map();
    for(const node of objects.values())if(node.name==='TreeItem'){
      const base=child(node,'TreeItemBase'),data=child(base,'Data');if(data)labels.set(data.attrs.ObjectRef,text(base,'Name'));
    }
    const presets=[];
    for(const item of objects.values())if(item.name==='FilterPresetItem'){
      const grouped=new Map(),seenFilters=new Set();
      for(const link of indexed(child(item,'FilterPresets'),'FilterPreset')){
        const filter=ref(link,'FilterPreset'),component=ref(child(filter,'Component'));
        if(seenFilters.has(filter.attrs.ObjectID))fail('同一预设重复引用效果');
        seenFilters.add(filter.attrs.ObjectID);
        const ac=child(component,'AudioComponent'),body=child(ac,'Component')??child(component,'Component');
        const matchName=text(filter,'FilterMatchName'),componentMatch=text(component,'FilterMatchName')||text(component,'MatchName');
        if(componentMatch&&matchName!==componentMatch)fail('效果身份冲突');
        const channel=component.name==='AudioFilterComponent'?text(ac,'ChannelType')||'unknown':'video';
        if(!grouped.has(channel))grouped.set(channel,[]);
        const parameters=component.name==='AudioFilterComponent'?indexed(child(body,'Params'),'Param').map(link=>parameter(ref(link,'AudioComponentParam'),Number(link.attrs.Index))):[];
        // Index 0 is known to mean bypass for these internal filters only.
        // An arbitrary plugin can put an unrelated boolean at the same index.
        const internalFilter=['Internal Lowpass','Internal Highpass'].includes(matchName);
        const bypassParam=internalFilter&&parameters.find(p=>p.index===0&&p.value==='true');
        const slot={id:filter.attrs.ObjectID,matchName,name:text(body,'DisplayName')||matchName,channel,
          bypass:bool(text(body,'Bypass'))||!!bypassParam,parameters,opaqueData:text(component,'OpaqueData'),
          channelConfig:text(component,'ChannelConfigData'),effect:null,issues:[],required:[]};
        if(component.name!=='AudioFilterComponent')slot.issues.push('视觉效果不转换为声音');
        else if(parameters.some(p=>p.automated))slot.issues.push('包含关键帧／自动化，需要手动重建');
        else if(slot.bypass){/* Explicitly bypassed in PR; retained in report, not in DSP. */}
        else if(slot.opaqueData)slot.issues.push('包含插件私有状态，不能仅凭可见参数转换');
        else if(internalFilter){
          const cutoff=parameters.find(p=>p.index===1),unexpected=parameters.filter(p=>p.index>1);
          if(!cutoff||unexpected.length)slot.issues.push('未知的滤波参数布局');
          else {
            const type=matchName==='Internal Lowpass'?'lowpass2':'highpass2';
            slot.targetType=type;
            if(cutoff.rangeLocked||cutoff.inverted)slot.required.push({key:'frequencyHz',label:'实际截止频率（Hz）',reason:'PR 保存了归一化参数，不能把 '+cutoff.value+' 当成 Hz'});
            else if(cutoff.unit.toLowerCase()!=='hz'||typeof cutoff.value!=='number')slot.issues.push('截止频率单位或数值不明确');
            else try{slot.effect=audio.effect({type,parameters:{frequencyHz:cutoff.value}});}catch(e){slot.issues.push(e.message);}
          }
        }else slot.issues.push('尚未适配此效果的参数／插件状态，需要手动替代或明确跳过');
        grouped.get(channel).push(slot);
      }
      for(const [channel,sourceEffects]of grouped){
        if(presets.length>=128)fail('预设／声道变体超过 128 项');
        presets.push({id:item.attrs.ObjectID+':'+channel,name:(labels.get(item.attrs.ObjectID)||'PR 预设').slice(0,80),channel,
          sourceEffects,warnings:['按原顺序转换为单声道处理链；原 PR 引擎的滤波曲线与听感未保证完全一致。']});
      }
    }
    if(!presets.length)fail('没有找到效果预设');
    return {format:'reality.prfpset-report',version:1,presets};
  }
  /** Manual replacements are explicit user edits, never guesses based on a localized name. */
  function convert(preset,resolutions={}){
    const effects=[],unresolved=[],changes=[];
    for(const slot of preset.sourceEffects){
      if(Object.hasOwn(resolutions,slot.id)){
        const value=resolutions[slot.id];
        if(value===null){changes.push(slot.name+'：手动跳过');continue;}
        effects.push(audio.effect(value));changes.push(slot.name+'：手动设置／替代');continue;
      }
      if(slot.bypass&&!slot.parameters.some(p=>p.automated)){changes.push(slot.name+'：原预设已旁路');continue;}
      if(slot.effect&&!slot.issues.length&&!slot.required.length)effects.push(slot.effect);
      else unresolved.push(slot.name+'：'+[...slot.issues,...slot.required.map(r=>r.reason)].join('；'));
    }
    if(unresolved.length)return {preset:null,unresolved,changes};
    const chain=audio.makeChain(effects),name=preset.name.replace(/[\u0000-\u001f\u007f-\u009f]/g,'').slice(0,80);
    // Import replaces the whole processing preset, never inherits a previous pitch/gain.
    return {preset:audio.preset({format:'reality.audio-preset',version:chain.version,name,gain:1,pitch:0,effects:chain.effects}),unresolved:[],changes};
  }
  return {maxBytes,inspect,convert};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFPrfpset;
