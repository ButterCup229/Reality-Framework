  function cRangeDefaults(){return {incomplete:true,subject:'actor',shape:'box',dimension:'',origin:'fixed',minX:null,minY:null,minZ:null,maxX:null,maxY:null,maxZ:null,centerX:null,centerY:null,centerZ:null,radius:null};}
  const cRangeDimensionRequests=new WeakMap();
  function cUseCurrentRangeDimension(node,scope='main'){
    if(typeof cEditorRequests==='undefined')return;
    const regionOf=()=>scope==='players'?node.players?.region:node.type==='range'?node.region:node.mounts?.range?.region;
    if(!regionOf()||regionOf().dimension)return;
    let pending=cRangeDimensionRequests.get(node);
    if(!pending){pending=new Map();cRangeDimensionRequests.set(node,pending);}
    if(pending.get(scope)?.region===regionOf())return;
    const ticket={region:regionOf()};
    pending.set(scope,ticket);
    // Creation finishes inside cCommit before the request records its owning board.
    queueMicrotask(async()=>{
      const board=model.canvas.boards.find(b=>b.nodes.includes(node));
      if(!board)return;
      const reply=await cEditorRequests.request('reality-current-context',{}, {
        response:'reality-current-context-result',timeout:12000,
        timeoutMessage:'当前维度读取超时，请手动填写'
      });
      if(pending.get(scope)!==ticket)return;
      pending.delete(scope);
      const region=regionOf(),dimension=reply.context?.dimension;
      if(!model.canvas.boards.includes(board)||!board.nodes.includes(node)||!region||region.dimension)return;
      if(!reply.ok||typeof dimension!=='string'||!/^([a-z0-9_.-]+:[a-z0-9_./-]+)$/.test(dimension))return;
      cCommit(()=>{region.dimension=dimension;cRegionDraft(region);},true);
    });
  }
  function cRegionDraft(r){delete r.incomplete;if(RFGraph.regionError(r))r.incomplete=true;return r;}
  function cBoxPoints(r){return Object.fromEntries(['minX','minY','minZ','maxX','maxY','maxZ'].map(k=>[k,r[k]]));}
  // Editor-only disclosure state: never changes saved coordinates or trigger progress.
  const cClosedRegionSettings=new Map();
  function cRegionSettingsKey(scope){return JSON.stringify([cBoard().id,cCurrent()?.id,scope]);}
  function cRemoveRegionSettings(scope,index){const key=cRegionSettingsKey(scope),closed=cClosedRegionSettings.get(key);if(closed)cClosedRegionSettings.set(key,new Set([...closed].filter(i=>i!==index).map(i=>i>index?i-1:i)));}
  document.addEventListener('toggle',event=>{
    const el=event.target;if(!el.hasAttribute?.('data-c-region-fold')||!root.contains(el))return;
    const key=el.dataset.regionGroup,index=Number(el.dataset.cRegionFold);let closed=cClosedRegionSettings.get(key);
    if(!el.open){if(!closed)cClosedRegionSettings.set(key,closed=new Set());closed.add(index);}else if(closed){closed.delete(index);if(!closed.size)cClosedRegionSettings.delete(key);}
  },true);
  function cAddBoxRegion(r){if((r.boxes?.length||0)>=127)throw Error('一张范围卡最多 128 个区域');r.boxes??=[];r.boxes.push(cBoxPoints(cRangeDefaults()));r.boxMode??='any';r.shape='boxes';cRegionDraft(r);}
  function cSelectedBoxRegion(scope='main'){
    const n=cCurrent();if(!n)return null;
    if(scope==='players')return n.players?.region;
    return n.type==='range'?n.region:n.type==='trigger'&&cTriggerEditing?.kind==='range'?n.mounts?.range?.region:null;
  }
  function cBoxRegionEditor(r,scope='main'){
    const key=cRegionSettingsKey(scope),closed=cClosedRegionSettings.get(key),boxes=[r,...(r.boxes||[])],modes=[['any','合并 · 在任一区域内'],['all','交集 · 同时在全部区域内'],['subtract','排除 · 区域 1 减去其余区域']];
    return `<section class="rf-region-set" data-region-scope="${scope}">${boxes.length>1?`<label>区域组合<select data-c-region-mode data-region-scope="${scope}">${opts(modes,r.boxMode)}</select></label>`:''}${boxes.map((box,i)=>`<details class="rf-region-box" data-c-region-fold="${i}" data-region-group="${esc(key)}" ${closed?.has(i)?'':'open'}><summary>区域 ${i+1}${r.boxMode==='subtract'?(i?' · 排除区域':' · 保留区域'):''}</summary>${['min','max'].map((prefix,index)=>`<div class="rf-region-point"><strong>点 ${index?'B':'A'}</strong><div class="rf-region-xyz">${['X','Y','Z'].map(axis=>`<label>${axis}<input type="number" step="any" data-c-region-coordinate="${i}:${prefix+axis}" data-region-scope="${scope}" placeholder="未设置" value="${box[prefix+axis]??''}"></label>`).join('')}</div></div>`).join('')}${boxes.length>1?`<button type="button" data-c-region-remove="${i}" data-region-scope="${scope}">删除区域 ${i+1}</button>`:''}</details>`).join('')}<button type="button" data-c-region-add data-region-scope="${scope}" ${boxes.length>=128?'disabled':''}>＋ 添加区域</button>${RFGraph.regionError(r)?`<p class="rf-c-error" role="status">请填写维度和各区域的点 A、点 B 坐标，再应用到游戏。未填写完整的范围不会生效。</p>`:''}<p>两个角的顺序不限。每条轴的两端都是整数时，包含两端所在的整格方块。填写非整数坐标时，该轴按精确边界判断。合并区域之间移动仍在同一范围内，不重新触发进入／离开，也不需要每个区域单独添加 tick。删除额外区域后可切换范围类型。</p></section>`;
  }
  document.addEventListener('click',event=>{
    const el=event.target.closest('[data-c-region-add],[data-c-region-remove]');if(!el||!root.contains(el)||el.disabled)return;
    event.stopImmediatePropagation();const region=cSelectedBoxRegion(el.dataset.regionScope);if(!region)return;
    cCommit(()=>{
      if(el.hasAttribute('data-c-region-add'))cAddBoxRegion(region);
      else{const i=Number(el.dataset.cRegionRemove);cRemoveRegionSettings(el.dataset.regionScope||'main',i);if(i===0)Object.assign(region,region.boxes.shift());else region.boxes.splice(i-1,1);if(!region.boxes.length){region.shape='box';delete region.boxes;delete region.boxMode;}}
      cRegionDraft(region);delete cBoard().triggerRuntime;
    });
  },true);
  document.addEventListener('change',event=>{
    const el=event.target;if(!root.contains(el)||!el.hasAttribute('data-c-region-coordinate')&&!el.hasAttribute('data-c-region-mode'))return;
    event.stopImmediatePropagation();const region=cSelectedBoxRegion(el.dataset.regionScope);if(!region)return;
    const next=structuredClone(region);
    if(el.hasAttribute('data-c-region-mode'))next.boxMode=el.value;
    else{const [index,key]=el.dataset.cRegionCoordinate.split(':'),value=el.value.trim()===''?null:numberFrom(el);if(value===null&&el.value.trim()!=='')return;(Number(index)===0?next:next.boxes[Number(index)-1])[key]=value;}
    el.setCustomValidity('');
    cCommit(()=>{delete region.incomplete;Object.assign(region,cRegionDraft(next));delete cBoard().triggerRuntime;},true);cInspector();
  },true);
  function cRangeEditor(n){
    const r=n.region,field=(label,key)=>`<label>${label}<input type="number" step="any" data-c-region="${key}" value="${r[key]??''}"></label>`;
    return `<label>检查谁的位置<select data-c-region="subject">${opts([['actor','事件发起者'],['target','目标玩家'],['observer','观看者'],['self','本对象']],r.subject)}</select></label><label>范围类型<select data-c-region="shape">${opts(r.shape==='boxes'?[['boxes','多区域 · 两点长方体组合']]:[['box','两点长方体'],['sphere','球形距离'],['dimension','只检查维度']],r.shape)}</select></label><label>维度 ID（* 表示任意维度）<input data-c-region="dimension" value="${esc(r.dimension)}" list="rf-range-dimensions"></label><datalist id="rf-range-dimensions"><option value="minecraft:overworld"><option value="minecraft:the_nether"><option value="minecraft:the_end"><option value="*"></datalist>${['box','boxes'].includes(r.shape)?cBoxRegionEditor(r):r.shape==='sphere'?`<label>距离中心<select data-c-region="origin">${opts([['fixed','固定坐标'],['actor','事件发起者'],['target','目标玩家'],['observer','观看者'],['self','本对象']],r.origin)}</select></label>${r.origin==='fixed'?`<div class="rf-region-point"><strong>中心点</strong><div class="rf-region-xyz">${['X','Y','Z'].map(axis=>field(axis,'center'+axis)).join('')}</div></div>`:''}${field('半径（格）','radius')}`:''}${cField('优先级','priority',n.priority,'number')}<p>点 A、点 B 是两个角，顺序和大小不限。整数端点包含整格，小数端点按精确边界。多个区域共用本卡的事件和时钟；区域重叠不会重复执行。新建范围自动读取当前游戏维度，未连接游戏时请手动填写。固定坐标距离必须指定维度。不同维度之间不计算距离。缺少位置或未加载时，两条出口均不执行。自定义维度可直接填写 ID。</p>`;
  }
  function cRangeSimulation(){
    if(!cBoard().nodes.some(n=>n.type==='range'||n.mounts?.range||n.players?.region||n.itemArea))return '';
    const positions=cBoard().positions||{},sources=cBoard().nodes.filter(n=>n.type==='trigger'&&(n.events||[n.event]).some(e=>['enter_range','leave_range'].includes(e)));
    const select=sources.length>1?`<label>本次跨越的范围卡<select id="rf-c-range-source">${opts([['','请选择本次实际跨越的卡片'],...sources.map(n=>[n.id,n.name||n.event])],cBoard().simRangeSource||'')}</select></label><p>只模拟所选卡片的进入／离开输入，并检查当前模拟位置；不会因站在另一个范围内就补造跨越。游戏中由移动自动检测所有范围。</p>`:'';
    return `${select}<details><summary>范围模拟 · 各对象位置</summary>${['actor','target','observer','self'].map(who=>{const p=positions[who]||{dimension:'minecraft:overworld',x:0,y:64,z:0,loaded:true};return `<fieldset><legend>${cSources[who]}</legend><label>维度<input data-c-position="${who}:dimension" value="${esc(p.dimension)}"></label>${['x','y','z'].map(axis=>`<label>${axis.toUpperCase()}<input type="number" step="any" data-c-position="${who}:${axis}" value="${p[axis]}"></label>`).join('')}<label><input type="checkbox" data-c-position="${who}:loaded" ${p.loaded?'checked':''}>位置已加载</label></fieldset>`;}).join('')}</details>`;
  }
  document.addEventListener('change',event=>{if(event.target.id!=='rf-c-range-source')return;event.stopImmediatePropagation();cBoard().simRangeSource=event.target.value;cLastResult='';cDraw();cPreview();persist();},true);
  cRead.position=who=>cBoard().positions?.[who]||{dimension:'minecraft:overworld',x:0,y:64,z:0,loaded:true};
  function cRangeChange(el){if(el.hasAttribute('data-c-region')){
      const n=cCurrent();if(n?.type!=='range')return false;
      const next={...n.region,[el.dataset.cRegion]:el.type==='number'?(el.value.trim()===''?null:numberFrom(el)):el.value.trim()};
      el.setCustomValidity('');
      cCommit(()=>n.region=cRegionDraft(next),true);cInspector();return true;
    }
    if(el.hasAttribute('data-c-position')){const [who,key]=el.dataset.cPosition.split(':'),value=el.type==='checkbox'?el.checked:el.type==='number'?numberFrom(el):el.value.trim();if(value===null)return true;cCommit(()=>{const b=cBoard();b.positions??={};b.positions[who]??={dimension:'minecraft:overworld',x:0,y:64,z:0,loaded:true};b.positions[who][key]=value;},true);return true;}
    return false;
  }
