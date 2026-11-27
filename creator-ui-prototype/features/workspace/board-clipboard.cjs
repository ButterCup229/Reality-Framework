// Clipboard payloads carry card ownership, group membership and local timer references.
const RFBoardClipboard = (() => {
  const clone = value => JSON.parse(JSON.stringify(value));

  function copy(board, ids) {
    const wanted = new Set(ids);
    let changed;
    do {
      changed = false;
      for (const node of board.nodes) {
        const owner = node.parentId || node.effectHostId;
        if (owner && wanted.has(owner) && !wanted.has(node.id)) {
          wanted.add(node.id);
          changed = true;
        }
      }
    } while (changed);
    const entryId = board.primaryEntryId || board.nodes.find(node =>
      node.type === 'object' && !board.edges.some(edge => edge.to === node.id))?.id;
    const nodes = board.nodes.filter(node => wanted.has(node.id)).map(node => {
      const copy = clone(node);
      if (node.id === entryId && board.values) copy.values = {...clone(board.values), ...copy.values};
      if (node.type === 'object' && node.kind === 'entity') {
        const owner = board.nodes.find(candidate => candidate.type === 'object' && candidate.kind === 'entity'
          && (candidate.groupId || candidate.id) === (node.groupId || node.id) && candidate.entry !== false) || node;
        if (owner.sharedBody) copy.sharedBody = clone(owner.sharedBody);
      }
      if (copy.parentId && !wanted.has(copy.parentId)) delete copy.parentId;
      if (copy.effectHostId && !wanted.has(copy.effectHostId)) delete copy.effectHostId;
      return copy;
    });
    const edges = board.edges.filter(edge => wanted.has(edge.from) && wanted.has(edge.to)).map(edge => ({...edge}));
    return {format: 'reality-cards', version: 1, nodes, edges};
  }

  function remapTimerReferences(value, timers) {
    if (!value || typeof value !== 'object') return;
    for (const [key, item] of Object.entries(value)) {
      if (typeof item === 'string' && timers.has(item)) value[key] = timers.get(item);
      else remapTimerReferences(item, timers);
    }
  }

  function create({budgetReferences, globalCombination, validateDraft, quota}) {
    function paste(board, data, uid, defs, boards = []) {
      if (data?.format !== 'reality-cards' || data.version !== 1 || !Array.isArray(data.nodes)
          || !data.nodes.length || !Array.isArray(data.edges)) throw Error('不是有效的卡片内容');
      const included = new Set(data.nodes.map(n => n.mounts?.budget?.id).filter(Boolean));
      const localBudgets = board.nodes.map(n => n.mounts?.budget).filter(v => v?.enabled).map(v => ({
        id: 'timer:' + v.id, domain: v.value.scope === 'player' ? 'player' : globalCombination(board) ? 'world' : 'item'
      }));
      const external = [...budgetReferences(board, boards), ...localBudgets].filter(v => !included.has(v.id.slice(6)));
      validateDraft({id:'clipboard', name:'clipboard', camera:{x:0,y:0,zoom:1}, nodes:data.nodes, edges:data.edges}, [...defs, ...external]);

      const ids = new Map(data.nodes.map(n => [n.id, uid()]));
      const groups = new Map(data.nodes.filter(n => n.groupId).map(n => [n.groupId, uid()]));
      const nodes = data.nodes.map(n => {
        const copy = clone(n);
        copy.id = ids.get(n.id);
        if (n.parentId) copy.parentId = ids.get(n.parentId) || null;
        if (n.effectHostId) copy.effectHostId = ids.get(n.effectHostId);
        if (n.groupId) copy.groupId = groups.get(n.groupId);
        if (n.routeChoice) copy.routeChoice = ids.get(n.routeChoice) || null;
        copy.x = n.x + 40;
        copy.y = n.y + 40;
        return copy;
      });
      const edges = data.edges.map(edge => ({...edge, id:uid(), from:ids.get(edge.from), to:ids.get(edge.to)}));
      quota.remap(nodes, ids, board);
      const timers = new Map();
      for (const node of nodes) {
        const budget = node.mounts?.budget;
        if (!budget) continue;
        const fresh = 'reality:timer_' + uid().replace(/[^a-z0-9_]/gi, '').toLowerCase();
        timers.set('timer:' + budget.id, 'timer:' + fresh);
        budget.id = fresh;
      }
      for (const n of nodes) remapTimerReferences(n, timers);
      validateDraft({...board, nodes:[...board.nodes, ...nodes], edges:[...board.edges, ...edges]}, defs, boards);
      return {nodes, edges};
    }
    return {copy, paste};
  }

  return {create};
})();
if (typeof module !== 'undefined' && module.exports) module.exports = RFBoardClipboard;
