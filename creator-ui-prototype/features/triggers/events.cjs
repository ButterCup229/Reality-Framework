/** events: pure domain rules with explicit graph-service dependencies. */
const RFGraphEvents=dependencies=>{
  const {sequencePlans,paths,scriptFlowError}=dependencies;
function validInputKey(k){return Number.isInteger(k)&&(k===32||k===39||k>=44&&k<=57||k===59||k===61||k>=65&&k<=93||k===96||k===161||k===162||k>=256&&k<=269||k>=280&&k<=284||k>=290&&k<=314||k>=320&&k<=336||k>=340&&k<=348);}
function inputKeyMatches(n,event,key=71){return !['key_press','key_release'].includes(event)||(n.keyCode??71)===key;}
function combinationConfig(n){
    if((n.events||[n.event]).some(e=>['key_press','key_release'].includes(e))&&!validInputKey(n.keyCode??71))throw Error('请选择有效按键');
    if(n.events===undefined)return null;
    const c={mode:n.eventMode||'any',events:n.events,window:n.eventWindow??0};if(c.mode!=='staged'&&c.events.some(e=>['key_press','key_release'].includes(e)))c.keyCode=n.keyCode??71;
    if(!['any','all','ordered',...(n._sequence?['staged']:[])].includes(c.mode)||!Array.isArray(c.events)||!c.events.length||c.events.length>32||c.events.some(e=>!combinationEvents.includes(e))||!Number.isSafeInteger(c.window)||c.window<0)throw Error('事件组合需要 1–32 个有效事件及非负整数完成期限');
    if(c.mode!=='ordered'&&new Set(c.events).size!==c.events.length)throw Error('任意 / 全部模式不能重复列出相同事件');
    const spatial=c.events.some(e=>['enter_range','leave_range'].includes(e));if(spatial&&c.mode!=='staged'&&(!n.mounts?.range?.enabled||n.mounts.range.mode!=='events'))throw Error('范围组合需要启用事件范围，方向由事件列表中的进入／离开决定');
    if(c.events.includes('tick')){
      c.ticks=n.ticks??20;if(!Number.isSafeInteger(c.ticks)||c.ticks<1||c.ticks>2147483647)throw Error('组合周期需要 1–2147483647 的整数 tick，默认 20；这是周期存储范围，不限制自定义数值');
      if(n.mounts?.timer?.enabled&&!['delay','window'].includes(n.mounts.timer.mode))throw Error('含周期输入的组合不能再挂载第二个间隔定时；请在事件列表设置周期，定时挂载仅用于完成后延迟，旧时间窗仍兼容');
      if(n.mounts?.range?.enabled&&n.mounts.range.mode!=='inside'&&!spatial)throw Error('周期组合的范围只检查是否在内，不产生进入 / 离开事件');
    }
    if(n._functionSource)c.source={id:n._functionSource.id,ability:n._functionSource.ability,params:n._functionSource.params};
    if(c.mode!=='staged'&&c.events.includes('change'))c.change={mode:n.watchMode||'selected',watches:n.watches||[]};
    if(n._sequenceWaits?.some(t=>t!=null)){
      if(!n._sequence||!Array.isArray(n._sequenceWaits)||n._sequenceWaits.some(t=>t!=null&&(!Number.isSafeInteger(t)||t<1)))throw Error('步骤等待需要正整数 tick');
      c.waits=n._sequenceWaits;
    }
    if(n._sequenceCancels?.some(r=>r!=null))c.cancels=n._sequenceCancels;
    if(c.mode==='staged'){
      if(!Array.isArray(n._sequenceSteps)||n._sequenceSteps.length<2||n._sequenceSteps.length>32)throw Error('缺少连续组合的逐卡入口');
      c.steps=n._sequenceSteps.map(s=>({...combinationConfig(sequenceInput(s)),route:s.id,range:s.range,...(s.budget?{budget:s.budget}:{})}));
      if(JSON.stringify(c.events)!==JSON.stringify([...new Set(c.steps.flatMap(s=>s.events))]))throw Error('连续组合输入与逐卡事件不一致');
    }
    return c;
  }

function globalCombination(b){const objects=(b?.nodes||[]).filter(n=>n.type==='object');return objects.length===1&&['player','world'].includes(objects[0].kind)&&objects[0].entry!==false&&!(b.edges||[]).some(e=>e.to===objects[0].id);}

function directPeriodicContext(b,n){
    b=dependencies.componentFor?.(b,n)||b;
    if(globalCombination(b))return b.form==='ground'?null:'global';
    const nodes=new Map((b?.nodes||[]).map(x=>[x.id,x])),seen=new Set(),kinds=new Set(),pending=[n?.id],sequence=n?._sequence||(sequencePlans(b).paths.get(n?.id)?.length||0)>1;
    while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);const incoming=(b.edges||[]).filter(e=>e.to===id);if(!incoming.length)return null;
      for(const edge of incoming){const parent=nodes.get(edge.from);if(parent?.type==='object'){if(!['item','block','entity'].includes(parent.kind))return null;kinds.add(parent.kind);}else if(parent&&(['check','range'].includes(parent.type)||sequence&&['trigger','function'].includes(parent.type)))pending.push(parent.id);else return null;}
    }
    if(kinds.size!==1)return null;const kind=[...kinds][0];return b.form==='ground'?(kind==='item'?'ground':null):kind;
  }

