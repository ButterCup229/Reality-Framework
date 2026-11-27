/** Pure, idempotent migration. Invalid mounts remain visible for validation, never silently repaired. */
const RFAppearance = (() => {
  const kinds=['model','texture'], extras=['rotationX','rotationY','rotationZ','modelAnimation','animationRate'];
  const key=(kind,context)=>kind+context[0].toUpperCase()+context.slice(1);
  function migrate(project,uid){
    for(const board of project.canvas?.boards||[])for(const owner of [...board.nodes]){
      if(owner.type!=='object'||!['item','block','entity'].includes(owner.kind))continue;
      const cards=board.nodes.filter(n=>n.type==='function'&&n.parentId===owner.id&&['appearance',...kinds].includes(n.ability));
      if(cards.some(n=>cards.filter(c=>c.ability===n.ability).length>1)||cards.some(n=>{
        if(n.ability!=='appearance'&&Object.keys(n.params||{}).some(k=>!['inventory','held','ground',...extras].includes(k)))return true;
        const incoming=board.edges.filter(e=>e.to===n.id);
        return incoming.length!==1||incoming[0].from!==owner.id||!incoming[0].mount||incoming[0].port!=='next'||board.edges.some(e=>e.from===n.id);
      })||cards.some(n=>n.ability==='appearance')&&cards.length>1)continue;
      const props=owner.props||{},hasProps=kinds.some(k=>[k+'Asset','hand'+(k==='model'?'Model':'Texture')+'Asset','ground'+(k==='model'?'Model':'Texture')+'Asset'].some(f=>Object.hasOwn(props,f)));
      if(!cards.length&&!hasProps)continue;
      let target=cards.find(n=>n.ability==='appearance');if(target)continue;
      const params={};
      for(const kind of kinds){
        const card=cards.find(n=>n.ability===kind),suffix=kind==='model'?'ModelAsset':'TextureAsset';
        if(card){for(const c of ['inventory','held','ground'])params[key(kind,c)]=card.params?.[c]??(c==='inventory'?'':'$inherit');}
        else {params[key(kind,'inventory')]=props[kind+'Asset']||'';params[key(kind,'held')]=props['hand'+suffix]??'$inherit';params[key(kind,'ground')]=props['ground'+suffix]??'$inherit';}
        if(kind==='model')for(const f of extras)if((card?.params?.[f]??props[f])!==undefined)params[f]=card?.params?.[f]??props[f];
        delete props[kind+'Asset'];delete props['hand'+suffix];delete props['ground'+suffix];
      }
      for(const f of extras)delete props[f];
      target=cards[0];
      if(!target){target={id:uid(),type:'function',parentId:owner.id,x:owner.x+260,y:owner.y};board.nodes.push(target);board.edges.push({id:uid(),from:owner.id,to:target.id,port:'next',mount:true});}
      const removed=new Set(cards.filter(c=>c!==target).map(c=>c.id));
      Object.assign(target,{ability:'appearance',name:'外观',enabled:true,params});
      board.nodes=board.nodes.filter(n=>!removed.has(n.id));board.edges=board.edges.filter(e=>!removed.has(e.to));
    }
    return project;
  }
  return {migrate,key};
})();
if(typeof module!=='undefined')module.exports=RFAppearance;
