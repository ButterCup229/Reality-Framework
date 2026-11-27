  // Appearance is a passive mounted component. Each display context has its own
  // explicit selection; an empty selection differs from inheriting the inventory.
  Object.assign(cAbilities,{appearance:'外观',model:'旧模型',texture:'旧材质'});
  cPassiveAbilities.push('appearance','model','texture');
  cMountPresets.unshift({title:'外观素材',items:[['appearance','外观','贴图、模型、尺寸与碰撞',['item','block','entity']]]});
  const cAppearanceContexts=new Map();
  function cAssetEditor(n){return `<p data-asset-game-notice>${esc(cAssetGameNotice(cAppearanceObject(n)))}</p>`+cAssetPreview(n,true);}
  function cNativeAppearanceEditor(owner){
    if(!owner)return '';
    const ids=owner.kind==='entity'?Object.keys(RFVanillaData.entityResources.entities):owner.kind==='block'?Object.keys(RFVanillaData.states):Object.keys(RFVanillaData.models).filter(id=>id.startsWith('minecraft:item/')).map(id=>id.replace(':item/',':'));
    const fields=owner.kind==='item'?[['appearance','背包 / 掉落物模型 ID'],['handSkin','手持模型 ID']]:[['appearance',owner.kind==='block'?'方块模型 ID':'生物模型 ID']];
    let info;try{info=RFAssetViewer.vanillaInfo(owner.props.appearance||'',owner.kind,owner.props.previewVariant);}catch{}
    return `<div class="rf-c-native-fields">${fields.map(([key,label])=>`<label>${label}<input data-c-appearance-owner="${key}" list="rf-native-resources" value="${esc(owner.props[key]||owner.props.appearance||'')}" placeholder="minecraft:stone 或 modid:block" autocomplete="off"></label>`).join('')}<datalist id="rf-native-resources">${ids.map(id=>`<option value="${esc(id)}">${esc(RFVanillaData.names[owner.kind+'.minecraft.'+id.split(':')[1]]||RFVanillaData.names['block.minecraft.'+id.split(':')[1]]||id)}</option>`).join('')}</datalist>${info?.variants.length>1?`<label>方块状态（仅网页预览）<select data-c-appearance-owner="previewVariant">${opts(info.variants.map(v=>[v,cVanillaVariantLabel(v)]),info.variants.includes(owner.props.previewVariant)?owner.props.previewVariant:info.variants[0])}</select></label>`:''}</div><p>填写原版或已安装 Mod 的 ID，读取它的模型与默认贴图。下方贴图区域可覆盖模型表面。</p>`;
  }
  function cAppearanceObject(n,context=null,board){
    if(!n||n.type!=='object')return n;
    context??=n.props?.previewPlace==='hand'?'held':'inventory';
    board??=(model.canvas?.boards||[]).find(b=>b.nodes.some(x=>x.id===n.id));
    const props={...n.props};
    if(n.kind==='item')props.previewPlace=context==='held'?'hand':'inventory';
    for(const f of board?.nodes.filter(x=>x.type==='function'&&x.parentId===n.id&&['appearance','model','texture'].includes(x.ability))||[]){
      const p=f.params||{};
      for(const kind of f.ability==='appearance'?['model','texture']:[f.ability]){
        const slot=c=>f.ability==='appearance'?RFAppearance.key(kind,c):c;
        const value=context==='inventory'||n.kind!=='item'?p[slot('inventory')]:(p[slot(context)]??'$inherit');
        props[kind+'Asset']=value==='$inherit'?(p[slot('inventory')]||''):(value||'');
      }
      for(const k of ['rotationX','rotationY','rotationZ','modelAnimation','animationRate'])if(p[k]!==undefined)props[k]=p[k];
    }
    return {...n,props};
  }
  function cUpgradeAppearance(){RFAppearance.migrate(model,uid);}
  function cAppearanceEditor(n){
    if(n.ability!=='appearance')return '';
    const owner=cAppearanceOwner(n),p=n.params||{},contexts=owner?.kind==='item'?[['inventory','背包中'],['held','拿在手上'],['ground','地面掉落物']]:[['inventory','对象外观']];
    const context=cAppearanceContexts.get(n.id)||'inventory',view=owner&&cAppearanceObject(owner,context);
    const slots=kind=>contexts.map(([c,title])=>{const key=RFAppearance.key(kind,c),label=kind==='model'?'模型':'贴图';return `<label>${title} · ${label}<select data-c-appearance="${key}">${opts([...(c==='inventory'?[]:[['$inherit','沿用背包'+label]]),['',kind==='model'?'使用基础模型':'沿用模型自带材质'],...cAssets().filter(a=>a.kind===kind).map(a=>[a.id,a.name])],p[key]??(c==='inventory'?'':'$inherit'))}</select></label>`;}).join('');
    const button=kind=>`<button data-asset-library="${n.id}" data-asset-kind="${kind}">导入 / 选择${kind==='model'?'模型':'贴图'}</button>`;
    const hasModel=contexts.some(([c])=>p[RFAppearance.key('model',c)]&&p[RFAppearance.key('model',c)]!=='$inherit');
    const transforms=hasModel?`<details><summary>模型旋转与动画</summary>${['rotationX','rotationY','rotationZ','modelAnimation','animationRate'].map(key=>`<label>${({rotationX:'X 轴旋转（度）',rotationY:'Y 轴旋转（度）',rotationZ:'Z 轴旋转（度）',modelAnimation:'动画片段序号（-1 为静态）',animationRate:'动画采样率（1–20）'})[key]}<input type="number" step="${key.startsWith('rotation')?'any':'1'}" data-c-appearance="${key}" value="${p[key]??(key==='animationRate'?20:0)}"></label>`).join('')}</details>`:'';
    return `<section data-c-appearance-role="appearance"><h3>模型与尺寸</h3>${cNativeAppearanceEditor(owner)}${slots('model')}${button('model')}${transforms}${view?cEntityAppearanceEditor(view):''}${owner?.kind==='block'?cBlockSizeEditor(owner,hasModel):''}<h3>贴图</h3>${slots('texture')}${button('texture')}${view?cEntityLayerEditor(view):''}${cEntityBodyEditor(n)}${view?`<h3>组合效果预览</h3><label>预览位置<select data-c-appearance-preview>${opts(contexts,context)}</select></label>${cAssetPreview(view,true,context)}`:''}<details><summary>使用说明</summary><p>模型控制形状，贴图覆盖模型表面。背包、手持和掉落物独立选择；留空与沿用背包是不同设置。更换模型保留贴图，更换贴图保留模型。实体碰撞为同一目标共享；可见、互动和穿过仍在对应子卡配置。</p>${view?`<p data-asset-game-notice>${esc(cAssetGameNotice(view))}</p>`:''}</details></section>`;
  }
  function cBlockSizeEditor(owner,hasModel){return hasModel?`<label>方块模型大小（1 为原尺寸）<input type="number" step="any" min="0.0001" data-c-appearance-scale value="${owner.props.visualScale??1}"></label><p>缩放导入模型；方块仍占用一个坐标，碰撞沿用基础方块。</p>`:'<p>基础方块的尺寸和碰撞沿用所选游戏方块；导入模型后可以调整显示大小。</p>';}
  function cAppearanceChange(el){
    const n=cCurrent();if(!n||n.ability!=='appearance')return false;
    if(el.hasAttribute('data-c-appearance-owner')){
      const owner=cAppearanceOwner(n),key=el.dataset.cAppearanceOwner;let value=el.value.trim();if(!owner)return true;
      if(key!=='previewVariant'){if(!value.includes(':'))value='minecraft:'+value;if(!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(value)){el.setCustomValidity('请填写完整游戏 ID，例如 modid:block');el.reportValidity();return true;}}
      el.setCustomValidity('');if(owner.props[key]===value)return true;
      cCommit(()=>{if(key==='appearance'&&owner.props.handSkin===owner.props.appearance)owner.props.handSkin=value;owner.props[key]=value;if(key!=='previewVariant')delete owner.props.previewVariant;},true);cInspector();return true;
    }
    if(el.hasAttribute('data-c-appearance-scale')){const value=numberFrom(el),owner=cAppearanceOwner(n);if(value===null||value<=0){el.setCustomValidity('大小需要大于 0');el.reportValidity();return true;}el.setCustomValidity('');cCommit(()=>owner.props.visualScale=value,true);cInspector();return true;}
    if(el.hasAttribute('data-c-appearance-preview')){cAppearanceContexts.set(n.id,el.value);cInspector();return true;}
    if(!el.hasAttribute('data-c-appearance'))return false;
    const key=el.dataset.cAppearance,value=el.type==='number'?numberFrom(el):el.value;if(value===null)return true;
    if(/^(model|texture)(Inventory|Held|Ground)$/.test(key)&&value&&value!=='$inherit'&&cAsset(value)?.kind!==(key.startsWith('model')?'model':'texture')){announce('请选择此类型的有效素材');return true;}
    if(key==='modelAnimation'&&(!Number.isInteger(value)||value< -1)||key==='animationRate'&&(!Number.isInteger(value)||value<1||value>20)){el.setCustomValidity('请使用有效整数：动画序号至少 -1，采样率 1–20');el.reportValidity();return true;}
    cCommit(()=>{n.params??={};n.params[key]=value;},true);cInspector();return true;
  }
  function cApplyAppearanceAsset(n,a){
    if(n.type==='function'&&n.ability==='appearance'){
      if(cAssetKind&&a.kind!==cAssetKind)throw Error('请选择当前分区的素材');
      n.params??={};n.params[RFAppearance.key(a.kind,cAppearanceContexts.get(n.id)||'inventory')]=a.id;return true;
    }
    if(n.type==='object'&&['item','block','entity'].includes(n.kind)){
      let f=cBoard().nodes.find(x=>x.type==='function'&&x.parentId===n.id&&x.ability==='appearance');
      if(!f){f=cNode('function',n.x+260,n.y);Object.assign(f,{ability:'appearance',name:'外观',params:{}});cBoard().nodes.push(f);cMount(f,n);}
      f.params[RFAppearance.key(a.kind,'inventory')]=a.id;f.enabled=true;return true;
    }
    return false;
  }
