  function cIsPeek(n){return n?.ability==='peek'||n?.type==='effect'&&n.effect==='peek';}
  function cPeekEditedNode(el){const owner=el.closest('[data-peek-editor]');return owner&&cBoard()?.nodes.find(n=>n.id===owner.dataset.peekEditor);}
  function cPeekRefs(source){
    if(!cInstanceSession)return cRefs(source);
    // Applied item sources retain only their dependencies. The world still owns the full variable catalogue.
    const defs=new Map(model.variables.map(v=>[v.id,v]));
    for(const v of cInstanceSession.original.variables)if(!defs.has(v.id))defs.set(v.id,v);
    return cRefs(source,[...defs.values()]);
  }
  function cPeekImport(definition){
    if(cInstanceSession&&!model.variables.some(v=>v.id===definition.id))model.variables.push(clone(definition));
  }
  function cPeekOwner(n){
    const board=cBoard(),owner=n.parentId||board.edges.find(e=>e.to===n.id)?.from;
    return board.nodes.find(x=>x.id===owner&&x.type==='object'&&['item','block'].includes(x.kind));
  }
  function cPeekSurfaceContext(n){
    const owner=cPeekOwner(n),asset=cAsset(owner?.props?.modelAsset);
    let parts=[],error='';if(asset?.kind==='model')try{parts=RFAssetViewer.parts(asset);}catch(e){error=e.message;}
    const binding=n.peekSurface,stale=!!binding&&(binding.modelAsset!==asset?.id||binding.parts.some(id=>!parts.some(p=>p.id===id)));
    return {owner,asset,parts,error,binding,stale};
  }
  function cPeekSurfaceEditor(n){
    const {owner,asset,parts,error,binding,stale}=cPeekSurfaceContext(n);
    if(!owner)return '<h3>透视窗口</h3><p>将物品或方块对象连接到这张效果卡，再选择窗口。</p>';
    const custom=!!binding,selected=new Set(stale?[]:binding?.parts||[]);
    return `<h3>透视窗口</h3><p>窗口取自实物的透光部分。放置窗口选中的面必须共面（动画每一帧也须共面）；手持镜片可选择多面。</p><label>窗口形状<select data-peek-surface-mode><option value="default" ${!custom?'selected':''}>实物透光部分</option><option value="model" ${custom?'selected':''} ${!asset&&!custom?'disabled':''}>自定义模型部件</option></select></label>${!asset?'<p>先在所属对象的“自定义素材”中选择模型，才能指定不规则窗口。</p>':''}${!custom?(asset?'<p>已导入自定义模型；需要沿镜片轮廓窥视时，请选择“自定义模型部件”。</p>':'<p>玻璃从透明处透视，泥土没有透视窗口。怀表打开表盖后使用表盘。</p>'):`${error?`<p role="alert">无法读取模型：${esc(error)}</p>`:''}${stale?'<p role="alert">模型已更换或原部件不存在，旧绑定已保留但不应用到新模型。请重新选择窗口。</p>':''}${asset&&stale?'<button data-peek-rebind>使用当前模型，重新选择窗口</button>':''}${asset&&!stale?`<p>勾选真正用来透视的镜片，可选择多个部件。青色高亮表示所选窗口，外壳保持原外观。</p><div class="rf-peek-parts">${parts.map(p=>`<label class="rf-check"><input type="checkbox" data-peek-part="${esc(p.id)}" ${selected.has(p.id)?'checked':''}><span>${esc(p.name)} · 部件 ${p.node+1} / 面组 ${p.primitive+1}<small>材质：${esc(p.material)}${p.transparent?' · 含透明效果':''}</small></span></label>`).join('')||'<p>模型里没有可选择的表面。</p>'}</div><p role="status">${selected.size?`已选 ${selected.size} 个窗口部件`:'尚未选择窗口；不会自动把整个模型作为镜片。'}</p><button data-peek-transparent ${parts.some(p=>p.transparent)?'':'disabled'}>选择含透明效果的部件</button><button data-peek-clear>清空选择</button><p>透明材质只用于辅助筛选；请选择后核对高亮，避免把外壳或其他玻璃一起选入。</p>`:''}${asset?`<div class="rf-asset-preview large"><canvas data-asset-model="${esc(asset.id)}" data-asset-skin="${esc(owner.props?.textureAsset||'')}" data-asset-node="${esc(owner.id)}" data-peek-function="${esc(n.id)}" data-preview-interactive width="400" height="260" aria-label="透视窗口部件预览"></canvas><span class="rf-asset-caption">拖动旋转 · 滚轮缩放 · 青色为选中窗口</span></div>`:''}<p>预览用于核对窗口轮廓，不显示另一场景。若镜片与外壳属于同一个面组，请先在 Blockbench 中将它们拆分。</p>`}`;
  }
  document.addEventListener('change',event=>{
    const el=event.target;if(!root.contains(el)||!el.matches('[data-peek-surface-mode],[data-peek-part]'))return;
    event.stopImmediatePropagation();const n=cPeekEditedNode(el);if(!cIsPeek(n))return;
    const {asset,parts,binding,stale}=cPeekSurfaceContext(n);
    if(el.hasAttribute('data-peek-surface-mode')){
      if(el.value==='default'){cCommit(()=>delete n.peekSurface);return;}
      if(!asset){announce('先在所属对象选择自定义模型。');cInspector();return;}
      cCommit(()=>n.peekSurface={mode:'model',modelAsset:asset.id,parts:[]});return;
    }
    if(!binding||stale||!parts.some(p=>p.id===el.dataset.peekPart))return;
    const selected=new Set(binding.parts);if(el.checked)selected.add(el.dataset.peekPart);else selected.delete(el.dataset.peekPart);
    cCommit(()=>binding.parts=parts.filter(p=>selected.has(p.id)).map(p=>p.id));
  },true);
  document.addEventListener('click',event=>{
    const el=event.target.closest('[data-peek-rebind],[data-peek-transparent],[data-peek-clear]');if(!el||!root.contains(el))return;
    event.stopImmediatePropagation();const n=cPeekEditedNode(el);if(!cIsPeek(n))return;
    const {asset,parts,binding,stale}=cPeekSurfaceContext(n);if(!asset)return;
    if(el.hasAttribute('data-peek-rebind')){cCommit(()=>n.peekSurface={mode:'model',modelAsset:asset.id,parts:[]});return;}
    if(!binding||stale)return;
    cCommit(()=>binding.parts=el.hasAttribute('data-peek-transparent')?parts.filter(p=>p.transparent).map(p=>p.id):[]);
  },true);
  function cPeekEditor(n){
    if(!cIsPeek(n))return '';
    const owner=cPeekOwner(n);
    return `<div data-peek-editor="${esc(n.id)}">${cPeekSurfaceEditor(n)}<h3>透过它看见什么</h3><p>${owner?.kind==='block'?'放置窗口：只在窗口轮廓内显示另一套条件下的场景。':'手持窥视：只在窥视区域内显示另一套条件下的场景。'}未覆盖的数值沿用当前观看环境。</p>${(n.peekOverrides||[]).map((row,i)=>`<div class="rf-c-condition"><label>数值来源<select data-peek-row="${i}" data-peek-key="source">${opts([['observer','观看者'],['world','世界'],['self','被观察对象自身']],row.source)}</select></label><label>使用的数值<select data-peek-row="${i}" data-peek-key="ref">${opts(cPeekRefs(row.source).map(v=>[v.id,domains[v.domain]+' · '+v.name]),row.ref)}</select></label><label>仅观看时按此值判断<input type="number" step="any" data-peek-row="${i}" data-peek-key="value" value="${row.value}"></label><button data-peek-remove="${i}">移除此覆盖</button></div>`).join('')}<button data-peek-add>＋ 添加观看数值</button><p>不修改真实数值，不触发效果，不改变碰撞。生物也只改变观看画面，生命、移动、AI 和死亡保持原状。</p><div class="rf-help">手持时通过实物窗口观看；放置后看向该方块选中窗口，32 格内转头或移动不会取消选中。服务端核验当前对象是否仍有窥视能力，只读取已加载区域。自身覆盖对窗口里每个对应分区的对象生效，不是只改窗户；模型镜片严格绑定所选模型，换模型后须重新选部件。玩家、地面物品与装备也读取各自的窥视表现，不执行玩法。</div></div>`;
  }
  document.addEventListener('click',event=>{
    const button=event.target.closest('[data-peek-add],[data-peek-remove]');if(!button||!root.contains(button))return;
    event.stopImmediatePropagation();const n=cPeekEditedNode(button);if(!cIsPeek(n))return;
    if(button.hasAttribute('data-peek-remove')){cCommit(()=>n.peekOverrides.splice(Number(button.dataset.peekRemove),1));return;}
    for(const source of ['observer','world','self']){
      const v=cPeekRefs(source).find(v=>!(n.peekOverrides||[]).some(row=>row.source===source&&row.ref===v.id));
      if(!v)continue;
      cCommit(()=>{cPeekImport(v);(n.peekOverrides??=[]).push({source,ref:v.id,value:v.initial??0});});return;
    }
    announce('没有可再添加的数值。可以在左侧数值数据库中创建，然后返回当前画板。');
  },true);
  document.addEventListener('change',event=>{
    const el=event.target;if(!root.contains(el)||!el.hasAttribute('data-peek-row'))return;
    event.stopImmediatePropagation();const n=cPeekEditedNode(el),i=Number(el.dataset.peekRow),key=el.dataset.peekKey;
    if(!cIsPeek(n)||!n.peekOverrides?.[i])return;
    const row={...n.peekOverrides[i]};
    if(key==='value'){if(!el.value.trim()||!Number.isFinite(Number(el.value))){el.setCustomValidity('需要有限数字');el.reportValidity();return;}row.value=Number(el.value);}
    else if(key==='source'){row.source=el.value;const v=cPeekRefs(row.source).find(v=>!n.peekOverrides.some((x,j)=>j!==i&&x.source===row.source&&x.ref===v.id));if(!v){announce('此分区没有可用的其他数值。');cInspector();return;}row.ref=v.id;}
    else row.ref=el.value;
    if(n.peekOverrides.some((x,j)=>j!==i&&x.source===row.source&&x.ref===row.ref)){announce('同一个来源的数值只能覆盖一次。');cInspector();return;}
    el.setCustomValidity('');if(JSON.stringify(row)===JSON.stringify(n.peekOverrides[i]))return;
    const definition=cPeekRefs(row.source).find(v=>v.id===row.ref);if(!definition){cInspector();return;}
    cCommit(()=>{cPeekImport(definition);n.peekOverrides[i]=row;},key==='value');
  },true);
