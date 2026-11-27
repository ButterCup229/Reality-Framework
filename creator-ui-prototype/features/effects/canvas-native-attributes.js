  function cBuffCategoryEditor(n){
    const category=n.effect==='attribute'?'attribute':n.effect==='status'?'status':'native_value';
    return `<label>子卡类型<select data-c-buff-category>${opts([['status','原版 Buff'],['native_value','数值修改'],['attribute','属性修改']],category)}</select></label>`+(n.effect==='buff'?cBuffValueSourceEditor(n):'');
  }
  function cBuffValueSourceEditor(n){return `<label>数值来源<select data-c-buff-value-source>${opts([['native_value','原版生命／饥饿度'],['buff','自定义数据库数值（临时修正）']],n.effect==='buff'?'buff':'native_value')}</select></label>`;}
  function cNativeDefaults(n){
    if(n.effect==='damage'||n.effect==='heal'){n.nativeOperation=n.effect;n.effect='native_value';}
    n.value=1;n.enabled=true;
    if(n.effect==='attribute'){n.attribute='max_health';n.attributeMode='set';n.value=20;n.attributeDurationMode='timed';n.duration=200;}
    else n.nativeOperation??='damage';
    if(!['actor','target'].includes(n.target)&&!(n.target==='self'&&cBoard().kind==='entity'))n.target='actor';
  }
  function cNativeTitle(n){return n.effect==='attribute'?'属性修改 · '+(RFNativeAttributes.attributes[n.attribute]?.[0]||'生命上限'):'数值修改 · '+(RFNativeAttributes.operations[RFNativeAttributes.operation(n)]||'生命');}
  function cNativeSummary(n){return (n.effect==='attribute'?(n.attributeMode==='add'?'增减 ':'设为 '):RFNativeAttributes.operations[RFNativeAttributes.operation(n)]+' ')+n.value+(n.effect==='attribute'?' · '+(RFNativeAttributes.duration(n)?RFNativeAttributes.duration(n)/20+' 秒':'永久'):'');}
  function cNativeEditor(n){
    const target=`<label>作用对象<select data-c-field="target">${opts(cEffectTargets(n),n.target)}</select></label>`;
    const attribute=n.attribute??'max_health',bounds=RFNativeAttributes.attributes[attribute];
    const fields=n.effect==='attribute'?`<label>属性<select data-c-native-attribute>${opts(Object.entries(RFNativeAttributes.attributes).map(([id,a])=>[id,a[0]]),attribute)}</select></label><label>操作<select data-c-field="attributeMode">${opts([['set','设置基础值'],['add','增减基础值']],n.attributeMode??'set')}</select></label>${cField('数额','value',n.value,'number')}<label>持续方式<select data-c-field="attributeDurationMode">${opts([['permanent','永久'],['timed','限时']],n.attributeDurationMode??'permanent')}</select></label>${(n.attributeDurationMode??'permanent')==='timed'?cField('持续 tick（20 tick = 1 秒）','duration',n.duration??200,'number'):''}<p>修改基础属性，保留装备及其他 Mod 的加成。限时到期移除此项并恢复剩余效果；同一子卡再次触发刷新时间，不重复叠加。永久设置会替换该属性已有的临时覆盖。${bounds?'基础值范围：'+bounds[1]+'–'+bounds[2]+'。':''}提高生命上限不会自动回血；降低上限会截断超出的生命。正在生效的玩家对象属性覆盖仍优先。</p>`:
      `${cBuffValueSourceEditor(n)}<label>操作<select data-c-native-operation>${opts(Object.entries(RFNativeAttributes.operations),RFNativeAttributes.operation(n))}</select></label>${cField('数额','value',n.value,'number')}<p>触发时执行一次，不附加药水。生命 2 点为一颗心；伤害遵循原版护甲、无敌帧和保护。饥饿度为 0–20，只对玩家生效，增减结果自动限制在范围内。</p>`;
    const guidance=n.effect==='attribute'&&n.attributeMode==='add'?`<p>增减填写绝对数值，不是百分比。结果越界会拒绝本次整组效果，包含同次连接的扣血等效果。${attribute==='movement_speed'?'普通玩家基础移动速度通常为 0.1；减少 25% 可填 -0.025，填写 -0.25 会低于 0。已修改基础速度的玩家应按实际值计算。':''}</p>`:'';
    return cBuffCategoryEditor(n)+target+fields+guidance+cEffectTargetHelp(n);
  }
  document.addEventListener('change',event=>{
    const el=event.target;if(!root.contains(el))return;
    if(!['data-c-buff-category','data-c-buff-value-source','data-c-native-attribute','data-c-native-operation'].some(k=>el.hasAttribute(k)))return;
    event.stopImmediatePropagation();const n=cCurrent();if(!n||n.type!=='effect')return;
    if(el.hasAttribute('data-c-buff-category')||el.hasAttribute('data-c-buff-value-source')){
      const kind=el.value;if(!['status','native_value','attribute','buff'].includes(kind))return;
      if(kind==='buff'&&!cRefs(n.target).length){announce('请先为此目标创建自定义数值');cInspector();return;}
      cCommit(()=>{n.effect=kind;cInitEffect(n);if(kind==='buff'){n.ref=cRefs(n.target)[0].id;n.text='reality:custom_status';n.value=1;n.duration=200;n.enabled=true;}if(!cEffectTargets(n).some(([key])=>key===n.target))n.target='actor';});
    }else if(el.hasAttribute('data-c-native-attribute')&&RFNativeAttributes.attributes[el.value])cCommit(()=>{n.attribute=el.value;n.value=n.attributeMode==='add'?0:RFNativeAttributes.attributes[el.value][3];});
    else if(el.hasAttribute('data-c-native-operation')&&Object.hasOwn(RFNativeAttributes.operations,el.value))cCommit(()=>{n.nativeOperation=el.value;n.value=el.value==='food_set'?20:1;});
  },true);
