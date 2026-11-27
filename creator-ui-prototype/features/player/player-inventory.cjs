/** Pure inventory policy: no simulated item generation or modification of actual inventory. */
const RFGraphPlayerInventory=({check,topology,inRegion,playerMatches})=>{
  const original='reality:original';
  const issue=(message,node)=>({kind:'error',message,...(node?{a:node.id}:{})});
  const validId=s=>typeof s==='string'&&!!s.trim()&&s===s.trim()&&s.length<=64&&!/[\x00-\x1f\x7f-\x9f]/.test(s);
  const defaults=()=>({mode:'vanilla',scope:'active',profiles:[],slots:[],respectKeepInventory:true});
  const playerInventoryApplies=b=>(!(b?.nodes||[]).some(n=>n.type==='object')||(b?.nodes||[]).some(n=>n.type==='object'&&n.kind==='player'))&&(b?.nodes||[]).some(n=>n.type==='effect'&&n.effect==='inventory');
  // Drafts may be unfinished, but malformed data must not crash the inspector/conflict view.
  function inventoryStructureError(n){
    if(n.inventoryProfile!==undefined&&typeof n.inventoryProfile!=='string')return '背包方案 ID 必须是文本';
    const d=n.inventoryDeath??defaults();
    if(!d||typeof d!=='object'||Object.keys(d).some(k=>!['mode','scope','profiles','slots','respectKeepInventory'].includes(k))||!['vanilla','keep','selected'].includes(d.mode)||!['active','all','list'].includes(d.scope)||typeof d.respectKeepInventory!=='boolean'||!Array.isArray(d.profiles)||d.profiles.length>64||new Set(d.profiles).size!==d.profiles.length||d.profiles.some(p=>!validId(p))||!Array.isArray(d.slots)||new Set(d.slots).size!==d.slots.length||d.slots.some(s=>!Number.isInteger(s)||s<0||s>40))return '背包死亡掉落设置无效';
    return null;
  }
  function inventorySelectionError(n){
    const error=inventoryStructureError(n);if(error)return error;
    if(n.target!=='actor'||!validId(n.inventoryProfile))return '背包效果请选择该玩家，并填写 1–64 字符的方案 ID';
    const d=n.inventoryDeath??defaults();
    if(d.mode==='selected'&&(!d.slots.length||d.scope==='list'&&!d.profiles.length))return '自定义掉落需要选择方案范围与栏位；全保留请选择不掉落';
    return null;
  }
  function inventorySignature(n){if(inventoryStructureError(n))return JSON.stringify(['invalid',n.id]);const d=n.inventoryDeath??defaults();return JSON.stringify([n.inventoryProfile,d.mode,d.scope,[...d.profiles].sort(),[...d.slots].sort((a,b)=>a-b),d.respectKeepInventory]);}
  function playerInventoryError(b){return playerInventoryIssue(b)?.message??null;}
  function playerInventoryIssue(b){
    if(!playerInventoryApplies(b))return null;
    const nodes=b.nodes||[],edges=b.edges||[],roots=nodes.filter(n=>n.type==='object'),lookup=new Map(nodes.map(n=>[n.id,n]));
    if(roots.length!==1||roots[0].kind!=='player')return issue('背包切换需要唯一玩家主卡');
    const root=roots[0],p=root.props||{};
    if((p.skinSource||'original')!=='original'||Object.keys(p).some(k=>!['skinSource','skinExcludeSelf','skinAvoidRepeat','skinFallback'].includes(k))||Object.keys(root.values||{}).length||Object.keys(b.values||{}).length||root.slots?.length)return issue('背包主卡不混用外观、数值给予或初始库存');
    if(nodes.length>256||edges.length>1024||new Set(nodes.map(n=>n.id)).size!==nodes.length||new Set(nodes.filter(n=>n.effect==='inventory').map(n=>n.inventoryProfile)).size>64)return issue('背包流程容量或卡片身份无效');
    for(const n of nodes){
      if(n.type==='effect'){if(n.effect!=='inventory')return issue('背包流程只切换该玩家的背包；其它效果请保留独立流程',n);const e=inventorySelectionError(n);if(e)return issue(e,n);}
      if(!['object','check','range','trigger','effect'].includes(n.type))return issue('背包流程只使用玩家、检查、范围及背包效果卡',n);
      if(n.type==='trigger'&&(n.event!=='sustain'||n.events!==undefined||Object.keys(n.mounts||{}).length))return issue('背包按当前条件自动切换，仅接受持续检查标记，不累积历史事件',n);
      if(n.type==='check'&&n.playerId&&!['actor','target'].includes(n.playerIdSource||'actor'))return issue('背包的 ID 锁定只检查该玩家，不能使用观察者',n);
      if(n.type==='check'&&(n.conditions||[]).some(c=>!['actor','world'].includes(c.source)||c.ref?.startsWith('timer:')||c.right!=='number'&&(!['actor','world'].includes(c.rightSource)||c.right?.startsWith('timer:'))))return issue('背包切换只读取该玩家与世界的普通数值',n);
      if(n.type==='range'&&(n.region?.subject!=='actor'||n.region?.shape==='sphere'&&!['actor','fixed'].includes(n.region.origin)))return issue('背包范围检查该玩家的位置与维度',n);
    }
    const keys=new Set();for(const e of edges){const from=lookup.get(e.from),key=e.from+'/'+e.to+'/'+e.port;if(!from||!lookup.has(e.to)||e.mount||keys.has(key)||from.type==='effect'||!(['check','range'].includes(from.type)?['yes','no'].includes(e.port):e.port==='next'))return issue('背包效果是末端，检查使用满足／不满足出口');keys.add(key);}
    const incoming=new Set(edges.map(e=>e.to));if(incoming.has(root.id)||nodes.some(n=>n!==root&&!incoming.has(n.id))||topology(b).cycle)return issue('请连接全部背包卡片到唯一玩家主卡，不能循环');
    return null;
  }
  function evaluatePlayerInventory(b,read){
    const error=playerInventoryError(b),result={active:[],chosen:[],blocked:[],checks:{},objects:[],scriptErrors:[],inventoryConflict:false};if(error)return {...result,error};if(playerMatches&&!playerMatches(b,read,'actor'))return result;
    const root=b.nodes.find(n=>n.type==='object'),arrivals=new Map([[root.id,-1]]),proposals=[];result.objects=[{node:root,priority:-1}];
    for(const n of topology(b).order){let priority=arrivals.get(n.id);if(priority===undefined)continue;result.active.push(n.id);
      if(n.type==='effect'){proposals.push({node:n,priority});continue;}
      const yes=n.type==='check'?check(n.playerIdSource==='target'?{...n,playerIdSource:'actor'}:n,read):n.type==='range'?inRegion(n.region,read):true;
      if(['check','range'].includes(n.type)){result.checks[n.id]=yes;priority=n.priority;}if(yes==null)continue;
      for(const e of b.edges.filter(e=>e.from===n.id&&(e.port==='no'?!yes:yes)))arrivals.set(e.to,Math.max(arrivals.get(e.to)??-Infinity,priority));
    }
    const highest=Math.max(...proposals.map(p=>p.priority)),top=proposals.filter(p=>p.priority===highest);
    if(new Set(top.map(p=>inventorySignature(p.node))).size>1){result.inventoryConflict=true;result.blocked=[{key:'背包方案同级冲突，保留当前方案',nodes:top.map(p=>p.node.id)}];}
    else if(top.length)result.chosen=[top[0]];
    result.inventoryProfile=result.inventoryConflict?null:result.chosen[0]?.node.inventoryProfile||original;return result;
  }
  return {playerInventoryApplies,playerInventoryError,playerInventoryIssue,inventoryStructureError,inventorySelectionError,inventorySignature,evaluatePlayerInventory};
};
if(typeof module!=='undefined')module.exports=RFGraphPlayerInventory;
