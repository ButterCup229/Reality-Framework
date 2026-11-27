// File transfer is draft-only: no storage, publication, script execution or live values.
(function(root,factory){const api=factory(typeof module==='object'&&module.exports?require('../building/building-model.cjs'):root.RFBuildingModel);if(typeof module==='object'&&module.exports)module.exports=api;else root.RFStudioTransfer=api;})(globalThis,Building=>{
  'use strict';
  const copy=value=>JSON.parse(JSON.stringify(value)),MAX_FILE_BYTES=8*1024*1024;
  const unsafe=new Set(['__proto__','prototype','constructor']);
  const runtimeFields=['placedRootId','simObjectStages','triggerRuntime','timerRuns','simulationSerial','periodicSimulationTick','itemPeriodicSimulationTick','objectPeriodicSimulationTick','combatPreview','equipmentPreview','potionPreview','componentSim','timerElapsed','worldDayTime','worldPreview','potionElapsed','simRangeSource','changedRef','changedSource','grants'];
  const record=value=>value&&typeof value==='object'&&!Array.isArray(value);
  const safeId=value=>typeof value==='string'&&/^[A-Za-z0-9_.:/-]{1,256}$/.test(value)&&!unsafe.has(value);
  function rows(value,label){
    if(!Array.isArray(value))throw Error(label+'需要列表');
    const ids=new Set();for(const row of value){if(!record(row)||!safeId(row.id)||ids.has(row.id))throw Error(label+'含无效或重复 ID');ids.add(row.id);}return value;
  }
  function cleanBoard(board){const result=copy(board);for(const key of runtimeFields)delete result[key];return result;}
  function canonical(value){return JSON.stringify(value,(_,v)=>record(v)?Object.fromEntries(Object.keys(v).sort().map(k=>[k,v[k]])):v);}
  function exportConfig(model){
    return {format:'reality-canvas-project',version:1,variables:copy(model.variables),objects:copy(model.objects),rules:copy(model.rules||[]),playerEffects:copy(model.playerEffects||[]),canvas:copy(model.canvas),assets:copy(model.assets||[]),buildingScenes:copy(model.buildingScenes||[])};
  }
  function recoverOwners(canvas){
    const groups=new Map();for(const b of canvas.boards)if(b.ownerId){if(!groups.has(b.ownerId))groups.set(b.ownerId,[]);groups.get(b.ownerId).push(b);}
    return [...groups].map(([id,boards])=>{
      const main=boards.find(b=>b.form==='held'||b.form==='base')||boards.find(b=>b.form!=='ground');
      if(!main||!['item','block','entity'].includes(main.kind))throw Error('内容 '+id+' 缺少可识别的手持／本体画板');
      const name=main.sourceLabel||main.name.replace(/ · (背包 \/ 手持|丢在地上|本体|放置成方块)$/,'');
      return {id,name,kind:main.kind,ownValues:copy(main.values||{}),forms:Object.fromEntries(boards.map(b=>[b.form||'base',b.inheritBoardId?{inherit:true}:{}]))};
    });
  }
  function parse(text){
    if(typeof text!=='string'||new TextEncoder().encode(text).length>MAX_FILE_BYTES)throw Error('导入文件超过 8 MB，未读取配置');
    let raw;try{raw=JSON.parse(text.replace(/^\uFEFF/,''),(key,value)=>{if(unsafe.has(key)||typeof value==='number'&&!Number.isFinite(value))throw Error('配置含不安全字段或非有限数值');return value;});}
    catch(error){throw Error('无法读取 JSON：'+error.message);}
    let source,legacyOwners=false;
    if(raw?.format==='reality-canvas-project'&&raw.version===1){source=raw;legacyOwners=source.objects===undefined;}
    else if(raw?.format==='reality-original-studio'){source=raw.studio;if(source?.version!==4)throw Error('只接受当前 v4 创作室草稿');}
    else if(raw?.format===1&&raw.state?.privateContent?.studio){source=raw.state.privateContent.studio;if(source.version!==4)throw Error('只接受当前 v4 创作室备份');}
    else throw Error('不支持此文件；请选择“导出配置”、全部草稿备份或下载的备份记录 JSON');
    if(!record(source?.canvas)||source.canvas.version!==1||source.canvas.schemaVersion!==1)throw Error('画板格式不是当前版本，未自动转换');
    const canvas=copy(source.canvas);rows(canvas.boards,'画板');
    const objects=legacyOwners?recoverOwners(canvas):source.objects;
    const incoming={variables:copy(rows(source.variables,'数值数据库')),objects:copy(rows(objects,'内容库')),rules:copy(rows(source.rules||[],'全局规则')),playerEffects:copy(rows(source.playerEffects||[],'玩家效果')),assets:copy(rows(source.assets||[],'素材')),buildingScenes:copy(rows(source.buildingScenes||[],'建筑状态')),canvas:{...canvas,boards:canvas.boards.map(cleanBoard),folders:copy(rows(canvas.folders||[],'文件夹')),folderAssignments:copy(canvas.folderAssignments||{})}};
    if(!record(incoming.canvas.folderAssignments))throw Error('文件夹归属格式无效');
    validateReferences(incoming);
    return incoming;
  }
  function validateReferences(source){
    Building.validate(source);
    const canvas=source.canvas,boards=new Set(canvas.boards.map(b=>b.id)),owners=new Map(source.objects.map(o=>[o.id,o])),folders=new Set(canvas.folders.map(f=>f.id)),forms=new Set(),assets=new Map(source.assets.map(a=>[a.id,a]));
    const asset=(id,kind)=>{if(id&&id!=='$inherit'&&(!assets.has(id)||assets.get(id).kind!==kind))throw Error('缺少'+(kind==='model'?'模型':'材质')+'素材：'+id);};
    for(const b of canvas.boards){
      if(!Array.isArray(b.nodes)||!Array.isArray(b.edges))throw Error('画板 '+b.id+' 缺少卡片或连线列表');
      rows(b.nodes,'卡片');rows(b.edges,'连线');
      if(b.ownerId){const owner=owners.get(b.ownerId);if(!owner)throw Error('画板 '+b.name+' 缺少所属内容 '+b.ownerId);if(!b.inlineArchive&&!b.placementOnly){const key=b.ownerId+'|'+b.form;if(forms.has(key))throw Error('内容 '+owner.name+' 有重复的 '+b.form+' 流程');forms.add(key);}}
      for(const field of ['inheritBoardId','sourceBoardId'])if(b[field]&&!boards.has(b[field]))throw Error('画板 '+b.name+' 引用了缺失的流程：'+b[field]);
      for(const n of b.nodes){
        if(!record(n))throw Error('画板含无效卡片');
        if(n.draftChildren!==undefined)rows(n.draftChildren,'空白子卡');
        if(n.links!==undefined)rows(n.links,'流程引用');
        for(const key of ['parentId','effectHostId','groupId','routeChoice'])if(n[key]&&!safeId(n[key]))throw Error('卡片包含无效的 '+key+' 引用');
        for(const link of n.links||[])if(!boards.has(link.boardId))throw Error('卡片 '+n.name+' 引用了缺失的放置流程');
        for(const p of [n.props,n])if(record(p))for(const [key,value] of Object.entries(p)){
          if(['textureAsset','handTextureAsset','groundTextureAsset'].includes(key)||key.startsWith('layerTexture_'))asset(value,'texture');
          if(['modelAsset','handModelAsset','groundModelAsset'].includes(key))asset(value,'model');
        }
        if(['texture','model'].includes(n.ability))for(const context of ['inventory','held','ground'])asset(n.params?.[context],n.ability);
        if(n.type==='function'&&n.ability==='appearance')for(const kind of ['model','texture'])for(const context of ['Inventory','Held','Ground'])asset(n.params?.[kind+context],kind);
        asset(n.peekSurface?.modelAsset,'model');
      }
    }
    for(const [key,id] of Object.entries(canvas.folderAssignments))if(!(/^object:/.test(key)?owners.has(key.slice(7)):/^building:/.test(key)?source.buildingScenes.some(s=>s.id===key.slice(9)):/^board:/.test(key)&&boards.has(key.slice(6)))||id&&!folders.has(id))throw Error('文件夹归属引用了不存在的内容或文件夹：'+key);
    for(const f of canvas.folders)if(typeof f.name!=='string'||!f.name.trim()||f.name.length>80)throw Error('文件夹名称需要 1–80 个字符');
  }
  function plan(current,incoming){
    const next=copy(current),changes=[],stats={added:0,replaced:0,unchanged:0};
    function merge(old,list,label,clean=value=>value){
      const result=copy(old||[]),byId=new Map(result.map((row,index)=>[row.id,index]));
      for(const row of list){const index=byId.get(row.id);if(index===undefined){byId.set(row.id,result.length);result.push(copy(row));stats.added++;}
        else if(canonical(clean(result[index]))===canonical(clean(row)))stats.unchanged++;
        else {changes.push({label,id:row.id,name:row.name||row.id});result[index]=copy(row);stats.replaced++;}}
      return result;
    }
    for(const [field,label] of [['variables','数值定义'],['objects','内容'],['rules','全局规则'],['playerEffects','玩家效果'],['assets','素材'],['buildingScenes','建筑状态']])next[field]=merge(next[field],incoming[field]||[],label);
    next.canvas.boards=merge(next.canvas.boards,incoming.canvas.boards,'画板',cleanBoard);
    next.canvas.folders=merge(next.canvas.folders,incoming.canvas.folders,'文件夹');
    next.canvas.folderAssignments??={};
    for(const [key,id] of Object.entries(incoming.canvas.folderAssignments)){
      if(Object.hasOwn(next.canvas.folderAssignments,key)&&next.canvas.folderAssignments[key]!==id){changes.push({label:'文件夹归属',id:key,name:key});stats.replaced++;}
      next.canvas.folderAssignments[key]=id;
    }
    // This is configuration transfer, never an import of another world's player values or simulation progress.
    for(const key of Object.keys(next.canvas))if(!['version','schemaVersion','boardId','boards','folders','folderAssignments'].includes(key))delete next.canvas[key];
    next.canvas.boards=next.canvas.boards.map(cleanBoard);
    for(const [key,world] of [['values',true],['otherValues',false]])next[key]=Object.fromEntries(Object.entries(next[key]||{}).filter(([id])=>next.variables.some(v=>v.id===id&&(v.domain==='player'||world&&v.domain==='world'))));
    next.canvas.boardId=next.canvas.boards.find(b=>b.id===next.canvas.boardId&&!b.inlineArchive&&!b.placementOnly)?.id||next.canvas.boards.find(b=>!b.inlineArchive&&!b.placementOnly)?.id||null;
    next.view='library';next.libraryFolder='all';next.sourceItemId=null;next.sourceStateId=null;
    validateReferences(next);
    return {next,changes,stats};
  }
  return {MAX_FILE_BYTES,exportConfig,parse,plan};
});
