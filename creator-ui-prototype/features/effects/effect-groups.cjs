// Visual mounting only. Each output remains an ordinary executable effect node.
// A host's input is fanned out explicitly, so preview and every game compiler see the same graph.
const RFEffectGroups=(()=>{
  // Only homogeneous cards may share a shell. Statuses, value mutations and
  // permissions remain separate categories, never a generic bag of effects.
  const singles=['behavior','grant','remove','revoke','glow','value','hide','peek','appearance'];
  const family=n=>n?.type!=='effect'?null:['audio','video','animation','scene_entry','image','bgm','media_control','voice','screen','game_sound'].includes(n.effect)?'media':['status','buff','native_value','attribute','damage','heal'].includes(n.effect)?'status':['add','set'].includes(n.effect)?'numbers':singles.includes(n.effect)?n.effect:null;
  const children=(b,id)=>b.nodes.filter(n=>n.effectHostId===id);
  const host=(b,n)=>b.nodes.find(x=>x.id===n.effectHostId)||n;
  function accepts(b,n,owner){return n?.type==='effect'&&owner?.type==='effect'&&n!==owner&&!owner.effectHostId&&!children(b,n.id).length&&!!family(n)&&family(n)===family(owner);}
  function sync(b,uid){
    const map=new Map(b.nodes.map(n=>[n.id,n]));
    for(const n of b.nodes)if(n.type==='effect'&&n.effect==='screen'&&!n.effectHostId&&n.name==='屏幕效果卡')n.name='视听卡';
    for(const n of b.nodes)if(n.effectHostId){
      const owner=map.get(n.effectHostId);if(!owner){delete n.effectHostId;continue;}
      if(!accepts(b,n,owner))throw Error('此类效果不能同挂，请先取下子卡');
      const source=b.edges.filter(e=>e.to===owner.id),keys=new Set(source.map(e=>e.from+'|'+e.port));
      b.edges=b.edges.filter(e=>e.to!==n.id||keys.has(e.from+'|'+e.port));
      for(const edge of source)if(!b.edges.some(e=>e.to===n.id&&e.from===edge.from&&e.port===edge.port))b.edges.push({id:uid(),from:edge.from,to:n.id,port:edge.port});
    }
  }
  function moveDrafts(from,to){
    if(!from.draftChildren?.length)return;
    const used=new Set((to.draftChildren||[]).map(c=>c.id));
    for(const child of from.draftChildren){let id=child.id,index=0;while(used.has(id))id=child.id+':'+(++index);used.add(id);(to.draftChildren??=[]).push({...child,id});}
    delete from.draftChildren;
  }
  function attach(b,n,owner,uid){if(!accepts(b,n,owner))throw Error('只可同挂同类末端效果；行为、画面显示与实际效果分开');moveDrafts(n,owner);n.effectHostId=owner.id;sync(b,uid);}
  function detach(n,position){delete n.effectHostId;if(position)Object.assign(n,position);}
  function remove(b,n){
    const owner=host(b,n),siblings=children(b,owner.id);let next=owner;
    if(n===owner){
      next=siblings[0]||null;
      if(next){delete next.effectHostId;Object.assign(next,{x:owner.x,y:owner.y,name:owner.name});moveDrafts(owner,next);for(const child of siblings.slice(1))child.effectHostId=next.id;}
    }
    b.nodes=b.nodes.filter(x=>x.id!==n.id);b.edges=b.edges.filter(e=>e.to!==n.id&&e.from!==n.id);
    return next;
  }
  function validate(b){
    const inputs=id=>b.edges.filter(e=>e.to===id).map(e=>e.from+'|'+e.port).sort().join('\n');
    for(const n of b.nodes)if(n.effectHostId!==undefined){const owner=b.nodes.find(x=>x.id===n.effectHostId);if(typeof n.effectHostId!=='string'||!accepts(b,n,owner)||inputs(n.id)!==inputs(owner.id))throw Error('同挂效果的类型或共享输入不一致');}
  }
  return {family,children,host,accepts,sync,attach,detach,remove,validate};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFEffectGroups;
