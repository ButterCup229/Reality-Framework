/** player-rules: pure domain rules with explicit graph-service dependencies. */
const RFGraphPlayerRules=dependencies=>{
  const behaviorActions=typeof RFBehaviorActions!=='undefined'?RFBehaviorActions:require('../workspace/behavior-actions.cjs');
  const {check,topology,inRegion,validate,scriptFlowError,periodicCombinationError,triggerChainIssues}=dependencies;
  // Structured issues preserve the originating card through mixed player paths.
  const issue=(message,node)=>({kind:'error',message,...(node?{a:node.id}:{})});
  const playerAbilities=['health','attack','player_attributes','player_mobility','player_survival'];
  const playerFields={health:['health'],attack:['damage'],player_attributes:['maxHealth','attackDamage','attackSpeed','armor','toughness','knockbackResistance','attackRange','blockRange','movementSpeed','miningSpeed'],player_mobility:['jumpStrength','stepHeight','gravity','safeFallDistance','fallDamageMultiplier','sneakingSpeed'],player_survival:['oxygenBonus','submergedMiningSpeed','waterMovementEfficiency','burningTime','explosionKnockbackResistance']};
  const expandedLimits={jumpStrength:32,stepHeight:10,safeFallDistance:1024,fallDamageMultiplier:100,sneakingSpeed:1,oxygenBonus:1024,submergedMiningSpeed:20,waterMovementEfficiency:1,burningTime:1024,explosionKnockbackResistance:1};
function playerForms(b){const objects=(b?.nodes||[]).filter(n=>n.type==='object');return !b?false:objects.some(n=>n.kind==='player')&&(objects.length>1||b.nodes.some(n=>n.type==='function'&&playerAbilities.includes(n.ability)));}
function playerFormsError(b){
  if(!playerForms(b))return null;
  const objects=b.nodes.filter(n=>n.type==='object'),roots=b.nodes.filter(n=>!b.edges.some(e=>e.to===n.id));
  if(objects.some(n=>n.kind!=='player')||roots.length!==1||roots[0].type!=='object'||topology(b).cycle)return '玩家形态需要一个玩家入口、同类结果对象和无循环连线';
  if(b.scope==='world')return '玩家属性需要按玩家执行，不能使用世界独立范围';
  for(const n of objects){if(playerSkinPropsError(n.props||{})||Object.keys(n.values||{}).length||n.slots?.length)return '玩家对象只配置自身属性与皮肤；初始数值、背包请使用对应效果';if(n!==roots[0]&&n.playerId&&n.playerId!==roots[0].playerId)return '后续玩家对象属于原玩家，不会切换为另一个账号';}
  for(const n of b.nodes)if(n.type==='function'&&playerAbilities.includes(n.ability)){
    if(!objects.some(o=>o.id===n.parentId)||!b.edges.some(e=>e.from===n.parentId&&e.to===n.id&&e.mount))return '玩家属性必须挂在所属对象上';
    if(Object.keys(n.params||{}).some(k=>!playerFields[n.ability].includes(k)))return '未知玩家属性参数';
    if(Object.entries(n.params||{}).some(([k,v])=>typeof v!=='number'||!Number.isFinite(v)||(k==='gravity'?(v < -1||v>1):(v<0||v>(expandedLimits[k]??Number.MAX_VALUE))))||(n.params?.health??n.params?.maxHealth??1)<1)return '玩家属性须为范围内的有限非负数，最大生命至少为 1；重力可为 -1～1';
    if(n.ability!=='attack'&&b.edges.some(e=>e.from===n.id))return '玩家属性随形态生效，没有事件出口';
  }
  return null;
}
function playerBehaviorApplies(b){return (!(b?.nodes||[]).some(n=>n.type==='object')||(b?.nodes||[]).some(n=>n.type==='object'&&n.kind==='player'))&&!playerForms(b)&&(b?.nodes||[]).some(n=>n.type==='effect'&&n.effect==='behavior'&&(b._playerPart!=='actual'||n.behaviorMode!=='timed'));}

function behaviorTargetsError(n,defs){
    if(n.behaviorTargets===undefined)return null;
    const t=n.behaviorTargets;if(!t||typeof t!=='object'||Array.isArray(t)||Object.keys(t).some(k=>!['whitelist','blacklist'].includes(k)))return '目标名单格式无效';
    for(const g of Object.values(t)){
      if(!g||typeof g.enabled!=='boolean'||!Array.isArray(g.ids)||!Array.isArray(g.conditions)||!['all','any'].includes(g.mode||'all')||g.ids.length>128||g.conditions.length>32||new Set(g.ids).size!==g.ids.length||g.ids.some(id=>typeof id!=='string'||id.length>256||!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(id)))return '目标名单 ID 无效、重复或过多';
      if(g.enabled&&behaviorActions.target(n.behaviorAction)==='none')return '移动动作没有外部目标，请在检查卡设置玩家条件';
      if(g.enabled&&g.conditions.length&&!behaviorActions.entity(n.behaviorAction))return '目标玩家数值名单仅用于实体相关动作；方块／物品请填写目标 ID';
      for(const c of g.enabled?g.conditions:[]){
        if(c.source!=='target'||!c.ref||c.ref.startsWith('timer:')||!['<','<=','>','>=','==','!=','has','missing'].includes(c.op)||c.right!=='number'&&(c.rightSource!=='target'||!c.right||c.right.startsWith('timer:'))||c.right==='number'&&!Number.isFinite(c.value))return '名单只检查实际目标玩家的普通数值';
        if(defs&&(!defs.some(d=>d.id===c.ref&&d.domain==='player')||!['has','missing'].includes(c.op)&&c.right!=='number'&&!defs.some(d=>d.id===c.right&&d.domain==='player')))return '目标名单引用了不存在或非玩家分区的数值';
      }
    }return null;
  }

function behaviorTargetDecision(n,read){
    const t=n.behaviorTargets||{},id=read.behaviorTargetId?.(n.behaviorAction)||(behaviorActions.entity(n.behaviorAction)?'minecraft:player':behaviorActions.target(n.behaviorAction)==='item'?'minecraft:apple':'minecraft:stone');
    const isPlayer=read.behaviorTargetPlayer?.(n.behaviorAction)??(behaviorActions.entity(n.behaviorAction)&&!(read.resolveTarget?.('target')||'player:target').startsWith('entity:'));
    const match=g=>!!g?.enabled&&(g.ids?.length||g.conditions?.length)&&(g.ids.length===0||g.ids.includes(id))&&(g.conditions.length===0||isPlayer&&check({conditions:g.conditions,mode:g.mode||'all'},read));
    return match(t.blacklist)?'deny':t.whitelist?.enabled?(match(t.whitelist)?'allow':'deny'):n.behaviorDecision;
  }

function playerBehaviorError(b){return playerBehaviorIssue(b)?.message??null;}
function playerBehaviorIssue(b){
    if(playerForms(b)){const message=playerFormsError(b);return message?issue(message):null;}
    if(!playerBehaviorApplies(b))return null;if(!b._playerPart&&playerDisplayApplies(b))return playerDisplayIssue(b);
    const nodes=b.nodes||[],edges=b.edges||[],roots=nodes.filter(n=>n.type==='object'),lookup=new Map(nodes.map(n=>[n.id,n]));
    if(roots.length!==1||roots[0].kind!=='player')return issue('玩家行为需要唯一玩家主卡；检查实际操作玩家，不借观看者或历史目标');
    const root=roots[0],props=root.props||{};
    if((props.skinSource||'original')!=='original'||Object.keys(props).some(k=>!['skinSource','skinExcludeSelf','skinAvoidRepeat','skinFallback'].includes(k))||Object.keys(root.values||{}).length||Object.keys(b.values||{}).length||root.slots?.length)return issue('玩家行为主卡不改变外观、给予数值或配置库存');
    if(nodes.length>256||edges.length>1024)return issue('玩家行为流程最多 256 张卡、1024 条连接');
    for(const n of nodes){
      if(n.effect==='behavior'){const targetError=behaviorTargetsError(n);if(targetError)return issue(targetError,n);}
      if(n.type==='effect'&&(n.effect!=='behavior'||!['actor','target'].includes(n.target)||!['condition',undefined].includes(n.behaviorMode)))return issue('行为流程只决定实际操作玩家的能力；显示与实际数值效果请保留独立流程',n);
      if(n.type==='effect'&&(!behaviorActions.keys.includes(n.behaviorAction)||!['allow','deny'].includes(n.behaviorDecision)))return issue('请选择有效玩家行为与允许／禁止',n);
      if(!['object','check','range','trigger','effect'].includes(n.type))return issue('玩家行为不能混用代码、功能或其它事件卡',n);
      if(n.type==='trigger'&&(n.event!=='sustain'||n.events!==undefined||Object.keys(n.mounts||{}).length))return issue('按条件控制无需吃完等事件；事件之后限制一段时间，请在行为子卡选择“触发后计时”',n);
      if(n.type==='check'&&n.playerId&&!['actor','target'].includes(n.playerIdSource||'actor'))return issue('玩家行为的 ID 锁定只检查实际操作玩家，不能使用观察者',n);
      if(n.type==='check'&&(n.conditions||[]).some(c=>!['actor','target','world'].includes(c.source)||c.ref?.startsWith('timer:')||c.right!=='number'&&(!['actor','target','world'].includes(c.rightSource)||c.right?.startsWith('timer:'))))return issue('玩家行为只检查实际操作玩家与世界的普通数值',n);
      if(n.type==='range'&&(!['actor','target'].includes(n.region?.subject)||n.region?.shape==='sphere'&&!['actor','target','fixed'].includes(n.region.origin)))return issue('玩家行为范围检查实际操作玩家的位置',n);
    }
    const keys=new Set();for(const e of edges){const from=lookup.get(e.from),key=e.from+'/'+e.to+'/'+e.port;if(!from||!lookup.has(e.to)||e.mount||keys.has(key)||from.type==='effect'||!(['check','range'].includes(from.type)?['yes','no'].includes(e.port):e.port==='next'))return issue('玩家行为连线无效；效果卡是末端，检查使用满足／不满足出口');keys.add(key);}
    const incoming=new Set(edges.map(e=>e.to));if(incoming.has(root.id)||nodes.some(n=>n!==root&&!incoming.has(n.id))||topology(b).cycle)return issue('玩家行为需要唯一相连且无循环的入口，请连接所有卡片');
    return null;
  }

function evaluatePlayerBehavior(b,read){
    const error=playerBehaviorError(b),empty={active:[],chosen:[],blocked:[],checks:{},objects:[],scriptErrors:[],behaviorConflicts:[]};
    if(error)return {...empty,error};if(!dependencies.playerMatches(b,read,'actor'))return empty;
    // The graph's target is the rule player; target lists still inspect the real action victim.
    const actorNode=n=>({...n,...(n.playerIdSource==='target'?{playerIdSource:'actor'}:{}),...(n.conditions?{conditions:n.conditions.map(c=>({...c,source:c.source==='target'?'actor':c.source,rightSource:c.rightSource==='target'?'actor':c.rightSource}))}:{}),...(n.region?{region:{...n.region,subject:n.region.subject==='target'?'actor':n.region.subject,origin:n.region.origin==='target'?'actor':n.region.origin}}:{})});
    const arrivals=new Map(),proposals=[],root=b.nodes.find(n=>n.type==='object');arrivals.set(root.id,-1);
    const result={...empty,objects:[{node:root,priority:-1}]};
    for(const n of topology(b).order){let priority=arrivals.get(n.id);if(priority===undefined)continue;result.active.push(n.id);
      if(n.type==='effect'){proposals.push({node:{...n,behaviorDecision:behaviorTargetDecision(n,read)},priority});continue;}
      const yes=n.type==='check'?check(actorNode(n),read):n.type==='range'?inRegion(actorNode(n).region,read):true;
      if(['check','range'].includes(n.type)){result.checks[n.id]=yes;priority=n.priority;}if(yes==null)continue;
      for(const e of b.edges.filter(e=>e.from===n.id&&(e.port==='no'?!yes:yes)))arrivals.set(e.to,Math.max(arrivals.get(e.to)??-Infinity,priority));
    }
    for(const action of behaviorActions.keys){
      const matches=proposals.filter(p=>p.node.behaviorAction===action);if(!matches.length)continue;
      const priority=Math.max(...matches.map(p=>p.priority)),top=matches.filter(p=>p.priority===priority),deny=top.find(p=>p.node.behaviorDecision==='deny');
      if(deny&&top.some(p=>p.node.behaviorDecision==='allow'))result.behaviorConflicts.push({action,nodes:top.map(p=>p.node.id)});
      result.chosen.push(deny||top[0]);
    }
    return result;
  }

function playerSkinConfigured(p){return ['online_random','fixed_player','custom','ysm'].includes(p?.skinSource)||(!p?.skinSource||p.skinSource==='original')&&!!p?.textureAsset;}

function playerSkinPropsError(p){
  const name=v=>typeof v==='string'&&!!v.trim()&&v===v.trim()&&v.length<=128&&!/[\x00-\x1f\x7f-\x9f]/.test(v);
  return p.skinSource==='fixed_player'&&(!p.skinPlayer||!dependencies.validPlayerId(p.skinPlayer)||!!p.textureAsset||!!p.skinModel)||p.skinSource!=='fixed_player'&&!!p.skinPlayer||!['original','online_random','fixed_player','custom','ysm'].includes(p.skinSource||'original')||Object.keys(p).some(k=>!['skinSource','skinPlayer','skinExcludeSelf','skinAvoidRepeat','skinFallback','textureAsset','skinModel','ysmModel','ysmTexture','modelAsset','rotationX','rotationY','rotationZ','visualScale'].includes(k))||p.modelAsset||['rotationX','rotationY','rotationZ'].some(k=>p[k]!==undefined&&Number(p[k])!==0)||p.visualScale!==undefined&&Number(p.visualScale)!==1||p.skinModel!==undefined&&!['wide','slim'].includes(p.skinModel)||p.skinSource==='custom'&&!p.textureAsset||p.skinSource==='online_random'&&!!p.textureAsset||(p.skinSource==='ysm'?(!name(p.ysmModel)||!name(p.ysmTexture??'default')||!!p.textureAsset||!!p.skinModel):!!p.ysmModel||!!p.ysmTexture);
}

function playerDisplayApplies(b){if((b?.nodes||[]).some(n=>n.type==='object')&&!(b?.nodes||[]).some(n=>n.type==='object'&&n.kind==='player')||playerForms(b))return false;if((b?.nodes||[]).some(n=>n.type==='object'&&n.kind==='player')&&(b?.nodes||[]).some(n=>n.type==='effect'&&n.effect==='behavior'&&n.behaviorMode==='timed'))return true;if(playerBehaviorApplies(b)&&(b?.nodes||[]).some(n=>n.type==='script'||n.type==='effect'&&n.effect!=='behavior'))return true;return (b?.nodes||[]).some(n=>n.type==='effect'&&(['glow','value','hide'].includes(n.effect)||n.effect==='appearance'&&playerSkinConfigured(n))||n.type==='object'&&n.kind==='player'&&playerSkinConfigured(n.props));}

function playerDisplayMountsError(n){
    try{const m=n.mounts;(typeof RFTriggerMounts!=='undefined'?RFTriggerMounts:require('../triggers/trigger-mount-engine.cjs')).validate(m);
      if(m?.budget!==undefined||m?.timer?.enabled||m?.range?.enabled&&m.range.mode!=='inside')return '玩家实时显示只支持每日时段与范围内挂载；不累计动作、延迟或按间隔重抽皮肤';
      const r=m?.range?.enabled?m.range.region:null;if(r&&(!['observer','target'].includes(r.subject)||r.shape==='sphere'&&!['observer','target','fixed'].includes(r.origin)))return '玩家显示范围只使用观看者／目标位置，距离原点也可选固定坐标';
    }catch(error){return error.message;}return null;
  }

function playerDisplayNode(n){return n?.type==='effect'&&(['glow','value','hide'].includes(n.effect)||n.effect==='appearance'&&playerSkinConfigured(n));}
function playerViewRefreshTrigger(n){const events=n.events??[n.event];return events.length===1&&['change','sustain'].includes(events[0]);}

function playerDisplayParts(b){
    const nodes=b?.nodes||[],edges=b?.edges||[],roots=nodes.filter(n=>n.type==='object');
    if(roots.length!==1||roots[0].kind!=='player')throw Error('玩家显示需要唯一玩家主卡');
    const root=roots[0],map=new Map(nodes.map(n=>[n.id,n])),parents=new Map(),modes=new Map([[root.id,1]]),visual=new Set(),actual=new Set(),controls=new Set(),eventDisplays=new Set();
    for(const e of edges){if(!map.has(e.from)||!map.has(e.to))throw Error('玩家画板连线无效');if(['effect','script'].includes(map.get(e.from).type))throw Error('效果与代码必须是末端输出');if(!parents.has(e.to))parents.set(e.to,[]);parents.get(e.to).push(e.from);}
    if(parents.has(root.id)||nodes.some(n=>n!==root&&!parents.has(n.id)))throw Error('玩家显示需要唯一相连入口，请连接所有卡片');
    const sorted=topology(b);if(sorted.cycle)throw Error('玩家画板存在循环');
    const gate=n=>n.type==='function'||n.type==='trigger'&&(n.events!==undefined||!['change','sustain'].includes(n.event)||n.mounts?.timer?.enabled);
    for(const n of sorted.order){const mode=gate(n)?2:modes.get(n.id)||1;modes.set(n.id,mode);for(const e of edges)if(e.from===n.id)modes.set(e.to,(modes.get(e.to)||0)|mode);}
    const ancestors=id=>{const ids=new Set(),todo=[id];while(todo.length){const next=todo.pop();if(ids.has(next))continue;ids.add(next);todo.push(...parents.get(next)||[]);}return ids;};
    if(playerSkinConfigured(root.props))visual.add(root.id);
    for(const n of nodes)if(['effect','script'].includes(n.type)){
      if(n.type==='effect'&&n.effect==='hide'&&(n.hideMode||'condition')==='condition'){
        for(const id of ancestors(n.id)){const node=map.get(id);
          if(node.type==='function'||node.type==='trigger'&&!playerViewRefreshTrigger(node))throw Error('实体隐藏按观看者与目标的条件更新，触发卡可选数值改变或持续检查');
          visual.add(id);
        }
        continue;
      }
      if(n.type==='effect'&&n.effect==='behavior'&&n.behaviorMode!=='timed'){for(const id of ancestors(n.id))controls.add(id);continue;}const display=playerDisplayNode(n),mode=modes.get(n.id);if(display&&mode===3)throw Error('同一显示卡不能同时接实时与事件路径，请复制成两张显示卡分别连接');
      const to=display&&mode===1&&n.effect!=='hide'?visual:actual;for(const id of ancestors(n.id))to.add(id);if(display&&to===actual)eventDisplays.add(n.id);
      if(to===actual&&!((['screen','voice','game_sound'].includes(n.effect)&&(n[n.effect!=='screen'?'voiceMode':'screenMode']||'condition')==='condition'&&n.mediaMode!=='stop'))){const seen=new Set(),todo=[[n.id]];while(todo.length){const path=todo.pop(),id=path.at(-1);if(seen.has(id))continue;seen.add(id);const current=map.get(id);if(current.type==='trigger'||current.type==='function'&&current.ability==='tick')continue;if(current===root){
        const route=[...path].reverse(),label=id=>{const node=map.get(id);return (node.name||({object:'对象卡',check:'检查卡',effect:'效果卡',script:'代码卡'}[node.type]||node.type))+(node.effect==='status'&&node.text?'（'+node.text+'）':'');};
        const error=Error('这条分支没有经过触发卡：'+route.map(label).join(' → ')+'。其他分支的触发卡不会触发它；请在这条连线上明确触发方式。');Object.assign(error,{code:'player-trigger-path',nodeId:n.id,path:route});throw error;
      }for(const parent of parents.get(id)||[])todo.push([...path,parent]);}}
    }
    if(new Set([...visual,...actual,...controls]).size!==nodes.length)throw Error('玩家画板含没有输出的卡片，请连接效果或移除未使用分支');
    const slice=(ids,part)=>ids.size?{...b,_playerPart:part,nodes:nodes.filter(n=>ids.has(n.id)),edges:edges.filter(e=>ids.has(e.from)&&ids.has(e.to))}:null;
    const behavior=slice(controls,'behavior');if(behavior)behavior.nodes=behavior.nodes.map(n=>n.type==='object'?{...n,props:{}}:n);return {visual:slice(visual,'visual'),actual:slice(actual,'actual'),behavior,eventDisplays,visualIds:visual,actualIds:actual};
  }

function playerDisplayMode(b,n){if((b?.nodes||[]).some(o=>o.type==='object'&&o.kind==='item')&&playerDisplayNode(n))return 'event';try{const p=playerDisplayParts(b);return p.actualIds.has(n.id)?p.visualIds.has(n.id)?'shared':'event':'realtime';}catch{return 'unknown';}}

function playerTriggerPathIssue(b){if(!playerDisplayApplies(b)||b._playerPart)return null;try{playerDisplayParts(b);}catch(error){if(error.code==='player-trigger-path')return {kind:'error',code:error.code,a:error.nodeId,path:error.path,message:error.message};}return null;}

function playerDisplayError(b){return playerDisplayIssue(b)?.message??null;}
function playerDisplayIssue(b){
    if(playerForms(b)){const message=playerFormsError(b);return message?issue(message):null;}
    if(!playerDisplayApplies(b)||b._playerPart)return null;
    try{
      for(const n of b.nodes)if(n.type==='effect'&&n.effect==='appearance'&&playerSkinConfigured(n)){
        const p=Object.fromEntries(['skinSource','skinPlayer','skinExcludeSelf','skinAvoidRepeat','skinFallback','textureAsset','skinModel','ysmModel','ysmTexture','modelAsset','rotationX','rotationY','rotationZ','visualScale'].filter(k=>n[k]!==undefined).map(k=>[k,n[k]]));
        if(playerSkinPropsError(p))return issue('皮肤来源不能混用；自定义图片需要有效素材，YSM 需要已安装的模型 ID 与贴图名称');
      }
      const p=playerDisplayParts(b),root=b.nodes.find(n=>n.type==='object'),props=root.props||{};
      if(playerSkinPropsError(props)||Object.keys(root.values||{}).length||Object.keys(b.values||{}).length)return issue('玩家显示主卡或画板的自定义外观／初始化配置尚未接通');
      if(root.slots?.length)return issue('玩家主卡不是容器，不能忽略库存');
      if(b.nodes.length>256||b.edges.length>1024)return issue('玩家画板超过 256 张卡或 1024 条连接');
      if(p.behavior){const error=playerBehaviorIssue(p.behavior);if(error)return error;}if(p.visual){const error=purePlayerDisplayIssue(p.visual);if(error)return error;}
      if(p.actual){
        for(const n of p.actual.nodes){
          if(n.type==='check'&&(n.conditions||[]).some(c=>!['actor','target','world'].includes(c.source)||c.right!=='number'&&!['actor','target','world'].includes(c.rightSource)))return issue('实际事件只检查本次规则玩家与世界，不借用观看者条件',n);
          for(const r of [n.region,n.mounts?.range?.enabled&&n.mounts.range.region].filter(Boolean))if(!['actor','target'].includes(r.subject)||r.shape==='sphere'&&!['actor','target','fixed'].includes(r.origin))return issue('实际事件范围只使用本次规则玩家或固定位置，不借用观看者',n);
          if(n.type==='trigger'&&(n.watches||[]).some(w=>!['actor','target','world'].includes(w.source)))return issue('实际事件不监听观看者或本对象的数值',n);
          if(n.type==='function'&&n.ability!=='tick')return issue('玩家主卡只挂载定时功能；实际动作请选择触发卡',n);
          if(n.type==='effect'){
            if(n.effect==='behavior'){
              if(n.behaviorMode!=='timed'||!behaviorActions.keys.includes(n.behaviorAction)||!['allow','deny'].includes(n.behaviorDecision)||!['actor','target'].includes(n.target)||!Number.isSafeInteger(n.behaviorTicks??200)||(n.behaviorTicks??200)<1)return issue('定时行为需要有效动作、规则玩家和正整数持续 tick',n);
              const error=behaviorTargetsError(n);if(error)return issue(error,n);
            }
            else if(playerDisplayNode(n)){if(n.target!=='target')return issue('玩家显示作用于目标玩家；事件流程里就是本次规则玩家',n);if(n.effect==='appearance'&&((n.range||'loaded')!=='loaded'||n.requireSight))return issue('随机皮肤不使用视锥或遮挡开关',n);if(!Number.isSafeInteger(n.displayTicks??200)||(n.displayTicks??200)<0)return issue('事件显示保持 tick 必须是非负安全整数',n);}
            else if(!['add','set','grant','remove','revoke','status','buff','native_value','attribute','damage','heal','audio','video','animation','scene_entry','image','bgm','media_control','screen','voice','game_sound'].includes(n.effect)||!['actor','target','world'].includes(n.target))return issue('混合画板包含尚未接通的实际效果或作用对象',n);
          }
        }
        const error=scriptFlowError(p.actual)||sustainedError(p.actual)||periodicCombinationError(p.actual)||triggerChainIssues(p.actual)[0]?.message;if(error)return issue(error);
      }
      return null;
    }catch(error){return {...issue(error.message),...(error.nodeId?{a:error.nodeId}:{}),...(error.path?{path:error.path}:{})};}
  }

function purePlayerDisplayError(b){return purePlayerDisplayIssue(b)?.message??null;}
function purePlayerDisplayIssue(b){
    const nodes=b?.nodes||[];if(!playerDisplayApplies(b))return null;
    const objects=nodes.filter(n=>n.type==='object');
    if(objects.length!==1||objects[0].kind!=='player')return issue('玩家显示需要唯一玩家主卡；物品／生物等对象上的显示尚未接通');
    const props=objects[0].props||{};if(playerSkinPropsError(props)||Object.keys(objects[0].values||{}).length||Object.keys(b.values||{}).length)return issue('玩家显示主卡或画板的自定义外观／初始化配置尚未接通，不会忽略这些配置');
    if(objects[0].slots?.length)return issue('玩家显示主卡不是容器，不能忽略其中配置的物品');
    if(nodes.length>256||(b.edges||[]).length>1024)return issue('玩家显示流程最多 256 张卡、1024 条连接');
    for(const n of nodes){
      if(n.type==='effect'&&(!(['glow','value','hide'].includes(n.effect)||n.effect==='appearance'&&playerSkinConfigured(n))||n.target!=='target'))return issue('玩家显示目前只输出目标玩家的隐藏／发光／数值／皮肤；混合实际数值、药水或其他效果尚未接通，请保留为独立事件流程',n);
      if(n.type==='effect'&&n.effect==='appearance'&&((n.range||'loaded')!=='loaded'||n.requireSight))return issue('随机皮肤请用前置检查／范围卡决定资格；皮肤效果本身不使用视锥或遮挡开关',n);
      if(['script','function'].includes(n.type))return issue('玩家显示尚未接通代码／功能卡，不会仅发布其中的显示部分',n);
      if(n.type==='trigger'){
        if(!playerViewRefreshTrigger(n))return issue('条件显示实时更新，请选择单个数值改变或持续检查事件',n);
        const mountsError=playerDisplayMountsError(n);if(mountsError)return issue(mountsError,n);
      }
      if(n.type==='check'&&n.playerId&&!['observer','target'].includes(n.playerIdSource||'actor'))return issue('实时显示的 ID 锁定请选择目标玩家或观察者，不存在历史发起者',n);
      if(n.type==='check'&&(n.conditions||[]).some(c=>!['observer','target','world'].includes(c.source)||!['has','missing'].includes(c.op)&&c.right!=='number'&&!['observer','target','world'].includes(c.rightSource)))return issue('玩家显示只读取观看者、目标玩家和世界数值，不存在历史事件发起者',n);
      if(n.type==='range'&&(!['observer','target'].includes(n.region?.subject)||n.region?.shape==='sphere'&&!['observer','target','fixed'].includes(n.region.origin)))return issue('玩家显示范围只使用观看者／目标位置，距离原点也可选固定坐标',n);
    }
    const incoming=new Set((b.edges||[]).map(e=>e.to));if(incoming.has(objects[0].id)||nodes.some(n=>n!==objects[0]&&!incoming.has(n.id)))return issue('玩家显示需要唯一相连入口，请连接所有卡片；未连接草稿不会被静默忽略');
    return null;
  }

function sustainedError(b){
    if(dependencies.playerInventoryApplies?.(b))return dependencies.playerInventoryError(b);if(playerBehaviorApplies(b))return playerBehaviorError(b);
    const triggers=b?.nodes?.filter(n=>n.type==='trigger')||[],nodes=new Map((b?.nodes||[]).map(n=>[n.id,n]));
    if(b._playerPart!=='actual'&&playerDisplayApplies(b))return b._playerPart==='visual'?purePlayerDisplayError(b):playerDisplayError(b);
    for(const t of triggers.filter(n=>n.event==='sustain')){
      const owners=new Set(),seen=new Set(),pending=[t.id];while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);for(const edge of b.edges.filter(e=>e.to===id)){const parent=nodes.get(edge.from);if(parent?.type==='object')owners.add(parent.kind);else if(parent)pending.push(parent.id);}}
      const entity=owners.size===1&&owners.has('entity'),block=owners.size===1&&owners.has('block'),item=owners.size===1&&owners.has('item'),global=owners.size===1&&[...owners].every(k=>['player','world'].includes(k));
      if(t.events||t.mounts?.timer?.enabled||t.mounts?.range?.enabled&&t.mounts.range.mode!=='inside')return '持续检查可挂范围内检查与独立每日时段，不使用事件组合或另一个定时器';
      if(!entity&&!block&&!item&&!global)return '持续检查需要明确的玩家、物品、生物或方块入口';
      const mode=t.players?.mode||'none';if((entity||block)&&!['range','none'].includes(mode))return '持续检查没有使用者，请选择范围内玩家或仅本对象与世界';
      const branch=new Set(),queue=[t.id];while(queue.length){const id=queue.pop();if(branch.has(id))continue;branch.add(id);for(const edge of b.edges.filter(e=>e.from===id))queue.push(edge.to);}
      if(global&&b.scope==='world'&&[...new Set([...seen,...branch])].map(id=>nodes.get(id)).some(n=>n?.type==='effect'&&(n.target!=='world'||n.effect==='status')||n?.region||n?.mounts?.range?.enabled||(n?.conditions||[]).some(c=>c.source!=='world'||c.right!=='number'&&c.rightSource!=='world')))return '世界独立持续状态只能使用世界数值；玩家状态和位置需要选择在线玩家执行';
      if(item&&[...new Set([...seen,...branch])].map(id=>nodes.get(id)).some(n=>n?.type==='check'&&(n.conditions||[]).some(c=>['target','observer'].includes(c.source)||c.right!=='number'&&['target','observer'].includes(c.rightSource))||n?.type==='range'&&(['target','observer'].includes(n.region?.subject)||n.region?.shape==='sphere'&&['target','observer'].includes(n.region.origin))))return '物品持续状态没有命中目标或观看者，请使用实际持有人、自身与世界';
      if([...branch].map(id=>nodes.get(id)).some(n=>n?.type==='effect'&&(!(['status','buff'].includes(n.effect)||(['screen','voice','game_sound'].includes(n.effect)&&(n[n.effect!=='screen'?'voiceMode':'screenMode']||'condition')==='condition'&&n.mediaMode!=='stop')&&['actor','target'].includes(n.target))||!n.enabled||!(entity||block?(n.target==='self'&&(entity||n.effect==='buff')||n.target==='target'&&mode==='range'||n.target==='world'&&n.effect==='buff'):item?(n.target==='actor'||n.effect==='buff'&&['self','world'].includes(n.target)):(['actor','target'].includes(n.target)||n.target==='world'&&n.effect==='buff')))))return '持续检查仅续加所选对象状态；方块／世界只能使用临时数值状态，普通数值操作和清除请使用实际事件或间隔 tick';
    }
    return null;
  }
  return {playerBehaviorApplies,behaviorTargetsError,behaviorTargetDecision,playerBehaviorError,playerBehaviorIssue,evaluatePlayerBehavior,playerSkinConfigured,playerSkinPropsError,playerDisplayApplies,playerDisplayMountsError,playerDisplayNode,playerDisplayParts,playerDisplayMode,playerTriggerPathIssue,playerDisplayError,playerDisplayIssue,purePlayerDisplayError,sustainedError};
};
if(typeof module!=='undefined'&&module.exports)module.exports=RFGraphPlayerRules;