function functionOutletContext(b,n){
    if(n?.type!=='trigger')return null;
    const nodes=new Map((b?.nodes||[]).map(x=>[x.id,x])),seen=new Set(),sources=new Set(),pending=[n.id];let direct=true;
    while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);const incoming=(b.edges||[]).filter(e=>e.to===id);if(!incoming.length)return null;
      for(const edge of incoming){const parent=nodes.get(edge.from);if(parent?.type==='function')sources.add(parent.id);else if(parent&&['check','range','trigger'].includes(parent.type)){if(parent.type==='trigger')direct=false;pending.push(parent.id);}else return null;}}
    if(sources.size!==1)return null;const source=nodes.get([...sources][0]),incoming=(b.edges||[]).filter(e=>e.to===source.id),owner=nodes.get(incoming[0]?.from);
    if(incoming.length!==1||owner?.type!=='object'||!['item','block','entity','world','player'].includes(owner.kind))return null;
    return {source,direct,kind:['world','player'].includes(owner.kind)?'global':b.form==='ground'?(owner.kind==='item'?'ground':null):owner.kind};
  }

function functionOutletError(b,n){
    const c=functionOutletContext(b,n);if(!c)return '时间触发卡需要唯一功能来源；不要混合对象入口与不同功能出口';
    const a=c.source.ability,events=a==='equipment'?['equip','unequip','equipment_tick','block_hit']:a==='potion'?[{drink:'potion_drink',splash:'potion_hit',lingering:'potion_pulse'}[c.source.params?.delivery||'splash']]:[a];
    if(c.direct&&a==='equipment'&&(n.events&&n.events.length!==1||!events.includes(n.event)))return '装备功能有多个事件出口，请先明确穿上、卸下、装备 tick 或格挡来源，再连接后续事件';
    if(a==='tick'&&n.event==='tick'&&!n.events&&n.mounts?.timer?.enabled&&n.mounts.timer.mode==='interval')return '功能子卡已经定义周期，不能用第二个周期覆盖来源时钟';
    return null;
  }

function functionEvent(n){return n?.ability==='world_event'?n.params?.worldEvent||'day':n?.ability==='potion'?{drink:'potion_drink',splash:'potion_hit',lingering:'potion_pulse'}[n.params?.delivery||'splash']:n?.ability;}

function potionFlow(b,n){return (n.events||[n.event]).some(e=>e?.startsWith('potion_'))||functionOutletContext(b,n)?.source.ability==='potion'||(sequencePlans(b).paths.get(n.id)||[]).some(s=>(s.events||[s.event]).some(e=>e?.startsWith('potion_')));}

