// Shared physical mob controls. Appearance remains observer-relative; these controls do not.
const RFEntityAbilities=(()=>{
  const fields={
    entity_attributes:[['movementMultiplier','真实移动速度倍率',1],['armorBonus','额外护甲',0],['toughnessBonus','额外护甲韧性',0],['knockbackResistanceBonus','额外击退抗性（-1～1）',0],['followRangeBonus','原生追踪范围加值（格）',0]],
    entity_ai:[['aiMode','共享 AI 模式','native'],['aiRange','搜索玩家范围（1～256 格）',32],['stopDistance','跟随停止距离（格）',2],['aiSpeed','寻路移动倍率',1],['attackIntervalTicks','主动追击攻击间隔（tick）',20],['targetPolicy','攻击目标选择','nearest'],['targetPlayer','指定玩家的游戏名或 UUID',''],['route','巡逻点（相对驻点 XYZ，多个点用分号隔开）','0 0 0; 4 0 0']]
  };
  const modes=[['native','沿用原生 AI／对玩家态度'],['stationary','停止主动行走'],['follow','跟随附近玩家'],['flee','远离附近玩家'],['guard','驻守出生点'],['patrol','按路点巡逻']];
  function owns(ability){return Object.hasOwn(fields,ability);}
  function defaults(ability){return Object.fromEntries((fields[ability]||[]).map(([key,,value])=>[key,value]));}
  function error(node){
    if(node?.type!=='function'||!owns(node.ability))return '';
    const raw=node.params??{},p={...defaults(node.ability),...raw},known=defaults(node.ability);
    if(Object.keys(raw).some(k=>!Object.hasOwn(known,k)))return '生物共享能力存在未知参数';
    if(Object.entries(known).some(([key,value])=>typeof p[key]!==typeof value||typeof value==='number'&&!Number.isFinite(p[key])))return '生物共享能力参数类型错误';
    if(node.ability==='entity_attributes'){
      if(p.movementMultiplier<0||p.movementMultiplier>16)return '生物移动倍率需要在 0～16 之间';
      if(p.knockbackResistanceBonus< -1||p.knockbackResistanceBonus>1)return '击退抗性加值需要在 -1～1 之间';
    }else{
      if(!modes.some(([id])=>id===p.aiMode))return '未知共享 AI 模式';
      if(!['nearest','attacker','lowest_health','player'].includes(p.targetPolicy))return '未知的攻击目标选择';
      if(p.targetPolicy==='player'&&!/^(?:[a-z0-9_]{1,16}|[a-f0-9]{32}|[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})$/i.test(p.targetPlayer))return '请填写目标玩家的游戏名或 UUID';
      if(p.aiMode==='patrol'){
        const rows=p.route.split(/[;；\r\n]+/).filter(s=>s.trim()).map(s=>s.trim().split(/[\s,，]+/));
        if(rows.length<2||rows.length>64||rows.some(row=>row.length!==3||row.some(v=>!/^[-+]?\d+$/.test(v)||Math.abs(Number(v))>4096)))return '巡逻需填写 2～64 个相对驻点的整数 XYZ';
      }
      if(p.aiRange<=0||p.aiRange>256)return 'AI 搜索范围需要大于 0 且不超过 256 格';
      if(p.stopDistance<0||p.stopDistance>p.aiRange)return '跟随停止距离需要在 0～搜索范围之间';
      if(p.aiSpeed<=0||p.aiSpeed>16)return 'AI 寻路速度倍率需要大于 0 且不超过 16';
      if(!Number.isSafeInteger(p.attackIntervalTicks)||p.attackIntervalTicks<1||p.attackIntervalTicks>72000)return '主动追击攻击间隔需要 1～72000 的整数 tick';
    }
    return '';
  }
  function boardError(board){
    const declared=new Map();
    for(const n of board.nodes||[]){
      if(n.type!=='function'||!owns(n.ability))continue;
      const invalid=error(n);if(invalid)return invalid;
      if(n.enabled===false)continue;
      const signature=JSON.stringify(fields[n.ability].filter(([k])=>(k!=='route'||n.params?.aiMode==='patrol')&&(k!=='targetPlayer'||n.params?.targetPolicy==='player')).map(([key,,fallback])=>n.params?.[key]??fallback));
      if(declared.has(n.ability)&&declared.get(n.ability)!==signature)return '同一生物共用真实属性和 AI；多个同类子卡参数必须一致，不能按观察者分别改身体';
      declared.set(n.ability,signature);
    }
    return '';
  }
  function edgeError(a,z){
    if(a?.type==='function'&&owns(a.ability))return '生物共享能力是属性子卡，没有触发出口';
    if(z?.type==='function'&&owns(z.ability)&&(a?.type!=='object'||a.kind!=='entity'))return '生物共享能力只能挂载到生物对象';
    return '';
  }
  return {fields,modes,owns,defaults,error,boardError,edgeError};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFEntityAbilities;
