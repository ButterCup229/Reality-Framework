// Draft-only content operations. No DOM, storage, publishing or game-world writes.
(function(root,factory){const api=factory();if(typeof module==='object'&&module.exports)module.exports=api;else root.RFLibrary=api;})(globalThis,()=>{
  'use strict';
  const copy=value=>JSON.parse(JSON.stringify(value));
  const visible=board=>!board.inlineArchive&&!board.placementOnly;
  const keyOf=board=>board.ownerId?'object:'+board.ownerId:'board:'+board.id;
  const sectionOf=key=>key.startsWith('building:')?'building-library':'library';
  const folderSection=f=>f.section==='building-library'?'building-library':'library';
  function separateBuildings(model,uid){
    const canvas=model.canvas;canvas.folders??=[];canvas.folderAssignments??={};
    // Move only navigation metadata. Scene IDs, recorded structures and live rules stay intact.
    for(const f of [...canvas.folders]){
      if(folderSection(f)!=='library')continue;
      const keys=Object.keys(canvas.folderAssignments).filter(key=>canvas.folderAssignments[key]===f.id);
      const buildings=keys.filter(key=>sectionOf(key)==='building-library');if(!buildings.length)continue;
      if(buildings.length===keys.length){f.section='building-library';continue;}
      const next={id:uid(),name:f.name,section:'building-library'};canvas.folders.push(next);
      for(const key of buildings)canvas.folderAssignments[key]=next.id;
    }
  }
  function entries(model){
    const boards=model.canvas?.boards||[];
    const rows=(model.objects||[]).filter(o=>!o.placementOnly).map(o=>{
      const board=boards.find(b=>b.ownerId===o.id&&b.form===(o.kind==='item'?'held':'base')&&visible(b));
      return {key:'object:'+o.id,id:board?.id||null,name:o.name,kind:o.kind};
    });
    return rows.concat(boards.filter(b=>visible(b)&&!b.ownerId).map(b=>({key:keyOf(b),id:b.id,name:b.name,kind:b.kind})),(model.buildingScenes||[]).map(s=>({key:'building:'+s.id,id:s.id,name:s.name,kind:'building'})));
  }
  function entry(model,key){const row=entries(model).find(r=>r.key===key);if(!row)throw Error('这个内容已不存在，请刷新内容库。');return row;}
  function boardsFor(model,key){const row=entry(model,key);return model.canvas.boards.filter(b=>key.startsWith('object:')?b.ownerId===key.slice(7):b.id===row.id);}
  function nameValue(value){const name=String(value).trim();if(!name||name.length>80)throw Error('名称需要 1–80 个字符。');return name;}
  function move(model,key,folder){entry(model,key);if(folder&&!(model.canvas.folders||[]).some(f=>f.id===folder&&folderSection(f)===sectionOf(key)))throw Error('目标文件夹不存在或不属于当前分区。');model.canvas.folderAssignments??={};if(folder)model.canvas.folderAssignments[key]=folder;else delete model.canvas.folderAssignments[key];}
  function rename(model,key,value){
    if(key.startsWith('building:')){entry(model,key);model.buildingScenes.find(s=>'building:'+s.id===key).name=nameValue(value);return;}
    const row=entry(model,key),name=nameValue(value),boards=boardsFor(model,key);
    if(key.startsWith('object:')){
      const object=model.objects.find(o=>'object:'+o.id===key);object.name=name;
      const labels={held:'背包 / 手持',ground:'丢在地上',base:'本体',placed:'放置成方块'};
      for(const board of boards){board.name=name+' · '+(labels[board.form]||board.form);board.sourceLabel=name;for(const n of board.nodes)if(n.type==='object'&&n.name===row.name)n.name=name;}
    }else{
      const board=boards[0];board.name=name;
      const source=board.sourceRuleId?(model.rules||[]).find(r=>r.id===board.sourceRuleId):(model.playerEffects||[]).find(r=>r.id===board.sourcePlayerRuleId);
      if(source)source.name=name.replace(/^(全局|玩家) · /,'');
      for(const n of board.nodes)if(n.type==='object'&&(n.name===row.name||n.name===row.name.replace(/^(全局|玩家) · /,'')))n.name=name;
    }
  }
  function deletion(model,key){
    if(key.startsWith('building:'))return {row:entry(model,key),boardIds:[],dependents:[]};
    const row=entry(model,key),boards=boardsFor(model,key),ids=new Set(boards.map(b=>b.id));
    const dependents=model.canvas.boards.filter(b=>!ids.has(b.id)&&(
      ids.has(b.inheritBoardId)||ids.has(b.sourceBoardId)||b.nodes.some(n=>n.links?.some(link=>ids.has(link.boardId)))));
    return {row,boardIds:[...ids],dependents:dependents.map(b=>b.name)};
  }
  function remove(model,key){
    if(key.startsWith('building:')){const plan=deletion(model,key);model.buildingScenes=model.buildingScenes.filter(s=>'building:'+s.id!==key);delete model.canvas.folderAssignments?.[key];if('building:'+model.buildingSceneId===key){model.buildingSceneId=model.buildingScenes[0]?.id||null;model.buildingPhaseId=null;}model.view='building-library';return plan;}
    const plan=deletion(model,key);if(plan.dependents.length)throw Error('仍被这些流程引用，未删除：'+plan.dependents.join('、'));
    const ids=new Set(plan.boardIds),removed=model.canvas.boards.filter(b=>ids.has(b.id));
    model.canvas.boards=model.canvas.boards.filter(b=>!ids.has(b.id));
    if(key.startsWith('object:'))model.objects=model.objects.filter(o=>'object:'+o.id!==key);
    for(const [field,sourceField] of [['rules','sourceRuleId'],['playerEffects','sourcePlayerRuleId']]){
      const sources=new Set(removed.map(b=>b[sourceField]).filter(Boolean));
      model[field]=(model[field]||[]).filter(r=>!sources.has(r.id)||model.canvas.boards.some(b=>b[sourceField]===r.id));
    }
    if(model.canvas.folderAssignments){delete model.canvas.folderAssignments[key];for(const id of ids)delete model.canvas.folderAssignments['board:'+id];}
    if(ids.has(model.canvas.boardId)||!model.canvas.boards.some(b=>b.id===model.canvas.boardId&&visible(b)))model.canvas.boardId=model.canvas.boards.find(visible)?.id||null;
    if(!model.objects.some(o=>o.id===model.objectId&&!o.placementOnly)){model.objectId=model.objects.find(o=>!o.placementOnly)?.id||null;model.form=null;model.stateId=null;model.eventId=null;}
    if(!model.objects.some(o=>o.id===model.sourceItemId)){model.sourceItemId=null;model.sourceStateId=null;}
    if(!model.rules.some(r=>r.id===model.ruleId))model.ruleId=model.rules[0]?.id||null;
    if(!model.playerEffects.some(r=>r.id===model.playerEffectId))model.playerEffectId=model.playerEffects[0]?.id||null;
    model.view='library';return plan;
  }
  function folder(model,action,{id,name,newId,section='library'}={}){
    model.canvas.folders??=[];model.canvas.folderAssignments??={};
    const old=model.canvas.folders.find(f=>f.id===id);
    if(action!=='create'&&!old)throw Error('文件夹已不存在。');
    if(action==='delete'){
      model.canvas.folders=model.canvas.folders.filter(f=>f.id!==id);
      for(const key of Object.keys(model.canvas.folderAssignments))if(model.canvas.folderAssignments[key]===id)delete model.canvas.folderAssignments[key];
      if(model.libraryFolder===id)model.libraryFolder='';if(model.buildingFolder===id)model.buildingFolder='';return;
    }
    section=old?folderSection(old):section;name=nameValue(name);if(model.canvas.folders.some(f=>f.id!==id&&f.name===name&&folderSection(f)===section))throw Error('已有同名文件夹。');
    if(action==='create'){if(!newId||model.canvas.folders.some(f=>f.id===newId))throw Error('文件夹身份冲突。');model.canvas.folders.push({id:newId,name,...(section==='building-library'?{section}: {})});}
    else if(action==='rename')old.name=name;else throw Error('未知文件夹操作。');
  }
  const runtimeFields=['simObjectStages','placedRootId','triggerRuntime','timerRuns','simulationSerial','periodicSimulationTick','itemPeriodicSimulationTick','objectPeriodicSimulationTick','combatPreview','equipmentPreview','potionPreview','componentSim','timerElapsed','worldDayTime','worldPreview','potionElapsed','simRangeSource','changedRef','changedSource','grants'];
  function duplicate(model,key,uid){
    const row=entry(model,key),sources=boardsFor(model,key),names=new Set(entries(model).map(r=>r.name));
    let suffix=1,name;do{const tail=' · 副本'+(suffix===1?'':' '+suffix);name=row.name.slice(0,80-tail.length)+tail;suffix++;}while(names.has(name));
    const boardMap=new Map(sources.map(b=>[b.id,uid()])),timers=new Map();
    for(const b of sources)for(const n of b.nodes)if(n.mounts?.budget&&!timers.has('timer:'+n.mounts.budget.id))timers.set('timer:'+n.mounts.budget.id,'timer:reality:timer_'+uid().replace(/[^a-z0-9_]/gi,'').toLowerCase());
    // Remap declared references only: arbitrary names and JavaScript text are not IDs.
    function remapTimers(value){if(Array.isArray(value))return value.map(remapTimers);if(value&&typeof value==='object')for(const k of Object.keys(value))value[k]=['ref','right'].includes(k)&&timers.has(value[k])?timers.get(value[k]):remapTimers(value[k]);return value;}
    let owner=null;
    if(key.startsWith('object:')){owner=copy(model.objects.find(o=>'object:'+o.id===key));owner.id=uid();model.objects.push(owner);}
    const copies=sources.map(source=>{
      const board=remapTimers(copy(source)),nodeMap=new Map(board.nodes.map(n=>[n.id,uid()])),groups=new Map();
      board.id=boardMap.get(source.id);if(board.primaryEntryId)board.primaryEntryId=nodeMap.get(board.primaryEntryId)||board.primaryEntryId;if(owner)board.ownerId=owner.id;
      for(const field of runtimeFields)delete board[field];
      for(const field of ['inheritBoardId','sourceBoardId'])if(boardMap.has(board[field]))board[field]=boardMap.get(board[field]);
      for(const [field,collection] of [['sourceRuleId','rules'],['sourcePlayerRuleId','playerEffects']]){
        const old=model[collection]?.find(r=>r.id===source[field]);if(old){const fresh=copy(old);fresh.id=uid();fresh.name=name;model[collection].push(fresh);board[field]=fresh.id;}else delete board[field];
      }
      for(const node of board.nodes){
        node.id=nodeMap.get(node.id);if(node.parentId)node.parentId=nodeMap.get(node.parentId);if(node.effectHostId)node.effectHostId=nodeMap.get(node.effectHostId);
        if(node.groupId){if(!groups.has(node.groupId))groups.set(node.groupId,nodeMap.get(node.groupId)||uid());node.groupId=groups.get(node.groupId);}
        if(node.routeChoice)node.routeChoice=nodeMap.get(node.routeChoice)||node.routeChoice;
        if(node.mounts?.budget)node.mounts.budget.id=timers.get('timer:'+node.mounts.budget.id)?.slice(6)||node.mounts.budget.id;
        for(const link of node.links||[])if(boardMap.has(link.boardId))link.boardId=boardMap.get(link.boardId);
      }
      board.edges=board.edges.map(e=>({...e,id:uid(),from:nodeMap.get(e.from),to:nodeMap.get(e.to)}));return board;
    });
    model.canvas.boards.push(...copies);
    const newKey=owner?'object:'+owner.id:'board:'+copies[0].id;
    rename(model,newKey,name);move(model,newKey,model.canvas.folderAssignments?.[key]||'');
    return entry(model,newKey);
  }
  return {entries,entry,boardsFor,keyOf,rename,move,deletion,remove,folder,duplicate,sectionOf,folderSection,separateBuildings};
});