function periodicCombinationContext(b,n){
    const kind=directPeriodicContext(b,n)||(functionOutletContext(b,n)?.kind==='item'?'item':null);
    if(['global','item','ground'].includes(kind))return kind;
    if(!['block','entity'].includes(kind))return null;
    const mode=n.eventMode||'any',players=n.players?.mode||'none',events=n.events||[];
    if(['none','range'].includes(players))return kind;
    if(mode==='any'||!events.some(e=>!['tick','enter_range','leave_range','change'].includes(e)))return null;
    if(players==='user'&&events.every(e=>(kind==='block'?['interact','break','tick','enter_range','leave_range','change']:['interact','hurt','die','tick','enter_range','leave_range','change']).includes(e)))return kind;
    return kind==='entity'&&players==='target'&&events.every(e=>['attack','tick','enter_range','leave_range','change'].includes(e))?kind:null;
  }

function combinationTickDue(n,now){if(typeof n._conditionalClockDue==='boolean')return n._conditionalClockDue;const ticks=n.ticks??20;return Number.isSafeInteger(ticks)&&ticks>0&&ticks<=2147483647&&Number.isSafeInteger(now)&&now>0&&now%ticks===0;}

function combinationTickSampled(b,n){const kind=periodicCombinationContext(b,n);return (['item','ground'].includes(kind)?b.itemPeriodicSimulationTick:['block','entity'].includes(kind)?b.objectPeriodicSimulationTick:b.periodicSimulationTick)===(b.timerElapsed??0);}

function periodicUsesRoles(b,trigger,roles){
    const nodes=new Map((b.nodes||[]).map(n=>[n.id,n])),branch=new Set([trigger.id]),prefix=[trigger.id],pending=[trigger.id];
    while(prefix.length){const id=prefix.pop();for(const e of b.edges||[])if(e.to===id&&!branch.has(e.from)){const n=nodes.get(e.from);if(n&&['check','range'].includes(n.type)){branch.add(e.from);prefix.push(e.from);}}}
    const downstream=new Set();while(pending.length){const id=pending.pop();if(downstream.has(id))continue;downstream.add(id);branch.add(id);for(const e of b.edges||[])if(e.from===id){const n=nodes.get(e.to);if(n&&!['object','function'].includes(n.type))pending.push(e.to);}}
    const uses=role=>roles.includes(role),targetRegion=r=>r&&(uses(r.subject)||r.shape==='sphere'&&uses(r.origin));
    return [...branch].some(id=>{const n=nodes.get(id);return n&&((n.conditions||[]).some(c=>uses(c.source)||c.right!=='number'&&uses(c.rightSource))||n.type==='effect'&&uses(n.target)||targetRegion(n.region)||n.mounts?.range?.enabled&&targetRegion(n.mounts.range.region));});
  }

