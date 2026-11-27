  const cStatusPresets=RFNativeStatuses.presets;
  function cEffectTargets(n){if(['native_value','attribute','damage','heal'].includes(n.effect))return RFGraph.globalCombination(cBoard())?[['actor','本次规则选中的玩家']]:[['actor','操作玩家（事件发起者）'],['target',cEventTargetLabel(n)],...(cBoard().kind==='entity'?[['self','此生物自身']]:[])];if(['audio','video','animation','scene_entry','image','bgm','media_control','voice','screen','game_sound'].includes(n.effect))return RFGraph.globalCombination(cBoard())?[['actor','本次规则选中的玩家']]:[['actor','操作玩家（事件发起者）'],['target','本次选中的目标玩家']];if(RFGraph.playerDisplayNode(n)&&cBoard().nodes.some(o=>o.type==='object'&&o.kind==='item'))return [['actor','操作玩家（事件发起者）']];if(RFGraph.playerDisplayNode(n))return [['target',RFGraph.playerDisplayMode(cBoard(),n)==='event'?'本次规则选中的玩家':'被观察的目标玩家']];if(n.effect==='inventory')return [['actor','该玩家的背包和装备']];if(n.effect==='behavior')return [['actor','实际操作的玩家']];if(RFGraph.globalCombination(cBoard()))return [[n.target==='target'?'target':'actor','本次规则选中的玩家'],...(n.effect==='status'?[]:[['world','当前世界']])];return Object.entries(cSources).map(([key,label])=>[key,key==='target'?cEventTargetLabel(n):label]).filter(([k])=>n.effect!=='status'||['target','actor','observer'].includes(k)||k==='self'&&cBoard().kind==='entity');}
  function cEventTargetLabel(n){
    const {nodes=[],edges=[]}=cBoard()||{},seen=new Set(),events=new Set(),todo=n?.id?[n.id]:[];
    while(todo.length){const id=todo.pop();if(seen.has(id))continue;seen.add(id);const card=nodes.find(x=>x.id===id);if(card?.type==='trigger')for(const event of card.events||[card.event])events.add(event);for(const edge of edges)if(edge.to===id)todo.push(edge.from);}
    const names={attack:'被命中的玩家／生物',potion_hit:'药剂命中的玩家／生物',potion_pulse:'滞留药剂影响的玩家／生物',hurt:'受伤的玩家（本人）',potion_drink:'饮用药剂的玩家（本人）'};
    return events.size===1&&names[[...events][0]]||'本次动作提供的目标（如被攻击者）';
  }
  function cEffectTargetHelp(n){
    let text;
    if(RFGraph.playerDisplayNode(n))text=RFGraph.playerDisplayMode(cBoard(),n)==='event'?'显示附在本次规则选中的玩家身上（动作发起者，或定时规则选出的玩家）。下方“哪些观看者能看见”决定谁能看到，不会把实际状态加给观看者。':'显示附在被观察的玩家身上。前面的检查可以读取观看者数值；“谁在看”和“显示在谁身上”是两个人，不会因为看见就承受实际效果。';
    else if(n.effect==='behavior')text='限制的是亲自执行该动作的玩家；白名单／黑名单检查他准备操作的目标。';
    else if(n.effect==='inventory')text='切换本次规则玩家自己的背包和装备，不切换观看者的背包。';
    else if(n.target==='actor')text='谁发起动作，就对谁产生效果；不是对他攻击或看见的另一人。定时规则由规则的玩家选择方式提供此角色。';
    else if(n.target==='observer')text='作用于正在观看画面的玩家，而不是被观看者。只有提供观看者上下文的流程可以使用；单纯发生一个事件不会自动选出观看者。';
    else if(n.target==='world')text='修改当前世界的数值或状态，不修改任何玩家或本物品的同名数值。';
    else if(n.target==='self')text='修改这条流程所属的实际物品、已放置方块或生物自身；不是使用它的玩家。';
    else if(RFGraph.globalCombination(cBoard()))text='指本次规则正在处理的玩家：动作发起者，或定时／范围规则选中的玩家，不是任意在线玩家。';
    else text='由前面真实触发事件提供：攻击时是被命中者，药剂命中时是受影响者，受伤／饮用时是本人。普通物品右键空气通常没有这个目标，也不会自动选择准星前的人。要给特定玩家或大家，请选“指定玩家”或“全部在线玩家”。没有此目标的流程不能借用另一名玩家；多入口共用此卡时，各入口使用各自的目标。';
    return `<p class="rf-c-target-help" data-c-target-help>${text}</p>`;
  }
  const cBehaviorActions=RFGraph.behaviorActions.labels;
  function cBehaviorEditor(n){
    const deathHelp=n.behaviorAction==='death'&&n.behaviorDecision==='deny'
      ? '<p>拦截时生命归零会留下半颗心。要额外回血或修改数值，可在「死亡已拦截」触发卡后添加效果。</p>' : '';
    return cBehaviorControlsEditor(n)+deathHelp+(typeof cStatusPresentationEditor==='function'?cStatusPresentationEditor(n):'');
  }
  function cBehaviorControlsEditor(n){
    return `<div class="rf-c-effect-columns"><label>动作<select data-c-field="behaviorAction">${opts(Object.entries(cBehaviorActions),n.behaviorAction)}</select></label><label>权限<select data-c-field="behaviorDecision">${opts([['deny','禁止'],['allow','允许']],n.behaviorDecision)}</select></label></div><label>持续方式<select data-c-field="behaviorMode">${opts([['condition','随检查条件生效'],['timed','触发后计时']],n.behaviorMode||'condition')}</select></label>${n.behaviorMode==='timed'?`<label>持续时间（秒）<input type="number" min="0.05" step="0.05" data-c-behavior-seconds value="${(n.behaviorTicks??200)/20}"></label>` : ''}${cBehaviorTargetsEditor(n)}<details class="rf-c-effect-help"><summary>控制说明</summary><p>随条件：玩家主卡 → 检查卡 → 玩家行为，不需要额外触发卡；条件失效只撤下这条控制。触发后计时：可以从物品的食用等功能出口直接连接，也可以连接玩家规则的吃完等触发；对实际操作玩家生效，通过检查后保持指定时间，再次触发刷新时间；计时中不会因检查数值改变而提前解除。其他规则的限制继续生效。允许只解除本 Mod 的限制，不越过其他保护。</p><p>使用物品是总开关；食用、饮用、丢弃可以分别限制。禁止食用不会阻止开箱。右键操作方块包括开箱、按钮等，放置方块另行控制。目标名单按真实注册 ID 判断。</p><p>移动只限制水平位移；跳跃只限制地面起跳。疾跑与潜行单独设置。攻击接触禁止时近战选不中目标，箭等投射物穿过，不等于爆炸或范围伤害免疫。</p></details>`;
  }
  function cBehaviorTargetsEditor(n){
    const category=RFGraph.behaviorActions.target(n.behaviorAction);if(category==='none')return '';
    const player=RFGraph.behaviorActions.entity(n.behaviorAction),refs=model.variables.filter(v=>v.domain==='player').map(v=>[v.id,variableLabel(v.id)]);
    const label=({entity:'实体',player:'玩家',item:'物品',block:'方块'})[category],placeholder=({entity:'minecraft:zombie',player:'minecraft:player',item:'minecraft:apple',block:'minecraft:stone, minecraft:chest'})[category];
    const active=['whitelist','blacklist'].filter(key=>n.behaviorTargets?.[key]?.enabled).length;
    return `<details class="rf-c-effect-lists"><summary>目标白名单 / 黑名单${active?' · '+active+' 项启用':''}</summary>${['whitelist','blacklist'].map(key=>{
      const g=n.behaviorTargets?.[key]||{enabled:false,ids:[],conditions:[],mode:'all'};
      return `<section class="rf-c-effect-list"><label class="rf-check"><input type="checkbox" data-c-behavior-list="${key}" data-field="enabled" ${g.enabled?'checked':''}>${key==='whitelist'?'只允许白名单目标':'排除黑名单目标'}</label>${g.enabled?`${n.behaviorAction==='hurt_player'&&!g.ids.length?'':`<label>${label} ID<textarea data-c-behavior-list="${key}" data-field="ids" rows="2" placeholder="${placeholder}">${esc(g.ids.join('\n'))}</textarea></label>`}${player||g.conditions.length?`${g.conditions.length?`<label>目标玩家数值条件<select data-c-behavior-list="${key}" data-field="mode">${opts([['all','全部满足'],['any','任一满足']],g.mode||'all')}</select></label>`:''}${g.conditions.map((c,i)=>`<div class="rf-c-condition"><label>目标玩家数值<select data-c-behavior-list="${key}" data-row="${i}" data-field="ref">${opts(refs,c.ref)}</select></label><select data-c-behavior-list="${key}" data-row="${i}" data-field="op" aria-label="名单比较方式">${opts(comparisons,c.op)}</select>${cBehaviorRightEditor(c,key,i,refs)}<button data-c-behavior-remove="${key}" data-row="${i}">删除条件</button></div>`).join('')}${player?`<button data-c-behavior-add="${key}">＋ 目标数值条件</button>`:'<p>此能力只支持 ID，请删除原来的玩家数值条件。</p>'}`:''}`:''}</section>`;
    }).join('')}<p>白名单圈定允许目标，黑名单优先排除。取消勾选即停用，内容保留。空白名单不放行任何目标。</p></details>`;
  }
  function cBehaviorRightEditor(c,key,i,refs){
    if(['has','missing'].includes(c.op))return '';
    const attrs=`data-c-behavior-list="${key}" data-row="${i}"`;
    return `<select ${attrs} data-field="rightKind" aria-label="名单比较对象">${opts([['number','填写数字'],['ref','目标的另一项数值']],c.right==='number'?'number':'ref')}</select>`+(c.right==='number'?`<input type="number" step="any" ${attrs} data-field="value" value="${c.value}" aria-label="名单比较数字">`:`<select ${attrs} data-field="right" aria-label="目标右侧数值">${opts(refs,c.right)}</select>`);
  }
  cRead.behaviorTargetId=action=>action==='hurt_player'?'minecraft:player':cBoard().behaviorTargetId||(RFGraph.behaviorActions.entity(action)?'minecraft:player':RFGraph.behaviorActions.target(action)==='item'?'minecraft:apple':'minecraft:stone');
  cRead.behaviorTargetPlayer=action=>RFGraph.behaviorActions.entity(action)&&cRead.behaviorTargetId(action)==='minecraft:player'&&cTargetPlayer()!=='entity';
  document.addEventListener('change',event=>{
    const el=event.target;
    if(el.hasAttribute('data-c-behavior-seconds')){
      event.stopImmediatePropagation();const n=cCurrent(),seconds=numberFrom(el),ticks=seconds===null?NaN:seconds*20;
      if(n?.effect!=='behavior')return;
      const rounded=Math.round(ticks);
      if(!Number.isSafeInteger(rounded)||rounded<1||Math.abs(rounded-ticks)>0.000001){el.setCustomValidity('请输入正数秒，最小精度 0.05 秒（1 tick）');el.reportValidity();return;}
      el.setCustomValidity('');cCommit(()=>n.behaviorTicks=rounded,true);return;
    }
    if(el.hasAttribute('data-c-behavior-preview-id')){event.stopImmediatePropagation();cCommit(()=>cBoard().behaviorTargetId=el.value.trim());return;}
    const key=el.dataset.cBehaviorList;if(!key)return;event.stopImmediatePropagation();const n=cCurrent();if(n?.effect!=='behavior')return;
    const field=el.dataset.field,value=el.type==='checkbox'?el.checked:el.type==='number'?numberFrom(el):el.value;if(value===null)return;
    cCommit(()=>{const t=n.behaviorTargets??={},g=t[key]??={enabled:false,ids:[],conditions:[],mode:'all'};if(el.dataset.row!==undefined){const c=g.conditions[Number(el.dataset.row)];if(!c)return;if(field==='rightKind'){c.right=value==='number'?'number':model.variables.find(v=>v.domain==='player')?.id||'number';c.rightSource='target';}else c[field]=value;if(field==='value'){c.right='number';c.rightSource='target';}}
      else {g[field]=field==='ids'?[...new Set(value.split(/[,，\s]+/).filter(Boolean))]:value;if(field==='enabled'&&value&&key==='blacklist'&&!t.whitelist?.enabled)n.behaviorDecision='allow';}});
  },true);
  document.addEventListener('click',event=>{
    const el=event.target.closest('[data-c-behavior-add],[data-c-behavior-remove]');if(!el)return;event.stopImmediatePropagation();const key=el.dataset.cBehaviorAdd||el.dataset.cBehaviorRemove,n=cCurrent();if(n?.effect!=='behavior')return;
    const first=model.variables.find(v=>v.domain==='player');if(el.dataset.cBehaviorAdd&&!first){announce('先在数据库创建玩家分区的数值');return;}
    cCommit(()=>{const g=(n.behaviorTargets??={})[key]??={enabled:true,ids:[],conditions:[],mode:'all'};if(el.dataset.cBehaviorAdd)g.conditions.push({source:'target',ref:first.id,op:'has',right:'number',rightSource:'target',value:0});else g.conditions.splice(Number(el.dataset.row),1);});
  },true);
  function cBehaviorPreview(){
    const result=RFGraph.evaluate(cBoard(),cRead);if(result.error){cLastResult='未模拟：'+result.error;}else{
      cLastResult=Object.entries(cBehaviorActions).map(([action,label])=>{const output=result.chosen.find(p=>p.node.behaviorAction===action),conflict=result.behaviorConflicts?.some(c=>c.action===action);return label+'：'+(conflict?'同级冲突，禁止':output?output.node.behaviorDecision==='deny'?'禁止':'解除本 Mod 的限制':'无匹配，保持原生行为');}).join('；')+'。只读判断，未改变数值或保存资格。';
    }announce(cLastResult);cPreview();
  }
  function cStatusKindEditor(n){return cBuffCategoryEditor(n);}
  function cStatusEditor(n){const custom=!cStatusPresets.some(([id])=>id===n.text);return `<label>状态<select data-c-status-preset>${opts([...cStatusPresets,['custom','其他效果 ID']],custom?'custom':n.text)}</select></label>${custom?cField('效果 ID','text',n.text):''}`;}
  function cStatusHelp(n){return n.effect==='status'?'<p>高等级优先，同等级延长；清除会移除此类型的全部来源。等级 1 就是力量 I。世界、物品数值请选择自定义状态。</p>':n.effect==='buff'?'<p>同 ID 刷新，不同 ID 叠加。到期移除修正，基础值不变，只影响已绑定数值。</p>':'';}
  function cNativeActive(f,now){if(!f)return null;const hidden=cNativeActive(f.hidden,now);return f.until>now?{...f,hidden}:hidden;}
  function cNativeMerge(old,next){if(!old)return next;old={...old};if(next.value>old.value){if(next.until<old.until)old.hidden={...old};old.value=next.value;old.until=next.until;}else if(next.until>old.until){if(next.value===old.value)old.until=next.until;else old.hidden=cNativeMerge(old.hidden,next);}return old;}
  function cExpireTimed(){const now=model.canvas.simClock||0;for(const name of ['buffs','statuses','behaviors'])for(const [key,f] of Object.entries(model.canvas[name]||{})){const active=name==='statuses'?cNativeActive(f,now):f.until>now?f:null;if(active)model.canvas[name][key]=active;else delete model.canvas[name][key];}}
  function cTimedSummary(){const now=model.canvas.simClock||0;return ['buffs','statuses','behaviors'].flatMap(name=>Object.values(model.canvas[name]||{}).map(f=>name==='statuses'?cNativeActive(f,now):f).filter(f=>f&&f.until>now).map(f=>`<p>生效状态：${esc(f.id)} · ${esc(f.owner)} · ${f.value} · 剩余 ${f.until-now} tick</p>`)).join('');}
  function cApplyBehaviorEffect(n,lines){
    if(n.behaviorMode!=='timed'){lines.push(n.name+'：随检查条件控制');return;}
    const ticks=n.behaviorTicks??200,now=model.canvas.simClock||0;
    if(!Number.isSafeInteger(ticks)||ticks<1||!Number.isSafeInteger(now+ticks))throw Error('定时行为需要有效持续时间');
    const owner=cBuffOwner(n.target),key=JSON.stringify([owner,cBoard().id,n.id]);
    (model.canvas.behaviors??={})[key]={id:(n.behaviorDecision==='allow'?'允许':'禁止')+(cBehaviorActions[n.behaviorAction]||n.behaviorAction),owner,value:'',until:now+ticks};
    lines.push(n.name+'：'+(n.behaviorDecision==='allow'?'允许':'禁止')+(cBehaviorActions[n.behaviorAction]||n.behaviorAction)+'，保持 '+ticks/20+' 秒；本卡再次触发刷新计时');
  }
  function cBuffEditor(n){return `${cField('自定义效果 ID','text',n.text)}<label>数值<select data-c-field="ref">${cRefOptions(n.target,n.ref)}</select></label><div class="rf-c-effect-columns">${cField('临时增减','value',n.value,'number')}${cField('持续 tick','duration',n.duration??200,'number')}</div><label class="rf-check"><input type="checkbox" data-c-field="enabled" ${n.enabled?'checked':''}>给予状态（取消则清除）</label>`;}
  function cGrantEditor(n){return `${n.effect==='grant'?`<label class="rf-check"><input type="checkbox" data-c-field="temporary" ${n.temporary?'checked':''}>临时给予，允许之后按来源收回</label>`:''}${cField('给予来源标记（成对填写相同标记）','grantKey',n.grantKey||'')}<p>${n.effect==='revoke'?'只收回这一来源新给予的数值，已有数值不会删除。':'已有数值保持原样，不会重复给予。'}旧维度规则留空时沿用原来的维度来源。</p>`;}
  function cBuffOwner(source){return source==='self'?'self:'+cBoard().id:cRead.resolveTarget(source);}
  function cBuffValue(source,ref,base){if(!Number.isFinite(base))return base;const now=model.canvas?.simClock||0,owner=cBuffOwner(source);let value=base;for(const f of Object.values(model.canvas?.buffs||{}))if(f.owner===owner&&f.ref===ref&&f.until>now)value+=f.value;return RFVariableBounds.clamp(model.variables?.find(v=>v.id===ref),value);}
  function cApplyTimedEffect(n,lines){
    if(n.effect==='status'&&!cEffectTargets(n).some(([key])=>key===n.target))throw Error(n.name+'：原版状态仅支持玩家或生物');
    const duration=n.duration??200;if(!Number.isSafeInteger(duration)||duration<=0)throw Error(n.name+'：持续 tick 必须为可精确表示的正整数');
    if(!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(n.text))throw Error(n.name+'：请填写完整效果 ID');
    if(n.effect==='status'&&(!Number.isInteger(n.value)||n.value<1||n.value>256||duration>2147483647))throw Error('原生药水格式需要等级 1–256，持续 tick 不超过 2147483647；不会自动截断');
    const owner=cBuffOwner(n.target),key=JSON.stringify([owner,n.effect,n.text]);const registry=model.canvas[n.effect==='buff'?'buffs':'statuses']??={};
    if(!n.enabled){delete registry[key];lines.push(n.name+'：已移除 '+n.text);return;}
    if(n.effect==='buff'&&!Object.hasOwn(cBag(n.target,n.ref),n.ref))throw Error(n.name+'：数值未绑定，本次输出全部撤销');
    const until=(model.canvas.simClock||0)+duration;if(!Number.isSafeInteger(until))throw Error('持续时间溢出');
    const next={owner,ref:n.ref,value:n.value,until,id:n.text};registry[key]=n.effect==='status'?cNativeMerge(cNativeActive(registry[key],model.canvas.simClock||0),next):next;lines.push(n.name+'：'+n.text+'，持续 '+duration+' tick'+(n.effect==='buff'?'，数值修正 '+n.value:'，按原版高等级优先合并'));
  }
  function cScriptEditor(n){
    // Access declarations live in the code; opening a legacy card never changes its grants.
    return `<label>JavaScript 代码<textarea data-c-script-source rows="15" spellcheck="false" style="font-family:monospace">${esc(n.source)}</textarea></label>
      <div class="rf-actions"><button data-c-action="script-check">检查语法</button><button data-c-action="script-publish">检查并使用此代码</button></div>
      <p role="status" data-c-keep-visible>${esc(n.scriptMessage||'尚未检查')} · ${n.published?(n.enabled?'已有使用中的代码':'旧代码处于停用状态，请检查并使用'):'尚未使用代码'}</p>`;
  }
  function cScriptUsage(n,id){return n.source?.includes(id)||n.published?.includes(id)||Object.values(n.permissions||{}).some(p=>(p.read||[]).includes(id)||(p.write||[]).includes(id));}
  function cScriptSnapshot(){return Object.fromEntries(Object.keys(cSources).map(source=>[source,Object.fromEntries(cRefs(source).map(v=>[v.id,cRead(source,v.id)]).filter(([,value])=>Number.isFinite(value)))]));}
  function cScriptDomains(){return {actor:'player',observer:'player',world:'world',target:cTargetPlayer()==='entity'?'entity':'player',self:cBoard().kind||cBoard().nodes.find(n=>n.type==='object')?.kind||'item'};}
  cRead.scriptActions=()=>[];
  let cScriptBusy=false;
  // The game merges complete world plans across one selected-player clock batch. Do not
  // silently retain A's code result merely because B used the same output card/index.
  function cScriptWorldBatch(evaluations){
    const accepted=new Map(),claimed=new Set(),prepared=[];
    const key=n=>n.target!=='world'?null:n.effect==='buff'?'modifiers':['add','set','grant','remove','revoke'].includes(n.effect)?'value:'+n.ref:null;
    const owner=cRead.resolveTarget('world'),now=model.canvas.simClock||0;
    const initialBuffs=Object.values(model.canvas.buffs||{}).filter(f=>f.owner===owner&&f.until>now);
    const buffSignature=values=>JSON.stringify([...values].sort((a,b)=>a.id.localeCompare(b.id)).map(f=>[f.id,f.ref,f.value,f.until]));
    for(const evaluation of evaluations){
      if(evaluation.result.blocked?.length||evaluation.result.scriptErrors?.length)throw Error('本轮存在冲突或代码错误；代码定时整批未执行');
      const plans=new Map(),before=new Map(),buffs=new Map(initialBuffs.map(f=>[f.id,{...f}]));
      for(const {node:n} of evaluation.result.chosen){
        const k=key(n);if(k===null)continue;
        if(n.effect==='buff')continue;
        let plan=plans.get(k);
        if(!plan){const bag=cBag('world',n.ref);plan={present:Object.hasOwn(bag,n.ref),value:bag[n.ref],source:model.canvas.grants?.[owner+':'+n.ref]??null};plans.set(k,plan);before.set(k,JSON.stringify(plan));}
        if(n.effect==='remove'||n.effect==='revoke'&&plan.source===(n.grantKey||cBoard().simDimension||'minecraft:the_nether')){plan.present=false;delete plan.value;plan.source=null;}
        else if(n.effect==='grant'){if(!plan.present){plan.present=true;plan.value=RFVariableBounds.clamp(model.variables?.find(v=>v.id===n.ref),n.value);plan.source=n.temporary?n.grantKey||cBoard().simDimension||'minecraft:the_nether':null;}}
        else if(n.effect==='add'||n.effect==='set'){if(!plan.present)throw Error('世界数值未绑定；代码定时整批未执行');plan.value=RFVariableBounds.clamp(model.variables?.find(v=>v.id===n.ref),n.effect==='add'?plan.value+n.value:n.value);}
      }
      const statusNodes=evaluation.result.chosen.map(p=>p.node).filter(n=>n.target==='world'&&n.effect==='buff');
      for(const n of statusNodes){
        if(n.enabled===false){buffs.delete(n.text);continue;}
        if(!Object.hasOwn(cBag('world',n.ref),n.ref)||plans.get('value:'+n.ref)?.present===false)throw Error('世界状态需要已绑定且未移除的数值；代码定时整批未执行');
        const until=now+(n.duration??200);if(!Number.isSafeInteger(until))throw Error('世界状态持续时间溢出');
        buffs.set(n.text,{id:n.text,ref:n.ref,value:n.value,until});
      }
      for(const [k,plan] of plans)if(!plan.present)for(const [id,buff] of buffs)if(k==='value:'+buff.ref)buffs.delete(id);
      if(statusNodes.length){const after=buffSignature(buffs.values());if(after!==buffSignature(initialBuffs))plans.set('modifiers',after);}
      for(const [k,plan] of plans)if(before.get(k)===JSON.stringify(plan))plans.delete(k);
      for(const [k,plan] of plans){const signature=JSON.stringify(plan);if(accepted.has(k)&&accepted.get(k)!==signature)throw Error('不同玩家产生冲突的世界输出；代码定时整批未执行');accepted.set(k,signature);}
      prepared.push({evaluation,plans});
    }
    const mergedBuffs=accepted.has('modifiers')?JSON.parse(JSON.parse(accepted.get('modifiers'))):[];
    for(const [k,value] of accepted)if(k.startsWith('value:')&&!JSON.parse(value).present&&mergedBuffs.some(f=>f[1]===k.slice(6)))throw Error('不同玩家的世界输出同时移除数值和保留其状态；整批未执行');
    for(const {evaluation,plans} of prepared){const own=new Set();evaluation.result={...evaluation.result,chosen:evaluation.result.chosen.filter(({node})=>{const k=key(node);if(k===null)return true;if(!plans.has(k)||claimed.has(k))return false;own.add(k);return true;})};for(const k of own)claimed.add(k);}
  }
  async function cScriptEvaluation(board,who){model.actor=who;const initial=RFGraph.evaluate(board,RFGraph.randomReader(cRead),board.event||'change'),values=cScriptSnapshot(),outputs=new Map();if(initial.error||!(initial.scriptCalls||[]).length)return {who,result:initial};for(const {node:n} of initial.scriptCalls){if(outputs.has(n.id))continue;const actions=await RFScript.execute(n.published,values,model.variables,false,n.permissions||{},cScriptDomains());outputs.set(n.id,actions.map((a,i)=>({...a,id:n.id+':script:'+i,name:n.name+' · 输出 '+(i+1),type:'effect',text:a.text||'',enabled:true,color:'#ed6262'})));}return {who,result:RFGraph.resolveScripts(initial,outputs,cRead)};}
  document.addEventListener('change',event=>{const el=event.target;if(el.hasAttribute('data-c-status-kind')){event.stopImmediatePropagation();cCommit(()=>{const n=cCurrent();n.effect=el.value;if(n.effect==='buff'){n.text='reality:custom_status';n.ref=cRefs(n.target)[0]?.id||'';}else{n.text='minecraft:strength';n.value=1;if(!cEffectTargets(n).some(([s])=>s===n.target))n.target='actor';}});return;}if(el.hasAttribute('data-c-script-source')){event.stopImmediatePropagation();const n=cCurrent();cCommit(()=>{n.source=el.value;n.scriptMessage='草稿已修改，尚未替换使用中的代码';},true);}if(el.hasAttribute('data-c-status-preset')){event.stopImmediatePropagation();cCommit(()=>{const n=cCurrent(),wasInstant=RFNativeStatuses.instantaneous(n.text);n.text=el.value==='custom'?'modid:effect':el.value;if(RFNativeStatuses.instantaneous(n.text))n.duration=1;else if(wasInstant)n.duration=200;});}},true);
  document.addEventListener('click',async event=>{const act=event.target.closest('[data-c-action]')?.dataset.cAction;if(!['script-check','script-publish','advance-time'].includes(act))return;event.stopImmediatePropagation();
    if(act==='advance-time'){cCommit(()=>{model.canvas.simClock=(model.canvas.simClock||0)+20;cExpireTimed();});return;}
    const n=cCurrent();if(n?.type!=='script')return;
    try{const source=n.source,permissions=RFScript.access(source,n.permissions||{});await RFScript.execute(source,{},model.variables,true,permissions);if(n.source!==source)return;cCommit(()=>{if(act==='script-publish'){n.published=source;n.permissions=permissions;n.enabled=true;}n.scriptMessage=act==='script-publish'?'浏览器语法检查通过，已选用；游戏发布仍需服务端验证':'浏览器草稿语法检查通过；尚未发布到游戏';});}catch(error){n.scriptMessage=error.message+'；未替换已选用版本';cInspector();persist();}
  },true);

