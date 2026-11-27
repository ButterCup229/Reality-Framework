// Pure building draft/graph validation. World snapshots are never stored in this document.
(function(root,factory){const api=factory();if(typeof module==='object'&&module.exports)module.exports=api;else root.RFBuildingModel=api;})(globalThis,()=>{
 'use strict';
 const uuid=/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i,int=v=>Number.isSafeInteger(v)&&v>=-2147483648&&v<=2147483647;
 const record=v=>v&&typeof v==='object'&&!Array.isArray(v),point=v=>record(v)&&Number.isFinite(v.x)&&Number.isFinite(v.y)&&Math.abs(v.x)<=10000000&&Math.abs(v.y)<=10000000;
 const label=v=>typeof v==='string'&&v.trim()&&v.length<=100;
 // Missing/null legacy fields match the common Config/Phase default; never inherit another card's mode.
 function interactionMode(card){const mode=card.interactionMode??'view';if(!['view','edit'].includes(mode))throw Error('建筑进入模式必须是查看或编辑');return mode;}
 function inventoryMode(card){const mode=card.inventoryMode??'shared';if(!['shared','card'].includes(mode))throw Error('容器数据必须是共享或本卡独立');return mode;}
 function upgrade(s,uid){if(s.flow)return;s.flow={checks:[],links:[]};for(const p of s.phases){const c={id:uid(),name:(p.name+' · 检查').slice(0,100),priority:p.priority,mode:p.mode,conditions:p.conditions.map(c=>({...c}))};s.flow.checks.push(c);s.flow.links.push({id:uid(),from:'root',to:c.id},{id:uid(),from:c.id,to:p.id});}}
 function ids(s){return [...(s.rootRemoved?[]:['root']),...(s.flow?.checks||[]).map(c=>c.id),...s.phases.map(p=>p.id)];}
 function card(s,id){const saved=s.editor?.cards?.[id];if(saved)return saved;const checks=s.flow?.checks||[],check=checks.findIndex(c=>c.id===id),index=s.phases.findIndex(p=>p.id===id);return {x:id==='root'?30:check>=0?350:680,y:id==='root'?100:100+Math.max(0,check>=0?check:index)*270,collapsed:false};}
 function camera(s){return s.editor?.camera||{x:20,y:20,zoom:.8};}
 function editor(s){return s.editor??={camera:{...camera(s)},cards:{}};}
 function box(s,id){return id==='root'||id==='base'?s.box:s.phases.find(p=>p.id===id)?.box||s.box;}
 function bounds(b){const min={},max={};for(const a of ['x','y','z']){min[a]=Math.min(b.min[a],b.max[a]);max[a]=Math.max(b.min[a],b.max[a]);}return {min,max};}
 function starts(s){const links=s.flow?.links||[];return [...(s.rootRemoved?[]:['root']),...s.phases.map(p=>p.id)].filter(id=>links.some(e=>e.from===id)&&!links.some(e=>e.to===id));}
 function entry(s){return starts(s)[0]||(s.rootRemoved?'':'root');}
 // Keep selected nodes independent of later edits. Store their original layout before filtering changes the implicit indices.
 function clipboardScene(s, selected) {
  const cards = {};
  for (const id of selected) cards[id] = card(s,id);
  return {...s, phases:s.phases.filter(p=>selected.has(p.id)),
   flow:{...s.flow, checks:s.flow.checks.filter(c=>selected.has(c.id)), links:s.flow.links.filter(l=>selected.has(l.from)&&selected.has(l.to))},
   editor:{camera:camera(s),cards}};
 }
 function validateBox(b){for(const side of ['min','max'])for(const axis of ['x','y','z'])if(!int(b?.[side]?.[axis]))throw Error('建筑坐标格式无效');}
 function conditions(c,defs){if(!Array.isArray(c)||c.length>32)throw Error('建筑检查条件格式无效');for(const v of c)if(!v||!['world','player'].includes(v.source)||typeof v.variable!=='string'||!['<','<=','==','!=','>=','>','has','missing'].includes(v.op)||!Number.isFinite(v.value)||v.variable&&!defs.some(d=>d.id===v.variable&&d.domain===v.source))throw Error('建筑条件引用无效');}
 function validateFlow(s,defs){
  if(s.flow===undefined)return;const f=s.flow;if(!record(f)||!Array.isArray(f.checks)||f.checks.length>64||!Array.isArray(f.links)||f.links.length>256)throw Error('建筑画板超过容量或格式无效');
  const nodes=new Set([...(s.rootRemoved?[]:['root']),...s.phases.map(p=>p.id)]),sources=new Set(nodes),edges=new Set(),pairs=new Set();
  for(const c of f.checks){if(!c||!uuid.test(c.id)||nodes.has(c.id)||!label(c.name)||!int(c.priority)||!['all','any'].includes(c.mode))throw Error('建筑检查卡无效');if(c.playerId!==undefined&&(typeof c.playerId!=='string'||c.playerId&&!/^(?:[A-Za-z0-9_]{1,16}|[0-9a-fA-F]{32}|[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})$/.test(c.playerId)))throw Error('玩家 ID 请填写用户名或完整 UUID，留空取消锁定');conditions(c.conditions,defs);nodes.add(c.id);sources.add(c.id);}
  for(const e of f.links){if(!e||!uuid.test(e.id)||edges.has(e.id)||pairs.has(e.from+':'+e.to)||!sources.has(e.from)||!nodes.has(e.to)||e.from===e.to)throw Error('建筑连线无效：建筑 → 检查 → 建筑');edges.add(e.id);pairs.add(e.from+':'+e.to);}
  const done=new Set(),path=new Set();function visit(id){if(done.has(id))return;if(path.has(id))throw Error('建筑连线不能循环');path.add(id);for(const e of f.links)if(e.to===id)visit(e.from);path.delete(id);done.add(id);}for(const id of nodes)visit(id);
 }
 function validateEditor(s){if(s.editor===undefined)return;const e=s.editor,nodes=new Set([...ids(s),'base']);if(!record(e)||!point(e.camera)||!Number.isFinite(e.camera.zoom)||e.camera.zoom<.2||e.camera.zoom>2||!record(e.cards)||Object.keys(e.cards).length>98)throw Error('建筑画板视图格式无效');for(const[id,p]of Object.entries(e.cards))if(!nodes.has(id)||!point(p)||typeof p.collapsed!=='boolean')throw Error('建筑卡片位置无效');}
 function validate(candidate){
  if(candidate.buildingScenes===undefined)return;const scenes=candidate.buildingScenes,seen=new Set();if(!Array.isArray(scenes)||scenes.length>64)throw Error('建筑目录无效或超过 64 个');
  for(const s of scenes){if(!s||!uuid.test(s.id)||seen.has(s.id)||!label(s.name)||typeof s.dimension!=='string'||!int(s.priority)||!Array.isArray(s.phases)||s.phases.length>32||s.empty!==undefined&&typeof s.empty!=='boolean')throw Error('建筑配置格式无效');if(s.rootRemoved!==undefined&&typeof s.rootRemoved!=='boolean')throw Error('建筑卡标记无效');seen.add(s.id);validateBox(s.box);interactionMode(s);inventoryMode(s);
   const phases=new Set();for(const p of s.phases){if(!p||!uuid.test(p.id)||phases.has(p.id)||!label(p.name)||!int(p.priority)||!['all','any'].includes(p.mode)||p.empty!==undefined&&typeof p.empty!=='boolean')throw Error('建筑状态格式无效');phases.add(p.id);interactionMode(p);inventoryMode(p);conditions(p.conditions,candidate.variables);if(p.box!==undefined)validateBox(p.box);}
   validateFlow(s,candidate.variables);validateEditor(s);
   if(s.pendingCopy!==undefined){const q=s.pendingCopy;if(!record(q)||!uuid.test(q.id)||!Array.isArray(q.copies)||!q.copies.length||q.copies.length>33)throw Error('建筑内容复制任务无效');const targets=new Set();for(const c of q.copies){if(!uuid.test(c.sceneId)||!Number.isSafeInteger(c.revision)||c.revision<1||c.from!=='base'&&!uuid.test(c.from)||c.to!=='base'&&!phases.has(c.to)||targets.has(c.to))throw Error('建筑复制来源或目标无效');targets.add(c.to);}}
  }
 }
 return {validate,clipboardScene,card,camera,editor,upgrade,ids,box,bounds,starts,entry,interactionMode,inventoryMode};
});
