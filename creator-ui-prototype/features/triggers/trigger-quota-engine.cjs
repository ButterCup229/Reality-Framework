// Trigger-local execution credits. Independent of database values and timer storage.
const RFTriggerQuota=(()=>{
  const kinds=['once','restore'];
  const defaults=kind=>kind==='once'?{enabled:true,scope:'player',minimum:0,capacity:1,initial:1,reset:'keep'}:{enabled:true,trigger:'',amount:1,full:false};
  const integer=(v,min)=>Number.isInteger(v)&&v>=min&&v<=2147483647;
  function validate(m){
    for(const kind of kinds){const v=m?.[kind];if(v===undefined)continue;const keys=Object.keys(defaults(kind));
      if(!v||typeof v!=='object'||Array.isArray(v)||Object.keys(v).some(k=>!keys.includes(k))||typeof v.enabled!=='boolean')throw Error('无效触发次数子卡');
      if(kind==='once'&&(!['player','shared'].includes(v.scope)||!integer(v.minimum??0,0)||!integer(v.capacity,0)||v.capacity<(v.minimum??0)||!integer(v.initial,0)||v.initial<(v.minimum??0)||v.initial>v.capacity||!['keep','login','server','session'].includes(v.reset)))throw Error('最小、最大和初始次数须为非负整数，初始次数在最小与最大之间');
      if(kind==='restore'&&(typeof v.trigger!=='string'||!integer(v.amount,1)||typeof v.full!=='boolean'))throw Error('恢复次数需要目标触发卡、正整数次数与补满选项');
    }
  }
  function issue(b){
    for(const n of b.nodes||[]){if(n.type!=='trigger')continue;try{validate(n.mounts);}catch(e){return e.message;}
      const r=n.mounts?.restore;if(r?.enabled&&r.trigger&&!b.nodes.some(t=>t.id===r.trigger&&t.type==='trigger'&&t.mounts?.once?.enabled))return '恢复次数的目标已删除或未启用次数限制，请重新选择';
      if((n.mounts?.once?.enabled||r?.enabled)&&(n.events||[n.event]).includes('sustain'))return '持续续加不是单次触发；次数限制与恢复请选择实际动作、变化或周期事件';
    }return null;
  }
  function effect(b,n,operation,amount=1,id){const q=n.mounts.once;return {id:id||'quota-use:'+n.id,name:operation==='quota_use'?'消耗触发次数':'恢复触发次数',x:0,y:0,type:'effect',effect:operation,target:q.scope==='shared'?'world':'actor',value:amount,text:'',color:'#d8b2fc',enabled:true,quotaTrigger:n.id,quota:{...q},_quotaInternal:true};}
  function materialize(b){
    if(b._quotaMaterialized||!b.nodes?.some(n=>n.mounts?.restore?.enabled&&n.mounts.restore.trigger))return b;
    const nodes=[...b.nodes],edges=[...b.edges],ids=new Set(nodes.map(n=>n.id));
    for(const n of b.nodes){const r=n.type==='trigger'&&n.mounts?.restore;if(!r?.enabled||!r.trigger)continue;const target=b.nodes.find(t=>t.id===r.trigger&&t.type==='trigger'&&t.mounts?.once?.enabled);if(!target)continue;
      let id=n.id+':restore-quota';while(ids.has(id))id+=':';ids.add(id);nodes.push(effect(b,target,r.full?'quota_reset':'quota_restore',r.amount,id));edges.push({id:id+':link',from:n.id,to:id,port:'next'});
    }return {...b,nodes,edges,_quotaMaterialized:true};
  }
  function ancestors(b,id){const seen=new Set(),out=new Map(),pending=[id],map=new Map(b.nodes.map(n=>[n.id,n]));while(pending.length){const key=pending.pop();if(seen.has(key))continue;seen.add(key);const n=map.get(key);if(n?.type==='trigger'&&n.mounts?.once?.enabled)out.set(key,n);for(const e of b.edges)if(e.to===key)pending.push(e.from);}return out;}
  function ready(n,read){if(!n.mounts?.once?.enabled)return true;const remaining=read.triggerQuota?read.triggerQuota(n):n.mounts.once.initial;return Number.isFinite(remaining)&&remaining>(n.mounts.once.minimum??0);}
  function remap(nodes,map,destination){for(const n of nodes){const r=n.mounts?.restore;if(!r?.trigger)continue;r.trigger=map.get(r.trigger)||(destination.nodes.some(t=>t.id===r.trigger&&t.mounts?.once?.enabled)?r.trigger:'');}}
  return {kinds,defaults,validate,issue,effect,materialize,ancestors,ready,remap};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFTriggerQuota;
