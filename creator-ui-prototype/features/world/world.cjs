/** Pure world rules, shared by Node tests and the editor. */
const RFGraphWorld=(()=>{
const worldOutputs=['world_time','world_weather','world_rules'];

function worldOutput(n){return n?.type==='function'&&worldOutputs.includes(n.ability);}

function worldAction(n){
    const p=n.params||{};let a;
    if(n.ability==='world_time')a={kind:'time',mode:p.timeAction??'set',value:p.timeValue??0,enabled:p.cycle??true};
    else if(n.ability==='world_weather')a={kind:'weather',mode:p.weather??'clear',value:p.weatherDuration??6000,enabled:false};
    else if(n.ability==='world_rules')a={kind:'rule',mode:p.ruleName??'doMobSpawning',value:0,enabled:p.ruleEnabled??true};
    else a=n.worldAction;
    if(!a||typeof a.enabled!=='boolean'||!Number.isSafeInteger(a.value)||
       !(a.kind==='time'&&['set','add'].includes(a.mode)||a.kind==='weather'&&['clear','rain','thunder'].includes(a.mode)&&a.value>=1&&a.value<=2147483647||a.kind==='rule'&&/^[a-zA-Z][a-zA-Z0-9_]{0,127}$/.test(a.mode)&&a.value===0))throw Error('世界设置需要有效操作、整数 tick 和布尔开关');
    return a;
  }

function worldProgram(b){
    if(b._worldProgram)return b;
    if((b.nodes||[]).some(n=>n.type==='trigger'&&(n.events||[n.event]).includes('world_apply')))throw Error('旧版“应用世界设置”不是游戏事件；请选择实际触发，再连接世界设置子卡');
    const functions=(b.nodes||[]).filter(n=>n.type==='function'&&n.ability?.startsWith('world_'));if(!functions.length)return b;
    const roots=b.nodes.filter(n=>n.type==='object');if(roots.length!==1||roots[0].kind!=='world')throw Error('世界功能必须挂载在唯一世界主卡上');
    const outputs=new Set(),events=new Set(),nodes=b.nodes.map(n=>{
      if(!functions.includes(n))return n;
      const mounts=b.edges.filter(e=>e.to===n.id&&e.mount);if(n.parentId!==roots[0].id||mounts.length!==1||mounts[0].from!==n.parentId)throw Error('世界功能挂载来源不明确');
      const {ability,params,parentId,...data}=n;
      if(ability==='world_event'){
        if(!['day','enter','leave','join','world_load','weather_change'].includes(params?.worldEvent||'day'))throw Error('世界事件类型无效');
        if(b.edges.some(e=>e.to===n.id&&!e.mount))throw Error('世界事件子卡是来源；后续事件使用触发卡');
        events.add(n.id);return {...data,type:'trigger',event:params?.worldEvent||'day',dimension:params?.dimension||'*',_worldEvent:true};
      }
      const action=worldAction(n);outputs.add(n.id);
      if(!b.edges.some(e=>e.to===n.id&&!e.mount))throw Error('世界设置不会在发布时执行；请将触发或检查分支接到「'+n.name+'」的输入');
      if(b.edges.some(e=>e.from===n.id))throw Error('世界设置是末端输出；多个效果请从同一触发或检查分支并联');
      return {...data,type:'effect',effect:'world',target:'world',worldAction:action};
    });
    const edges=b.edges.filter(e=>!(e.mount&&outputs.has(e.to))).map(e=>e.mount&&events.has(e.to)?{...e,mount:false}:e),lookup=new Map(nodes.map(n=>[n.id,n]));
    for(const output of outputs){const seen=new Set(),pending=[output];while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);const n=lookup.get(id);if(n?.type==='trigger'||n?.type==='function'&&n.ability==='tick')continue;const inputs=edges.filter(e=>e.to===id);if(n?.type==='object'||!inputs.length)throw Error('世界设置的每条执行路径都必须经过触发卡或定时功能');pending.push(...inputs.map(e=>e.from));}}
    return {...b,_worldProgram:true,nodes,edges};
  }

function worldProposals(p){
    const n=p.node;if(n.effect!=='world'||n.worldChannel)return [p];if(n.enabled===false)return [];
    const a=worldAction(n),one=(channel,operation,number=0,flag=false,text='')=>({...p,node:{...n,worldChannel:channel,worldValue:{operation,number,flag,text}}});
    if(a.kind==='time')return [one('time',a.mode,a.value),one('rule:doDaylightCycle','set',0,a.enabled)];
    return [a.kind==='weather'?one('weather','set',a.value,false,a.mode):one('rule:'+a.mode,'set',0,a.enabled)];
  }

function additive(n){return n.effect==='add'||n.effect==='world'&&n.worldChannel==='time'&&n.worldValue.operation==='add';}

function worldChanges(chosen){
    const result={};for(const {node:n} of chosen.flatMap(worldProposals).filter(p=>p.node.effect==='world')){
      const v=n.worldValue,k=n.worldChannel;if(result[k]&&k==='time'&&v.operation==='add'){
        const number=result[k].number+v.number;if(!Number.isSafeInteger(number))throw Error('世界时间求和超出可精确保存的整数范围');result[k]={...v,number};
      }else if(result[k]&&JSON.stringify(result[k])!==JSON.stringify(v))throw Error('世界设置冲突：'+k);else result[k]=v;
    }return result;
  }
return {worldOutputs,worldOutput,worldAction,worldProgram,worldProposals,additive,worldChanges};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFGraphWorld;
