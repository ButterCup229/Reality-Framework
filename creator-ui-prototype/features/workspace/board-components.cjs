// Ownership is part of connectivity; drawing order and card position are not.
const RFBoardComponents=(()=>{
  // 与服务端 ExternalBoardComponents 保持同一归属模型：连线、parentId、effectHostId 和 groupId 都参与拆分。
  // 返回的是包含原节点引用的 UI 视图，不能当作深复制；这里不修改作者节点。
  function components(board, selectedId, single) {
    if (!board?.nodes?.length) return single ? board : [board];
    const nodes = board.nodes, edges = board.edges || [];
    const index = new Map(nodes.map((node, i) => [node.id, i]));
    if (single && !index.has(selectedId)) return board;
    const parents = new Int32Array(nodes.length).fill(-1);
    function root(i) {
      while (parents[i] >= 0) {
        const next = parents[i];
        if (parents[next] >= 0) parents[i] = parents[next];
        i = next;
      }
      return i;
    }
    function link(left, right) {
      let a = index.get(left), b = index.get(right);
      // Incomplete draft edges are ignored by the editor; the compiler validates them on publication.
      if (a === undefined || b === undefined) return;
      a = root(a); b = root(b);
      if (a === b) return;
      if (parents[a] > parents[b]) { const swap = a; a = b; b = swap; }
      parents[a] += parents[b];
      parents[b] = a;
    }
    for (const edge of edges) link(edge.from, edge.to);
    const groups = new Map();
    for (const node of nodes) {
      link(node.id, node.parentId);
      link(node.id, node.effectHostId);
      if (node.type === 'object' && node.groupId) {
        link(node.id, groups.get(node.groupId));
        groups.set(node.groupId, node.id);
      }
    }

    const wanted = single ? root(index.get(selectedId)) : -1;
    const parts = new Map();
    for (const node of nodes) {
      const group = root(index.get(node.id));
      if (single && group !== wanted) continue;
      let part = parts.get(group);
      if (!part) {
        part = {...board, nodes:[], edges:[]};
        parts.set(group, part);
      }
      part.nodes.push(node);
    }
    for (const edge of edges) {
      const from = index.get(edge.from);
      if (from !== undefined && index.has(edge.to)) parts.get(root(from))?.edges.push(edge);
    }
    for (const part of parts.values()) {
      const start = entry(part);
      if (start) part.kind = start.kind;
    }
    return single ? parts.get(wanted) : [...parts.values()];
  }

  function split(board) { return components(board, undefined, false); }
  function forNode(board, node) { return components(board, typeof node === 'string' ? node : node?.id, true); }

  function entry(board) {
    const incoming = new Set((board?.edges || []).map(edge => edge.to));
    let start = null;
    for (const node of board?.nodes || []) {
      if (node.parentId || node.effectHostId || incoming.has(node.id)) continue;
      if (start) return null;
      start = node;
    }
    return start?.type === 'object' && start.entry !== false ? start : null;
  }

  // 第一次确定主入口后保存 primaryEntryId，后续拖动或排序不应重新选主入口而改变内容身份。
  function anchor(board){if(board&&!board.primaryEntryId){const n=board.nodes?.find(n=>n.type==='object'&&n.entry!==false&&!board.edges.some(e=>e.to===n.id));if(n)board.primaryEntryId=n.id;}return board;}
  function topology(b){
    const map=new Map(b.nodes.map(n=>[n.id,n])),degree=new Map(b.nodes.map(n=>[n.id,0])),outgoing=new Map();
    for(const edge of b.edges){degree.set(edge.to,(degree.get(edge.to)||0)+1);if(!outgoing.has(edge.from))outgoing.set(edge.from,[]);outgoing.get(edge.from).push(edge.to);}
    const queue=b.nodes.filter(n=>degree.get(n.id)===0),order=[];
    for(let cursor=0;cursor<queue.length;cursor++){const node=queue[cursor];order.push(node);for(const target of outgoing.get(node.id)||[]){degree.set(target,degree.get(target)-1);if(degree.get(target)===0&&map.has(target))queue.push(map.get(target));}}
    return {order,cycle:order.length!==b.nodes.length};
  }
  return {split,entry,forNode,anchor,topology};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFBoardComponents;
