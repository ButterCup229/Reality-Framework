// Data-only presets. Values are authored parameters, never scripts or native plugins.
const RFAudioEffects=(()=>{
  const format='reality.audio-preset',maxBytes=131072;
  const categories={music:'音乐',record:'唱片机',weather:'天气',block:'方块',hostile:'敌对生物',neutral:'友好生物',player:'玩家动作',ambient:'环境',voice:'原版语音类别',master:'未分类／主类别',media:'视听卡音轨',voice_chat:'语音聊天'};
  const defaultCategories=Object.keys(categories).filter(k=>k!=='voice_chat');
  function selectedCategories(n){const selected=n.audioCategories??defaultCategories;if(!Array.isArray(selected)||!selected.length||selected.some(k=>typeof k!=='string'||!Object.hasOwn(categories,k))||new Set(selected).size!==selected.length)throw Error('请至少选择一个有效声音类别，不能重复');return [...selected].sort();}
  const specs={
  "lowpass": {
    "label": "低通",
    "version": 1,
    "params": {
      "cutoffHz": [
        "截止频率（Hz）",
        40,
        20000,
        900
      ]
    }
  },
  "highpass": {
    "label": "高通",
    "version": 1,
    "params": {
      "cutoffHz": [
        "截止频率（Hz）",
        40,
        20000,
        300
      ]
    }
  },
  "echo": {
    "label": "回声",
    "version": 1,
    "params": {
      "delayMs": [
        "延迟（毫秒）",
        10,
        1000,
        120
      ],
      "feedback": [
        "反馈",
        0,
        0.85,
        0.25
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        0.25
      ]
    }
  },
  "tremolo": {
    "label": "颤音",
    "version": 1,
    "params": {
      "rateHz": [
        "频率（Hz）",
        0.1,
        20,
        4
      ],
      "depth": [
        "深度",
        0,
        1,
        0.4
      ]
    }
  },
  "distortion": {
    "label": "失真",
    "version": 1,
    "params": {
      "drive": [
        "驱动",
        1,
        12,
        2
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        0.3
      ]
    }
  },
  "gain_db": {
    "label": "链内音量",
    "version": 2,
    "params": {
      "gainDb": [
        "增益（dB）",
        -60,
        24,
        0
      ]
    }
  },
  "lowpass2": {
    "label": "精细低通",
    "version": 2,
    "params": {
      "frequencyHz": [
        "截止频率（Hz）",
        20,
        20000,
        900
      ],
      "q": [
        "共振 Q",
        0.1,
        12,
        0.7071067811865476
      ],
      "stages": [
        "串联级数（每级 12 dB／倍频程）",
        1,
        4,
        1
      ]
    }
  },
  "highpass2": {
    "label": "精细高通",
    "version": 2,
    "params": {
      "frequencyHz": [
        "截止频率（Hz）",
        20,
        20000,
        120
      ],
      "q": [
        "共振 Q",
        0.1,
        12,
        0.7071067811865476
      ],
      "stages": [
        "串联级数（每级 12 dB／倍频程）",
        1,
        4,
        1
      ]
    }
  },
  "peaking_eq": {
    "label": "参数均衡",
    "version": 2,
    "params": {
      "frequencyHz": [
        "中心频率（Hz）",
        20,
        20000,
        1000
      ],
      "q": [
        "带宽 Q",
        0.1,
        12,
        1
      ],
      "gainDb": [
        "增益（dB）",
        -24,
        24,
        0
      ]
    }
  },
  "low_shelf": {
    "label": "低频搁架均衡",
    "version": 2,
    "params": {
      "frequencyHz": [
        "频率（Hz）",
        20,
        20000,
        200
      ],
      "slope": [
        "曲线斜率",
        0.1,
        1,
        1
      ],
      "gainDb": [
        "增益（dB）",
        -24,
        24,
        0
      ]
    }
  },
  "high_shelf": {
    "label": "高频搁架均衡",
    "version": 2,
    "params": {
      "frequencyHz": [
        "频率（Hz）",
        20,
        20000,
        4000
      ],
      "slope": [
        "曲线斜率",
        0.1,
        1,
        1
      ],
      "gainDb": [
        "增益（dB）",
        -24,
        24,
        0
      ]
    }
  },
  "notch": {
    "label": "陷波（去除窄频段）",
    "version": 2,
    "params": {
      "frequencyHz": [
        "中心频率（Hz）",
        20,
        20000,
        50
      ],
      "q": [
        "带宽 Q",
        0.1,
        30,
        8
      ]
    }
  },
  "compressor": {
    "label": "动态压缩",
    "version": 2,
    "params": {
      "thresholdDb": [
        "阈值（dB）",
        -60,
        0,
        -18
      ],
      "ratio": [
        "压缩比",
        1,
        20,
        4
      ],
      "kneeDb": [
        "柔和拐点（dB）",
        0,
        24,
        6
      ],
      "attackMs": [
        "起效（毫秒）",
        0.1,
        200,
        10
      ],
      "releaseMs": [
        "释放（毫秒）",
        10,
        2000,
        120
      ],
      "makeupDb": [
        "补偿增益（dB）",
        -24,
        24,
        0
      ],
      "mix": [
        "处理比例",
        0,
        1,
        1
      ]
    }
  },
  "noise_gate": {
    "label": "噪声门",
    "version": 2,
    "params": {
      "thresholdDb": [
        "阈值（dB）",
        -90,
        0,
        -45
      ],
      "attackMs": [
        "开启（毫秒）",
        0.1,
        100,
        2
      ],
      "releaseMs": [
        "关闭（毫秒）",
        10,
        2000,
        100
      ],
      "floorDb": [
        "关闭后衰减（dB）",
        -90,
        0,
        -80
      ]
    }
  },
  "limiter": {
    "label": "峰值限幅",
    "version": 2,
    "params": {
      "ceilingDb": [
        "峰值上限（dB）",
        -24,
        0,
        -1
      ],
      "releaseMs": [
        "释放（毫秒）",
        1,
        1000,
        60
      ]
    }
  },
  "chorus": {
    "label": "合唱／叠声",
    "version": 2,
    "params": {
      "rateHz": [
        "摆动频率（Hz）",
        0.05,
        10,
        0.8
      ],
      "delayMs": [
        "基础延迟（毫秒）",
        12,
        40,
        20
      ],
      "depthMs": [
        "摆动深度（毫秒）",
        0,
        10,
        4
      ],
      "feedback": [
        "反馈",
        -0.8,
        0.8,
        0.1
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        0.3
      ]
    }
  },
  "flanger": {
    "label": "镶边",
    "version": 2,
    "params": {
      "rateHz": [
        "摆动频率（Hz）",
        0.05,
        10,
        0.4
      ],
      "delayMs": [
        "最短延迟（毫秒）",
        0.1,
        10,
        1
      ],
      "depthMs": [
        "摆动深度（毫秒）",
        0,
        5,
        2
      ],
      "feedback": [
        "反馈",
        -0.8,
        0.8,
        0.4
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        0.4
      ]
    }
  },
  "reverb": {
    "label": "空间混响",
    "version": 2,
    "params": {
      "roomSize": [
        "空间尺寸",
        0.1,
        1,
        0.6
      ],
      "decaySeconds": [
        "衰减至 −60 dB（秒）",
        0.1,
        8,
        1.5
      ],
      "dampingHz": [
        "高频阻尼（Hz）",
        500,
        18000,
        6000
      ],
      "preDelayMs": [
        "前置延迟（毫秒）",
        0,
        100,
        15
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        0.25
      ]
    }
  },
  "bitcrusher": {
    "label": "低位深／数字破碎",
    "version": 2,
    "params": {
      "bits": [
        "位深",
        2,
        16,
        8
      ],
      "holdSamples": [
        "采样保持",
        1,
        32,
        2
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        0.4
      ]
    }
  },
  "ringmod": {
    "label": "环形调制／机械音",
    "version": 2,
    "params": {
      "frequencyHz": [
        "调制频率（Hz）",
        10,
        2000,
        60
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        0.7
      ]
    }
  }
};
  Object.assign(specs,{
  "spectral_voice": {
    "label": "频谱变调／共振峰",
    "version": 3,
    "params": {
      "pitchSemitones": [
        "音高（半音）",
        -12,
        12,
        0
      ],
      "formantSemitones": [
        "共振峰（半音）",
        -12,
        12,
        0
      ],
      "preserveFormants": [
        "保持共振峰（0关／1开）",
        0,
        1,
        1
      ],
      "smoothingHz": [
        "声道包络平滑（Hz）",
        60,
        500,
        160
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        1
      ]
    }
  },
  "spectral_denoise": {
    "label": "自适应频谱降噪",
    "version": 3,
    "params": {
      "noiseFloorDb": [
        "初始噪声底（dBFS）",
        -90,
        -15,
        -50
      ],
      "reductionDb": [
        "最大降噪（dB）",
        0,
        36,
        12
      ],
      "adaptation": [
        "自动学习速度",
        0,
        1,
        0.15
      ],
      "smoothMs": [
        "增益平滑（毫秒）",
        10,
        500,
        80
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        1
      ]
    }
  },
  "dereverb": {
    "label": "在线 WPE 去混响",
    "version": 3,
    "params": {
      "taps": [
        "预测阶数",
        2,
        8,
        4
      ],
      "delayFrames": [
        "保留早期声（帧）",
        1,
        8,
        3
      ],
      "alpha": [
        "历史权重",
        0.9,
        0.9999,
        0.999
      ],
      "strength": [
        "去混响强度",
        0,
        1,
        0.6
      ]
    }
  },
  "deesser": {
    "label": "去齿音",
    "version": 3,
    "params": {
      "frequencyHz": [
        "齿音分界（Hz）",
        2000,
        12000,
        5000
      ],
      "thresholdDb": [
        "阈值（dBFS）",
        -60,
        0,
        -30
      ],
      "ratio": [
        "压缩比",
        1,
        20,
        6
      ],
      "attackMs": [
        "启动（毫秒）",
        0.1,
        50,
        2
      ],
      "releaseMs": [
        "释放（毫秒）",
        10,
        300,
        80
      ],
      "maxReductionDb": [
        "最大衰减（dB）",
        0,
        24,
        10
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        1
      ]
    }
  },
  "multiband_compressor": {
    "label": "三频段压缩",
    "version": 3,
    "params": {
      "lowSplitHz": [
        "低／中分界（Hz）",
        80,
        900,
        250
      ],
      "highSplitHz": [
        "中／高分界（Hz）",
        1000,
        10000,
        4000
      ],
      "lowThresholdDb": [
        "低频阈值（dBFS）",
        -60,
        0,
        -18
      ],
      "midThresholdDb": [
        "中频阈值（dBFS）",
        -60,
        0,
        -18
      ],
      "highThresholdDb": [
        "高频阈值（dBFS）",
        -60,
        0,
        -18
      ],
      "lowRatio": [
        "低频压缩比",
        1,
        20,
        3
      ],
      "midRatio": [
        "中频压缩比",
        1,
        20,
        3
      ],
      "highRatio": [
        "高频压缩比",
        1,
        20,
        3
      ],
      "attackMs": [
        "启动（毫秒）",
        0.1,
        200,
        10
      ],
      "releaseMs": [
        "释放（毫秒）",
        10,
        2000,
        120
      ],
      "makeupDb": [
        "补偿（dB）",
        -24,
        24,
        0
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        1
      ]
    }
  },
  "sidechain_compressor": {
    "label": "侧链压缩／自动闪避",
    "version": 3,
    "params": {
      "detector": [
        "检测源（0原输入／1麦克风／2收听语音／3视听音轨）",
        0,
        3,
        2
      ],
      "thresholdDb": [
        "阈值（dBFS）",
        -60,
        0,
        -24
      ],
      "ratio": [
        "压缩比",
        1,
        20,
        6
      ],
      "attackMs": [
        "启动（毫秒）",
        0.1,
        200,
        5
      ],
      "releaseMs": [
        "释放（毫秒）",
        10,
        2000,
        250
      ],
      "kneeDb": [
        "软拐点（dB）",
        0,
        24,
        6
      ],
      "makeupDb": [
        "补偿（dB）",
        -24,
        24,
        0
      ],
      "mix": [
        "湿声比例",
        0,
        1,
        1
      ]
    }
  },
  "convolution": {
    "label": "IR 卷积混响",
    "version": 3,
    "params": {
      "mix": [
        "湿声比例",
        0,
        1,
        0.3
      ],
      "normalize": [
        "归一化 IR（0关／1开）",
        0,
        1,
        1
      ],
      "preDelayMs": [
        "前置延迟（毫秒）",
        0,
        100,
        0
      ]
    }
  }
});
  const automatable={gain_db:['gainDb'],lowpass2:['frequencyHz','q'],highpass2:['frequencyHz','q'],peaking_eq:['frequencyHz','q','gainDb'],spectral_voice:['pitchSemitones','formantSemitones'],sidechain_compressor:['thresholdDb','ratio','makeupDb'],deesser:['thresholdDb','maxReductionDb']};
  function impulse(value){
    object(value,['sampleRate','pcm16']);number(value.sampleRate,8000,48000);
    if(!Number.isInteger(value.sampleRate)||typeof value.pcm16!=='string'||value.pcm16.length>87384||!value.pcm16.length)throw Error('IR 参数或大小无效');
    let bytes;try{bytes=atob(value.pcm16);}catch{throw Error('IR 不是有效 Base64');}
    if(!bytes.length||bytes.length>65536||bytes.length>value.sampleRate*3||bytes.length%2||btoa(bytes)!==value.pcm16)throw Error('IR 需要规范的有界 PCM16，时长最多 1.5 秒');
    return {sampleRate:value.sampleRate,pcm16:value.pcm16};
  }
  function automation(type,value){
    object(value,automatable[type]??[]);if(Object.keys(value).length>4)throw Error('每段最多四条曲线');const result={};
    for(const key of Object.keys(value).sort()){
      const points=value[key],[,lo,hi]=specs[type].params[key];if(!Array.isArray(points)||!points.length||points.length>16)throw Error('每条曲线需要 1–16 个关键帧');let previous=-1;
      result[key]=points.map(p=>{object(p,['seconds','value']);number(p.seconds,0,1800);number(p.value,lo,hi);if(p.seconds<=previous)throw Error('关键帧时间须严格递增');previous=p.seconds;return {seconds:p.seconds,value:p.value};});
    }return result;
  }
  function object(value,keys){if(!value||typeof value!=='object'||Array.isArray(value)||Object.keys(value).some(k=>!keys.includes(k)))throw Error('音效存在未知字段或格式错误');}
  function number(value,min,max){if(typeof value!=='number'||!Number.isFinite(value)||value<min||value>max)throw Error(`音效参数须为 ${min}～${max}`);return Object.is(value,-0)?0:value;}
  function effect(value){
    object(value,['type','parameters','impulse','automation']);const spec=Object.hasOwn(specs,value.type)?specs[value.type]:null;
    if(!spec)throw Error('不支持的音效类型');object(value.parameters,Object.keys(spec.params));
    const parameters={};for(const key of Object.keys(spec.params).sort()){const [,min,max,fallback]=spec.params[key];parameters[key]=number(Object.hasOwn(value.parameters,key)?value.parameters[key]:fallback,min,max);if(['stages','bits','holdSamples','preserveFormants','taps','delayFrames','detector','normalize'].includes(key)&&!Number.isInteger(parameters[key]))throw Error('此音效参数须为整数');}
    const result={type:value.type,parameters};
    if(value.type==='convolution')result.impulse=impulse(value.impulse??{sampleRate:22050,pcm16:'/38='});
    else if(Object.hasOwn(value,'impulse'))throw Error('只有卷积效果接受 IR');
    if(Object.hasOwn(value,'automation')){const curves=automation(value.type,value.automation);if(Object.keys(curves).length)result.automation=curves;}
    return result;
  }
  function chain(value){
    object(value,['version','effects']);if(![1,2,3].includes(value.version)||!Array.isArray(value.effects)||value.effects.length>(value.version===1?8:16))throw Error('音效版本无效，或超过效果数量限制（旧版 8，新版 16）');
    const effects=value.effects.map(effect);if(effects.filter(e=>e.type==='echo').reduce((n,e)=>n+e.parameters.delayMs,0)>1000)throw Error('回声延迟合计不能超过 1000 毫秒');
    if(effects.some(e=>Math.max(specs[e.type].version,e.automation?3:1)>value.version))throw Error('音效链版本不支持这些功能');
    if(effects.filter(e=>e.type==='reverb').length>2)throw Error('每条音效链最多 2 个混响');
    if(effects.filter(e=>e.type==='convolution').length>1)throw Error('每条链最多一个 IR 卷积');
    if(effects.filter(e=>['spectral_voice','spectral_denoise','dereverb'].includes(e.type)).length>3)throw Error('每条链最多三段频谱处理');
    if(effects.reduce((count,e)=>count+Object.values(e.automation??{}).reduce((n,points)=>n+points.length,0),0)>64)throw Error('每条链最多 64 个关键帧');
    return {version:value.version,effects};
  }
  function preset(value){
    object(value,['format','version','name','gain','pitch','effects']);
    if(value.format!==format||![1,2,3].includes(value.version))throw Error('请选择 Reality 音效预设 JSON');
    if(value.name!=null&&(typeof value.name!=='string'||value.name.length>80||/[\u0000-\u001f\u007f-\u009f]/.test(value.name)))throw Error('预设名称无效');
    const normalized={format,version:value.version,name:value.name??'',effects:chain({version:value.version,effects:value.effects}).effects};
    if(Object.hasOwn(value,'gain'))normalized.gain=number(value.gain,0,4);
    if(Object.hasOwn(value,'pitch'))normalized.pitch=number(value.pitch,-12,12);
    return normalized;
  }
  function parse(text){if(typeof text!=='string'||new TextEncoder().encode(text).length>maxBytes)throw Error('音效预设不能超过 128 KiB');return preset(JSON.parse(text));}
  const builtins={
    underwater:{name:'水下感',effects:[{type:'lowpass',parameters:{cutoffHz:850}}]},
    radio:{name:'无线电',effects:[{type:'highpass',parameters:{cutoffHz:500}},{type:'lowpass',parameters:{cutoffHz:2800}},{type:'distortion',parameters:{drive:2,mix:.2}}]},
    echo:{name:'空旷回声',effects:[{type:'echo',parameters:{delayMs:160,feedback:.3,mix:.25}}]},
    deep_water:{name:'深水闷声',effects:[{type:'lowpass2',parameters:{frequencyHz:700,stages:2}},{type:'low_shelf',parameters:{frequencyHz:180,gainDb:4}},{type:'chorus',parameters:{rateHz:.25,depthMs:1,mix:.12}}]},
    telephone:{name:'电话',effects:[{type:'highpass2',parameters:{frequencyHz:400}},{type:'lowpass2',parameters:{frequencyHz:3200}},{type:'compressor',parameters:{thresholdDb:-22,ratio:5}},{type:'distortion',parameters:{drive:1.8,mix:.12}}]},
    hall:{name:'大厅',effects:[{type:'reverb',parameters:{roomSize:.85,decaySeconds:2.8,preDelayMs:25,mix:.3}}]},
    robot:{name:'机械音',effects:[{type:'ringmod',parameters:{frequencyHz:60,mix:.7}},{type:'bitcrusher',parameters:{bits:10,holdSamples:2,mix:.25}}]},
    clear_voice:{name:'清晰人声',effects:[{type:'highpass2',parameters:{frequencyHz:85}},{type:'noise_gate',parameters:{thresholdDb:-50}},{type:'peaking_eq',parameters:{frequencyHz:2600,gainDb:2,q:.8}},{type:'compressor',parameters:{thresholdDb:-18,ratio:3,makeupDb:2}},{type:'limiter',parameters:{ceilingDb:-1}}]}
  };
  function builtin(key,game=false){
    if(!Object.hasOwn(builtins,key))throw Error('未知音效预设');
    const p=preset({format,version:versionFor(builtins[key].effects),...builtins[key]});
    if(game&&key==='radio'){p.name='无线电滤波';p.effects=p.effects.slice(0,2);}
    return p;
  }
  function keys(side){
    if(['Media','Game'].includes(side))return {effects:'mediaEffects',gain:'mediaEffectGain',pitch:'mediaPitch'};
    if(['Input','Output'].includes(side))return {effects:'voice'+side+'Effects',gain:'voice'+side+'Gain',pitch:'voice'+side+'Pitch'};
    throw Error('未知声音方向');
  }
  function validateNode(n){
    const effects=n.mediaEffects==null?[]:chain(n.mediaEffects).effects;
    if(n.mediaEffectGain!=null)number(n.mediaEffectGain,0,4);
    if(n.mediaPitch!=null)number(n.mediaPitch,-12,12);
    if(n.effect!=='game_sound'){
      let external=false;for(const e of effects){const current=e.type==='sidechain_compressor'&&e.parameters.detector>0;if(external&&!current)throw Error('媒体的外部侧链须放在音效链末尾，避免预读声音提前触发');external||=current;}
    }
    if(n.effect==='game_sound'){
      selectedCategories(n);
      if(!['send','receive','both'].includes(n.audioVoiceDirection??'both'))throw Error('语音覆盖方向无效');
      if((n.mediaPitch??0)!==0||effects.some(e=>!['lowpass','highpass'].includes(e.type))||new Set(effects.map(e=>e.type)).size!==effects.length)throw Error('原版声音通道支持增益、低通和高通（各一次）；其他处理用于媒体或语音');
      if(!['actor','target'].includes(n.target)||!['condition','timed'].includes(n.voiceMode??'condition')||!['replace','stop'].includes(n.mediaMode??'replace')||!/^[A-Za-z0-9_.-]{1,64}$/.test(n.mediaChannel??'game-sound'))throw Error('游戏声音控制选项无效');
      const duration=n.voiceDuration??10;if(!Number.isFinite(duration)||duration<=0||duration>86400)throw Error('持续时间须大于 0，且不超过 86400 秒');
    }
  }
  const active=n=>n?.type==='effect'&&n.effect==='game_sound'&&!n.emptyEffect;
  const continuous=n=>active(n)&&(n.voiceMode??'condition')==='condition'&&n.mediaMode!=='stop';
  function apply(n,side,value){
    const k=keys(side),p=preset(value),next={...n};
    next[k.effects]={version:p.version,effects:p.effects};
    for(const field of ['gain','pitch'])if(Object.hasOwn(p,field))next[k[field]]=p[field];
    if(['Media','Game'].includes(side))validateNode(next);
    return next;
  }
  function exportPreset(n,side){
    const k=keys(side);
    const value={format,version:n[k.effects]?.version??1,name:{Input:'发言音效',Output:'收听音效',Media:'音轨音效',Game:'游戏声音过滤'}[side],effects:chain(n[k.effects]??{version:1,effects:[]}).effects};
    for(const field of ['gain','pitch'])if(n[k[field]]!=null)value[field]=n[k[field]];
    return JSON.stringify(preset(value),null,2);
  }
  const versionFor=effects=>Math.max(effects.length>8?2:1,...effects.map(e=>Math.max(specs[e.type]?.version??1,e.automation?3:1)));
  // Editing/removing a stage must not silently downgrade v2's headroom behavior.
  const makeChain=(effects,previousVersion=1)=>chain({version:Math.max(previousVersion,versionFor(effects)),effects});
  return {impulse,automation,automatable,versionFor,makeChain,specs,categories,defaultCategories,selectedCategories,maxBytes,chain,effect,preset,parse,builtin,apply,exportPreset,keys,validateNode,active,continuous,
    signature:n=>JSON.stringify([selectedCategories(n),n.audioVoiceDirection??'both',...['voiceMode','voiceDuration','mediaMode','mediaChannel','mediaEffects','mediaEffectGain','mediaPitch'].map(k=>n[k])])};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFAudioEffects;
