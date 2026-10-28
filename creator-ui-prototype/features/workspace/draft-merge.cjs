/* Three-way authoring merge. No application, gameplay values or physical data are touched. */
(function(scope){
 const equal=(a,b)=>JSON.stringify(a)===JSON.stringify(b);
 const plain=v=>v!==null&&typeof v==='object'&&!Array.isArray(v);
 const personal=new Set(['view','objectId','stateId','variableId','dbDomain','density','layout','actor','observer','values','otherValues','buildingSceneId','buildingPhaseId','buildingFolder']);
 function localOnly(path){return path.length===3&&path[0]==='privateContent'&&path[1]==='studio'&&personal.has(path[2])||path.length===4&&path.slice(0,3).join('.')==='privateContent.studio.canvas'&&['boardId','selected','camera','folder'].includes(path[3])||path.includes('editor');}
 function merge(base,local,remote,path=[]){
  if(equal(local,remote)||equal(base,remote)||localOnly(path))return structuredClone(local);
  if(equal(base,local))return structuredClone(remote);
  if(path[0]==='modelContent')return structuredClone(local);
  if(plain(local)&&plain(remote)&&(plain(base)||base==null)){
   const result={};for(const key of new Set([...Object.keys(base||{}),...Object.keys(remote),...Object.keys(local)])){
    if(['__proto__','constructor','prototype'].includes(key))throw Error('无效草稿字段');
    const value=merge(base?.[key],local[key],remote[key],[...path,key]);if(value!==undefined)result[key]=value;
   }return result;
  }
  if(Array.isArray(local)&&Array.isArray(remote)&&(Array.isArray(base)||base==null)){
   const keyed=list=>list.every(v=>plain(v)&&typeof v.id==='string')&&new Set(list.map(v=>v.id)).size===list.length;
   if(keyed(local)&&keyed(remote)&&keyed(base||[])){
    const old=new Map((base||[]).map(v=>[v.id,v])),ours=new Map(local.map(v=>[v.id,v])),theirs=new Map(remote.map(v=>[v.id,v]));
    const oldOrder=[...old.keys()],oursOrder=local.filter(v=>old.has(v.id)).map(v=>v.id),theirOrder=remote.filter(v=>old.has(v.id)).map(v=>v.id);
    const projected=order=>oldOrder.filter(id=>order.includes(id));
    const ourReorder=!equal(oursOrder,projected(oursOrder)),theirReorder=!equal(theirOrder,projected(theirOrder));
    if(ourReorder&&theirReorder&&!equal(oursOrder,theirOrder))throw Error('共同编辑排序冲突：'+path.join(' / '));
    const order=ourReorder?[...ours.keys(),...theirs.keys()]:[...theirs.keys(),...ours.keys()];const result=[];
    for(const id of new Set([...order,...old.keys()])){const value=merge(old.get(id),ours.get(id),theirs.get(id),[...path,id]);if(value!==undefined)result.push(value);}return result;
   }
  }
  throw Error('共同编辑冲突：'+path.join(' / ')+'；两人修改了同一内容，请保留本页并核对后再保存');
 }
 const api={merge};if(typeof module!=='undefined'&&module.exports)module.exports=api;else scope.RFDraftMerge=api;
})(globalThis);