function periodicCombinationError(b){
    const periodic=(b?.nodes||[]).filter(n=>n.type==='trigger'&&Array.isArray(n.events)&&n.events.includes('tick')&&!(n.events.length===1&&functionOutletContext(b,n)?.source.ability==='tick'));if(!periodic.length)return null;
    if(b.form==='ground'&&periodic.some(n=>n.events.some(e=>!['tick','enter_range','leave_range','change'].includes(e))))return '地面流程只收集自身／世界的自动事件，不能借用手持动作或玩家';
    if(periodic.some(n=>!periodicCombinationContext(b,n)))return '周期组合需要直接的对象 / 检查 / 范围路径，或唯一玩家 / 世界根主卡；任一周期须选择范围玩家或不选择玩家，累计组合可选择其实际参与玩家。功能出口或不匹配的玩家归属未执行';
    if(periodic.some(n=>periodicCombinationContext(b,n)==='item'&&n.events.some(e=>['day','join','leave_server','enter','leave','die','death_intercepted'].includes(e))))return '手持物品周期组合仅收集本物品动作和本地周期；每天、上线 / 离线、维度进出及生物死亡仍使用各自对象流程';
    if(periodic.some(n=>periodicCombinationContext(b,n)==='item'&&!potionFlow(b,n)&&periodicUsesRoles(b,n,['target'])))return '手持物品周期组合没有固定的瞬时命中目标（target）；前后检查、效果及范围不能读取或修改目标，也不能以目标为球心。请改用当前持有人 / 本物品 / 世界，或保留独立动作流程；草稿未改动';
    for(const n of periodic){const kind=periodicCombinationContext(b,n);if(!['block','entity'].includes(kind))continue;
      if(n.events.some(e=>!(kind==='block'?['interact','break','tick','enter_range','leave_range','change']:['interact','hurt','die','attack','tick','enter_range','leave_range','change']).includes(e)))return '方块／生物的周期组合只能加入此对象的真实动作、范围跨越、数值变化与周期到点';
      if(periodicUsesRoles(b,n,n.players&&n.players.mode!=='none'?['actor','observer']:['actor','observer','target']))return '方块／生物周期组合没有固定玩家发起者或观看者；请明确选择参与玩家或范围玩家后使用目标玩家，或仅使用本对象／世界';
    }
    if(globalCombination(b)&&b.scope==='all')return '全局事件组合必须按玩家分别累计（event）；纯世界时钟可选世界独立执行，不能把全部玩家合并为同一进度';
    for(const n of periodic)try{combinationConfig(n);}catch(error){return error.message;}
    if(!globalCombination(b)&&(b.nodes||[]).some(n=>n.type==='script')){const error=scriptFlowError(b);if(error)return error;}
    return null;
  }

function combinationStep(n,event,now,token,previous,inputKey=71){
    const c=combinationConfig(n);if(!c)throw Error('缺少事件组合');if(!Number.isSafeInteger(now)||now<0)throw Error('无效事件时间');
    if(c.mode==='staged')return stagedCombinationStep(n,c,event,now,token,previous,inputKey);
    const signature=JSON.stringify(c),empty=()=>({signature,mask:0,cursor:0,start:null,time:-1,token:null});
    let old=previous?.signature===signature?previous:empty();
    if(event==='tick'&&c.events.includes('tick')&&n._functionSource?.ability!=='tick'&&!combinationTickDue(n,now))return {fire:false,next:{...old}};
    if(now<old.time||old.cursor<0||old.cursor>=c.events.length||!Number.isSafeInteger(old.mask)||old.mask<0||old.mask>2**c.events.length-1||old.start!==null&&(old.start>now||c.window>0&&now-old.start>c.window)||old.readyAt!=null&&(!Number.isSafeInteger(old.readyAt)||old.readyAt<old.time))old=empty();
    if(old.readyAt!=null&&now<old.readyAt)return {fire:false,next:{...old}};
    if(!inputKeyMatches(n,event,inputKey)||token!=null&&token===old.token||!c.events.includes(event))return {fire:false,next:{...old}};
    let {mask,cursor,start}=old;if(start==null)start=now;let fire=false;
    if(c.mode==='any')fire=true;
    else if(c.mode==='all'){const bit=2**c.events.indexOf(event);if(Math.floor(mask/bit)%2===0)mask+=bit;fire=mask===2**c.events.length-1;}
    else {if(c.events[cursor]===event)cursor++;else {cursor=c.events[0]===event?1:0;start=cursor===0?null:now;}fire=cursor===c.events.length;}
    const next={signature,mask:fire?0:mask,cursor:fire?0:cursor,start:fire?null:start,time:now,token};
    if(!fire&&c.waits?.[cursor-1]!=null&&cursor>0){next.readyAt=now+c.waits[cursor-1];if(!Number.isSafeInteger(next.readyAt))throw Error('步骤等待时间超出安全范围');}
    return {fire,next};
  }

