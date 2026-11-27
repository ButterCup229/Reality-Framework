// Read-only presentation of existing graph checks. Never modifies, enables or executes a rule.
const RFGraphDiagnostics=(()=>{
  function analyze(board,graph){
    const nodes=new Map(board.nodes.map(n=>[n.id,n])),issues=[];
    for(const part of graph.components(board)){
      const found=[];
      const capture=read=>{try{const result=read();if(result)found.push(...(Array.isArray(result)?result:[result]));}
        catch(error){found.push({kind:'error',message:String(error.message||error),a:error.nodeId,path:error.path});}};
      capture(()=>graph.conflicts(part));
      // Preserve the validator's node identity, even if a different analysis failed first.
      for(const check of [graph.playerInventoryIssue,graph.playerBehaviorIssue,graph.playerDisplayIssue])capture(()=>check(part));
      if(graph.topology(part).cycle)found.push({kind:'error',message:'流程存在循环，请断开回到前面卡片的连线'});
      const scopeIds=part.nodes.map(n=>n.id);
      for(const issue of found){
        // Executable graphs may contain synthetic nodes. Only real authoring IDs can be focused;
        // missing attribution is a panel warning, not evidence against all cards in a component.
        const nodeIds=[...new Set([issue.a,issue.b].filter(id=>scopeIds.includes(id)))];
        if(issues.some(i=>i.kind===issue.kind&&i.message===issue.message&&i.scopeIds[0]===scopeIds[0]&&JSON.stringify(i.nodeIds)===JSON.stringify(nodeIds)))continue;
        issues.push({...issue,nodeIds,scopeIds,flowOnly:!nodeIds.length});
      }
    }
    const nodeMarks=new Map(),edgeMarks=new Map(),incoming=new Map();
    for(const edge of board.edges){if(!incoming.has(edge.to))incoming.set(edge.to,[]);incoming.get(edge.to).push(edge);}
    const owner=id=>nodes.get(id)?.effectHostId||nodes.get(id)?.parentId;
    function add(map,id,issue,role){
      if(!id)return;const old=map.get(id)||{kind:issue.kind,role,messages:[]};
      if(issue.kind==='error')old.kind='error';if(role==='direct')old.role='direct';
      if(!old.messages.includes(issue.message))old.messages.push(issue.message);map.set(id,old);
    }
    for(const issue of issues){
      if(!['error','possible'].includes(issue.kind))continue;
      const scope=new Set(issue.scopeIds),pending=[...issue.nodeIds],visited=new Set();
      const edgeIds=new Set();
      // A containing card carries a child's badge when folded. Upstream cards are not
      // themselves faulty: only their connecting wires indicate the related route.
      for(const direct of issue.nodeIds){
        add(nodeMarks,direct,issue,'direct');
        const owners=new Set([direct]);let parent=owner(direct);
        while(parent&&scope.has(parent)&&!owners.has(parent)){owners.add(parent);add(nodeMarks,parent,issue,'route');parent=owner(parent);}
      }
      while(pending.length){
        const id=pending.pop();if(visited.has(id)||!scope.has(id))continue;visited.add(id);
        // Include a containing card even when its children are folded. Ownership is not an event.
        const parent=owner(id);if(parent)pending.push(parent);
        for(const edge of incoming.get(id)||[]){edgeIds.add(edge.id);pending.push(edge.from);}
      }
      for(const edge of board.edges){
        // Grouped effect children share a visible input on the host; map the hidden input to it.
        const hiddenTarget=nodes.get(edge.to)?.effectHostId;
        if(edgeIds.has(edge.id)){
          add(edgeMarks,edge.id,issue,'route');
          if(hiddenTarget)for(const visible of incoming.get(hiddenTarget)||[])if(visible.from===edge.from&&visible.port===edge.port)add(edgeMarks,visible.id,issue,'route');
        }
      }
      issue.routeIds=[...visited];
    }
    return {issues,nodeMarks,edgeMarks};
  }
  return {analyze};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFGraphDiagnostics;
