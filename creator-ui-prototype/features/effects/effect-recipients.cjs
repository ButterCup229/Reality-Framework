const RFEffectRecipients=(()=>{
  const kinds=new Set(['add','set','grant','remove','revoke','buff','status','native_value','attribute','damage','heal','audio','video','animation','scene_entry','image','bgm','media_control','voice','screen','game_sound']);
  const supported=n=>n?.type==='effect'&&kinds.has(n.effect)&&!n.ref?.startsWith('timer:');
  function identity(value){if(typeof value!=='string'||!value.trim())throw Error('玩家名单不能含空白项');const v=value.trim();if(/^[A-Za-z0-9_]{1,16}$/.test(v))return v.toLowerCase();if(/^[a-f0-9]{32}$/i.test(v))return v.toLowerCase().replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/,'$1-$2-$3-$4-$5');if(/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(v))return v.toLowerCase();throw Error('玩家请填写游戏用户名或完整 UUID，不是显示名称或选择器');}
  function names(values){if(!Array.isArray(values)||values.length>128)throw Error('每份玩家名单最多 128 项');return [...new Set(values.map(identity))];}
  function normalize(p,required=true){if(!p||typeof p!=='object'||Array.isArray(p)||Object.keys(p).some(k=>!['mode','players','excluded'].includes(k))||!['event','named','all'].includes(p.mode))throw Error('无效的效果玩家选择');const players=names(p.players??[]),excluded=names(p.excluded??[]);if(p.mode!=='named'&&players.length)throw Error('指定玩家名单只用于指定玩家模式');if(required&&p.mode==='named'&&!players.length)throw Error('请填写至少一名效果接收玩家');return {mode:p.mode,players,excluded};}
  function validate(n,draft=false){if(!Object.hasOwn(n,'recipients'))return;if(!supported(n)||!['actor','target'].includes(n.target))throw Error('玩家名单用于作用于玩家的数值、Buff、属性和视听效果');normalize(n.recipients,!draft);}
  const matches=(entry,player)=>[player.id,player.name].filter(Boolean).some(v=>{try{return identity(v)===entry;}catch{return false;}});
  function accepts(p,player){return !p.excluded.some(v=>matches(v,player))&&(p.mode!=='named'||p.players.some(v=>matches(v,player)));}
  function expand(proposal,read){
    const n=proposal.node;if(!n.recipients||n._recipientsResolved)return [proposal];validate(n);const p=normalize(n.recipients);
    if(p.mode==='event'){const id=read.playerIdentity?.(n.target);if(!id)throw Error('此事件没有可用于黑名单检查的玩家');return accepts(p,{id,name:id})?[{...proposal,node:{...n,_recipientsResolved:true}}]:[];}
    if(!read.effectPlayers)throw Error('请在创作室模拟区设置玩家 A／B 的 ID 后模拟玩家名单');
    const chosen=new Map();for(const player of read.effectPlayers())if(accepts(p,player)&&!chosen.has(player.source))chosen.set(player.source,{...proposal,node:{...n,target:player.source,name:n.name+' → '+(player.name||player.id),_recipientsResolved:true}});return [...chosen.values()];
  }
  return {supported,identity,normalize,validate,accepts,expand};
})();
if(typeof module!=='undefined')module.exports=RFEffectRecipients;