function normalizeStaged(c,now,previous){
    const signature=JSON.stringify(c),empty=()=>({signature,mask:0,cursor:0,start:null,time:-1,token:null});let old=previous?.signature===signature?previous:empty();
    if(now<old.time||!Number.isInteger(old.cursor)||old.cursor<0||old.cursor>=c.steps.length||old.start!==null&&(old.start<0||old.start>now)||old.readyAt!=null&&(!Number.isSafeInteger(old.readyAt)||old.readyAt<old.time))return empty();
    const input=c.steps[old.cursor],limit=input.mode==='all'?2**input.events.length-1:input.mode==='ordered'?input.events.length-1:0;
    if(!Number.isSafeInteger(old.mask)||old.mask<0||old.mask>limit)return empty();
    if(old.start!==null&&input.window>0&&now-old.start>input.window)return {...old,mask:0,start:null};return old;
  }

function sequenceInput(s){return {keyCode:s.keyCode,events:s.events,eventMode:s.mode,eventWindow:s.window,ticks:s.ticks,watchMode:s.watchMode??s.change?.mode,watches:s.watches??s.change?.watches,_functionSource:s.source,mounts:s.range?{range:s.range}:undefined};}

function stagedCandidate(c,event,state,inputs){const accepts=(s,i)=>s.events.includes(event)&&(!inputs||inputs.includes(i));return accepts(c.steps[state.cursor],state.cursor)?state.cursor:c.steps.findIndex(accepts);}

function stagedCombinationStep(n,c,event,now,token,previous,inputKey){
    let old=normalizeStaged(c,now,previous);if(token!=null&&token===old.token||old.readyAt!=null&&now<old.readyAt)return {fire:false,next:{...old}};
    const gate=stagedCandidate(c,event,old,c.steps.flatMap((s,i)=>(!n._sequenceInputs||n._sequenceInputs.includes(i))&&inputKeyMatches(s,event,inputKey)?[i]:[]));if(gate<0)return {fire:false,next:{...old}};
    if(gate!==old.cursor){if(gate!==0)return {fire:false,next:{...old,mask:0,cursor:0,start:null,time:now,token}};old={...old,mask:0,cursor:0,start:null,time:-1,token:null};}
    const input=c.steps[gate],ordered=input.mode==='ordered',child=sequenceInput(input);
    const result=combinationStep(child,event,now,token,{signature:JSON.stringify(combinationConfig(child)),mask:ordered?0:old.mask,cursor:ordered?old.mask:0,start:old.start,time:old.time,token:old.token},inputKey);
    if(result.fire){const fire=gate===c.steps.length-1,next={signature:old.signature,mask:0,cursor:fire?0:gate+1,start:null,time:now,token};if(!fire&&c.waits?.[gate]!=null){next.readyAt=now+c.waits[gate];if(!Number.isSafeInteger(next.readyAt))throw Error('步骤等待时间超出安全范围');}return {fire,next};}
    return {fire:false,next:{signature:old.signature,mask:ordered?result.next.cursor:result.next.mask,cursor:gate,start:result.next.start,time:result.next.time,token:result.next.token}};
  }

const combinationEvents=['key_press','key_release','jump','sneak_start','sneak_end','sprint_start','sprint_end','eat','attack','use','use_air','sneak_use','attack_air','sneak_attack_air','drop','pickup','hurt','equip','unequip','equipment_tick','block_hit','interact','place','break','day','join','leave_server','enter','leave','die','death_intercepted','tick','enter_range','leave_range','potion_drink','potion_hit','potion_pulse','change','world_load','weather_change'];
  return {validInputKey,inputKeyMatches,combinationConfig,globalCombination,directPeriodicContext,functionOutletContext,functionOutletError,functionEvent,potionFlow,periodicCombinationContext,combinationTickDue,combinationTickSampled,periodicUsesRoles,periodicCombinationError,combinationStep,normalizeStaged,sequenceInput,stagedCandidate,stagedCombinationStep,combinationEvents};
};
if(typeof module!=='undefined'&&module.exports)module.exports=RFGraphEvents;
