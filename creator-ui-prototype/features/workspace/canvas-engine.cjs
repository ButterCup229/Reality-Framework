const RFGraph=(()=>{
  const audioEffects=typeof RFAudioEffects!=='undefined'?RFAudioEffects:require('../media/audio-effects.cjs');
  const components=typeof RFBoardComponents!=='undefined'?RFBoardComponents:require('./board-components.cjs');
  const effectRecipients=typeof RFEffectRecipients!=='undefined'?RFEffectRecipients:require('../effects/effect-recipients.cjs');
  const nativeStatuses=typeof RFNativeStatuses!=='undefined'?RFNativeStatuses:require('../effects/native-statuses.cjs');
  const nativeAttributes=typeof RFNativeAttributes!=='undefined'?RFNativeAttributes:require('../effects/native-attributes.cjs');
  const voice=typeof RFVoice!=='undefined'?RFVoice:require('../media/voice-engine.cjs');
  const screen=typeof RFScreen!=='undefined'?RFScreen:require('../media/screen-engine.cjs');
  const entityAbilities=typeof RFEntityAbilities!=='undefined'?RFEntityAbilities:require('../content/entity-abilities.cjs');
  const random=typeof RFRandom!=='undefined'?RFRandom:require('../triggers/random-engine.cjs');
  const quota=typeof RFTriggerQuota!=='undefined'?RFTriggerQuota:require('../triggers/trigger-quota-engine.cjs');
  const behaviorActions=typeof RFBehaviorActions!=='undefined'?RFBehaviorActions:require('./behavior-actions.cjs');
  const {worldOutputs,worldOutput,worldAction,worldProgram,worldProposals,additive,worldChanges}=typeof RFGraphWorld!=='undefined'?RFGraphWorld:require('../world/world.cjs');
  const {regionError,inRegion,compare,check}=typeof RFGraphConditions!=='undefined'?RFGraphConditions:require('../conditions/conditions.cjs');

  const {validateStatusPresentation} = typeof RFStatusPresentation !== 'undefined'
    ? RFStatusPresentation : require('../effects/status-presentation.cjs');
  const {validPlayerId, playerMatches} = typeof RFPlayerIdentity !== 'undefined'
    ? RFPlayerIdentity : require('../player/player-identity.cjs');
  const types=['object','function','trigger','check','range','random','effect','script'];

// A mount expresses ownership only. Compile a private execution view; never migrate
  // a saved authoring graph into a different, automatically firing workflow.

// Direct clocks may be behind checks/ranges, but never inherit a function outlet's clock.
  
  // A trigger belongs to the nearest object along each incoming path, not the board's label.

// The compiler retains a function input as the first explicit step of a longer path.

const componentTypes={attitude:'string',timerMode:'string',timeUnit:'string',interval:'number',delay:'number',repeat:'number',dayTime:'number',windowStart:'number',windowEnd:'number',timeAction:'string',timeValue:'number',cycle:'boolean',weather:'string',weatherDuration:'number',ruleName:'string',ruleEnabled:'boolean',worldEvent:'string',dimension:'string',blocking:'boolean',hand:'string',reduction:'number',durabilityCost:'number',slot:'string',armor:'number',toughness:'number',knockbackResistance:'number',delivery:'string',radius:'number',duration:'number',pulseTicks:'number',food:'number',damage:'number',durability:'number',attackCost:'number',breakCost:'number',hardness:'number',unbreakable:'boolean',visible:'boolean',interactable:'boolean',passable:'boolean',drop:'string',health:'number',maxHealth:'number',attackDamage:'number',attackSpeed:'number',attackRange:'number',blockRange:'number',movementSpeed:'number',miningSpeed:'number',jumpStrength:'number',stepHeight:'number',gravity:'number',safeFallDistance:'number',fallDamageMultiplier:'number',sneakingSpeed:'number',oxygenBonus:'number',submergedMiningSpeed:'number',waterMovementEfficiency:'number',burningTime:'number',explosionKnockbackResistance:'number',container:'boolean'};
  Object.assign(componentTypes,{displayName:'string',description:'string',editable:'boolean',saturation:'number',useTicks:'number',alwaysEdible:'boolean',consumeItem:'boolean'});
  function componentError(n){if(n.type!=='function'||!n.params)return false;if(entityAbilities.error(n))return true;const p=n.params;if(Object.entries(p).some(([k,v])=>componentTypes[k]&&typeof v!==componentTypes[k]))return true;return n.ability==='attitude'&&!['default','hostile','ignore','neutral','friendly'].includes(p.attitude??'default')||n.ability==='eat'&&(p.food!==undefined&&!Number.isSafeInteger(p.food)||p.saturation!==undefined&&!Number.isFinite(p.saturation)||p.useTicks!==undefined&&(!Number.isSafeInteger(p.useTicks)||p.useTicks<1));}
  const inverse={'<':'>=','<=':'>','>':'<=','>=':'<','==':'!=','!=':'==',has:'missing',missing:'has'};

const {topology}=components;
  function edgeError(b,from,to,port='next'){
    const a=b.nodes.find(n=>n.id===from),z=b.nodes.find(n=>n.id===to);if(!a||!z)return '连接对象不存在';if(a===z)return '不能连接自己';if(a.type==='effect')return '效果卡是流程末端';
    if(z.type==='effect'&&z.effect==='peek'&&(a.type!=='object'||!['item','block'].includes(a.kind)||b.edges.some(e=>e.to===to)))return '每个窥视效果接一个物品或方块对象';
    if((z.type==='function'&&['npc_dialog','npc_trade'].includes(z.ability)&&(a.type!=='object'||a.kind!=='entity'))||a.type==='function'&&['npc_dialog','npc_trade'].includes(a.ability))return 'NPC 互动直接挂在生物对象上';
    const entityEdgeError=entityAbilities.edgeError(a,z);if(entityEdgeError)return entityEdgeError;
    // Checks may gate object states and their own event triggers.
    if(a.type==='function'&&['stack','appearance','model','texture','name','book'].includes(a.ability))return '文字子卡随对象生效，没有事件出口';if(z.type==='function'&&['stack','appearance','model','texture','name','book'].includes(z.ability)&&(a.type!=='object'||!(['book','stack'].includes(z.ability)?['item']:z.ability==='name'?['item','entity']:['item','block','entity']).includes(a.kind)))return '这张文字子卡不适用于该对象';if(a.type==='function'&&a.ability==='attitude')return '态度随对象生效，没有事件出口';
    if(z.type==='function'&&z.ability==='attitude'&&(a.type!=='object'||a.kind!=='entity'))return '态度只能挂载到生物对象';
    if(a.type==='function'&&a.ability==='peek')return '窥视只改变观看画面，没有事件出口';
    if(worldOutput(a))return '世界设置是末端输出，请把触发线接入它；多个输出使用并联';
    if(a.type==='random'?!a.results?.some(r=>'result:'+r.id===port):(['check','range'].includes(a.type)&&!['yes','no'].includes(port)||!['check','range'].includes(a.type)&&port!=='next'&&!(a.type==='function'&&a.ability==='equipment'&&port==='block')))return '出口不适用于这张卡';
    if(b.edges.some(e=>e.from===from&&e.to===to&&e.port===port))return '这条连接已经存在';
    if(topology({...b,edges:[...b.edges,{from,to,port}]}).cycle)return '不能形成循环连线';return null;
  }
  // Publishing boundaries are diagnostics, not a reason to discard an unfinished draft.
  function sequencePlans(b){
    const nodes=new Map((b?.nodes||[]).map(n=>[n.id,n])),incoming=new Map(),outgoing=new Map(),memo=new Map(),errors=[];
    for(const e of b?.edges||[]){if(!incoming.has(e.to))incoming.set(e.to,[]);incoming.get(e.to).push(e.from);if(!outgoing.has(e.from))outgoing.set(e.from,[]);outgoing.get(e.from).push(e.to);}
    const before=n=>{const found=new Set(),seen=new Set(),pending=[...(incoming.get(n.id)||[])];while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);const p=nodes.get(id);if(!p)continue;if(['check','range'].includes(p.type))pending.push(...(incoming.get(id)||[]));else found.add(id);}return [...found].map(id=>nodes.get(id));};
    const sources=new Map();
    const chain=(n,seen=new Set())=>{if(memo.has(n.id))return memo.get(n.id);if(seen.has(n.id))throw Error('连续触发存在循环');seen.add(n.id);const parents=before(n),previous=parents.filter(p=>p.type==='trigger'),functions=parents.filter(p=>p.type==='function');let result=[n];
      if(previous.length){if(previous.length!==1||parents.length!==1)throw Error('同一触发卡合并了不同先后流程，请分别使用触发卡后共享效果');result=[...chain(previous[0],seen),n];if(sources.has(previous[0].id))sources.set(n.id,sources.get(previous[0].id));}
      else if(functions.length){if(functions.length!==1||parents.length!==1)throw Error('触发卡不能混合对象入口与不同功能出口');const fn=functions[0];sources.set(n.id,fn);
        if(fn.ability==='equipment'){if(n.events&&n.events.length!==1||!['equip','unequip','equipment_tick','block_hit'].includes(n.event))throw Error('装备功能需要先明确其实际事件出口');}
        else if(functionEvent(fn)!==n.event||n.events&&n.events.length!==1){const first={id:fn.id,type:'trigger',event:functionEvent(fn),_capability:true};memo.set(fn.id,[first]);result=[first,n];}
      }memo.set(n.id,result);return result;};
    const involved=new Set(),plans=[];
    for(const n of nodes.values())if(n.type==='trigger')try{const path=chain(n);if(path.length>1){path.forEach(x=>involved.add(x.id));plans.push(path);}}catch(error){errors.push({a:n.id,b:n.id,message:error.message});}
    for(const path of plans){let error=null;const first=path[0],source=sources.get(path.at(-1).id);
      if(path.length>32)error='连续触发最多 32 步，请拆分流程';
      if(globalCombination(b)&&b.scope&&b.scope==='all')error='连续全局流程按每名玩家分别累计，请选择事件玩家执行；纯世界时钟可选择世界独立执行';
      for(let i=0;i<path.length;i++){const n=path[i],m=n.mounts,t=m?.timer;
        if(n.events)try{combinationConfig(n);}catch(invalid){error=invalid.message;}
        if((n.events||[n.event]).includes('sustain'))error='持续检查用于续加状态，不是可累计的连续事件';
        if(m?.budget?.enabled&&(n.events||[n.event]).some(e=>['tick','enter_range','leave_range','change'].includes(e)))error='储量挂在实际动作步骤上，同一张卡不能再添加自动周期、数值变化或范围跨越';
        if(source&&['block','entity'].includes(nodes.get(source.parentId)?.kind)){if(n.players)error='功能出口的玩家选择从功能子卡继承，请移除下游重复人选';}
        else if(!source&&JSON.stringify(n.players)!==JSON.stringify(first.players))error='连续触发的玩家选择须一致，不能合并不同接收者的步骤';
        if((n.events||[n.event]).some(e=>['enter_range','leave_range'].includes(e))&&!m?.range?.enabled)error='每张连续范围触发卡都需要启用自己的范围';
      }
      if(error)errors.push({a:first.id,b:path.at(-1).id,message:error});
    }
    return {paths:memo,involved,errors,nodes,incoming,outgoing,sources};
  }
  // Empty trigger parents remain in the authored draft, but never become a
  // pass-through edge. Shared downstream outputs survive their other inputs.
  function executable(b,materializeRandom=true){
    if(b.nodes?.some(n=>n.type==='effect'&&n.effect==='peek')){
      const mounts=new Map();
      for(const n of b.nodes.filter(n=>n.type==='effect'&&n.effect==='peek')){
        const input=b.edges.filter(e=>e.to===n.id);
        if(input.length===1&&input[0].port==='next'&&b.nodes.some(x=>x.id===input[0].from&&x.type==='object'&&['item','block'].includes(x.kind)))mounts.set(n.id,input[0].from);
      }
      b={...b,nodes:b.nodes.map(n=>mounts.has(n.id)?{...n,type:'function',ability:'peek',parentId:mounts.get(n.id),enabled:true}:n),edges:b.edges.map(e=>mounts.has(e.to)?{...e,mount:true}:e)};
    }
    b=quota.materialize(b);
    const finish=b=>materializeRandom?random.materialize(screen.materialize(b)):screen.materialize(b);
    const empty=new Set((b?.nodes||[]).filter(n=>(n.type==='trigger'&&n.event===''&&n.events===undefined||n.type==='effect'&&n.emptyEffect===true||n.type==='random'&&!n.results?.length)).map(n=>n.id));if(!empty.size)return finish(b);
    const outputs=new Map(),inputs=new Set();for(const e of b.edges||[]){if(!outputs.has(e.from))outputs.set(e.from,[]);outputs.get(e.from).push(e.to);inputs.add(e.to);}
    const visit=(starts,stop=new Set())=>{const seen=new Set(),pending=[...starts];while(pending.length){const id=pending.pop();if(stop.has(id)||seen.has(id))continue;seen.add(id);pending.push(...(outputs.get(id)||[]));}return seen;};
    const affected=visit(empty),live=visit(b.nodes.filter(n=>!inputs.has(n.id)).map(n=>n.id),empty),removed=new Set([...affected].filter(id=>!live.has(id)));
    for(let changed=true;changed;){changed=false;for(const n of b.nodes){const next=outputs.get(n.id)||[];if(['check','range','trigger'].includes(n.type)&&!removed.has(n.id)&&next.length&&next.every(id=>removed.has(id))){removed.add(n.id);changed=true;}}}
    return finish({...b,nodes:b.nodes.filter(n=>!removed.has(n.id)),edges:b.edges.filter(e=>!removed.has(e.from)&&!removed.has(e.to))});
  }
  function randomFlowIssue(b){return b.nodes.some(n=>n.type==='random')?random.issue(executable(b,false)):null;}
  function triggerOwnerKind(b,source){
    const nodes=new Map(b.nodes.map(n=>[n.id,n])),pending=[source.id],seen=new Set(),kinds=new Set();
    while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);
      for(const edge of b.edges.filter(e=>e.to===id)){const n=nodes.get(edge.from);if(n?.type==='object')kinds.add(n.kind);else if(n&&['check','range','trigger','function'].includes(n.type))pending.push(n.id);}}
    return kinds.size===1?[...kinds][0]:null;
  }
  function triggerChainIssues(b){
    const randomIssue=randomFlowIssue(b);if(randomIssue)return [{kind:'error',code:'random-flow',message:randomIssue}];
    b=executable(b);
    const missing=playerTriggerPathIssue(b);if(missing)return [missing];
    if(playerInventoryApplies(b)){const issue=playerInventoryIssue(b);return issue?[{...issue,code:'player-inventory'}]:[];}if(playerBehaviorApplies(b)){const issue=playerBehaviorIssue(b);return issue?[{...issue,code:'player-behavior'}]:[];}
    try{b=worldProgram(b);}catch(error){return [{kind:'error',message:error.message}];}
    const nodes=new Map((b?.nodes||[]).map(n=>[n.id,n])),outputs=new Map(),issues=[];
    for(const e of b?.edges||[]){if(!outputs.has(e.from))outputs.set(e.from,[]);outputs.get(e.from).push(e.to);}
    for(const source of nodes.values())if(['trigger','function'].includes(source.type)){
      const seen=new Set([source.id]),pending=[...(outputs.get(source.id)||[])];
      while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);const node=nodes.get(id);if(!node)continue;
        if(node.type==='trigger'){
          if(source.type==='trigger')continue;
          else if(node.mounts?.window?.enabled||node.mounts?.timer?.enabled){const message=functionOutletError(b,node);if(message)issues.push({kind:'error',code:'function-trigger-time',a:source.id,b:node.id,message});}
          continue;
        }
        if(source.type==='trigger'&&node.type==='object'&&['item','player'].includes(node.kind)&&triggerOwnerKind(b,source)===node.kind)continue;
        if(source.type==='trigger'&&['object','function'].includes(node.type)){issues.push({kind:'error',code:'trigger-chain',a:source.id,b:node.id,message:'事件后可连接同一物品的后续对象卡；不能跨对象类型或接入其他对象的功能'});continue;}
        if(source.type==='function'&&!['check','range'].includes(node.type))continue;
        if(node.type!=='effect')pending.push(...(outputs.get(id)||[]));
      }
    }
    return [...issues,...sequencePlans(b).errors.map(e=>({kind:'error',code:'trigger-chain',...e}))];
  }
  function scriptFlowError(b){
    const nodes=b?.nodes||[],scripts=nodes.filter(n=>n.type==='script');
    if(nodes.some(n=>n.type!=='trigger'&&n.mounts&&Object.keys(n.mounts).length))return '定时／范围／储量挂载必须放在触发卡上；请在功能出口后连接对应触发卡，不会忽略挂载后直接发布。';
    if(scripts.some(n=>(b.edges||[]).some(e=>e.from===n.id)))return '代码卡是末端输出，后续连接尚未接通；已暂停此画板，草稿和连线仍可保存。请将其他效果作为同级分支连接。';
    if(scripts.length&&globalCombination(b)){
      const triggers=nodes.filter(n=>n.type==='trigger'),clock=triggers.length===1&&!triggers[0].events&&['tick','day'].includes(triggers[0].event)?triggers[0]:null;
      const events=triggers.flatMap(n=>n.events||[n.event]),automatic=new Set(['tick','day','change','sustain','world_load','weather_change']);
      const playerRange=nodes.some(n=>n.type==='range'||n.mounts?.range?.enabled);
      if(scripts.some(n=>Object.keys(n.permissions||{}).some(role=>!['actor','world'].includes(role))))return '全局代码只使用实际事件玩家与世界，不能借命中目标、观看者或本物品。';
    if(b.scope==='world'&&(events.some(e=>!automatic.has(e))||scripts.some(n=>Object.hasOwn(n.permissions||{},'actor'))||playerRange||nodes.some(n=>n.type==='effect'&&n.target!=='world'||!n._randomInternal&&(n.conditions||[]).some(c=>c.source!=='world'||c.right!=='number'&&c.rightSource!=='world'))))return '世界独立代码没有玩家；请清除玩家权限、位置和玩家输出，或改选事件玩家／全体在线玩家。';
      if(b.scope==='all'&&(triggers.length>1||triggers.some(n=>n.events?.length>1)||events.some(e=>!automatic.has(e)&&!['enter_range','leave_range'].includes(e))))return '动作及多事件进度按每名玩家分别保存，请选择事件玩家执行。';
      if(clock){
        if(!['all','world'].includes(b.scope||'all')&&!clock.mounts?.timer?.enabled)return '代码定时需要一张独立触发卡并选择全体在线玩家或世界独立执行；组合及延迟由各玩家分别执行。';
        const timer=clock.mounts?.timer,range=clock.mounts?.range;
        if(timer?.enabled&&!['window','interval','delay'].includes(timer.mode)||range?.enabled&&range.mode!=='inside'||clock.mounts?.budget?.enabled)return '自动代码定时可挂时段、范围内与完成后延迟；动作储量需要真实动作入口。';
      }
    }
    if(scripts.length&&!globalCombination(b)){
      const map=new Map(nodes.map(n=>[n.id,n]));
      for(const code of scripts){
        if(b.form==='ground'&&Object.keys(code.permissions||{}).some(role=>!['world','self'].includes(role)))return '地面代码没有实际持有人，只能使用世界与本物品；不借原丢出者、附近玩家或观看者。';
        if(Object.keys(code.permissions||{}).some(role=>!['actor','target','world','self'].includes(role)))return '物品代码不借用观看者；命中目标只来自实际事件。';
        const pending=[code.id],seen=new Set(),sources=[],kinds=new Set();
        while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);
          for(const edge of b.edges||[])if(edge.to===id){const n=map.get(edge.from);if(!n)continue;if(n.type==='object'){kinds.add(n.kind);}else{if(['trigger','function'].includes(n.type))sources.push(n.type==='function'&&n.ability==='equipment'?{...n,_scriptEvent:{equip:'equip',unequip:'unequip',tick:'equipment_tick',block:'block_hit'}[edge.port]||(map.get(id)?.type==='trigger'?map.get(id).event:'equipment')}:n);pending.push(n.id);}}
        }
        const events=sources.flatMap(n=>n.type==='function'?[n._scriptEvent||functionEvent(n)]:n.events||[n.event]);
        if(kinds.size!==1)return '代码卡必须属于同一种实际对象，不把物品、方块或生物的自身分区混用。';
        const kind=[...kinds][0];
        if(['block','entity'].includes(kind)){
          const allowed=kind==='block'?['interact','break','tick','change','sustain','enter_range','leave_range']:['interact','attack','hurt','die','tick','change','sustain','enter_range','leave_range'];
          if(!sources.length||events.some(e=>!allowed.includes(e)))return '此对象不支持所选实际事件，代码未发布。';
          if(Object.hasOwn(code.permissions||{},'actor')&&events.some(e=>!(kind==='block'?['interact','break']:['interact','hurt','die']).includes(e)))return '自动事件或生物主动攻击没有玩家发起者；请使用明确选择的目标玩家。';
          if(Object.hasOwn(code.permissions||{},'target')){
            const origin=sources.find(n=>n.type==='function')||sources.at(-1),mode=origin?.players?.mode||(['interact','break','hurt','die'].includes(events[0])?'user':kind==='entity'&&events[0]==='attack'?'target':'none');
            if(mode==='none')return '目标代码需要在事件入口明确选择使用者、命中玩家或范围内玩家，不借附近人。';
          }
          continue;
        }
        if(b.form==='ground'&&(sources.some(n=>n.type==='function')||events.some(e=>!['tick','change','sustain','enter_range','leave_range'].includes(e))))return '地面代码只由自动事件驱动；手持动作请在手持流程配置。';
        if(kind!=='item'||!sources.length||events.some(e=>!['use_air','sneak_use','attack_air','sneak_attack_air','use','eat','potion_drink','potion_hit','potion_pulse','attack','hurt','interact','pickup','equip','unequip','equipment_tick','block_hit','drop','place','break','tick','change','sustain','enter_range','leave_range'].includes(e)))return '此物品代码入口仍未接通，草稿保留，未发布。';
        if(Object.hasOwn(code.permissions||{},'target')){
          if(!events.some(e=>['potion_drink','potion_hit','potion_pulse'].includes(e))&&events.some(e=>!['attack','hurt','interact'].includes(e)))return '命中目标代码只用于即时攻击／受伤／生物互动及实际药剂命中后的流程，不借用附近玩家。';
          const paths=sequencePlans(b).paths;
          if(!events.some(e=>['potion_drink','potion_hit','potion_pulse'].includes(e))&&sources.some(n=>n.mounts?.timer?.enabled&&n.mounts.timer.mode==='delay'||n.events?.length>1&&n.eventMode!=='any'||(paths.get(n.id)||[]).length>1))return '非药剂命中目标的延迟／累计／连续代码仍未接通，保留原流程。';
        }
      }
    }
    return null;
  }
  function resolveOutputProposals(proposals,read){
    try{proposals=proposals.flatMap(p=>effectRecipients.expand(p,read));}catch(error){return {chosen:[],blocked:[{key:error.message}]};}
    const groups=new Map();for(const p of proposals.flatMap(worldProposals)){const k=(read.resolveTarget?read.resolveTarget(p.node.target):p.node.target)+channel(p.node).slice(p.node.target.length);if(!groups.has(k))groups.set(k,[]);groups.get(k).push(p);}
    const chosen=[],blocked=[];for(const [key,g] of groups){g.sort((a,b)=>b.priority-a.priority);if(g.every(p=>additive(p.node))||nativeAttributes.additiveGroup(g.map(p=>p.node))){chosen.push(...g);continue;}const top=g.filter(p=>p.priority===g[0].priority);if(top.some(p=>!same(p.node,top[0].node)&&!sameDisplayResult(p.node,top[0].node))){blocked.push({key,nodes:top.map(p=>p.node.id)});continue;}if(top[0].node.effect==='status'&&top[0].node.enabled)chosen.push(...top.sort((a,b)=>a.node.value-b.node.value||(b.node.duration??200)-(a.node.duration??200)));else chosen.push(top[0]);}
    return {chosen,blocked};
  }
  // Finish the already-accepted graph. Never replay triggers or spend credit a second
  // time merely to merge async code; losing static proposals still participate in priority.
  function resolveScripts(result,actions,read){
    if(result.error)return result;
    const proposals=[...(result.rawProposals||[])];
    for(const call of result.scriptCalls||[]){
      if(!actions.has(call.node.id))throw Error(call.node.name+'：代码提案尚未齐全，本次不提交');
      const outputs=actions.get(call.node.id)||[];
      if(call.sustained&&outputs.some(n=>!['status','buff'].includes(n.effect)||!n.enabled))throw Error(call.node.name+'：持续代码只能续加状态，普通加减或清除请使用动作／周期');
      for(const node of outputs)proposals.push({node,priority:call.priority});
    }
    const resolved=resolveOutputProposals(proposals,read);
    return {...result,chosen:resolved.chosen,blocked:[...(result.blocked||[]).filter(b=>b.key?.startsWith('object:')),...resolved.blocked]};
  }

