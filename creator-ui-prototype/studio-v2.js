(() => {
  'use strict';
  const root=document.getElementById('rf-studio-preview');
  const $=id=>root.querySelector('#rf-'+id);
  const clone=v=>JSON.parse(JSON.stringify(v));
  const esc=v=>String(v).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const icon=name=>`<i data-lucide="${name}" aria-hidden="true"></i>`;
  const uid=()=>globalThis.crypto?.randomUUID?.()||'u'+Date.now().toString(36)+Math.random().toString(36).slice(2);
  const domains={player:'玩家',world:'世界',item:'物品',block:'方块',entity:'生物'};
  const kinds={item:'物品',block:'方块',entity:'生物'};
  const formNames={held:'背包 / 手持',ground:'丢在地上',placed:'放置成方块',base:'本体'};
  const pictures={item:[['dirt','泥土','box'],['apple','苹果','apple'],['diamond','钻石','gem']],block:[['dirt','泥土','box'],['chest','箱子','archive'],['stone','石头','box'],['glass','玻璃','square']],entity:[['villager','村民','user-round'],['wolf','狼','dog'],['zombie','僵尸','skull']]};
  const eventTypes={held:[['eat','吃完'],['use','右键使用'],['tick','每隔一段时间']],ground:[['pickup','被拾取'],['tick','每隔一段时间']],block:[['interact','打开 / 右键互动'],['break','挖掉'],['tick','每隔一段时间']],entity:[['interact','右键互动'],['hurt','受到伤害'],['die','死亡'],['tick','每隔一段时间']]};
  const goods=[['minecraft:apple','苹果','apple'],['minecraft:diamond','钻石','gem'],['minecraft:dirt','泥土','box'],['minecraft:bread','面包','sandwich'],['minecraft:iron_ingot','铁锭','rectangle-horizontal']];
  const comparisons=[['<','小于'],['<=','不大于'],['==','等于'],['!=','不等于'],['>=','不小于'],['>','大于']];
  const props=kind=>kind==='item'?{appearance:'dirt',edible:false,food:6,damage:2,durability:100}:kind==='block'?{appearance:'chest',hardness:3,unbreakable:false,drop:'diamond',container:false}:{appearance:'villager',health:20,damage:3,drop:'diamond'};
  const condition=(ref='player.sanity',op='<',value=40)=>({ref,op,right:'number',value});
  const makeState=(id,name,kind,fallback=false)=>({id,name,default:fallback,mode:'all',conditions:fallback?[]:[condition()],props:props(kind),events:[],slots:[]});
  const makeEvent=(type,effects=[])=>({id:uid(),type,ticks:20,effects});
  function makeObject(id,name,kind){
    return {id,name,kind,ownValues:{},unassignedEvents:[],forms:kind==='item'?{
      held:{states:[makeState('base','默认','item',true)]},
      ground:{inherit:true,states:[]},
      placed:{enabled:true,states:[makeState('base','默认','block',true)]}
    }:{base:{states:[makeState('base','默认',kind,true)]}}};
  }
  const variables=[
    {id:'player.sanity',name:'理智',domain:'player',initial:30},
    {id:'player.health',name:'生命',domain:'player',initial:20},
    {id:'world.pollution',name:'污染',domain:'world',initial:10},
    {id:'item.energy',name:'能量',domain:'item',initial:3},
    {id:'block.energy',name:'能量',domain:'block',initial:3},
    {id:'entity.energy',name:'能量',domain:'entity',initial:3}
  ];
  const fruit=makeObject('fruit','异变果实','item');
  const ripe=makeState('ripe','成熟','item');ripe.props.appearance='apple';ripe.props.edible=true;ripe.conditions.push(condition('item.energy','>',0));
  ripe.events=[{id:'after-eat',type:'eat',ticks:20,effects:[{ref:'player.sanity',op:'add',value:-5},{ref:'world.pollution',op:'add',value:-1},{ref:'item.energy',op:'add',value:-1}]}];fruit.forms.held.states.push(ripe);
  fruit.forms.placed.states[0].props.appearance='dirt';
  const charged=makeState('charged','能量凝结','block');charged.conditions=[condition('item.energy','>',0),condition('world.pollution','>=',10)];charged.props.appearance='stone';charged.props.hardness=-1;charged.props.drop='diamond';
  charged.events=[makeEvent('break',[{ref:'world.pollution',op:'add',value:-2}])];fruit.forms.placed.states.push(charged);
  const chest=makeObject('chest','变幻箱','block');chest.forms.base.states[0].props.container=true;chest.forms.base.states[0].slots=[{slot:0,item:'minecraft:apple',count:3},{slot:1,item:'minecraft:bread',count:2}];
  const treasure=makeState('treasure','隐藏宝藏','block');treasure.props.container=true;treasure.conditions=[condition('player.sanity','<',40)];treasure.slots=[{slot:0,item:'minecraft:diamond',count:2},{slot:8,item:'minecraft:iron_ingot',count:6}];treasure.events=[makeEvent('interact',[{ref:'world.pollution',op:'add',value:1}])];chest.forms.base.states.push(treasure);
  const mob=makeObject('traveler','迷途旅人','entity');const angry=makeState('angry','敌意','entity');angry.props.appearance='wolf';angry.props.damage=6;mob.forms.base.states.push(angry);
  const initial={version:2,view:'object',objectId:'fruit',form:'held',stateId:'ripe',eventId:null,dbDomain:'all',variableId:'player.sanity',density:'normal',layout:'cards',variables,values:{'player.sanity':30,'player.health':20,'world.pollution':10},objects:[fruit,chest,mob]};
  let model=clone(initial),history=[],saveSequence=0,loadBlocked=false,migrated=false,lastPreview='',selectedSlot=0,simEventId=null,feedback='',newVariableOpen=false;
  const runtimeErrors=[];
  function renderDiagnostics(){
    $('error-report').value=`Reality UI v2 · 仅独立样稿\n当前：${model.view} / ${model.objectId} / ${model.form} / ${model.stateId}\n`+(runtimeErrors.length?runtimeErrors.join('\n\n'):'尚未捕获到页面脚本错误。');
  }
  function captureError(label,error){runtimeErrors.push(`[${new Date().toISOString()}] ${label}\n${String(error?.stack||error).slice(0,10000)}`);if(runtimeErrors.length>8)runtimeErrors.shift();renderDiagnostics();$('diagnostics').open=true;}
  window.addEventListener('error',event=>{if(event.message)captureError(event.message,event.error||`${event.filename}:${event.lineno}:${event.colno}`);});
  window.addEventListener('unhandledrejection',event=>captureError('异步错误',event.reason));
  const design={layout:model.layout,density:model.density};
  const object=()=>model.objects.find(o=>o.id===model.objectId);
  const form=()=>object().forms[model.form];
  const effectiveForm=()=>model.form==='ground'&&form().inherit?object().forms.held:form();
  const stateList=()=>effectiveForm().states;
  const selectedState=()=>stateList().find(s=>s.id===model.stateId)||stateList()[0];
  const selectedEvent=()=>selectedState()?.events.find(e=>e.id===model.eventId);
  const variable=id=>model.variables.find(v=>v.id===id);
  const physicalKind=()=>object().kind==='item'&&model.form==='placed'?'block':object().kind;
  const readonly=()=>object().kind==='item'&&model.form==='ground'&&form().inherit;
  const currentEventTypes=()=>eventTypes[physicalKind()==='item'?model.form:physicalKind()]||[];
  function safeSelection(){
    if(!object())model.objectId=model.objects[0].id;
    if(!object().forms[model.form])model.form=object().kind==='item'?'held':'base';
    if(!stateList().some(s=>s.id===model.stateId))model.stateId=stateList()[0].id;
    if(!selectedEvent())model.eventId=null;
    if(!variable(model.variableId))model.variableId=model.variables[0]?.id||null;
  }
  function ownValueKey(v){return ['player','world'].includes(v.domain)?model.values:object().ownValues;}
  function valueOf(id){const v=variable(id);return v?(ownValueKey(v)[id]??v.initial):undefined;}
  function setValue(id,value){const v=variable(id);if(v)ownValueKey(v)[id]=value;}
  function allowedDomains(o=object(),f=model.form){return ['player','world',o.kind,...(o.kind==='item'&&f==='placed'?['block']:[])];}
  function allowedVariables(){return model.variables.filter(v=>allowedDomains().includes(v.domain));}
  function variableLabel(id){const v=variable(id);return v?`${domains[v.domain]} · ${v.name}`:'未找到数值';}
  function opts(rows,value){return rows.map(([id,label])=>`<option value="${esc(id)}" ${String(value)===String(id)?'selected':''}>${esc(label)}</option>`).join('');}
  function refOptions(value,number=false){return (number?`<option value="number" ${value==='number'?'selected':''}>填写数字</option>`:'')+Object.entries(domains).map(([domain,label])=>{const defs=allowedVariables().filter(v=>v.domain===domain);return defs.length?`<optgroup label="${label}">${opts(defs.map(v=>[v.id,variableLabel(v.id)]),value)}</optgroup>`:'';}).join('');}
  function eventName(e){return Object.values(eventTypes).flat().find(([id])=>id===e.type)?.[1]||e.type;}
  function appearance(p){return pictures[physicalKind()].find(a=>a[0]===p.appearance)||[p.appearance,p.appearance,'box'];}
  function propertiesText(p){if(physicalKind()==='item')return p.edible?`可以吃 · 饱食度 ${p.food}`:'不能吃';if(physicalKind()==='block')return `${p.unbreakable?'无法破坏':'硬度 '+p.hardness}${p.container?' · 可打开容器':''}`;return `生命 ${p.health} · 伤害 ${p.damage}`;}
  function compare(c){const a=valueOf(c.ref),b=c.right==='number'?c.value:valueOf(c.right);if(!Number.isFinite(a)||!Number.isFinite(b))return false;return {'<':a<b,'<=':a<=b,'==':a===b,'!=':a!==b,'>=':a>=b,'>':a>b}[c.op]||false;}
  function activeState(){return stateList().find(s=>!s.default&&s.conditions.length&&(s.mode==='all'?s.conditions.every(compare):s.conditions.some(compare)))||stateList()[0];}
  const conditionText=c=>`${variableLabel(c.ref)} ${c.op} ${c.right==='number'?c.value:variableLabel(c.right)}`;
  const effectText=f=>`${variableLabel(f.ref)} ${f.op==='set'?'设为 ':f.value>=0?'+':''}${f.value}`;
  const good=item=>goods.find(g=>g[0]===item)||[item,item,'package'];
  const inventoryText=s=>s.slots.length?s.slots.map(x=>`${good(x.item)[1]} × ${x.count}`).join('，'):'空箱子';
  function icons(){globalThis.lucide?.createIcons({root,attrs:{width:16,height:16}});}
  function announce(text){$('status').textContent=text;}
  function snapshot(){history.push(clone(model));if(history.length>40)history.shift();}
  function persist(explicit=false){
    if(loadBlocked){announce('原保存数据无法读取，已阻止覆盖；当前仅可临时预览');return;}
    const seq=++saveSequence,payload={modelContent:{prototype:'Reality 创作室 v2',view:model.view,object:object().name,form:formNames[model.form],state:selectedState().name,database:model.variables.map(v=>({name:v.name,domain:domains[v.domain]}))},privateContent:{studio:model}};
    if(new TextEncoder().encode(JSON.stringify(payload)).length>15500){announce('超出样稿保存容量，本次修改仅留在当前页，请勿关闭');return;}
    if(!window.openai?.setWidgetState){announce('此预览不支持保存，修改仅在当前页');return;}
    window.openai.setWidgetState(payload).then(()=>{if(seq===saveSequence)announce(explicit?'样稿已保存；不会写入 Mod':'修改已保存到样稿');}).catch(()=>{if(seq===saveSequence)announce('保存不可用，修改仍在当前页面，请勿关闭');});
  }
  function change(fn,{keepInputs=false}={}){snapshot();fn();safeSelection();render(keepInputs);persist();}
  function migrateV1(old){
    const next=clone(initial);next.objects=[];next.variables=clone(variables);next.values={...initial.values};next.density=old.density;next.layout=old.layout;next.objectId=old.objectId;
    for(const v of next.variables)if(['player','world'].includes(v.domain)&&Number.isFinite(old.values?.[v.id]))next.values[v.id]=old.values[v.id];
    for(const original of old.objects){
      if(!kinds[original.kind]||!Array.isArray(original.states)||!original.states.length)throw Error('Invalid legacy object');
      const o=makeObject(original.id,original.name,original.kind),key=original.kind==='item'?'held':'base';
      const mapRef=id=>id==='self.energy'?original.kind+'.energy':id;
      const mapEvent=e=>({...clone(e),effects:e.effects.map(f=>({...f,ref:mapRef(f.ref)}))});
      const isContainer=original.kind==='block'&&original.states.some(s=>s.props.appearance==='chest');
      o.forms[key].states=original.states.map(s=>({...clone(s),conditions:s.conditions.map(c=>({...c,ref:mapRef(c.ref),right:mapRef(c.right)})),props:{...props(original.kind),...s.props,container:isContainer},events:[],slots:[]}));
      o.unassignedEvents=(original.events||[]).map(mapEvent);
      if(Number.isFinite(old.values?.['self.energy']))o.ownValues[original.kind+'.energy']=old.values['self.energy'];
      next.objects.push(o);
    }
    const o=next.objects.find(o=>o.id===next.objectId)||next.objects[0];next.objectId=o.id;next.form=o.kind==='item'?'held':'base';next.stateId=old.selection?.type==='state'?old.selection.id:o.forms[next.form].states[0].id;next.eventId=null;
    return next;
  }
  function validate(candidate){
    if(candidate.version!==2||!Array.isArray(candidate.objects)||!candidate.objects.length||!Array.isArray(candidate.variables)||!candidate.values)throw Error('Unsupported saved model');
    const defs=new Map();
    for(const v of candidate.variables){if(!v||typeof v.id!=='string'||defs.has(v.id)||!domains[v.domain]||typeof v.name!=='string'||!v.name.trim()||!Number.isFinite(v.initial))throw Error('Invalid variable');defs.set(v.id,v);}
    const checkRef=(id,o,f)=>{if(!defs.has(id)||!allowedDomains(o,f).includes(defs.get(id).domain))throw Error('Invalid data scope');};
    const checkEvent=(e,o,f,legacy=false)=>{if(!e||typeof e.id!=='string'||!Object.values(eventTypes).flat().some(x=>x[0]===e.type)||!Number.isSafeInteger(e.ticks)||e.ticks<1||!Array.isArray(e.effects))throw Error('Invalid event');if(!legacy&&!eventTypes[o.kind==='item'?(f==='placed'?'block':f):o.kind].some(x=>x[0]===e.type))throw Error('Invalid form event');for(const ef of e.effects){checkRef(ef.ref,o,f);if(!['add','set'].includes(ef.op)||!Number.isFinite(ef.value))throw Error('Invalid effect');}};
    const ids=new Set();
    for(const o of candidate.objects){
      if(!o||typeof o.id!=='string'||ids.has(o.id)||typeof o.name!=='string'||!kinds[o.kind]||!o.forms||!o.ownValues||!Array.isArray(o.unassignedEvents))throw Error('Invalid object');ids.add(o.id);
      for(const f of o.kind==='item'?['held','ground','placed']:['base']){
        const data=o.forms[f];if(!data||!Array.isArray(data.states))throw Error('Invalid form');
        if(f==='ground'&&data.inherit){if(data.states.length)throw Error('Shared form cannot hide local states');continue;}
        if(!data.states.length||!data.states[0].default)throw Error('Missing fallback');
        const stateIds=new Set();
        for(const s of data.states){
          if(!s||typeof s.id!=='string'||stateIds.has(s.id)||typeof s.name!=='string'||!s.props||!Array.isArray(s.conditions)||!Array.isArray(s.events)||!Array.isArray(s.slots)||!['all','any'].includes(s.mode))throw Error('Invalid state');stateIds.add(s.id);
          for(const c of s.conditions){checkRef(c.ref,o,f);if(c.right!=='number')checkRef(c.right,o,f);if(!comparisons.some(x=>x[0]===c.op)||!Number.isFinite(c.value))throw Error('Invalid condition');}
          for(const [key,v] of Object.entries(s.props))if(typeof v==='number'&&!Number.isFinite(v))throw Error('Invalid property');
          const slots=new Set();for(const slot of s.slots){if(!Number.isInteger(slot.slot)||slot.slot<0||slot.slot>=27||slots.has(slot.slot)||typeof slot.item!=='string'||!Number.isSafeInteger(slot.count)||slot.count<1)throw Error('Invalid container');slots.add(slot.slot);}
          const eventIds=new Set();for(const e of s.events){if(eventIds.has(e.id))throw Error('Duplicate event');eventIds.add(e.id);checkEvent(e,o,f);}
        }
      }
      for(const e of o.unassignedEvents)checkEvent(e,o,o.kind==='item'?'held':'base',true);
      for(const n of Object.values(o.ownValues))if(!Number.isFinite(n))throw Error('Invalid self value');
    }
    for(const n of Object.values(candidate.values))if(!Number.isFinite(n))throw Error('Invalid global value');
  }
  function restore(saved){
    const raw=saved?.privateContent?.studio;if(!raw)return false;
    try{const next=raw.version===1?migrateV1(raw):clone(raw);validate(next);model=next;model.view=['object','database'].includes(model.view)?model.view:'object';model.density=['compact','normal','large'].includes(model.density)?model.density:'normal';model.layout=['cards','lanes'].includes(model.layout)?model.layout:'cards';safeSelection();design.layout=model.layout;design.density=model.density;migrated=raw.version===1;loadBlocked=false;return true;}catch{loadBlocked=true;return false;}
  }
  restore(window.openai?.widgetState);
  function usages(id){
    const result=[];
    for(const o of model.objects)for(const [f,data] of Object.entries(o.forms)){
      if(f==='ground'&&data.inherit)continue;
      for(const s of data.states){
        s.conditions.forEach((c,i)=>{if(c.ref===id||c.right===id)result.push({objectId:o.id,form:f,stateId:s.id,eventId:null,label:`${o.name} / ${formNames[f]} / ${s.name} · 条件 ${i+1}`});});
        for(const e of s.events)e.effects.forEach((ef,i)=>{if(ef.ref===id)result.push({objectId:o.id,form:f,stateId:s.id,eventId:e.id,label:`${o.name} / ${formNames[f]} / ${s.name} · ${eventName(e)} · 效果 ${i+1}`});});
      }
    }
    for(const o of model.objects)for(const e of o.unassignedEvents)if(e.effects.some(ef=>ef.ref===id))result.push({objectId:o.id,form:o.kind==='item'?'held':'base',stateId:o.forms[o.kind==='item'?'held':'base'].states[0].id,eventId:null,label:`${o.name} · 待归属旧事件：${eventName(e)}`});
    return result;
  }
  function renderLibrary(){
    $('library-list').innerHTML=Object.keys(kinds).map(kind=>`<div class="rf-category">${kinds[kind]}</div>${model.objects.filter(o=>o.kind===kind).map(o=>`<button type="button" class="rf-object-button" data-object="${esc(o.id)}" aria-pressed="${model.view==='object'&&o.id===model.objectId}">${icon(kind==='item'?'box':kind==='block'?'archive':'user-round')}<span>${esc(o.name)}</span></button>`).join('')}`).join('');
    $('database').setAttribute('aria-pressed',String(model.view==='database'));
    $('variable-list').innerHTML=Object.entries(domains).map(([id,label])=>`<button type="button" class="rf-db-shortcut" data-db-domain="${id}"><span>${label}</span><span>${model.variables.filter(v=>v.domain===id).length}</span></button>`).join('');
  }
  function renderForms(){
    $('form-bar').innerHTML=object().kind==='item'?`<div class="rf-form-tabs" aria-label="物品存在形式">${['held','ground','placed'].map(f=>`<button type="button" data-form="${f}" aria-pressed="${model.form===f}">${formNames[f]}</button>`).join('')}</div>`:'';
    $('form-options').innerHTML=object().kind==='item'?(model.form==='ground'?(readonly()?'<div class="rf-form-note">外观和条件沿用手持配置；手持事件不会在地上执行。<button type="button" id="rf-ground-independent">改为独立配置</button></div>':'<div class="rf-form-note">掉落物有独立变化和事件，沿用同一份物品自身数值。</div>'):model.form==='placed'?`<div class="rf-form-note"><label class="rf-check"><input type="checkbox" id="rf-place-enabled" ${form().enabled?'checked':''}>允许放置为方块</label><span>放置后继续判断；保留原物品数值，可再引用方块数值。</span></div>`:'<div class="rf-form-note">编辑手持时的变化；切到“丢在地上”或“放置成方块”继续制作。</div>'):'';
    const pending=object().unassignedEvents;
    $('legacy-events').innerHTML=pending.length?`<details class="rf-notice" open><summary>旧版有 ${pending.length} 条事件尚未选择归属变化</summary>${pending.map(e=>`<div class="rf-legacy-row"><span>${esc(eventName(e))} · ${e.effects.length} 个效果</span><label>归属变化<select data-legacy-target="${esc(e.id)}">${opts(stateList().map(s=>[s.id,s.name]),selectedState().id)}</select></label><button type="button" data-assign-event="${esc(e.id)}" ${readonly()?'disabled':''}>移入</button></div>`).join('')}<div class="rf-help">旧事件完整保留，分配前不会参与模拟。</div></details>`:'';
  }
  function renderBoard(){
    const active=activeState(),sel=selectedState();
    $('state-board').classList.toggle('rf-lanes',model.layout==='lanes');
    $('state-board').innerHTML=stateList().map((s,index)=>{const a=appearance(s.props);return `<article class="rf-state-node ${s.id===sel.id?'rf-editing':''}" data-state-id="${esc(s.id)}"><button type="button" class="rf-node-select" data-select-state="${esc(s.id)}" aria-pressed="${s.id===sel.id}"><span class="rf-node-top"><span class="rf-node-title">${esc(s.name)}</span><span class="rf-node-ordinal">${s.default?'兜底':'优先 '+index}</span></span><span class="rf-node-appearance">${icon(a[2])}<span>${esc(a[1])}<small>${esc(propertiesText(s.props))}</small></span></span><span class="rf-condition-summary">${s.default?'其他变化都不符合时使用':s.conditions.length?s.conditions.map(conditionText).map(esc).join(s.mode==='all'?'\n并且 ':'\n或者 '):'尚未设置条件'}</span><span class="rf-node-extra">${readonly()?'沿用手持外观':s.events.length+' 条专属事件'}${s.props.container?' · '+s.slots.length+' 格内容':''}</span></button><div class="rf-node-footer"><span>${s.id===sel.id?'编辑中':''}</span><span class="rf-live-tag">${s.id===active.id?'<span class="rf-dot"></span>模拟生效':''}</span></div></article>`;}).join('');
    $('add-state').disabled=readonly();$('add-event').disabled=readonly();
    $('events-heading').textContent=`「${sel.name}」中的事件`;
    $('event-list').innerHTML=readonly()?'<div class="rf-empty">独立配置后，可为掉落物设置拾取或定时事件。</div>':sel.events.map(e=>`<button type="button" class="rf-event-button" data-select-event="${esc(e.id)}" aria-pressed="${model.eventId===e.id}"><span class="rf-event-name">${esc(eventName(e))}${e.type==='tick'?'<br><small>'+e.ticks+' tick</small>':''}</span><span class="rf-arrow" aria-hidden="true">→</span><span class="rf-event-effects">${e.effects.length?e.effects.map(effectText).map(esc).join('<br>'):'还没有效果'}</span></button>`).join('')||'<div class="rf-empty">这个变化还没有事件。添加后只在它生效时触发。</div>';
  }
  function renderContainer(keepInputs=false){
    const s=selectedState(),el=$('container-editor');el.hidden=physicalKind()!=='block'||!s.props.container;if(el.hidden)return;
    if(keepInputs&&el.querySelector('#rf-slot-item')){renderSlots();return;}
    el.innerHTML=`<div class="rf-section-title"><h3>「${esc(s.name)}」的箱内内容</h3><span class="rf-secondary">每个变化独立配置</span></div><div id="rf-slot-grid" class="rf-slot-grid" aria-label="箱子 27 格内容"></div><div class="rf-slot-fields"><strong id="rf-slot-label"></strong><label>物品 ID<input id="rf-slot-item" list="rf-goods" placeholder="minecraft:diamond"><datalist id="rf-goods">${goods.map(g=>`<option value="${g[0]}">${g[1]}</option>`).join('')}</datalist></label><label>数量<input id="rf-slot-count" type="number" min="1" step="1" value="1"></label><button type="button" id="rf-slot-apply">放入这格</button><button type="button" id="rf-slot-clear">清空</button></div>`;
    renderSlots();fillSlotFields();
  }
  function renderSlots(){
    const s=selectedState();if(!$('slot-grid'))return;
    $('slot-grid').innerHTML=Array.from({length:27},(_,n)=>{const slot=s.slots.find(x=>x.slot===n),g=slot?good(slot.item):null;return `<button type="button" class="rf-slot" data-slot="${n}" aria-pressed="${n===selectedSlot}" aria-label="第 ${n+1} 格：${g?esc(g[1])+' × '+slot.count:'空'}"><span class="rf-slot-number">${n+1}</span>${slot?`${icon(g[2])}<span class="rf-slot-count">${slot.count}</span>`:'<span class="rf-slot-empty">·</span>'}</button>`;}).join('');
  }
  function fillSlotFields(){const slot=selectedState().slots.find(x=>x.slot===selectedSlot);$('slot-label').textContent=`第 ${selectedSlot+1} 格`;$('slot-item').value=slot?.item||'';$('slot-count').value=slot?.count||1;}
  function renderSimulationInputs(){
    const refs=new Set(allowedVariables().filter(v=>['player.sanity','world.pollution',object().kind+'.energy'].includes(v.id)).map(v=>v.id));
    for(const s of stateList()){for(const c of s.conditions){refs.add(c.ref);if(c.right!=='number')refs.add(c.right);}if(!readonly())for(const e of s.events)for(const ef of e.effects)refs.add(ef.ref);}
    $('test-controls').innerHTML=[...refs].map(id=>`<label>${esc(variableLabel(id))}<input type="number" step="any" data-test-ref="${esc(id)}" value="${valueOf(id)}" aria-label="模拟 ${esc(variableLabel(id))}"></label>`).join('');
  }
  function availableEvents(){return readonly()?[]:activeState().events.filter(e=>currentEventTypes().some(t=>t[0]===e.type));}
  function renderPreview(){
    const s=activeState(),a=appearance(s.props),disabled=model.form==='placed'&&!form().enabled,key=object().id+model.form+s.id+a[0];
    $('preview-art').innerHTML=icon(a[2]);if(lastPreview&&lastPreview!==key){$('preview-art').classList.remove('rf-changed');void $('preview-art').offsetWidth;$('preview-art').classList.add('rf-changed');}lastPreview=key;
    $('preview-name').textContent=disabled?'未允许放置':`${formNames[model.form]} · ${s.name} · ${a[1]}`;
    $('preview-reason').textContent=disabled?'开启允许放置后再预览':`${s.default?'兜底变化生效':'条件符合'} · ${propertiesText(s.props)}`;
    const ev=availableEvents();if(!ev.some(e=>e.id===simEventId))simEventId=ev[0]?.id||null;
    $('sim-event').innerHTML=ev.length?opts(ev.map(e=>[e.id,eventName(e)]),simEventId):'<option>当前变化无事件</option>';$('sim-event').disabled=disabled||!ev.length;$('trigger').disabled=disabled||!ev.length;
    $('container-preview').hidden=disabled||physicalKind()!=='block'||!s.props.container;
    $('container-preview').textContent=`模拟打开「${s.name}」：${inventoryText(s)}`;
    $('test-result').textContent=feedback||`只模拟当前生效变化的事件；不执行其他变化中的效果。`;
  }
  const numberField=(label,key,value)=>`<label>${label}<input type="number" step="any" data-prop="${key}" value="${esc(value)}" aria-label="${label}"></label>`;
  function conditionEditor(c,i){return `<div class="rf-condition-edit"><div class="rf-condition-head"><select data-cond="${i}" data-field="ref" aria-label="条件 ${i+1} 的数值">${refOptions(c.ref)}</select><button type="button" class="rf-remove" data-remove-cond="${i}" aria-label="删除条件 ${i+1}">×</button></div><div class="rf-compare"><select data-cond="${i}" data-field="op" aria-label="条件 ${i+1} 的比较方式">${opts(comparisons,c.op)}</select><div class="rf-operand"><select data-cond="${i}" data-field="right" aria-label="条件 ${i+1} 对比数字或另一项数值">${refOptions(c.right,true)}</select>${c.right==='number'?`<input type="number" step="any" data-cond="${i}" data-field="value" value="${c.value}" aria-label="条件 ${i+1} 的对比数字">`:''}</div></div></div>`;}
  function renderInspector(){
    if(model.view==='database'){renderVariableInspector();return;}
    const s=selectedState(),e=selectedEvent(),kind=physicalKind(),p=s.props;
    $('inspector-type').textContent=`${formNames[model.form]} / ${s.name}`;
    if(readonly()){$('inspector-content').innerHTML='<section class="rf-inspector-section"><h3>沿用手持的变化条件和外观</h3><div class="rf-help">物品仍是掉落物，不是方块；手持事件不会在这里执行。要单独修改，请点“改为独立配置”。</div></section>';return;}
    if(e){
      $('inspector-content').innerHTML=`<section class="rf-inspector-section"><h3>仅属于「${esc(s.name)}」</h3><label>事件<select id="rf-event-type">${opts(currentEventTypes(),e.type)}</select></label>${e.type==='tick'?`<label>间隔（tick）<input id="rf-event-ticks" type="number" min="1" step="1" value="${e.ticks}"></label>`:''}<div class="rf-help">只有这个变化正在生效时，才会执行下面的效果。</div></section><section class="rf-inspector-section"><h3>一起执行这些效果</h3>${e.effects.map((ef,i)=>`<div class="rf-effect-edit"><div class="rf-condition-head"><select data-effect="${i}" data-field="ref" aria-label="效果 ${i+1} 的目标数值">${refOptions(ef.ref)}</select><button type="button" class="rf-remove" data-remove-effect="${i}" aria-label="删除效果 ${i+1}">×</button></div><div class="rf-compare"><select data-effect="${i}" data-field="op" aria-label="效果 ${i+1} 的修改方式">${opts([['add','增减'],['set','设为']],ef.op)}</select><input type="number" step="any" data-effect="${i}" data-field="value" value="${ef.value}" aria-label="效果 ${i+1} 的数值"></div></div>`).join('')}<button type="button" id="rf-add-effect" class="rf-add-inline">＋ 添加效果</button></section><section class="rf-inspector-section"><button type="button" id="rf-delete-event" class="rf-danger">删除这条事件</button><button type="button" id="rf-state-properties">编辑这个变化的属性</button></section>`;return;
    }
    let extra='';
    if(kind==='item')extra=`<label class="rf-check"><input type="checkbox" data-prop="edible" ${p.edible?'checked':''}>可以吃</label>${p.edible?numberField('恢复饱食度','food',p.food):''}<details><summary>伤害与耐久</summary><div class="rf-fields">${numberField('攻击伤害','damage',p.damage)}${numberField('耐久','durability',p.durability)}</div></details>`;
    if(kind==='block')extra=`<label class="rf-check"><input type="checkbox" data-prop="unbreakable" ${p.unbreakable?'checked':''}>无法破坏</label>${!p.unbreakable?numberField('挖掘硬度','hardness',p.hardness):''}<label>挖掉后掉落<select data-prop="drop">${opts([['diamond','钻石'],['dirt','泥土'],['none','不掉落']],p.drop)}</select></label><label class="rf-check"><input type="checkbox" data-prop="container" ${p.container?'checked':''}>可以打开容器</label>${p.container?'<div class="rf-help">箱内内容在中间直接摆放，每个变化单独保存。</div>':''}`;
    if(kind==='entity')extra=`<div class="rf-fields">${numberField('生命','health',p.health)}${numberField('伤害','damage',p.damage)}</div><label>死亡掉落<select data-prop="drop">${opts([['diamond','钻石'],['apple','苹果'],['none','不掉落']],p.drop)}</select></label>`;
    $('inspector-content').innerHTML=`<section class="rf-inspector-section"><label>变化名称<input id="rf-state-name" value="${esc(s.name)}" maxlength="30"></label><details><summary>内容名称</summary><label>名称<input id="rf-object-name" value="${esc(object().name)}" maxlength="30"></label></details></section><section class="rf-inspector-section">${s.default?'<h3>何时出现</h3><div class="rf-help">其他变化都不符合时自动使用。</div>':`<div class="rf-inline-heading"><h3>何时出现</h3><select id="rf-condition-mode" aria-label="条件组合方式">${opts([['all','全部符合'],['any','任意符合']],s.mode)}</select></div>${s.conditions.map(conditionEditor).join('')}<button type="button" id="rf-add-condition" class="rf-add-inline">＋ 再加一个条件</button>`}</section><section class="rf-inspector-section"><h3>变成什么</h3><label>外观<select data-prop="appearance">${opts(pictures[kind],p.appearance)}</select></label>${extra}</section>${!s.default?`<section class="rf-inspector-section"><div class="rf-actions"><button type="button" id="rf-priority-up" ${stateList().indexOf(s)<=1?'disabled':''}>优先判断</button><button type="button" id="rf-delete-state" class="rf-danger">删除变化</button></div><div class="rf-help">删除时连同它的事件和箱内配置一起删除，可撤销。</div></section>`:''}`;
  }
  function renderDatabase(keepInputs=false){
    const rows=model.variables.filter(v=>model.dbDomain==='all'||v.domain===model.dbDomain);
    if(!keepInputs)$('database-view').innerHTML=`<div class="rf-object-heading"><div><div class="rf-eyebrow">全局定义 · 按用途分区</div><h2>数值数据库</h2></div><button type="button" id="rf-new-variable">＋ 新增数值</button></div><div class="rf-db-filters" aria-label="数据库分区">${[['all','全部'],...Object.entries(domains)].map(([id,name])=>`<button type="button" data-db-domain="${id}" aria-pressed="${model.dbDomain===id}">${name}</button>`).join('')}</div><div id="rf-new-variable-form" ${newVariableOpen?'':'hidden'} class="rf-new-var-form"><label>名称<input id="rf-new-var-name" placeholder="例如：温度" maxlength="30"></label><label>用于<select id="rf-new-var-domain">${opts(Object.entries(domains),model.dbDomain==='all'?'item':model.dbDomain)}</select></label><label>默认值<input id="rf-new-var-initial" type="number" step="any" value="0"></label><button type="button" id="rf-create-variable">创建数值</button></div><div id="rf-variable-rows" class="rf-variable-rows"></div><div class="rf-help">玩家、世界数值可以被不同内容引用；物品、方块、生物数值按所属类型提供，不混在一起。</div>`;
    $('variable-rows').innerHTML=rows.map(v=>`<button type="button" class="rf-variable-row" data-variable="${esc(v.id)}" aria-pressed="${v.id===model.variableId}"><span><strong>${esc(v.name)}</strong><small>${domains[v.domain]}</small></span><span>默认 ${v.initial}</span><span>${usages(v.id).length} 处引用</span></button>`).join('')||'<div class="rf-empty">这个分区还没有数值。</div>';
  }
  function renderVariableInspector(){
    const v=variable(model.variableId);$('inspector-type').textContent='数据库 / 数值定义';
    if(!v){$('inspector-content').innerHTML='<div class="rf-empty">先新增一项数值。</div>';return;}
    const uses=usages(v.id);
    $('inspector-content').innerHTML=`<section class="rf-inspector-section"><label>名称<input id="rf-var-name" value="${esc(v.name)}" maxlength="30"></label><label>用于<select id="rf-var-domain" ${uses.length?'disabled':''}>${opts(Object.entries(domains),v.domain)}</select></label><label>默认值<input id="rf-var-initial" type="number" step="any" value="${v.initial}"></label><div class="rf-help">默认值用于尚未赋值的对象，不覆盖已编辑的模拟值。${uses.length?'已有引用，不能直接改变所属分区。':''}</div><small class="rf-id">${esc(v.id)}</small></section><section class="rf-inspector-section"><h3>用于哪里 · ${uses.length}</h3>${uses.map((use,i)=>`<button type="button" class="rf-usage" data-usage="${i}">${esc(use.label)} →</button>`).join('')||'<div class="rf-help">尚未被引用，可以安全删除。</div>'}<button type="button" id="rf-delete-variable" class="rf-danger" ${uses.length?'disabled':''}>删除数值</button></section>`;
  }
  function applyDesign(){const dims={compact:['12px','11px'],normal:['13px','14px'],large:['14px','17px']}[model.density];root.style.setProperty('--rf-font',dims[0]);root.style.setProperty('--rf-pad',dims[1]);$('scale').value=model.density;}
  function render(keepInputs=false){
    safeSelection();applyDesign();renderLibrary();renderDiagnostics();$('undo').disabled=!history.length;
    $('object-view').hidden=model.view==='database';$('database-view').hidden=model.view!=='database';$('load-warning').hidden=!loadBlocked;
    $('load-warning').textContent='无法安全读取此前保存的数据，未覆盖原数据。当前可临时试用示例，但不会保存。';
    if(model.view==='database'){renderDatabase(keepInputs);if(!keepInputs)renderInspector();icons();return;}
    $('object-title').textContent=object().name;$('kind-label').textContent=kinds[object().kind];$('object-id').textContent=object().id;
    if(!keepInputs)renderForms();renderBoard();renderContainer(keepInputs);if(!keepInputs){renderInspector();renderSimulationInputs();}renderPreview();icons();
  }
  function numberFrom(el,{integer=false,positive=false}={}){const n=Number(el.value);if(!el.value.trim()||!Number.isFinite(n)||(integer&&!Number.isSafeInteger(n))||(positive&&n<1)){el.setCustomValidity(integer?'请输入至少 1 的有效整数':'请输入有效数字');el.reportValidity();return null;}el.setCustomValidity('');return n;}
  function nonempty(el){const value=el.value.trim();if(!value){el.setCustomValidity('名称不能为空');el.reportValidity();return null;}return value;}
  function updateSimulation(el){const n=Number(el.value);if(!el.value.trim()||!Number.isFinite(n)||valueOf(el.dataset.testRef)===n)return;setValue(el.dataset.testRef,n);feedback='按当前数值重新判断，原物品自身数值在三种形式间保留。';renderBoard();renderPreview();icons();persist();}
  function navigateObject(id,f,state,event=null){model.view='object';model.objectId=id;model.form=f|| (object().kind==='item'?'held':'base');model.stateId=state||effectiveForm().states[0].id;model.eventId=event;feedback='';selectedSlot=0;simEventId=null;render();persist();}
  root.addEventListener('input',event=>{const el=event.target;if(el instanceof HTMLInputElement)el.setCustomValidity('');if(el.matches('[data-test-ref]'))updateSimulation(el);});
  root.addEventListener('change',event=>{
    const el=event.target;if(el.id==='rf-scale'){model.density=el.value;design.density=el.value;applyDesign();persist();return;}
    if(el.id==='rf-new-kind'){$('new-name').value='新'+kinds[el.value];return;}
    if(el.matches('[data-test-ref]')){if(numberFrom(el)!==null)updateSimulation(el);return;}
    if(el.id==='rf-sim-event'){simEventId=el.value;return;}
    if(el.id==='rf-place-enabled'){change(()=>form().enabled=el.checked);return;}
    if(model.view==='database'){
      const v=variable(model.variableId);if(!v)return;
      if(el.id==='rf-var-name'){const name=nonempty(el);if(name&&name!==v.name){if(model.variables.some(x=>x.id!==v.id&&x.domain===v.domain&&x.name===name)){el.setCustomValidity('同一分区已有这个名称');el.reportValidity();return;}change(()=>v.name=name,{keepInputs:true});}}
      if(el.id==='rf-var-initial'){const n=numberFrom(el);if(n!==null&&n!==v.initial)change(()=>v.initial=n,{keepInputs:true});}
      if(el.id==='rf-var-domain'&&!usages(v.id).length){change(()=>{v.domain=el.value;delete model.values[v.id];for(const o of model.objects)delete o.ownValues[v.id];});}
      return;
    }
    if(readonly())return;const s=selectedState(),e=selectedEvent();
    if(el.id==='rf-state-name'||el.id==='rf-object-name'){const name=nonempty(el);if(!name)return;const target=el.id==='rf-state-name'?s:object();if(name!==target.name)change(()=>target.name=name,{keepInputs:true});return;}
    if(el.id==='rf-condition-mode'){change(()=>s.mode=el.value);return;}
    if(el.matches('[data-prop]')){const value=el.type==='checkbox'?el.checked:el.type==='number'?numberFrom(el):el.value;if(value!==null&&s.props[el.dataset.prop]!==value)change(()=>s.props[el.dataset.prop]=value,{keepInputs:el.type==='number'});return;}
    if(el.matches('[data-cond]')){const c=s.conditions[Number(el.dataset.cond)],value=el.dataset.field==='value'?numberFrom(el):el.value;if(value!==null&&c[el.dataset.field]!==value)change(()=>c[el.dataset.field]=value,{keepInputs:el.type==='number'});return;}
    if(el.matches('[data-effect]')&&e){const ef=e.effects[Number(el.dataset.effect)],value=el.dataset.field==='value'?numberFrom(el):el.value;if(value!==null&&ef[el.dataset.field]!==value)change(()=>ef[el.dataset.field]=value,{keepInputs:el.type==='number'});return;}
    if(el.id==='rf-event-type'&&e){change(()=>e.type=el.value);return;}
    if(el.id==='rf-event-ticks'&&e){const n=numberFrom(el,{integer:true,positive:true});if(n!==null&&e.ticks!==n)change(()=>e.ticks=n,{keepInputs:true});}
  });
  root.addEventListener('click',event=>{
    const b=event.target.closest('button');if(!b||b.disabled)return;
    if(b.id==='rf-select-report'){const report=$('error-report');report.focus({preventScroll:true});report.setSelectionRange(0,report.value.length);return;}
    if(b.id==='rf-save'){persist(true);return;}
    if(b.id==='rf-undo'){if(history.length){model=history.pop();design.layout=model.layout;design.density=model.density;render();persist();}return;}
    if(b.dataset.object){navigateObject(b.dataset.object);return;}
    if(b.dataset.form){model.form=b.dataset.form;model.stateId=effectiveForm().states[0].id;model.eventId=null;feedback='';selectedSlot=0;render();persist();return;}
    if(b.dataset.selectState){model.stateId=b.dataset.selectState;model.eventId=null;selectedSlot=0;render();persist();return;}
    if(b.dataset.selectEvent){model.eventId=b.dataset.selectEvent;renderInspector();renderBoard();icons();persist();return;}
    if(b.id==='rf-state-properties'){model.eventId=null;renderInspector();persist();return;}
    if(b.id==='rf-database'||b.dataset.dbDomain){model.view='database';model.dbDomain=b.dataset.dbDomain||'all';newVariableOpen=false;render();persist();return;}
    if(b.dataset.variable){model.variableId=b.dataset.variable;render();persist();return;}
    if(b.hasAttribute('data-usage')){const use=usages(model.variableId)[Number(b.dataset.usage)];if(use)navigateObject(use.objectId,use.form,use.stateId,use.eventId);return;}
    if(b.id==='rf-new-variable'){newVariableOpen=!newVariableOpen;$('new-variable-form').hidden=!newVariableOpen;return;}
    if(b.id==='rf-create-variable'){
      const name=nonempty($('new-var-name')),domain=$('new-var-domain').value,initial=numberFrom($('new-var-initial'));if(!name||initial===null)return;
      if(model.variables.some(v=>v.domain===domain&&v.name===name)){$('new-var-name').setCustomValidity('同一分区已有这个名称');$('new-var-name').reportValidity();return;}
      change(()=>{const id=domain+'.'+uid();model.variables.push({id,name,domain,initial});model.variableId=id;model.dbDomain=domain;newVariableOpen=false;});return;
    }
    if(b.id==='rf-delete-variable'){const v=variable(model.variableId);if(v&&!usages(v.id).length)change(()=>{model.variables=model.variables.filter(x=>x.id!==v.id);delete model.values[v.id];for(const o of model.objects)delete o.ownValues[v.id];});return;}
    if(b.id==='rf-new'){$('create').hidden=!$('create').hidden;b.setAttribute('aria-expanded',String(!$('create').hidden));return;}
    if(b.id==='rf-create-confirm'){const name=nonempty($('new-name')),kind=$('new-kind').value;if(!name)return;change(()=>{const o=makeObject(uid(),name,kind);model.objects.push(o);model.view='object';model.objectId=o.id;model.form=kind==='item'?'held':'base';model.stateId='base';model.eventId=null;});$('create').hidden=true;$('new').setAttribute('aria-expanded','false');return;}
    if(b.id==='rf-ground-independent'){change(()=>{form().states=clone(object().forms.held.states).map(s=>({...s,events:[]}));form().inherit=false;model.eventId=null;});return;}
    if(b.id==='rf-trigger'){simulateEvent();return;}
    if(readonly())return;
    if(b.id==='rf-add-state'){change(()=>{const s=makeState(uid(),'新变化 '+stateList().length,physicalKind());if(!variable('player.sanity'))s.conditions=allowedVariables().length?[condition(allowedVariables()[0].id)]:[];stateList().push(s);model.stateId=s.id;model.eventId=null;});return;}
    const s=selectedState(),e=selectedEvent();
    if(b.id==='rf-add-event'){change(()=>{const e=makeEvent(currentEventTypes()[0][0]);s.events.push(e);model.eventId=e.id;});return;}
    if(b.id==='rf-add-condition'){const ref=allowedVariables().find(v=>v.domain==='world')||allowedVariables()[0];if(!ref){announce('先在数据库中创建一项可用数值');return;}change(()=>s.conditions.push(condition(ref.id,'>=',10)));return;}
    if(b.hasAttribute('data-remove-cond')){change(()=>s.conditions.splice(Number(b.dataset.removeCond),1));return;}
    if(b.id==='rf-add-effect'&&e){const v=allowedVariables().find(v=>v.domain===object().kind)||allowedVariables()[0];if(!v){announce('先在数据库创建一项可用数值');return;}change(()=>e.effects.push({ref:v.id,op:'add',value:-1}));return;}
    if(b.hasAttribute('data-remove-effect')&&e){change(()=>e.effects.splice(Number(b.dataset.removeEffect),1));return;}
    if(b.id==='rf-delete-event'&&e){change(()=>{s.events=s.events.filter(x=>x.id!==e.id);model.eventId=null;});return;}
    if(b.id==='rf-priority-up'){change(()=>{const i=stateList().indexOf(s);if(i>1)[stateList()[i-1],stateList()[i]]=[stateList()[i],stateList()[i-1]];});return;}
    if(b.id==='rf-delete-state'&&!s.default){change(()=>{form().states=form().states.filter(x=>x.id!==s.id);model.stateId=form().states[0].id;model.eventId=null;});return;}
    if(b.dataset.assignEvent){
      const pending=object().unassignedEvents.find(x=>x.id===b.dataset.assignEvent),pick=root.querySelector(`[data-legacy-target="${CSS.escape(b.dataset.assignEvent)}"]`),target=stateList().find(x=>x.id===pick?.value);
      if(!pending||!target)return;if(!currentEventTypes().some(t=>t[0]===pending.type)){announce('这个事件不适用于当前形式，请切到对应形式再分配');return;}
      if(pending.effects.some(ef=>!allowedVariables().some(v=>v.id===ef.ref))){announce('这个事件引用了当前形式不可用的数值，未移动');return;}
      change(()=>{target.events.push(pending);object().unassignedEvents=object().unassignedEvents.filter(x=>x!==pending);model.stateId=target.id;model.eventId=pending.id;});return;
    }
    if(b.hasAttribute('data-slot')){selectedSlot=Number(b.dataset.slot);renderSlots();fillSlotFields();icons();return;}
    if(b.id==='rf-slot-apply'){
      const item=$('slot-item').value.trim(),count=numberFrom($('slot-count'),{integer:true,positive:true});
      if(!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(item)){$('slot-item').setCustomValidity('填写完整物品 ID，例如 minecraft:diamond');$('slot-item').reportValidity();return;}if(count===null)return;
      change(()=>{s.slots=s.slots.filter(x=>x.slot!==selectedSlot);s.slots.push({slot:selectedSlot,item,count});s.slots.sort((a,b)=>a.slot-b.slot);},{keepInputs:true});return;
    }
    if(b.id==='rf-slot-clear'){change(()=>s.slots=s.slots.filter(x=>x.slot!==selectedSlot));}
  });
  function simulateEvent(){
    const s=activeState(),event=availableEvents().find(e=>e.id===simEventId);if(!event)return;
    if(model.form==='placed'&&!form().enabled)return;
    if(event.type==='eat'&&!s.props.edible){feedback='当前变化不能吃，未执行吃完效果。';renderPreview();return;}
    if(event.type==='break'&&s.props.unbreakable){feedback='当前变化无法破坏，未执行挖掉效果。';renderPreview();return;}
    const next=new Map(),lines=[];for(const ef of event.effects){const prev=next.has(ef.ref)?next.get(ef.ref):valueOf(ef.ref),n=ef.op==='set'?ef.value:prev+ef.value;if(!Number.isFinite(n)){feedback='数值无效，本次全部效果未执行。';renderPreview();return;}next.set(ef.ref,n);lines.push(`${variableLabel(ef.ref)}：${prev} → ${n}`);}
    snapshot();for(const [id,n] of next)setValue(id,n);feedback=`已执行「${s.name} / ${eventName(event)}」`+(lines.length?'：'+lines.join('；'):'，没有配置效果。');render();persist();
  }
  window.addEventListener('openai:set_globals',event=>{const saved=event.detail?.globals?.widgetState;if(!saved||JSON.stringify(saved.privateContent?.studio)===JSON.stringify(model))return;if(restore(saved)){history=[];render();}});
  render();
  if(migrated)announce('已读取旧样稿；旧事件保留在“待归属”区域，请为其选择变化');
  if(globalThis.Tweak){const tweak=new Tweak({container:root,onChange:()=>{model.layout=design.layout;model.density=design.density;render();persist();}});tweak.addSelect(design,'layout',{label:'变化卡片排列',options:[{label:'并排卡片',value:'cards'},{label:'纵向列表',value:'lanes'}]});tweak.addSelect(design,'density',{label:'界面密度',options:[{label:'紧凑',value:'compact'},{label:'标准',value:'normal'},{label:'宽松',value:'large'}]});}
})();
