// Ownership is part of connectivity; drawing order and card position are not.
const RFBoardComponents=(()=>{
  function split(board){
    if(!board?.nodes?.length)return [board];
    const nodes=new Map(board.nodes.map(n=>[n.id,n])),links=new Map(board.nodes.map(n=>[n.id,new Set()]));
    const link=(a,b)=>{if(links.has(a)&&links.has(b)){links.get(a).add(b);links.get(b).add(a);}};
    for(const e of board.edges||[])link(e.from,e.to);
    for(const n of board.nodes){link(n.id,n.parentId);link(n.id,n.effectHostId);}
    const groups=new Map();for(const n of board.nodes)if(n.type==='object'&&n.groupId){link(n.id,groups.get(n.groupId));groups.set(n.groupId,n.id);}
    const seen=new Set(),parts=[];
    for(const n of board.nodes){if(seen.has(n.id))continue;const ids=new Set(),todo=[n.id];
      while(todo.length){const id=todo.pop();if(ids.has(id))continue;ids.add(id);seen.add(id);todo.push(...links.get(id));}
      const part={...board,nodes:board.nodes.filter(n=>ids.has(n.id)),edges:(board.edges||[]).filter(e=>ids.has(e.from)&&ids.has(e.to))};const root=entry(part);if(root)part.kind=root.kind;parts.push(part);
    }
    return parts;
  }
  function entry(board){const roots=(board?.nodes||[]).filter(n=>!(board.edges||[]).some(e=>e.to===n.id)&&!n.parentId&&!n.effectHostId);return roots.length===1&&roots[0].type==='object'&&roots[0].entry!==false?roots[0]:null;}
  function forNode(board,node){const id=typeof node==='string'?node:node?.id;return split(board).find(b=>b.nodes?.some(n=>n.id===id))||board;}
  function anchor(board){if(board&&!board.primaryEntryId){const n=board.nodes?.find(n=>n.type==='object'&&n.entry!==false&&!board.edges.some(e=>e.to===n.id));if(n)board.primaryEntryId=n.id;}return board;}
  return {split,entry,forNode,anchor};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFBoardComponents;
