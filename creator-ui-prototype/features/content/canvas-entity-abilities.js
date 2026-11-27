// Loaded after canvas-mounts.js inside the editor scope.
Object.assign(cAbilities,{entity_attributes:'生物共享属性',entity_ai:'生物共享 AI'});
Object.assign(cFunctionFields,RFEntityAbilities.fields);
cFunctionOptions.aiMode=RFEntityAbilities.modes;
cFunctionOptions.targetPolicy=[['nearest','最近的合格玩家'],['attacker','最近伤害它的玩家'],['lowest_health','生命值最低的合格玩家'],['player','指定玩家']];
cPassiveAbilities.push('entity_attributes','entity_ai');
cMountPresets.find(g=>g.title==='能力与属性').items.push(
  ['entity_attributes','生物共享属性','移动速度、护甲、韧性、击退抗性、追踪范围；同一真实生物共享',['entity']],
  ['entity_ai','生物共享 AI','驻守、巡逻、跟随、远离；攻击目标与寻路',['entity']]
);
function cEntityAbilityHelp(n){
  if(!RFEntityAbilities.owns(n.ability))return '';
  return '<p class="rf-help">这是同一真实生物共用的设置，不随观看者的外观分支切换。建议只在入口对象添加；同画板多个同类子卡必须一致。停用或撤销应用会移除本 Mod 的设置，保留原生属性和其他 Mod 的加成。</p>'+(n.ability==='entity_ai'?'<p class="rf-help">驻守在交战后返回驻点。巡逻按相对驻点的 XYZ 依次寻路，交战后接续原路线。跟随／远离选择范围内最近、可见、存活且不是旁观者的玩家；跟随距离到达后停止，远离通过原生寻路，不会瞬移。停止行走仍保留重力与击退。搜索范围与寻路倍率也用于“主动追击”态度；攻击间隔仅控制本 Mod 的主动追击，不改原生生物自身的攻击冷却。特殊 Mod 的自定义 Brain 或移动控制需单独实机检查。</p>':'<p class="rf-help">数值是额外加成，移动为倍率；不改写原生基值，不会每刻补血。最终效果仍受 Minecraft 对该属性的有效范围约束。</p>');
}
