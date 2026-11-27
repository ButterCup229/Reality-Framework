// Native gameplay values are not IDs from the custom variable database.
const RFNativeAttributes=(()=>{
  const attributes={max_health:['生命上限',1,1024,20],attack_damage:['攻击伤害',0,2048,1],attack_speed:['攻击速度',0,1024,4],armor:['护甲',0,30,0],armor_toughness:['护甲韧性',0,20,0],knockback_resistance:['击退抗性',0,1,0],entity_interaction_range:['实体交互／攻击距离',0,64,3],block_interaction_range:['方块交互／挖掘距离',0,64,4.5],movement_speed:['移动速度',0,1024,.1],block_break_speed:['挖掘速度倍率',0,1024,1]};
  const operations={damage:'减少生命（伤害）',heal:'恢复生命',food_add:'增减饥饿度',food_set:'设置饥饿度'};
  const isNative=n=>['native_value','attribute','damage','heal'].includes(n?.effect);
  const operation=n=>n.effect==='attribute'?'attribute_'+(n.attributeMode??'set'):n.effect==='native_value'?(n.nativeOperation??'damage'):n.effect;
  const channel=n=>n.effect==='attribute'?(n.attribute??'max_health'):operation(n).startsWith('food_')?'food':'health';
  const additiveGroup=nodes=>nodes.length>0&&nodes.every(isNative)&&['damage','heal','food_add','attribute_add'].includes(operation(nodes[0]))&&nodes.every(n=>operation(n)===operation(nodes[0])&&channel(n)===channel(nodes[0]));
  const duration=n=>n.effect==='attribute'&&(n.attributeDurationMode??'permanent')==='timed'?(n.duration??200):0;
  const same=(a,b)=>isNative(a)&&isNative(b)&&operation(a)===operation(b)&&channel(a)===channel(b)&&a.value===b.value&&duration(a)===duration(b);
  function validate(n,b){
    const op=operation(n),v=n.value;
    if(!['actor','target'].includes(n.target)&&!(n.target==='self'&&b?.kind==='entity'))throw Error('请选择实际玩家／事件目标，只有生物可选择自身');
    if(!Number.isFinite(v))throw Error('需要有限数字');
    if(n.effect==='attribute'){
      if(!['permanent','timed'].includes(n.attributeDurationMode??'permanent'))throw Error('属性时长模式无效');
      if((n.attributeDurationMode??'permanent')==='timed'&&(!Number.isInteger(duration(n))||duration(n)<1||duration(n)>2147483647))throw Error('限时属性需要正整数 tick，不超过 2147483647');
      const a=attributes[n.attribute??'max_health'];
      if(!a||!['attribute_set','attribute_add'].includes(op)||op==='attribute_set'&&(v<a[1]||v>a[2]))throw Error('属性或设置值超出原版范围');
    }else if(!Object.hasOwn(operations,op))throw Error('未知原版数值操作');
    else if(op==='damage'||op==='heal'){if(v<=0||v>3.4028234663852886e38)throw Error('伤害／恢复需要正数');}
    else if(!Number.isInteger(v)||Math.abs(v)>2147483647||op==='food_set'&&(v<0||v>20))throw Error('饥饿度需要整数，设置范围为 0–20');
  }
  return {attributes,operations,isNative,operation,channel,additiveGroup,same,duration,validate};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFNativeAttributes;