// Authoring can be incomplete: preserve drafts/copy-paste, block execution instead of loading.
  
  function budgetReferences(b,boards=[]){
    const source=b?.form==='ground'&&b.ownerId?boards.find(x=>x.id!==b.id&&x.ownerId===b.ownerId&&x.form==='held'):null;
    return (source?.nodes||[]).map(n=>n.mounts?.budget).filter(v=>v?.enabled).map(v=>({id:'timer:'+v.id,name:v.name,domain:v.value.scope==='player'?'player':'item'}));
  }
  // Only the authoring path accepts explicitly unfinished coordinates. The cloned
  // validation input is never saved or evaluated; actual draft data stays blank.
  function validateDraft(b,defs,boards=[]){
    const candidate=JSON.parse(JSON.stringify(b));
    for(const n of candidate.nodes||[])for(const r of [n.region,n.mounts?.range?.region,n.players?.region])if(r?.incomplete===true){
      delete r.incomplete;
      // Placeholder exists only in this discarded validation copy. Saved/executable data stays blank.
      if(r.dimension==='')r.dimension='reality:unconfigured';
      for(const box of [r,...(Array.isArray(r.boxes)?r.boxes:[])])if(box&&typeof box==='object')for(const key of ['minX','minY','minZ','maxX','maxY','maxZ'])if(box[key]==null)box[key]=0;
      for(const key of ['centerX','centerY','centerZ','radius'])if(r[key]==null)r[key]=0;
    }
    // Authors can save a half-filled target picker. Publication still validates the original selection.
    for(const n of candidate.nodes||[])if(n.type==='effect'&&n.effect==='hide'){
      if((n.hideTargetMode==='player'&&!n.hidePlayer)||(n.hideTargetMode==='value'&&!n.hideVariable))n.hideTargetMode='target';
    }
    return validate(candidate,defs,boards);
  }
  function validate(b,defs,boards=[]){
    (typeof RFItemArea!=='undefined'?RFItemArea:require('../triggers/item-area.cjs')).validateBoard(b);
    for(const n of b.nodes||[])if(n.type==='effect'&&n.effect==='hide'){
      const duration=n.hideMode||'condition',group=n.hideViewerCheck;
      if(!['condition','timed','permanent'].includes(duration)||duration==='timed'&&(!Number.isSafeInteger(n.displayTicks??200)||(n.displayTicks??200)<=0))throw Error('触发后计时需要正整数 tick');
      if(group){
        const viewerRef=id=>defs.some(d=>d.id===id&&d.domain==='player');
        if(!['all','any'].includes(group.mode)||!Array.isArray(group.conditions)||group.conditions.length>32||group.conditions.some(c=>
          !c||c.source!=='observer'||!viewerRef(c.ref)||!['has','missing','<','<=','>','>=','==','!='].includes(c.op)||
          !['has','missing'].includes(c.op)&&(c.right==='number'?!Number.isFinite(c.value):c.rightSource!=='observer'||!viewerRef(c.right))))throw Error('可见者条件须使用观看者的玩家数值');
      }
      const mode=n.hideTargetMode||'target';
      if(!['target','player','value'].includes(mode)||mode==='player'&&(!n.hidePlayer||!validPlayerId(n.hidePlayer))||mode==='value'&&!defs.some(v=>v.id===n.hideVariable&&v.domain==='player'))throw Error('请在实体隐藏效果中选择有效的目标玩家或玩家数值');
    }
    for(const n of b.nodes||[])if(n.playerId!==undefined&&(!validPlayerId(n.playerId)||n.playerId&&n.kind!=='player'&&n.type!=='check'))throw Error('玩家 ID 请填写用户名或完整 UUID，只能用于玩家对象卡或检查卡');
    for(const n of b.nodes||[])if(n.type==='check'&&n.playerId&&!['actor','target','observer'].includes(n.playerIdSource||'actor'))throw Error('请选择检查卡锁定的玩家角色');
    if(b.scope==='world'&&b.nodes?.some(n=>n.playerId&&(n.kind==='player'||n.type==='check')))throw Error('指定玩家的规则不能使用世界独立执行范围');
    for(const n of b?.nodes||[])if(n.effect==='behavior'){const error=behaviorTargetsError(n,defs);if(error)throw Error(error);}
    for(const n of b?.nodes||[])if(n.type==='trigger')combinationConfig(n);
    if(!b||typeof b.id!=='string'||typeof b.name!=='string'||!Array.isArray(b.nodes)||!Array.isArray(b.edges)||!b.camera||!['x','y','zoom'].every(k=>Number.isFinite(b.camera[k]))||b.camera.zoom<.2||b.camera.zoom>2)throw Error('无效画板');
    (typeof RFEffectGroups!=='undefined'?RFEffectGroups:require('../effects/effect-groups.cjs')).validate(b);
    const sharedAbilityError=entityAbilities.boardError(b);if(sharedAbilityError)throw Error(sharedAbilityError);
    for(const n of b.nodes)if(n.type==='random')random.validate(n);
    const ids=new Set(),varmap=new Map([...defs,...budgetReferences(b,boards)].map(v=>[v.id,v]));
    for(const n of b.nodes){const budget=n.mounts?.budget;if(!budget)continue;(typeof RFTimeBudget!=='undefined'?RFTimeBudget:require('../triggers/time-budget-engine.cjs')).binding(budget);if(varmap.has(budget.id)||varmap.has('timer:'+budget.id))throw Error('计时储量身份重复或与数据库冲突');if(budget.enabled)varmap.set('timer:'+budget.id,{domain:budget.value.scope==='player'?'player':'block'});}
    const ref=(id,source)=>{const v=varmap.get(id);return !!v&&(source==='world'?v.domain==='world':source==='self'?['item','block','entity'].includes(v.domain):source==='target'?['player','entity'].includes(v.domain):['actor','observer'].includes(source)&&v.domain==='player');};
    for(const n of b.nodes){if(!n||!types.includes(n.type)||typeof n.id!=='string'||ids.has(n.id)||typeof n.name!=='string'||!Number.isFinite(n.x)||!Number.isFinite(n.y))throw Error('无效卡片');ids.add(n.id);if(n.type==='effect'&&(n.emptyEffect===true||n._quotaInternal===true))continue;if(n.type==='trigger'&&n.mounts)(typeof RFTriggerMounts!=='undefined'?RFTriggerMounts:require('../triggers/trigger-mount-engine.cjs')).validate(n.mounts);if(n.type==='range'&&(regionError(n.region)||!Number.isSafeInteger(n.priority)))throw Error(regionError(n.region)||'无效范围优先级');
      if((n.type==='trigger'||n.type==='function')&&n.players!==undefined){const p=n.players;if(!p||!['user','target','range','none'].includes(p.mode)||Object.keys(p).some(k=>!['mode','region'].includes(k))||(p.mode==='range'?regionError(p.region)||p.region.subject!=='target'||p.region.shape==='sphere'&&!['self','fixed'].includes(p.region.origin):p.region!=null))throw Error('无效对象事件玩家选择');}
      if(n.type==='object'&&!['player','item','block','entity','world'].includes(n.kind))throw Error('对象类型错误');
      if(n.type==='effect'&&nativeAttributes.isNative(n))nativeAttributes.validate(n,b);
      if(n.type==='effect'&&n.effect==='voice')voice.validate(n);
      if(n.type==='effect'&&n.effect==='scene_entry'){if(!['actor','target'].includes(n.target)||!['replace','stop'].includes(n.sceneMode??'replace')||(n.sceneMode??'replace')==='replace'&&!/^(shot|clip)\/[a-zA-Z0-9_-]{1,96}$/.test(n.sceneAnimation||''))throw Error('场景演出需要目标玩家及有效的 shot/名称 或 clip/名称');}
      if(n.type==='effect'&&n.effect==='animation'){for(const [key,fallback,positive] of [['animationWidth',512,true],['animationHeight',512,true],['animationX',0,false],['animationY',0,false]]){const value=n[key]??fallback;if(!Number.isFinite(value)||Math.abs(value)>1000000||positive&&value<=0)throw Error('动画尺寸或偏移无效');}if(!['top_left','top','top_right','left','center','right','bottom_left','bottom','bottom_right'].includes(n.animationAnchor??'center'))throw Error('动画屏幕锚点无效');}
      if(n.type==='effect'&&['audio','bgm','video','game_sound'].includes(n.effect))audioEffects.validateNode(n);
      if(n.type==='effect'&&n.effect==='screen')screen.validate(n,ref);
      if(n.type==='effect'&&n.effect==='scene_entry'){if(!['actor','target'].includes(n.target)||!['replace','stop'].includes(n.sceneMode??'replace')||(n.sceneMode??'replace')==='replace'&&!/^(shot|clip)\/[a-zA-Z0-9_-]{1,96}$/.test(n.sceneAnimation||''))throw Error('场景演出需要目标玩家及有效的 shot/名称 或 clip/名称');}
      if(n.type==='effect'&&n.effect==='animation'){for(const [key,fallback,positive] of [['animationWidth',512,true],['animationHeight',512,true],['animationX',0,false],['animationY',0,false]]){const value=n[key]??fallback;if(!Number.isFinite(value)||Math.abs(value)>1000000||positive&&value<=0)throw Error('动画尺寸或偏移无效');}if(!['top_left','top','top_right','left','center','right','bottom_left','bottom','bottom_right'].includes(n.animationAnchor??'center'))throw Error('动画屏幕锚点无效');}
      if(n.type==='effect'&&['audio','video','animation','image','bgm','media_control'].includes(n.effect)){const mode=n.mediaMode||(n.effect==='media_control'?'stop':'replace');if(!['actor','target'].includes(n.target)||!['overlay','replace','queue','stop','pause','resume'].includes(mode)||n.effect==='media_control'&&!['stop','pause','resume'].includes(mode)||!/^[A-Za-z0-9_.-]{1,64}$/.test(n.mediaChannel||(n.effect==='bgm'?'bgm':'main')))throw Error('媒体作用玩家、方式或通道无效');for(const [k,v,min,max] of [['mediaDuration',5,.001,86400],['mediaVolume',1,0,1],['mediaOpacity',1,0,1],['mediaX',0,0,100],['mediaY',0,0,100],['mediaWidth',100,.01,100],['mediaHeight',100,.01,100],['mediaFadeIn',0,0,60],['mediaFadeOut',0,0,60]])if(!Number.isFinite(n[k]??v)||(n[k]??v)<min||(n[k]??v)>max)throw Error('媒体参数超出范围：'+k);if(!['','card'].includes(n.mediaGroup??'')||!['restart','ignore','queue'].includes(n.mediaRepeat??'restart'))throw Error('媒体同步方式或重复策略无效');if(n.mediaHash&&(!/^[a-f0-9]{64}$/.test(n.mediaHash)||n.mediaResource!=='reality:media/'+n.mediaHash+'.rfm'))throw Error('媒体引用无效');}
      if(n.type==='effect'&&n.effect==='inventory'){const error=inventoryStructureError(n);if(error)throw Error(error);}
      if(n.type==='effect'&&['status','buff'].includes(n.effect)&&n.duration!==undefined&&!Number.isSafeInteger(n.duration))throw Error('状态持续 tick 必须为可精确表示的整数');
      if(n.type==='effect'&&['status','buff','behavior'].includes(n.effect))validateStatusPresentation(n.presentation);
      if(n.type==='effect'&&n.effect==='status'&&n.enabled!==false&&nativeStatuses.instantaneous(n.text)&&(n.duration??200)!==1)throw Error('瞬时药水效果的持续时间须为 1 tick');
      if(n.type==='effect'&&n.effect==='status'&&(!Number.isInteger(n.value)||n.value<1||n.value>256||(n.duration??200)>2147483647))throw Error('药水状态等级 1–256，持续 tick 不超过原生整数格式');
      if(n.type==='object'&&n.props?.visualScale!==undefined&&(!Number.isFinite(n.props.visualScale)||n.props.visualScale<=0))throw Error('外观倍数必须为正有限数字');
      if(n.type==='object'&&n.sharedBody!==undefined){const p=n.sharedBody;if(!p||!['inherit','custom'].includes(p.mode)||!['width','height'].every(k=>Number.isFinite(p[k])&&p[k]>0))throw Error('共享碰撞尺寸无效');}
      if(n.type==='object'&&n.kind==='entity'&&n.props){const p=n.props;for(const [key,allowed] of Object.entries({entityAge:['adult','baby'],entityBiome:['plains','desert','jungle','savanna','snow','swamp','taiga'],entityProfession:['none','farmer','librarian','armorer','butcher','cartographer','cleric','fisherman','fletcher','leatherworker','mason','shepherd','toolsmith','weaponsmith','nitwit'],entityProfessionLevel:['stone','iron','gold','emerald','diamond']}))if(p[key]!==undefined&&!allowed.includes(p[key]))throw Error('无效生物外观选项');for(const slot of ['head','chest','legs','feet'])if(p['entityGear_'+slot]!==undefined&&!['none','leather','chainmail','iron','gold','diamond','netherite'].includes(p['entityGear_'+slot]))throw Error('无效装备外观');for(const slot of ['mainhand','offhand'])if(p['entityGear_'+slot]!==undefined&&p['entityGear_'+slot]!=='none'&&!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(p['entityGear_'+slot]))throw Error('无效手持物品 ID');}
      if(n.type==='object'||n.type==='effect'&&n.effect==='appearance'){
        const skin=n.type==='object'?n.props||{}:n;
        if(skin.skinSource!==undefined&&!['original','online_random','fixed_player','custom','ysm'].includes(skin.skinSource)||skin.skinFallback!==undefined&&!['keep','original'].includes(skin.skinFallback)||['skinExcludeSelf','skinAvoidRepeat'].some(k=>skin[k]!==undefined&&typeof skin[k]!=='boolean'))throw Error('无效玩家皮肤选项');
        if(['online_random','fixed_player','custom','ysm'].includes(skin.skinSource)&&(n.type==='object'?n.kind!=='player':!['actor','observer','target'].includes(n.target)))throw Error('玩家皮肤只能作用于玩家');
        if(skin.skinSource==='fixed_player'&&(!skin.skinPlayer||!validPlayerId(skin.skinPlayer)||skin.textureAsset||skin.skinModel||skin.ysmModel||skin.ysmTexture))throw Error('指定玩家皮肤需要有效用户名或 UUID，不能混用其它皮肤来源');
        if(skin.skinSource==='ysm'&&playerSkinPropsError(Object.fromEntries(['skinSource','ysmModel','ysmTexture','skinModel','textureAsset','modelAsset'].filter(k=>skin[k]!==undefined).map(k=>[k,skin[k]]))))throw Error('YSM 需要有效模型 ID／贴图名称，不能混用普通皮肤素材');
        if(skin.skinModel!==undefined&&!['wide','slim'].includes(skin.skinModel))throw Error('皮肤臂型只能为宽臂或细臂');
      }
      if(n.type==='trigger'&&n.ticks!==undefined&&(!Number.isSafeInteger(n.ticks)||n.ticks<1))throw Error('无效 tick 间隔');if(n.type==='trigger'&&!['key_press','key_release','jump','sneak_start','sneak_end','sprint_start','sprint_end','','change','sustain','use','eat','place','break','tick','day','enter','leave','enter_range','leave_range','interact','pickup','hurt','die','death_intercepted','join','leave_server','drop','use_air','sneak_use','attack_air','sneak_attack_air','attack','equip','unequip','equipment_tick','potion_drink','potion_hit','potion_pulse','block_hit','world_apply','world_load','weather_change'].includes(n.event))throw Error('触发类型错误');
      if(n.type==='function'&&n.params!==undefined&&(!n.params||typeof n.params!=='object'||Array.isArray(n.params)||Object.values(n.params).some(v=>typeof v==='number'?!Number.isFinite(v):!['boolean','string'].includes(typeof v))))throw Error('无效功能参数');if(n.type==='function'&&(!['stack','appearance','model','texture','name','book','attitude','entity_attributes','entity_ai','npc_dialog','npc_trade','peek','eat','drop','use_air','sneak_use','attack_air','sneak_attack_air','use','place','attack','interact','pickup','hurt','die','tick','durability','mining','physics','loot','health','player_attributes','player_mobility','player_survival','container','equipment','potion','shield','world_time','world_weather','world_rules','world_event'].includes(n.ability)||typeof n.enabled!=='boolean'))throw Error('无效功能卡');if(n.type==='trigger'&&(n.events||[n.event]).includes('change')&&n.watchMode!==undefined){if(!['selected','all'].includes(n.watchMode)||!Array.isArray(n.watches)||n.watches.some(w=>!ref(w.ref,w.source)))throw Error('无效监听数值');}if(n.type==='object'&&n.props){for(const [key,value] of Object.entries(n.props)){if(typeof value==='number'&&!Number.isFinite(value)||!['string','number','boolean'].includes(typeof value))throw Error('无效对象属性');}if(!Array.isArray(n.slots)||n.slots.some(x=>!Number.isInteger(x.slot)||x.slot<0||x.slot>26||!Number.isSafeInteger(x.count)||x.count<1||typeof x.item!=='string'))throw Error('无效对象容器');}if(n.type==='check'&&!n._randomInternal){if(!Number.isSafeInteger(n.priority)||!['all','any'].includes(n.mode)||!Array.isArray(n.conditions))throw Error('无效检查卡');for(const c of n.conditions)if(!c||!ref(c.ref,c.source)||!Object.hasOwn(inverse,c.op)||!Number.isFinite(c.value)||c.right!=='number'&&!ref(c.right,c.rightSource))throw Error('无效检查条件');}
      if(n.type==='effect'){if(n.effect==='behavior'&&!(b.nodes||[]).some(o=>o.type==='object'&&o.kind==='player')&&((b.nodes||[]).some(o=>o.type==='object'&&o.kind!=='item')||n.behaviorMode!=='timed'||n.target!=='actor'))throw Error('物品玩家行为请选择事件发起者和触发后计时；随条件控制用于玩家规则');effectRecipients.validate(n,true);if(n.effect==='behavior'&&(!behaviorActions.keys.includes(n.behaviorAction)||!['allow','deny'].includes(n.behaviorDecision)||!['actor','target'].includes(n.target)||!['condition','timed'].includes(n.behaviorMode||'condition')||n.behaviorMode==='timed'&&(!Number.isSafeInteger(n.behaviorTicks??200)||(n.behaviorTicks??200)<1)))throw Error('无效玩家行为');if(n.ref?.startsWith('timer:')&&!['add','set'].includes(n.effect))throw Error('计时储量目前用于检查及增减／设置');if(n.requireSight!==undefined&&typeof n.requireSight!=='boolean')throw Error('遮挡选项必须为布尔值');if(n.displayTicks!==undefined&&(!Number.isSafeInteger(n.displayTicks)||n.displayTicks<0))throw Error('事件显示保持 tick 必须是非负安全整数');if(n.duration!==undefined&&(!Number.isFinite(n.duration)||n.duration<=0))throw Error('无效状态持续时间');if(n.grantKey!==undefined&&typeof n.grantKey!=='string'||n.temporary!==undefined&&typeof n.temporary!=='boolean')throw Error('无效临时给予来源');if(n.audience!==undefined&&!['observer','all'].includes(n.audience)||n.range!==undefined&&!['view','loaded','distance'].includes(n.range)||n.distance!==undefined&&(!Number.isFinite(n.distance)||n.distance<0))throw Error('无效显示范围');if(n.effect==='properties'&&(!n.props||!Array.isArray(n.slots)||!['item','block','entity'].includes(n.kind)))throw Error('无效表现卡');if(n.effect==='properties'){for(const [key,value] of Object.entries(n.props)){if(['edible','visible','interactable','passable','unbreakable','container'].includes(key)?typeof value!=='boolean':['food','damage','durability','hardness','health'].includes(key)?!Number.isFinite(value):typeof value!=='string')throw Error('无效表现属性');}const slots=new Set();for(const slot of n.slots){if(!Number.isInteger(slot.slot)||slot.slot<0||slot.slot>26||slots.has(slot.slot)||!Number.isSafeInteger(slot.count)||slot.count<1||typeof slot.item!=='string'||!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(slot.item))throw Error('无效箱内内容');slots.add(slot.slot);}}if(n.effect==='placement'&&(!Array.isArray(n.links)||n.links.some(l=>typeof l.id!=='string'||typeof l.boardId!=='string')))throw Error('无效放置流程');if(!['peek','hide','glow','value','status','add','set','appearance','properties','placement','grant','remove','revoke','buff','behavior','inventory','audio','video','animation','scene_entry','image','bgm','media_control','screen','voice','game_sound','native_value','attribute','damage','heal'].includes(n.effect)||!['target','actor','observer','self','world'].includes(n.target)||!Number.isFinite(n.value)||typeof n.text!=='string'||typeof n.enabled!=='boolean'||!/^#[0-9a-f]{6}$/i.test(n.color))throw Error('无效效果卡');if(['value','add','set','grant','remove','revoke','buff'].includes(n.effect)&&!ref(n.ref,n.target))throw Error('效果数值分区不匹配');}
    }
    for(const n of b.nodes)if(n.type==='function'){
      if(n.ability==='name'&&(typeof n.params?.displayName!=='string'||!n.params.displayName.trim()||n.params.displayName.length>128||typeof n.params?.description!=='string'||n.params.description.length>512))throw Error('名称需要 1–128 字符，描述最多 512 字符');
      if(n.type==='function'&&n.ability==='stack'&&(!Number.isInteger(n.params?.maxStackSize??64)||(n.params?.maxStackSize??64)<1||(n.params?.maxStackSize??64)>2147483647))throw Error('堆叠数量需要可保存的正整数');
      if(n.ability==='book'){
        const pages=n.pages??[''];if(!Array.isArray(pages)||pages.length<1||pages.length>100||pages.some(p=>typeof p!=='string'||p.length>1024)||new TextEncoder().encode(pages.join('')).length>30000)throw Error('书籍需要 1–100 页，每页最多 1024 字符，总量不超过 30000 UTF-8 字节');
      }
      if(['stack','appearance','model','texture','name','book'].includes(n.ability)){
        const owner=b.nodes.find(x=>x.id===n.parentId),incoming=b.edges.filter(e=>e.to===n.id);
        if(!owner||owner.type!=='object'||incoming.length!==1||!incoming[0].mount||incoming[0].from!==owner.id||b.edges.some(e=>e.from===n.id))throw Error('文字／素材子卡必须挂载到对象，没有事件出口');
        if(b.nodes.some(x=>x!==n&&x.parentId===n.parentId&&x.ability===n.ability))throw Error('同一对象不能重复挂载相同文字／素材子卡');
      }
    }
    for(const n of b.nodes)if(n.type==='function'&&n.ability==='container'){
      const seen=new Set();if(!Array.isArray(n.slots))throw Error('容器内容需要列表');
      for(const slot of n.slots){if(!slot||!Number.isInteger(slot.slot)||slot.slot<0||slot.slot>26||seen.has(slot.slot)||!Number.isSafeInteger(slot.count)||slot.count<1||typeof slot.item!=='string'||! /^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(slot.item)||slot.item==='minecraft:air')throw Error('容器格号需要唯一且在 1–27 内；物品 ID 与数量必须有效');seen.add(slot.slot);}
    }
    for(const n of b.nodes)if(n.type==='function'&&n.ability==='peek'||n.type==='effect'&&n.effect==='peek'){
      if(n.parentId&&!['item','block'].includes(b.nodes.find(x=>x.id===n.parentId)?.kind))throw Error('窥视只能挂在物品或方块');
      const seen=new Set();for(const row of n.peekOverrides||[]){if(!row||!['observer','world','self'].includes(row.source)||!ref(row.ref,row.source)||!Number.isFinite(row.value)||seen.has(row.source+':'+row.ref))throw Error('窥视数值无效或重复');seen.add(row.source+':'+row.ref);}
      if(n.peekOverrides!==undefined&&!Array.isArray(n.peekOverrides))throw Error('窥视数值需要列表');
      const s=n.peekSurface;
      if(s!==undefined&&(!s||Array.isArray(s)||s.mode!=='model'||typeof s.modelAsset!=='string'||!s.modelAsset||s.modelAsset.length>160||!Array.isArray(s.parts)||s.parts.length>2048||new Set(s.parts).size!==s.parts.length||s.parts.some(id=>typeof id!=='string'||!/^node:\d{1,3}\/primitive:\d{1,4}$/.test(id))))throw Error('窥视窗口绑定无效');
    }
    for(const n of b.nodes){if(n.type==='script'&&(typeof n.source!=='string'||n.source.length>16384||typeof n.published!=='string'||n.published.length>16384||typeof n.enabled!=='boolean'))throw Error('无效高级代码卡');if(n.type==='script'&&n.permissions!==undefined){if(!n.permissions||Array.isArray(n.permissions)||typeof n.permissions!=='object')throw Error('代码权限需要分角色设置');for(const [role,access] of Object.entries(n.permissions)){if(!['actor','target','observer','world','self'].includes(role)||!access||Array.isArray(access)||typeof access!=='object')throw Error('无效代码权限角色');for(const [key,ids] of Object.entries(access)){if(!['read','write','nativeStatuses','buffs'].includes(key)||!Array.isArray(ids)||ids.length>(['read','write'].includes(key)?512:128)||new Set(ids).size!==ids.length||ids.some(id=>typeof id!=='string'||!id||id.length>128||(['read','write'].includes(key)?!ref(id,role):!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(id)))||key==='nativeStatuses'&&['world','self'].includes(role)&&ids.length)throw Error('无效代码权限 ID 或数值分区');}}}if(componentError(n))throw Error('功能参数类型错误');if(n.ability==='tick'&&n.params?.timerMode){const p=n.params;if(!['interval','once','daily','window'].includes(p.timerMode)||!['tick','second','day'].includes(p.timeUnit)||!Number.isSafeInteger(p.interval)||p.interval<1||!Number.isSafeInteger(p.delay)||p.delay<0||!Number.isSafeInteger(p.repeat)||p.repeat<0||['dayTime','windowStart','windowEnd'].some(k=>!Number.isSafeInteger(p[k])||p[k]<0||p[k]>23999))throw Error('无效计时配置');}if(n.type==='function'&&n.params&&(n.ability==='potion'&&!['drink','splash','lingering'].includes(n.params.delivery)||n.ability==='equipment'&&!['head','chest','legs','feet','mainhand','offhand'].includes(n.params.slot)))throw Error('无效组件选项');if(n.type==='function'&&n.slots&&(!Array.isArray(n.slots)||n.slots.some((s,i,a)=>!Number.isInteger(s.slot)||s.slot<0||s.slot>26||a.findIndex(x=>x.slot===s.slot)!==i||!Number.isSafeInteger(s.count)||s.count<1||typeof s.item!=='string'||!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(s.item))))throw Error('无效组件容器内容');}
    for(const n of b.nodes){if(n.parentId){const owner=b.nodes.find(x=>x.id===n.parentId);if(n.type!=='function'||owner?.type!=='object'||b.edges.filter(e=>e.to===n.id&&(worldOutput(n)?e.mount:true)).length!==1||!b.edges.some(e=>e.from===owner.id&&e.to===n.id&&e.mount===true&&e.port==='next'))throw Error('无效挂载关系');}}for(const e of b.edges)if(e.mount&&b.nodes.find(n=>n.id===e.to)?.parentId!==e.from)throw Error('挂载连接与所属对象不一致');const partial={...b,edges:[]},edgeIds=new Set();for(const e of b.edges){if(!e||typeof e.id!=='string'||edgeIds.has(e.id)||edgeError(partial,e.from,e.to,e.port))throw Error('无效连接或循环');edgeIds.add(e.id);partial.edges.push(e);}return true;
  }
  function channel(n){if(n.effect==='rotation')return n.target+':rotation:'+n.id;if(nativeAttributes.isNative(n))return n.target+':native:'+nativeAttributes.channel(n);if(n._stageInternal)return 'self:object_stage:'+n.stageGroup;if(n._quotaInternal)return n.target+':quota:'+n.id;if(['audio','video','animation','scene_entry','image','bgm','media_control','screen','voice','game_sound'].includes(n.effect))return n.target+':media:'+n.id;return n.target+':'+(n.effect==='behavior'?(n.behaviorMode==='timed'?'behavior-event:'+n.id:'behavior:'+n.behaviorAction):n.effect==='world'?'native:'+n.worldChannel:['add','set','grant','remove','revoke'].includes(n.effect)?'number:'+n.ref:['status','buff'].includes(n.effect)?n.effect+':'+n.text:n.effect==='value'?'label:'+n.ref:n.effect);}
  function skinSignature(n){return JSON.stringify(n.skinSource==='fixed_player'?['fixed_player',n.skinPlayer?.toLowerCase()]:n.skinSource==='ysm'?['ysm',n.ysmModel,n.ysmTexture||'default']:n.skinSource==='custom'?['custom',n.textureAsset,n.skinModel||'wide']:n.skinSource==='online_random'?['online_random',n.skinExcludeSelf!==false,n.skinAvoidRepeat!==false,n.skinFallback||'keep']:['original',n.text]);}
  function displaySignature(n){return JSON.stringify([n.range||'loaded',n.distance??32,n.requireSight===true]);}
  function sameDisplayResult(a,b){if(a.effect==='hide'&&b.effect==='hide')return true;return a.effect===b.effect&&['glow','value'].includes(a.effect)&&a.enabled===b.enabled&&(!a.enabled||(a.color||'#ffffff').toLowerCase()===(b.color||'#ffffff').toLowerCase());}
  function mediaSignature(n){return JSON.stringify(['mediaResource','mediaHash','mediaMode','mediaChannel','mediaVolume','mediaLoop','mediaX','mediaY','mediaWidth','mediaHeight','mediaOpacity','mediaFit','mediaDuration','mediaEffects','mediaEffectGain','mediaPitch'].map(k=>n[k]));}
  function same(a,b){if(a.effect==='rotation'&&b.effect==='rotation')return a.yaw===b.yaw&&a.pitch===b.pitch;if(nativeAttributes.isNative(a)||nativeAttributes.isNative(b))return nativeAttributes.same(a,b);return a.effect===b.effect&&(a._stageInternal&&b._stageInternal&&a.stageNode===b.stageNode||a.effect==='voice'&&voice.signature(a)===voice.signature(b)||a.effect==='game_sound'&&audioEffects.signature(a)===audioEffects.signature(b)||a.effect==='screen'&&screen.signature(a)===screen.signature(b)||a._quotaInternal&&b._quotaInternal&&a.quotaTrigger===b.quotaTrigger&&a.value===b.value||['audio','video','animation','scene_entry','image','bgm','media_control'].includes(a.effect)&&mediaSignature(a)===mediaSignature(b)||a.effect==='inventory'&&inventorySignature(a)===inventorySignature(b)||a.effect==='behavior'&&a.behaviorAction===b.behaviorAction&&a.behaviorDecision===b.behaviorDecision&&(a.behaviorMode||'condition')===(b.behaviorMode||'condition')&&(a.behaviorTicks??200)===(b.behaviorTicks??200)&&JSON.stringify(a.behaviorTargets||{})===JSON.stringify(b.behaviorTargets||{})||a.effect==='world'&&(additive(a)&&additive(b)||JSON.stringify(a.worldValue)===JSON.stringify(b.worldValue))||a.effect==='add'||sameDisplayResult(a,b)&&displaySignature(a)===displaySignature(b)||a.effect==='set'&&a.value===b.value||a.effect==='status'&&a.enabled===b.enabled||a.effect==='buff'&&a.value===b.value&&a.enabled===b.enabled&&a.duration===b.duration&&a.ref===b.ref||a.effect==='appearance'&&skinSignature(a)===skinSignature(b)||a.effect==='properties'&&JSON.stringify(a.props)===JSON.stringify(b.props)&&JSON.stringify(a.slots)===JSON.stringify(b.slots)||a.effect==='placement'&&a.choice===b.choice&&JSON.stringify(a.links)===JSON.stringify(b.links)||a.effect==='grant'&&a.value===b.value||['remove','revoke'].includes(a.effect));}
  function placementStarts(b,result){const active=new Set(result.active||[]);return b.nodes.filter(n=>n.type==='object'&&n.kind==='block'&&active.has(n.id)&&b.edges.some(e=>e.to===n.id&&e.port==='next'&&active.has(e.from)&&b.nodes.some(f=>f.id===e.from&&f.type==='function'&&f.ability==='place'&&(!f.routeChoice||f.routeChoice===n.id))));}
  // Checks select a view; events persist a new phase of the same item. Placement begins a new identity.
  function objectGroups(b){const groups=new Map(),origins=new Map();for(const n of topology(b).order){let sources=origins.get(n.id)||new Map();if(n.type==='object'){const candidates=[...sources].filter(([id,kind])=>kind===n.kind);const group=candidates.length===1?candidates[0][0]:(n.groupId||n.id);groups.set(n.id,group);sources=new Map([[group,n.kind]]);}if(!['object','check','range','trigger'].includes(n.type)&&!(n.type==='function'&&n.ability!=='place'))continue;for(const e of b.edges.filter(e=>e.from===n.id)){const next=origins.get(e.to)||new Map();for(const pair of sources)next.set(...pair);origins.set(e.to,next);}}return groups;}
  function evaluateSequences(b,read,event,layout){
    const normal=(...args)=>read(...args);Object.assign(normal,read,{_sequenceEvaluating:true,
      acceptTriggerEvent:(n,...args)=>!layout.involved.has(n.id)&&(read.acceptTriggerEvent?read.acceptTriggerEvent(n,...args):n.event===event),
      resumeTrigger:(n,...args)=>layout.involved.has(n.id)?null:read.resumeTrigger?.(n,...args),
      sampleInactiveTrigger:(n,...args)=>{if(!layout.involved.has(n.id))read.sampleInactiveTrigger?.(n,...args);}});
    const base=evaluate(b,normal,event),results=[base],selected=new Set((base.objects||[]).map(p=>p.node.id));
    for(const id of layout.involved){
      const path=layout.paths.get(id),last=layout.nodes.get(id),prefix=new Set(),branch=new Set(),back=[id],forward=[id];
      while(back.length){const x=back.pop();if(prefix.has(x))continue;prefix.add(x);if(layout.nodes.get(x)?.type!=='object')back.push(...(layout.incoming.get(x)||[]));}
      while(forward.length){const x=forward.pop();if(branch.has(x))continue;const n=layout.nodes.get(x);if(x!==id&&n?.type==='object'){branch.add(x);continue;}if(x!==id&&['trigger','function'].includes(n?.type))continue;branch.add(x);if(!['effect','script'].includes(n?.type))forward.push(...(layout.outgoing.get(x)||[]));}
      // Empty prefixes carry progress for longer paths through those longer path ledgers.
      if(![...branch].some(x=>['effect','script','object'].includes(layout.nodes.get(x)?.type)))continue;
      const owners=[...prefix].filter(x=>layout.nodes.get(x)?.type==='object');
      const included=new Set([...prefix,...branch]),slice={...b,_stageGroups:objectGroups(b),nodes:b.nodes.filter(n=>included.has(n.id)),edges:b.edges.filter(e=>included.has(e.from)&&included.has(e.to))};
      let budgetAfter=false;const inner=(...args)=>read.sequenceRead?read.sequenceRead(...args,budgetAfter):read(...args);Object.assign(inner,read,{_sequenceEvaluating:true,_fixedOwners:selected});
      inner.acceptTriggerEvent=(...args)=>{const fire=read.acceptTriggerEvent?.(...args);if(fire)budgetAfter=true;return fire;};
      if(path.length>1){
        const source=layout.sources.get(id),nested=path.some(n=>n.events||n.mounts?.budget?.enabled||(n.events||[n.event]).some(e=>['key_press','key_release','tick','enter_range','leave_range','change'].includes(e))),ticks=path.find(n=>(n.events||[n.event]).includes('tick')),clock=ticks?.mounts?.timer,
          virtual={...last,event:path[0].event,events:nested?[...new Set(path.flatMap(n=>n.events||[n.event]))]:path.map(n=>n.event),eventMode:nested?'staged':'ordered',eventWindow:0,_sequence:true,
            _sequenceWaits:path.map((n,i)=>i<path.length-1&&n.mounts?.timer?.enabled&&n.mounts.timer.mode==='delay'?n.mounts.timer.ticks*({tick:1,second:20,day:24000}[n.mounts.timer.unit||'tick']):null),
            _sequenceCancels:path.map((n,i)=>i<path.length-1&&n.mounts?.timer?.enabled&&n.mounts.timer.mode==='delay'&&n.mounts.timer.exit==='cancel'&&n.mounts.range?.enabled?n.mounts.range:null),
            ...(source?{_functionSource:source,players:source.players}:{}),
            ...(nested?{_sequenceSteps:path.map((n,i)=>({id:n.id,keyCode:n.keyCode,events:n.events||[n.event],mode:n.events?n.eventMode||'any':'any',window:n.events?n.eventWindow??0:0,
              ...((n.events||[n.event]).includes('change')?{watchMode:n.watchMode,watches:n.watches}:{}),
              ticks:n.mounts?.timer?.enabled&&n.mounts.timer.mode==='interval'?n.mounts.timer.ticks*({tick:1,second:20,day:24000}[n.mounts.timer.unit||'tick']):n.ticks??20,
              source:i===0&&source?.ability==='tick'?source:undefined,budget:n.mounts?.budget?.enabled?n.mounts.budget:undefined,range:(n.events||[n.event]).some(e=>['enter_range','leave_range'].includes(e))?{...n.mounts.range,mode:'events'}:undefined}))}:{}),
            ...(ticks?{ticks:clock?.enabled&&clock.mode==='interval'?clock.ticks*({tick:1,second:20,day:24000}[clock.unit||'tick']):ticks.ticks??20}:{})};
        if(source?.enabled===false)continue;
        if(virtual.mounts?.budget){virtual.mounts={...virtual.mounts};delete virtual.mounts.budget;}
        const spatial=path.find(x=>(x.events||[x.event]).some(e=>['enter_range','leave_range'].includes(e)));
        if(spatial)virtual.mounts={...virtual.mounts,range:{...spatial.mounts.range,mode:'events'}};
        const owner=owners.sort().join('|'),previous=read.sequenceState?.(virtual,owner),config=combinationConfig({...virtual,mounts:spatial?{range:virtual.mounts.range}:undefined}),signature=JSON.stringify(config),now=b.timerElapsed??0;
        // One simulated crossing names its source card. Real servers route actual sampled
        // crossings; merely being inside two regions is never proof of entering both.
        if(nested)virtual._sequenceInputs=virtual._sequenceSteps.flatMap((s,i)=>s.events.includes(event)&&inputKeyMatches(s,event,b.simKeyCode??71)&&(event==='tick'?(s.source?!!read.acceptFunction?.(s.source,event):combinationTickDue(s,now)):event==='change'?(!read.acceptTrigger||read.acceptTrigger({...s,type:'trigger',event})):['enter_range','leave_range'].includes(event)?(b.simRangeSource?s.id===b.simRangeSource:b.nodes.filter(x=>x.type==='trigger'&&(x.events||[x.event]).some(e=>['enter_range','leave_range'].includes(e))).length===1)&&inRegion(s.range.region,read)===(event==='enter_range'):true)?[i]:[]);
        let old=nested?normalizeStaged(config,now,previous):previous?.signature===signature?previous:null;
        if(old&&(now<old.time||old.cursor<0||old.cursor>=path.length||old.start!==null&&old.start>now))old=null;
        const cursor=old?.cursor||0,index=nested?stagedCandidate(config,event,old,virtual._sequenceInputs):virtual.events[cursor]===event?cursor:virtual.events[0]===event?0:virtual.events.indexOf(event);
        if(source){
          slice.nodes=slice.nodes.map(n=>n.id===source.id&&path[0]._capability?{...path[0],enabled:n.enabled}:n);
          // Past capability occurrence is progress, not another use or timer firing.
          inner.acceptFunction=(n,actual)=>n.id===source.id?source.enabled!==false:(read.acceptFunction?read.acceptFunction(n,actual):n.ability===actual);
        }
        const resume=read.resumeTrigger?.(virtual,event);
        inner.resumeTrigger=n=>n.id===id?resume:null;
        inner.sampleInactiveTrigger=()=>{};
        inner.acceptTriggerEvent=(n,actual,priority,actualOwner,waiting)=>{
          const at=path.findIndex(x=>x.id===n.id);if(at<0)return false;
          if(waiting)return n.id===id&&!!read.acceptTriggerEvent?.(virtual,actual,priority,actualOwner,waiting);
          if(index<0||at>index||old?.readyAt!=null&&(now<old.readyAt||virtual._sequenceCancels?.[old.cursor-1]&&old.sequenceGuard?.status!=='READY'))return false;
          const m=n.mounts,T=typeof RFTriggerMounts!=='undefined'?RFTriggerMounts:require('../triggers/trigger-mount-engine.cjs');
          if(m?.range?.enabled&&m.range.mode==='inside'&&inRegion(m.range.region,inner)!==true)return false;
          if(at<index)return true; // Re-read guards, never re-emit earlier outputs.
          if(source&&index===0&&(!source.enabled||!(read.acceptFunction?read.acceptFunction(source,actual):functionEvent(source)===actual)))return false;
          if(!T.acceptsTime(m,b.worldDayTime??0))return false;
          const timer=m?.timer;if(timer?.enabled&&timer.mode==='interval'&&n.event!=='tick'){
            const duration=timer.ticks*({tick:1,second:20,day:24000}[timer.unit||'tick']);if(now<=0||now%duration!==0)return false;
          }
          const range=last.mounts?.range;
          const delay=last.mounts?.timer?.enabled&&last.mounts.timer.mode==='delay'?last.mounts.timer:undefined;
          const live={...virtual,dimension:n.dimension,watchMode:n.watchMode,watches:n.watches,_sequenceInputRange:virtual._sequenceSteps?.[index]?.range,_sequenceBudget:n.mounts?.budget?.enabled?{binding:n.mounts.budget,stage:index}:null,mounts:{...(range?{range}:{}),...(delay?{timer:delay}:{})}};
          const fire=!!read.acceptTriggerEvent?.(live,actual,priority,actualOwner,null);if(fire)budgetAfter=true;return fire;
        };
      }
      if(owners.some(x=>!selected.has(x)))continue;
      const result=evaluate(slice,inner,event),source=layout.sources.get(id);
      if(source)result.active=result.active.filter(x=>x!==source.id); // Only the normal source pass spends capability/timer usage.
      results.push(result);
    }
    const unique=new Map(),blocked=results.flatMap(r=>r.blocked||[]),chosen=[];
    for(const r of results)for(const p of r.chosen||[]){const id=p.node.id+':'+(p.node.worldChannel||'')+(p.node._recipientsResolved?':'+p.node.target:'');if(!unique.has(id)||unique.get(id).priority<p.priority)unique.set(id,p);}
    const groups=new Map();for(const p of unique.values()){const k=(read.resolveTarget?read.resolveTarget(p.node.target):p.node.target)+channel(p.node).slice(p.node.target.length);if(!groups.has(k))groups.set(k,[]);groups.get(k).push(p);}
    for(const [key,g] of groups){g.sort((a,z)=>z.priority-a.priority);if(g.every(p=>additive(p.node))||nativeAttributes.additiveGroup(g.map(p=>p.node))){chosen.push(...g);continue;}const top=g.filter(p=>p.priority===g[0].priority);if(top.some(p=>!same(p.node,top[0].node)&&!sameDisplayResult(p.node,top[0].node)))blocked.push({key,nodes:top.map(p=>p.node.id)});else if(top[0].node.effect==='status'&&top[0].node.enabled)chosen.push(...top.sort((a,z)=>a.node.value-z.node.value||(z.node.duration??200)-(a.node.duration??200)));else chosen.push(top[0]);}
    const raw=new Map(),calls=new Map();for(const r of results){for(const p of r.rawProposals||[]){const key=p.node.id+':'+(p.node.worldChannel||'');if(!raw.has(key)||raw.get(key).priority<p.priority)raw.set(key,p);}for(const c of r.scriptCalls||[])if(!calls.has(c.node.id)||calls.get(c.node.id).priority<c.priority)calls.set(c.node.id,c);}
    return {...base,active:[...new Set(results.flatMap(r=>r.active||[]))],checks:Object.assign({},...results.map(r=>r.checks)),chosen,blocked,scriptErrors:results.flatMap(r=>r.scriptErrors||[]),rawProposals:[...raw.values()],scriptCalls:[...calls.values()]};
  }
  function hideApplies(n,read){
    if(n.hideTargetMode==='value'&&!Number.isFinite(read('target',n.hideVariable)))return false;
    if(n.hideTargetMode==='player'&&!check({playerId:n.hidePlayer,playerIdSource:'target',conditions:[],mode:'all'},read))return false;
    const group=n.hideViewerCheck;
    return !group?.conditions?.length||!check(group,read);
  }
  function evaluate(b,read,event='change'){
    const independent=components.split(b);
    if(independent.length>1){
      const results=independent.map(part=>evaluate(part,read,event));
      return {active:results.flatMap(r=>r.active||[]),chosen:results.flatMap(r=>r.chosen||[]),blocked:results.flatMap(r=>r.blocked||[]),checks:Object.assign({},...results.map(r=>r.checks)),objects:results.flatMap(r=>r.objects||[]),scriptErrors:results.flatMap(r=>r.scriptErrors||[]),rawProposals:results.flatMap(r=>r.rawProposals||[]),scriptCalls:results.flatMap(r=>r.scriptCalls||[]),...(results.some(r=>r.error)?{error:results.find(r=>r.error).error}:{})};
    }
    const quotaIssue=quota.issue(b)||randomFlowIssue(b);if(quotaIssue)return {active:[],chosen:[],blocked:[{key:quotaIssue}],checks:{},objects:[],scriptErrors:[],error:quotaIssue};
    b=executable(b);
    if(b.enabled===false)return {active:[],chosen:[],blocked:[],checks:{},objects:[],scriptErrors:[]};
    if(!b._playerPart&&playerDisplayApplies(b)){
      const error=playerDisplayError(b);if(error)return {active:[],chosen:[],blocked:[{key:error}],checks:{},objects:[],scriptErrors:[],error};
      const parts=playerDisplayParts(b),results=[];
      if(parts.visual)results.push(evaluate(parts.visual,read,event));if(parts.behavior)results.push(evaluatePlayerBehavior(parts.behavior,read));
      if(parts.actual){
        // Actual global rules refer to this event's player; a preview target is not an actor.
        const region=r=>r?{...r,subject:r.subject==='target'?'actor':r.subject,origin:r.origin==='target'?'actor':r.origin}:r;
        const nodes=parts.actual.nodes.map(n=>({...n,...(n.type==='object'?{props:{}}:{}),...(n.target==='target'?{target:'actor'}:{}),...(n.screenSource==='target'?{screenSource:'actor'}:{}),...(n.playerIdSource==='target'?{playerIdSource:'actor'}:{}),...(n.conditions?{conditions:n.conditions.map(c=>({...c,source:c.source==='target'?'actor':c.source,rightSource:c.rightSource==='target'?'actor':c.rightSource}))}:{}),...(n.region?{region:region(n.region)}:{}),...(n.mounts?.range?{mounts:{...n.mounts,range:{...n.mounts.range,region:region(n.mounts.range.region)}}}:{}),...(parts.eventDisplays.has(n.id)?{_eventDisplay:true}:{})}));
        results.push(evaluate({...parts.actual,nodes},read,event));
      }
      const proposals=results.flatMap(r=>r.rawProposals||r.chosen||[]),resolved=resolveOutputProposals(proposals,read),objects=new Map();for(const r of results)for(const p of r.objects||[])if(!objects.has(p.node.id))objects.set(p.node.id,p);
      return {active:[...new Set(results.flatMap(r=>r.active||[]))],checks:Object.assign({},...results.map(r=>r.checks)),...resolved,blocked:[...new Map([...results.flatMap(r=>r.blocked||[]),...resolved.blocked].map(x=>[x.key+':'+(x.nodes||[]).join('|'),x])).values()],objects:[...objects.values()],rawProposals:proposals,scriptErrors:results.flatMap(r=>r.scriptErrors||[]),scriptCalls:results.flatMap(r=>r.scriptCalls||[]),...(results.some(r=>r.error)?{error:results.find(r=>r.error).error}:{})};
    }
    if(!playerMatches(b,read,b._playerPart==='visual'?'target':'actor'))return {active:[],chosen:[],blocked:[],checks:{},objects:[],scriptErrors:[]};
    if(playerInventoryApplies(b))return evaluatePlayerInventory(b,read);if(playerBehaviorApplies(b))return evaluatePlayerBehavior(b,read);
    try{b=worldProgram(b);}catch(error){return {active:[],chosen:[],blocked:[{key:error.message}],checks:{},objects:[],scriptErrors:[],error:error.message};}
    const chains=triggerChainIssues(b);if(chains.length)return {active:[],chosen:[],blocked:chains.map(i=>({key:i.message,nodes:[i.a,i.b]})),checks:{},objects:[],scriptErrors:[],error:chains[0].message};
    const scriptError=scriptFlowError(b);if(scriptError)return {active:[],chosen:[],blocked:[{key:scriptError}],checks:{},objects:[],scriptErrors:[],error:scriptError};
    const periodicError=periodicCombinationError(b);if(periodicError)return {active:[],chosen:[],blocked:[{key:periodicError}],checks:{},objects:[],scriptErrors:[],error:periodicError};
    const pending=sustainedError(b);if(pending)return {active:[],chosen:[],blocked:[{key:pending}],checks:{},objects:[],scriptErrors:[],error:pending};
    if(!read.ownerProbe&&!read._sequenceEvaluating){const layout=sequencePlans(b);if(layout.involved.size)return evaluateSequences(b,read,event,layout);}
    const displayRealtime=b._playerPart==='visual';
    const t=topology(b);if(t.cycle)return {active:[],chosen:[],blocked:[],checks:{},error:'存在循环，未执行'};
    // Freeze the currently selected forms before an event can execute any mounted branch.
    // Objects entered later through placement are a different flow and are not filtered here.
    let selectedOwners=read._fixedOwners||null,seenOwners=read._fixedOwners||null;if(!read.ownerProbe&&!read._fixedOwners){const probe=(...args)=>read(...args);Object.assign(probe,read,{ownerProbe:true,acceptFunction:()=>false,acceptTriggerEvent:()=>false,resumeTrigger:()=>undefined});const selection=evaluate(b,probe,'change');selectedOwners=new Set(selection.objects?.map(p=>p.node.id)||[]);seenOwners=new Set(selection.active.filter(id=>b.nodes.some(n=>n.id===id&&n.type==='object'&&n.props)));}
    // Keep provenance through shared checks. A discarded form's higher priority must not hide a
    // valid path from the selected form, nor may its direct trigger run beside the selected one.
    const quotaArrivals=new Map(),eventPaths=new Set(),purePaths=new Set(),stageGroups=b._stageGroups||objectGroups(b);
    const simStages=Object.fromEntries(Object.entries(b.simObjectStages||{}).filter(([group,id])=>stageGroups.get(id)===group));
    const arrivals=new Map(),ownerArrivals=new Map(),authoredOwners=new Map(),active=[],results={},proposals=[],objectProposals=[],scriptErrors=[],scriptCalls=[];
    for(const n of t.order){const owners=n.type==='object'?new Set([n.id]):authoredOwners.get(n.id)||new Set();for(const e of b.edges.filter(e=>e.from===n.id)){if(!authoredOwners.has(e.to))authoredOwners.set(e.to,new Set());for(const owner of owners)authoredOwners.get(e.to).add(owner);}}
    const ownerAllowed=owner=>!seenOwners?.has(owner)||selectedOwners.has(owner);
    const push=(id,p,owner)=>{const old=arrivals.get(id);if(old===undefined||p>old)arrivals.set(id,p);if(!ownerArrivals.has(id))ownerArrivals.set(id,new Map());const paths=ownerArrivals.get(id);if(!paths.has(owner)||p>paths.get(owner))paths.set(owner,p);};
    for(const n of t.order){let p=arrivals.get(n.id);const prefixArrived=p!==undefined,resumed=n.type==='trigger'?read.resumeTrigger?.(n,event):null;if(n.type==='object'&&(simStages[stageGroups.get(n.id)]?simStages[stageGroups.get(n.id)]===n.id:(read.isRoot?read.isRoot(n):n.entry!==false&&!b.edges.some(e=>e.to===n.id)))){p=-1;purePaths.add(n.id);}if(Number.isFinite(resumed?.priority)&&(!resumed.recheckPrefix||p===undefined))p=resumed.priority;else if(p===undefined&&Number.isFinite(resumed))p=resumed;if(p===undefined){if(n.type==='trigger'&&!read.ownerProbe)read.sampleInactiveTrigger?.(n,event,[...(authoredOwners.get(n.id)||[])].filter(ownerAllowed).sort().join('|'));continue;}
      let owners=resumed?.owner&&!resumed.recheckPrefix?new Map([[resumed.owner,p]]):ownerArrivals.get(n.id)||new Map([...(authoredOwners.get(n.id)||[null])].map(owner=>[owner,p]));
      if(n.type==='trigger'){if(!resumed)owners=new Map([...owners].filter(([owner])=>ownerAllowed(owner)));if(!owners.size){if(!read.ownerProbe)read.sampleInactiveTrigger?.(n,event,'');continue;}p=Math.max(...owners.values());}
      if(n.type==='function'&&n.parentId&&seenOwners?.has(n.parentId)&&!selectedOwners.has(n.parentId))continue;
      if(n.type==='function'&&n.ability==='place'){const targets=b.edges.filter(e=>e.from===n.id&&e.port==='next').map(e=>b.nodes.find(x=>x.id===e.to)).filter(x=>x?.type==='object'&&x.kind==='block');const chosen=n.routeChoice?targets.filter(x=>x.id===n.routeChoice):targets;if(chosen.length!==1)continue;}
      if(n._worldEvent&&n.enabled===false)continue;
      if(n.type==='trigger'&&!quota.ready(n,read))continue;
      if(n.type==='trigger'&&!displayRealtime&&!resumed&&!read._sequenceEvaluating&&!inputKeyMatches(n,event,b.simKeyCode??71))continue;
      if(n.type==='trigger'&&!displayRealtime&&!(read.acceptTriggerEvent?read.acceptTriggerEvent(n,event,p,[...owners.keys()].sort().join('|'),resumed):n.events?(n.eventMode||'any')==='any'&&n.events.includes(event)&&(event!=='tick'||combinationTickDue(n,b.timerElapsed??0)&&!combinationTickSampled(b,n))&&(!read.acceptTrigger||read.acceptTrigger({...n,event})):n.event===event&&(!read.acceptTrigger||read.acceptTrigger(n))))continue;
      if(n.type==='trigger'&&displayRealtime){const m=n.mounts,T=typeof RFTriggerMounts!=='undefined'?RFTriggerMounts:require('../triggers/trigger-mount-engine.cjs');if(!T.acceptsTime(m,b.worldDayTime??0)||m?.range?.enabled&&inRegion(m.range.region,read)!==true)continue;}
      // Ordinary global waits consume their due attempt, then re-evaluate the entire graph.
      // A combination instead freezes its accepted prefix and keeps its established path.
      if(resumed?.recheckPrefix&&!prefixArrived)continue;
      if(n.type==='function'&&n.params!==undefined&&(!n.params||typeof n.params!=='object'||Array.isArray(n.params)||Object.values(n.params).some(v=>typeof v==='number'?!Number.isFinite(v):!['boolean','string'].includes(typeof v))))throw Error('无效功能参数');if(n.type==='function'&&(!n.enabled||(read.acceptFunction?!read.acceptFunction(n,event):n.ability!==event)))continue;if(n.type==='object'&&n.props)objectProposals.push({node:n,priority:p});active.push(n.id);let port=n.type==='function'&&n.ability==='equipment'&&event==='block_hit'?'block':'next';if(n.type==='check'||n.type==='range'){results[n.id]=n.type==='range'?inRegion(n.region,read):check(n,read);if(results[n.id]===null)continue;port=results[n.id]?'yes':'no';if(!n._randomInternal)p=n.priority;}
      const limits=new Map(resumed?quota.ancestors(b,n.id):quotaArrivals.get(n.id)||[]);if(n.type==='trigger'&&n.mounts?.once?.enabled)limits.set(n.id,n);
      const spend=()=>{for(const t of limits.values())proposals.push({node:quota.effect(b,t,'quota_use'),priority:p});};
      if(n.type==='script'){if(!n.enabled||!n.published)continue;scriptCalls.push({node:n,priority:p,sustained:event==='sustain'});spend();try{for(const action of read.scriptActions?read.scriptActions(n):[])proposals.push({node:action,priority:p});}catch(error){scriptErrors.push({id:n.id,message:error.message});continue;}}
      if(n.type==='effect'){if(n.effect==='hide'&&!hideApplies(n,read))continue;if(!read.acceptEffect||read.acceptEffect(n)){proposals.push({node:n,priority:p});spend();}continue;}
      for(const e of b.edges)if(e.from===n.id&&e.port===port&&(!read.acceptEdge||read.acceptEdge(n,e))&&(n.type!=='function'||!n.routeChoice||n.routeChoice===e.to||n.ability==='place'&&!b.nodes.some(x=>x.id===e.to&&x.type==='object'&&x.kind==='block'))){const eventPath=eventPaths.has(n.id)||n.type==='trigger'||n.type==='function'&&n.ability!=='place',target=b.nodes.find(x=>x.id===e.to);if(eventPath&&target?.type==='object'&&['item','player'].includes(target.kind)){proposals.push({node:{id:'stage:'+target.id,type:'effect',effect:'object_stage',target:target.kind==='player'?'actor':'self',name:target.name,_stageInternal:true,stageGroup:stageGroups.get(target.id),stageNode:target.id},priority:p});spend();if(!purePaths.has(n.id)||['trigger','function'].includes(n.type))continue;}if(eventPath)eventPaths.add(e.to);if(purePaths.has(n.id)&&!['trigger','function'].includes(n.type))purePaths.add(e.to);const previous=arrivals.get(e.to);if(previous===undefined||p>previous)quotaArrivals.set(e.to,new Map(limits));else if(p===previous){const joined=quotaArrivals.get(e.to)||new Map();for(const [key,value] of limits)joined.set(key,value);quotaArrivals.set(e.to,joined);}if(n.type==='object')push(e.to,p,n.id);else for(const [owner,priority] of owners)push(e.to,['check','range'].includes(n.type)?p:priority,owner);}
    }
    const {chosen,blocked}=resolveOutputProposals(proposals,read);
    // Intern bottom-up structures rather than recursively expanding paths (diamonds can be huge).
    const signatures=new Map(),intern=new Map();for(const n of [...t.order].reverse()){let key;if(n.type==='object')key='object:'+n.id;else{const data={...n};for(const field of ['id','name','x','y','parentId','effectHostId','collapsed'])delete data[field];if(n.type==='function'&&n.ability==='container'&&n.enabled&&n.params?.container!==false)data.inventoryBranch=n.id;const outputs=b.edges.filter(e=>e.from===n.id).map(e=>[e.port,signatures.get(e.to)]).sort((a,z)=>JSON.stringify(a).localeCompare(JSON.stringify(z)));key=JSON.stringify([data,outputs]);}if(!intern.has(key))intern.set(key,intern.size);signatures.set(n.id,intern.get(key));}
    const eventSignatures=new Map();for(const n of [...t.order].reverse()){if(n.type==='object')continue;if(!['check','range'].includes(n.type)){if(n.type!=='function'||n.enabled)eventSignatures.set(n.id,signatures.get(n.id));continue;}const outputs=b.edges.filter(e=>e.from===n.id&&eventSignatures.has(e.to)).map(e=>[e.port,eventSignatures.get(e.to)]).sort((a,z)=>JSON.stringify(a).localeCompare(JSON.stringify(z)));if(!outputs.length)continue;const data={...n};for(const field of ['id','name','x','y','parentId','effectHostId','collapsed'])delete data[field];const key=JSON.stringify(['event-guard',data,outputs]);if(!intern.has(key))intern.set(key,intern.size);eventSignatures.set(n.id,intern.get(key));}
    const componentSignature=n=>JSON.stringify(b.edges.filter(e=>e.from===n.id&&eventSignatures.has(e.to)).map(e=>[e.port,eventSignatures.get(e.to)]).sort((a,z)=>JSON.stringify(a).localeCompare(JSON.stringify(z))));
    const identities=objectGroups(b),objects=[];for(const key of new Set(objectProposals.map(p=>identities.get(p.node.id)))){const group=objectProposals.filter(p=>identities.get(p.node.id)===key).sort((a,b)=>b.priority-a.priority);const top=group.filter(p=>p.priority===group[0].priority);if(top.some(p=>JSON.stringify(p.node.props)!==JSON.stringify(top[0].node.props)||JSON.stringify(p.node.slots)!==JSON.stringify(top[0].node.slots)||componentSignature(p.node)!==componentSignature(top[0].node)))blocked.push({key:'object:'+key,nodes:top.map(p=>p.node.id)});else objects.push(top[0]);}return {active,checks:results,chosen,blocked,objects,scriptErrors,rawProposals:proposals,scriptCalls};
  }
  // DNF paths are bounded. Unknown / excessive cases become warnings, never 'no conflict'.
  function paths(b){const t=topology(b),data=new Map(),effects=new Map();let displayTriggers=new Set(),uncertain=t.cycle;
    if(playerDisplayApplies(b)&&!playerDisplayError(b)){const p=playerDisplayParts(b);displayTriggers=new Set([...p.visualIds].filter(id=>!p.actualIds.has(id)));}
    for(const n of t.order){let incoming=data.get(n.id)||[];if(n.type==='object'&&n.entry!==false&&!b.edges.some(e=>e.to===n.id))incoming=[{terms:[],priority:0,event:null,unknown:false}];if(n.type==='trigger')incoming=incoming.flatMap(p=>(displayTriggers.has(n.id)?['display']:(n.events||[n.event])).map(event=>({...p,event,unknown:p.unknown||!!n.mounts||!!n.events&&n.eventMode!=='any'})));if(n.type==='effect')effects.set(n.id,incoming);
      for(const e of b.edges.filter(e=>e.from===n.id)){
        let branches=[[]],negative=false;
        if(n.type==='check'){
          const cs=n.conditions;negative=e.port==='no';const and=n.mode==='all';
          branches=negative?(and?cs.map(c=>[{...c,op:inverse[c.op]}]):[cs.map(c=>({...c,op:inverse[c.op]}))]):(and?[cs]:cs.map(c=>[c]));
          if(!cs.length)branches=(and!==negative)?[[]]:[];
        }
        // Mounted action subcards are event inputs, just like explicit trigger cards.
        // Preserve that input through checks so right-click and sneak-right-click never
        // compete merely because both branches write the same variable.
        let outputs=incoming;
        if(n.type==='function'){
          const events=n.ability==='equipment'?(e.port==='block'?['block_hit']:['equip','unequip','equipment_tick']):[functionEvent(n)];
          outputs=n.enabled===false?[]:incoming.flatMap(p=>events.map(event=>({...p,event})));
        }
        let next=data.get(e.to)||[];for(const p of outputs)for(const branch of branches)next.push({terms:[...p.terms,...branch],event:p.event,priority:['check','range'].includes(n.type)&&!n._randomInternal?n.priority:p.priority,unknown:p.unknown||!!n.playerId||n.type==='range'||negative&&n.conditions.some(c=>!['has','missing'].includes(c.op))});
        if(next.length>128){next=next.slice(0,128);next.push({terms:[],priority:0,event:null,unknown:true});uncertain=true;}data.set(e.to,next);
      }
    }return {effects,uncertain};
  }
  function possible(terms){const bounds=new Map();let unknown=false;
    for(const c of terms){const k=c.source+':'+c.ref;if(!bounds.has(k))bounds.set(k,{lo:-Infinity,hi:Infinity,li:true,hiI:true,has:false,missing:false,excluded:new Set()});const r=bounds.get(k);
      if(c.op==='missing'){r.missing=true;continue;}if(c.op==='has'){r.has=true;continue;}r.has=true;if(c.right!=='number'){unknown=true;continue;}const v=c.value;
      if(c.op==='!='||c.op==='=='){if(c.op==='!=')r.excluded.add(v);else {if(v>r.lo){r.lo=v;r.li=true;}if(v<r.hi){r.hi=v;r.hiI=true;}}}
      if(c.op==='>'||c.op==='>='){if(v>r.lo){r.lo=v;r.li=c.op==='>=';}else if(v===r.lo&&c.op==='>')r.li=false;}
      if(c.op==='<'||c.op==='<='){if(v<r.hi){r.hi=v;r.hiI=c.op==='<=';}else if(v===r.hi&&c.op==='<')r.hiI=false;}
    }
    for(const r of bounds.values())if(r.has&&r.missing||r.lo>r.hi||r.lo===r.hi&&(!r.li||!r.hiI||r.excluded.has(r.lo)))return 'no';return unknown?'unknown':'yes';
  }
  // Native item completion/air-use dispatches these pairs in the same transaction.
  // Distinct event names alone cannot prove those particular branches exclusive.
  function eventsOverlap(a,b){return !a||!b||a===b||a==='use'&&['use_air','eat','potion_drink'].includes(b)||b==='use'&&['use_air','eat','potion_drink'].includes(a);}
  function conflicts(b){const independent=components.split(b);if(independent.length>1)return independent.flatMap(part=>conflicts(part));const randomIssue=randomFlowIssue(b);if(randomIssue)return [{kind:'error',message:randomIssue}];const screenIssue=screen.issue(executable(b));if(screenIssue)return [{kind:'error',message:screenIssue}];b=executable(b);try{b=worldProgram(b);}catch(error){return [{kind:'error',message:error.message}];}const {effects,uncertain}=paths(b),issues=triggerChainIssues(b);const ns=b.nodes.filter(n=>n.type==='effect').flatMap(node=>worldProposals({node,priority:0}).map(p=>p.node));
    const displayIssue=playerDisplayIssue(b),pending=displayIssue?.message||sustainedError(b);if(pending&&!issues.some(issue=>issue.message===pending))issues.push(displayIssue||{kind:'error',a:b.nodes.find(n=>n.type==='trigger'&&n.event==='sustain')?.id,message:pending+'；草稿仍可保存和修改，修正后再发布'});
    for(let i=0;i<ns.length;i++)for(let j=i+1;j<ns.length;j++){const a=ns[i],z=ns[j];const alias=a.target!==z.target&&['target','observer','actor'].includes(a.target)&&['target','observer','actor'].includes(z.target);if((alias?channel(a).slice(a.target.length)!==channel(z).slice(z.target.length):channel(a)!==channel(z))||same(a,z)||nativeAttributes.additiveGroup([a,z]))continue;let finding=null;
      for(const pa of effects.get(a.id)||[])for(const pz of effects.get(z.id)||[]){const persistentDisplay=playerDisplayNode(a)&&playerDisplayNode(z)&&pa.event!==pz.event;if(!eventsOverlap(pa.event,pz.event)&&!persistentDisplay)continue;const can=possible([...pa.terms,...pz.terms]);if(can==='no'&&!pa.unknown&&!pz.unknown)continue;const unknown=can==='unknown'||pa.unknown||pz.unknown||alias||persistentDisplay||pa.event&&pz.event&&pa.event!==pz.event;const tie=pa.priority===pz.priority,scopeOnly=sameDisplayResult(a,z);const item={a:a.id,b:z.id,kind:scopeOnly||unknown?'possible':tie?'error':'resolved',message:scopeOnly?'显示范围／遮挡设置不同；先筛选当前可见效果，同级实际显示一致时合并，请用模拟核对':unknown?'可能同时生效，含事件重叠、变量比较或复杂分支，请用模拟核对':tie?'同优先级争用同一属性；同时生效时暂停这项效果':`可能同时生效；优先级 ${Math.max(pa.priority,pz.priority)} 的效果优先`};if(!finding||item.kind==='error')finding=item;
      }if(finding)issues.push(finding);
    }
    if(scriptFlowError(b))issues.push({kind:'error',message:scriptFlowError(b)});
    if(periodicCombinationError(b))issues.push({kind:'error',message:periodicCombinationError(b)});
    if(b.nodes.some(n=>n.type==='script'))issues.push({kind:'possible',message:'高级代码的输出取决于运行时数值，请用模拟检查实际冲突和错误'});
    if(uncertain)issues.push({kind:'possible',message:'路径较复杂，静态检查保守提示，不能证明没有冲突'});
    const reachable=new Set();
    const visit=id=>{if(reachable.has(id))return;reachable.add(id);for(const e of b.edges.filter(e=>e.from===id))visit(e.to);};reachable.clear();for(const n of b.nodes.filter(n=>n.type==='object'&&n.entry!==false&&!b.edges.some(e=>e.to===n.id)))visit(n.id);
    for(const n of b.nodes)if(!reachable.has(n.id))issues.push({a:n.id,kind:'orphan',message:`「${n.name}」尚未连到流程起点，不会执行`});
    return issues;
  }
  const {validInputKey,inputKeyMatches,combinationConfig,globalCombination,directPeriodicContext,functionOutletContext,functionOutletError,functionEvent,potionFlow,periodicCombinationContext,combinationTickDue,combinationTickSampled,periodicUsesRoles,periodicCombinationError,combinationStep,normalizeStaged,sequenceInput,stagedCandidate,stagedCombinationStep,combinationEvents}=(typeof RFGraphEvents!=='undefined'?RFGraphEvents:require('../triggers/events.cjs'))({componentFor:components.forNode,sequencePlans:(...args)=>sequencePlans(...args),paths:(...args)=>paths(...args),scriptFlowError:(...args)=>scriptFlowError(...args)});

  const {playerInventoryApplies,playerInventoryError,playerInventoryIssue,inventoryStructureError,inventorySelectionError,inventorySignature,evaluatePlayerInventory}=(typeof RFGraphPlayerInventory!=='undefined'?RFGraphPlayerInventory:require('../player/player-inventory.cjs'))({check,topology,inRegion,playerMatches});const {playerBehaviorApplies,behaviorTargetsError,behaviorTargetDecision,playerBehaviorError,playerBehaviorIssue,evaluatePlayerBehavior,playerSkinConfigured,playerSkinPropsError,playerDisplayApplies,playerDisplayMountsError,playerDisplayNode,playerDisplayParts,playerDisplayMode,playerTriggerPathIssue,playerDisplayError,playerDisplayIssue,purePlayerDisplayError,sustainedError}=(typeof RFGraphPlayerRules!=='undefined'?RFGraphPlayerRules:require('../player/player-rules.cjs'))({validPlayerId,playerMatches,playerInventoryApplies,playerInventoryError,check,topology:(...args)=>topology(...args),inRegion,validate:(...args)=>validate(...args),scriptFlowError:(...args)=>scriptFlowError(...args),periodicCombinationError:(...args)=>periodicCombinationError(...args),triggerChainIssues:(...args)=>triggerChainIssues(...args)});
  const eachIssue=fn=>(b,...args)=>components.split(b).map(p=>{const error=fn(p,...args);return error&&p!==b&&!p.nodes.some(n=>n.type==='object')?'卡片没有相连入口：'+error:error;}).find(Boolean)||null;
  const eachIssues=fn=>(b,...args)=>components.split(b).flatMap(p=>fn(p,...args));
  const clipboard = typeof RFBoardClipboard !== 'undefined' ? RFBoardClipboard : require('./board-clipboard.cjs');
  const {copy, paste} = clipboard.create({budgetReferences, globalCombination, validateDraft, quota});
  return {playerInventoryIssue,playerBehaviorIssue,playerDisplayIssue,validInputKey,inputKeyMatches,randomReader:random.reader,executable,behaviorActions,worldOutput,worldProgram,worldAction,worldChanges,functionEvent,potionFlow,budgetReferences,combinationEvents,combinationConfig,combinationStep,combinationTickDue,combinationTickSampled,globalCombination,directPeriodicContext,functionOutletContext,functionOutletError,periodicCombinationContext,periodicCombinationError,regionError,inRegion,validate,validateDraft,compare,check,edgeError,evaluate,resolveScripts,objectGroups,placementStarts,conflicts,copy,paste,possible,topology,types,playerInventoryApplies,playerInventoryError,inventorySelectionError,inventorySignature,playerBehaviorApplies,playerBehaviorError,playerDisplayApplies,playerDisplayError,playerDisplayParts,playerDisplayMode,playerTriggerPathIssue,playerDisplayNode,triggerChainIssues:eachIssues(triggerChainIssues),sequencePlans,scriptFlowError:eachIssue(scriptFlowError),components:components.split,componentFor:components.forNode,componentEntry:components.entry,playerInventoryError:eachIssue(playerInventoryError),playerBehaviorError:eachIssue(playerBehaviorError),playerDisplayError:eachIssue(playerDisplayError),playerTriggerPathIssue:eachIssue(playerTriggerPathIssue),periodicCombinationError:eachIssue(periodicCombinationError),playerDisplayMode:(b,n)=>playerDisplayMode(components.forNode(b,n),n)};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFGraph;
