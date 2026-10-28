  // Appearance is a passive mounted component. Each display context has its own
  // explicit selection; an empty selection differs from inheriting the inventory.
  Object.assign(cAbilities,{model:'模型',texture:'材质'});
  cPassiveAbilities.push('model','texture');
  cMountPresets.unshift({title:'外观素材',items:[['model','模型','背包、手持、地面掉落可分别配置',['item','block','entity']],['texture','材质','为各显示位置选择贴图',['item','block','entity']]]});
  const cAppearanceContexts=new Map();
  function cAssetEditor(n){return `<p data-asset-game-notice>${esc(cAssetGameNotice(cAppearanceObject(n)))}</p>`+cAssetPreview(n,true);}
  function cNativeAppearanceEditor(owner){
    if(!owner)return '';
    const ids=owner.kind==='entity'?Object.keys(RFVanillaData.entityResources.entities):owner.kind==='block'?Object.keys(RFVanillaData.states):Object.keys(RFVanillaData.models).filter(id=>id.startsWith('minecraft:item/')).map(id=>id.replace(':item/',':'));
    const fields=owner.kind==='item'?[['appearance','背包 / 掉落物模型 ID'],['handSkin','手持模型 ID']]:[['appearance',owner.kind==='block'?'方块模型 ID':'生物模型 ID']];
    let info;try{info=RFAssetViewer.vanillaInfo(owner.props.appearance||'',owner.kind,owner.props.previewVariant);}catch{}
    return `<div class="rf-c-native-fields">${fields.map(([key,label])=>`<label>${label}<input data-c-appearance-owner="${key}" list="rf-native-resources" value="${esc(owner.props[key]||owner.props.appearance||'')}" placeholder="minecraft:stone 或 modid:block" autocomplete="off"></label>`).join('')}<datalist id="rf-native-resources">${ids.map(id=>`<option value="${esc(id)}">${esc(RFVanillaData.names[owner.kind+'.minecraft.'+id.split(':')[1]]||RFVanillaData.names['block.minecraft.'+id.split(':')[1]]||id)}</option>`).join('')}</datalist>${info?.variants.length>1?`<label>方块状态（仅网页预览）<select data-c-appearance-owner="previewVariant">${opts(info.variants.map(v=>[v,cVanillaVariantLabel(v)]),info.variants.includes(owner.props.previewVariant)?owner.props.previewVariant:info.variants[0])}</select></label>`:''}</div><p>填写原版或已安装 Mod 的 ID，读取它的模型与默认贴图。材质卡可另行覆盖贴图。</p>`;
  }
  function cAppearanceObject(n,context=null,board){
    if(!n||n.type!=='object')return n;
    context??=n.props?.previewPlace==='hand'?'held':'inventory';
    board??=(model.canvas?.boards||[]).find(b=>b.nodes.some(x=>x.id===n.id));
    const props={...n.props};
    if(n.kind==='item')props.previewPlace=context==='held'?'hand':'inventory';
    for(const f of board?.nodes.filter(x=>x.parentId===n.id&&['model','texture'].includes(x.ability))||[]){
      const p=f.params||{},key=f.ability+'Asset',value=context==='inventory'||n.kind!=='item'?p.inventory:(p[context]??'$inherit');
      props[key]=value==='$inherit'?(p.inventory||''):(value||'');
      if(f.ability==='model')for(const k of ['rotationX','rotationY','rotationZ','modelAnimation','animationRate'])if(p[k]!==undefined)props[k]=p[k];
    }
    return {...n,props};
  }
  function cUpgradeAppearance(){
    for(const b of model.canvas?.boards||[])for(const n of [...b.nodes])if(n.type==='object'&&['item','block','entity'].includes(n.kind)){
      for(const ability of ['model','texture']){
        const key=ability+'Asset',p=n.props||{},extras=ability==='model'?['rotationX','rotationY','rotationZ','modelAnimation','animationRate']:[];
        if(!p[key]&&!['hand','ground'].some(c=>p[c+(ability==='model'?'ModelAsset':'TextureAsset')]))continue;
        if(b.nodes.some(f=>f.parentId===n.id&&f.ability===ability))continue;
        const f={id:uid(),type:'function',ability,name:cAbilities[ability],enabled:true,parentId:n.id,x:n.x+260,y:n.y,params:{inventory:p[key]||'',held:p['hand'+(ability==='model'?'ModelAsset':'TextureAsset')]??'$inherit',ground:p['ground'+(ability==='model'?'ModelAsset':'TextureAsset')]??'$inherit'}};
        for(const k of extras)if(p[k]!==undefined){f.params[k]=p[k];delete p[k];}
        delete p[key];delete p['hand'+(ability==='model'?'ModelAsset':'TextureAsset')];delete p['ground'+(ability==='model'?'ModelAsset':'TextureAsset')];
        b.nodes.push(f);b.edges.push({id:uid(),from:n.id,to:f.id,port:'next',mount:true});
      }
    }
  }
  function cAppearanceEditor(n){
    if(!['model','texture'].includes(n.ability))return '';
    const owner=cBoard().nodes.find(x=>x.id===n.parentId),p=n.params||{},contexts=owner?.kind==='item'?[['inventory','背包中'],['held','拿在手上'],['ground','地面掉落物']]:[['inventory','对象外观']];
    const isModel=n.ability==='model',label=isModel?'模型':'贴图';
    const assets=cAssets().filter(a=>a.kind===n.ability),context=cAppearanceContexts.get(n.id)||'inventory';
    const view=owner&&cAppearanceObject(owner,context);
    const fields=contexts.map(([key,title])=>`<label>${title} · ${label}<select data-c-appearance="${key}">${opts([...(key==='inventory'?[]:[['$inherit','沿用背包'+label]]),['',isModel?'使用基础模型':'沿用模型自带材质'],...assets.map(a=>[a.id,a.name])],p[key]??(key==='inventory'?'':'$inherit'))}</select></label>`).join('');
    const hasModel=contexts.some(([key])=>p[key]&&p[key]!=='$inherit');
    const modelFields=isModel&&hasModel?`<details><summary>模型旋转与动画</summary>${['rotationX','rotationY','rotationZ','modelAnimation','animationRate'].map(key=>`<label>${({rotationX:'X 轴旋转（度）',rotationY:'Y 轴旋转（度）',rotationZ:'Z 轴旋转（度）',modelAnimation:'动画片段序号（-1 为静态）',animationRate:'动画采样率（1–20）'})[key]}<input type="number" step="${key.startsWith('rotation')?'any':'1'}" data-c-appearance="${key}" value="${p[key]??(key==='animationRate'?20:0)}"></label>`).join('')}</details>`:'';
    const help=isModel?'基础模型从游戏 ID 读取；选择导入模型后，对应位置使用导入的形状。贴图覆盖在材质卡设置。':'未选择贴图时沿用模型自带材质；选择后覆盖对应位置的贴图。导入模型、生物和方块沿用各自的 UV；普通物品未使用导入模型时，由贴图生成物品图标。';
    return `<section class="rf-c-native-fields" data-c-appearance-role="${n.ability}"><p>${isModel?'模型卡：设置模型来源、形状、旋转与动画。':'材质卡：设置主体贴图与附加层贴图。'}</p>${isModel?'<h3>基础模型</h3>'+cNativeAppearanceEditor(owner):''}<h3>${isModel?'导入模型':'贴图覆盖'}</h3>${fields}<button data-asset-library="${n.id}">${isModel?'导入 / 选择模型':'导入 / 选择贴图'}</button>${modelFields}${owner?(isModel?cEntityAppearanceEditor(view):cEntityLayerEditor(view))+`<h3>组合效果预览</h3><label>预览位置<select data-c-appearance-preview>${opts(contexts,context)}</select></label>${cAssetPreview(view,true,context)}`:''}<details><summary>使用说明</summary><p>${help}</p><p>两张卡可以同时使用。背包、手持、掉落物分别设置；放置后的方块使用方块卡自己的外观。外观不改变功能、碰撞或掉落。</p>${view?`<p data-asset-game-notice>${esc(cAssetGameNotice(view))}</p>`:''}</details></section>`;
  }
  function cAppearanceChange(el){
    const n=cCurrent();if(!n||!['model','texture'].includes(n.ability))return false;
    if(el.hasAttribute('data-c-appearance-owner')){
      const owner=cAppearanceOwner(n),key=el.dataset.cAppearanceOwner;let value=el.value.trim();if(!owner)return true;
      if(key!=='previewVariant'){if(!value.includes(':'))value='minecraft:'+value;if(!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(value)){el.setCustomValidity('请填写完整游戏 ID，例如 modid:block');el.reportValidity();return true;}}
      el.setCustomValidity('');if(owner.props[key]===value)return true;
      cCommit(()=>{if(key==='appearance'&&owner.props.handSkin===owner.props.appearance)owner.props.handSkin=value;owner.props[key]=value;if(key!=='previewVariant')delete owner.props.previewVariant;},true);cInspector();return true;
    }
    if(el.hasAttribute('data-c-appearance-preview')){cAppearanceContexts.set(n.id,el.value);cInspector();return true;}
    if(!el.hasAttribute('data-c-appearance'))return false;
    const key=el.dataset.cAppearance,value=el.type==='number'?numberFrom(el):el.value;if(value===null)return true;
    if(['inventory','held','ground'].includes(key)&&value&&value!=='$inherit'&&cAsset(value)?.kind!==n.ability){announce('请选择此类型的有效素材');return true;}
    if(key==='modelAnimation'&&(!Number.isInteger(value)||value< -1)||key==='animationRate'&&(!Number.isInteger(value)||value<1||value>20)){el.setCustomValidity('请使用有效整数：动画序号至少 -1，采样率 1–20');el.reportValidity();return true;}
    cCommit(()=>{n.params??={};n.params[key]=value;},true);cInspector();return true;
  }
  function cApplyAppearanceAsset(n,a){
    if(n.type==='function'&&['model','texture'].includes(n.ability)){
      if(n.ability!==a.kind)throw Error('当前是'+cAbilities[n.ability]+'卡，请选择同类型素材');
      n.params??={};n.params[cAppearanceContexts.get(n.id)||'inventory']=a.id;return true;
    }
    if(n.type==='object'&&['item','block','entity'].includes(n.kind)){
      let f=cBoard().nodes.find(x=>x.parentId===n.id&&x.ability===a.kind);
      if(!f){f=cNode('function',n.x+260,n.y);Object.assign(f,{ability:a.kind,name:cAbilities[a.kind],params:{}});cBoard().nodes.push(f);cMount(f,n);}
      f.params.inventory=a.id;f.enabled=true;return true;
    }
    return false;
  }
