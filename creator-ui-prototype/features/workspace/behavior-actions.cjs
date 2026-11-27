// One catalogue for authoring, validation and simulation. Keys match the game enum.
const RFBehaviorActions=(()=>{
  const rows=[
    ['break_block','破坏方块','block','方块'],['pickup_item','拾取物品','item','物品'],
    ['hurt_player','攻击接触玩家','player','实体'],['entity_collision','碰撞与推挤','entity','实体'],
    ['block_contact','选中／操作方块','block','方块'],['move','水平移动','none','移动'],
    ['jump','地面跳跃','none','移动'],['use_item','使用物品（总开关）','item','物品'],
    ['place_block','放置方块','block','方块'],['eat_item','食用物品','item','物品'],
    ['drink_item','饮用物品','item','物品'],['drop_item','丢弃物品','item','物品'],
    ['interact_block','右键操作方块','block','方块'],['interact_entity','与实体互动','entity','实体'],
    ['attack_entity','攻击接触实体','entity','实体'],['sprint','疾跑','none','移动'],
    ['sneak','潜行','none','移动'],['death','死亡','none','生存']
  ];
  const entries=Object.fromEntries(rows.map(([key,label,target,group])=>[key,{label,target,group}]));
  return {entries,keys:rows.map(r=>r[0]),labels:Object.fromEntries(rows.map(r=>r.slice(0,2))),
    target:key=>entries[key]?.target,entity:key=>['entity','player'].includes(entries[key]?.target)};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFBehaviorActions;
