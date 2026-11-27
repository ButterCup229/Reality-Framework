// Building-specific cards reuse the shared card chrome, subcards and context menu.
// Layout is draft-only metadata. Recorded cells and publication remain world-owned.
const bUI={scene:null,selected:new Set(),child:null,drag:null,clip:null,edge:null};
function bCardIds(s=bScene()){return s?RFBuildingModel.ids(s):[];}
function bSyncSelection(s){
 if(bUI.scene!==s?.id){bUI.scene=s?.id;bUI.selected=new Set(s?[bCardIds(s).includes(model.buildingPhaseId)?model.buildingPhaseId:(RFBuildingModel.entry(s)||'')]:[]);bUI.child=null;bUI.edge=null;}
 const ids=bCardIds(s);bUI.selected=new Set([...bUI.selected].filter(id=>ids.includes(id)));
 model.buildingPhaseId=[...bUI.selected][0]||'root';
 if(bUI.child!==null&&!['range','deleted'].includes(bUI.child)&&!s?.flow.checks.find(p=>p.id===model.buildingPhaseId)?.conditions[Number(bUI.child)])bUI.child=null;
 if(bUI.edge&&!s?.flow.links.some(e=>e.id===bUI.edge))bUI.edge=null;
}
function bSelect(id,child=null,{toggle=false,keepGroup=false}={}){
 if(child!==null)bUI.selected=new Set([id]);
 else if(toggle){if(bUI.selected.has(id))bUI.selected.delete(id);else bUI.selected.add(id);}
 else if(!keepGroup||!bUI.selected.has(id))bUI.selected=new Set([id]);
 bUI.edge=null;bUI.child=child;model.buildingPhaseId=id;bRefreshSelection();bRenderToolbar();bInspector();bWires();
}
function bRefreshSelection(){
 for(const el of root.querySelectorAll('[data-b-node]'))el.classList.toggle('selected',bUI.selected.has(el.dataset.bNode));
 for(const el of root.querySelectorAll('[data-b-child]'))el.classList.toggle('selected',bUI.selected.has(el.dataset.bSelect)&&bUI.child===el.dataset.bChild);
}
function bCard(id,title,subtitle,body,children,check,entry){
 const s=bScene(),position=RFBuildingModel.card(s,id),selected=bUI.selected.has(id),folded=position.collapsed;
 return '<article class="rf-c-node rf-c-child-group rf-b-card '+(check?'rf-b-check ':'')+(selected?'selected':'')+'" data-b-node="'+id+'" style="left:'+position.x+'px;top:'+position.y+'px"><button type="button" class="rf-c-node-head" data-b-select="'+id+'"><small>'+esc(subtitle)+'</small><strong>'+esc(title)+'</strong></button><button type="button" class="rf-c-child-fold" data-b-fold="'+id+'" aria-label="'+(folded?'展开':'折叠')+esc(title)+'" aria-expanded="'+!folded+'">'+(folded?'▸':'▾')+'</button>'+(folded?'':'<div class="rf-c-node-body">'+body+'</div>'+(children?'<section class="rf-c-mount-slot">'+children+'</section>':''))+'<div class="rf-b-card-foot">'+(check?'检查当前数值':id===entry?'起始建筑 · 未命中条件时使用':'连接检查卡后按条件显示')+'</div>'+('<button class="rf-b-port rf-b-in" data-b-port="in" data-b-owner="'+id+'" aria-label="连接输入"></button>')+('<button class="rf-b-port rf-b-out" data-b-port="out" data-b-owner="'+id+'" aria-label="连接输出"></button>')+'</article>';
}
function bChildCard(owner,key,title,value,index=0){return '<button type="button" class="rf-c-effect-summary rf-c-subcard-summary" style="'+cSubcardStyle(index)+'" data-b-select="'+owner+'" data-b-child="'+key+'"><span>'+esc(title)+'</span><small>'+esc(value)+'</small></button>';}
function bDraw(){
 const s=bScene();if(!s||!$('b-nodes'))return;const entry=RFBuildingModel.entry(s);
 const building=(id,card)=>{const box=card.box||s.box,coords=side=>['x','y','z'].map(a=>box[side][a]).join(', ');return bCard(id,card.name,'建筑卡','<span>'+esc(s.dimension)+'</span><small>游玩进入：'+(RFBuildingModel.interactionMode(card)==='edit'?'编辑':'查看')+'</small><small>'+'自动保存草稿'+(s.pendingCopy?' · 内容待复制':'')+'</small>',bChildCard(id,'range','范围子卡','A '+coords('min')+' · B '+coords('max')),false,entry);};
 $('b-nodes').innerHTML=(s.rootRemoved?'':building('root',s))+s.flow.checks.map(c=>bCard(c.id,c.name,'检查卡','优先级 '+c.priority+' · '+(c.mode==='all'?'全部满足':'任一满足')+(c.playerId?'<small>玩家：'+esc(c.playerId)+'</small>':!c.conditions.length?'<small>空检查卡 · 不生效</small>':''),c.conditions.map((v,i)=>bChildCard(c.id,String(i),'检查子卡 '+(i+1),bConditionText(v),i+1)).join(''),true,entry)).join('')+s.phases.map(p=>building(p.id,p)).join('');
 bCamera();bRefreshSelection();requestAnimationFrame(bWires);
}
function bCamera(){
 const s=bScene(),el=$('b-transform');if(!s||!el)return;const c=RFBuildingModel.camera(s);
 el.style.transform='translate('+c.x+'px,'+c.y+'px) scale('+c.zoom+')';
 if($('b-zoom'))$('b-zoom').textContent=Math.round(c.zoom*100)+'%';
}
function bCurve(a,b){const bend=Math.max(40,Math.abs(b.x-a.x)*.45);return 'M '+a.x+' '+a.y+' C '+(a.x+bend)+' '+a.y+','+(b.x-bend)+' '+b.y+','+b.x+' '+b.y;}
function bWires(){
 const canvas=$('b-wires'),s=bScene();if(!canvas||!s)return;
 const d=bUI.drag,preview=d?.type==='wire'&&d.point;
 if(!s.flow.links.length&&!preview){canvas.innerHTML='';return;}
 // The DOM and camera can change between draws; measure each linked card once in this draw.
 const elements=new Map([...root.querySelectorAll('[data-b-node]')].map(el=>[el.dataset.bNode,el]));
 const anchors=new Map();
 function anchor(id,port){
  let ends=anchors.get(id);
  if(!ends){
   const pos=RFBuildingModel.card(s,id),y=pos.y+36;
   ends={in:{x:pos.x,y},out:{x:pos.x+(elements.get(id)?.offsetWidth||224),y}};
   anchors.set(id,ends);
  }
  return ends[port];
 }
 let markup=s.flow.links.map(e=>{const a=anchor(e.from,'out'),b=anchor(e.to,'in'),path=bCurve(a,b),selected=e.id===bUI.edge;return '<path class="'+(selected?'selected':'')+'" d="'+path+'"/><path class="rf-b-wire-hit" data-b-edge="'+e.id+'" d="'+path+'"/>'+(selected?'<circle class="rf-b-wire-end" data-b-edge-end="'+e.id+'" data-b-end="from" cx="'+a.x+'" cy="'+a.y+'" r="6"/><circle class="rf-b-wire-end" data-b-edge-end="'+e.id+'" data-b-end="to" cx="'+b.x+'" cy="'+b.y+'" r="6"/>':'');}).join('');
 if(preview){const a=d.fixedPort==='out'?anchor(d.fixed,'out'):d.point,b=d.fixedPort==='out'?d.point:anchor(d.fixed,'in');markup+='<path class="rf-b-wire-preview" d="'+bCurve(a,b)+'"/>';}
 canvas.innerHTML=markup;
}
function bConnect(from,to,replaceId=null){
 const s=bScene();if(!s)return;
 try{const previous=s.flow.links,next=previous.filter(e=>e.id!==replaceId);next.push({id:replaceId||uid(),from,to});s.flow.links=next;try{RFBuildingModel.validate(model);}finally{s.flow.links=previous;}
  change(()=>{s.flow.links=next;bUI.edge=null;});announce('连线已保存到草稿');
 }catch(error){announce(error.message);}
}

function bZoom(factor,point){
  const stage=$('b-canvas-stage'),s=bScene();if(!stage||!s)return;const r=stage.getBoundingClientRect(),c=RFBuildingModel.editor(s).camera,p=point||{x:r.width/2,y:r.height/2},zoom=Math.max(.2,Math.min(2,c.zoom*factor)),ratio=zoom/c.zoom;
  c.x=p.x-(p.x-c.x)*ratio;c.y=p.y-(p.y-c.y)*ratio;c.zoom=zoom;bCamera();persist();
}
function bFit(){
  const s=bScene(),stage=$('b-canvas-stage');if(!s||!stage)return;
  const cards=[...root.querySelectorAll('[data-b-node]')].map(el=>({...RFBuildingModel.card(s,el.dataset.bNode),w:el.offsetWidth,h:el.offsetHeight}));if(!cards.length)return;
  const x=Math.min(...cards.map(p=>p.x)),y=Math.min(...cards.map(p=>p.y)),width=Math.max(...cards.map(p=>p.x+p.w))-x,height=Math.max(...cards.map(p=>p.y+p.h))-y;
  const zoom=Math.max(.2,Math.min(1,(stage.clientWidth-64)/width,(stage.clientHeight-64)/height));RFBuildingModel.editor(s).camera={x:(stage.clientWidth-width*zoom)/2-x*zoom,y:(stage.clientHeight-height*zoom)/2-y*zoom,zoom};bCamera();persist();
}
function bPlacePhase(s,id,point){
  const start=point||RFBuildingModel.card(s,id),size=key=>root.querySelector(`[data-b-node="${key}"]`)?.offsetHeight||160+(s.flow.checks.find(p=>p.id===key)?.conditions.length||0)*40;
  let pos={x:start.x,y:start.y,collapsed:false};
  if(!point){
    const occupied=bCardIds(s).filter(key=>key!==id).map(key=>({...RFBuildingModel.card(s,key),h:size(key)})),height=size(id);
    while(occupied.some(p=>pos.x<p.x+254&&pos.x+254>p.x&&pos.y<p.y+p.h+30&&pos.y+height+30>p.y))pos.y=Math.max(...occupied.filter(p=>pos.x<p.x+254&&pos.x+254>p.x).map(p=>p.y+p.h+30));
  }
  RFBuildingModel.editor(s).cards[id]=pos;
}
function bReveal(){
  const s=bScene(),stage=$('b-canvas-stage');if(!s||!stage||model.view!=='buildings')return;
  const cards=[...root.querySelectorAll('[data-b-node]')].filter(el=>bUI.selected.has(el.dataset.bNode));if(!cards.length)return;
  const positions=cards.map(el=>({...RFBuildingModel.card(s,el.dataset.bNode),w:el.offsetWidth,h:el.offsetHeight})),c=RFBuildingModel.editor(s).camera;
  const left=Math.min(...positions.map(p=>p.x)),top=Math.min(...positions.map(p=>p.y)),right=Math.max(...positions.map(p=>p.x+p.w)),bottom=Math.max(...positions.map(p=>p.y+p.h));
  if(c.x+left*c.zoom<24||c.x+right*c.zoom>stage.clientWidth-24)c.x=24-left*c.zoom;
  if(c.y+top*c.zoom<24||c.y+bottom*c.zoom>stage.clientHeight-24)c.y=24-top*c.zoom;
  bCamera();persist();
}
function bFold(id){change(()=>{const e=RFBuildingModel.editor(bScene()),p={...RFBuildingModel.card(bScene(),id)};p.collapsed=!p.collapsed;e.cards[id]=p;});}
function bDeleteSelected(){
 const s=bScene();if(!s)return;
 if(bUI.edge){change(()=>{s.flow.links=s.flow.links.filter(e=>e.id!==bUI.edge);bUI.edge=null;});return;}
 if(!bUI.selected.size||bUI.child==='deleted')return;
 if(bUI.child==='range'){announce('建筑卡必须保留范围；请修改范围，不会删除主卡');return;}
 const id=[...bUI.selected][0],check=s.flow.checks.find(c=>c.id===id);
 if(bUI.child!==null&&check){const index=Number(bUI.child);if(!Number.isInteger(index)||!check.conditions[index])return;change(()=>{check.conditions.splice(index,1);bUI.child='deleted';});return;}
 const ids=[...bUI.selected];
 if(ids.some(id=>id==='root'||s.phases.some(p=>p.id===id)))bDeleteCards(s.id,ids);
 else bApplyDelete({sceneId:s.id,cardIds:ids});
}
function bCopy(){
 const s=bScene(),id=[...bUI.selected][0],check=s?.flow.checks.find(c=>c.id===id);if(!s||!bUI.selected.size||bUI.child==='deleted')return null;
 if(s.pendingCopy){announce('请先完成当前建筑内容复制');return null;}
 let data;
 if(bUI.child==='range')data={kind:'range',dimension:s.dimension,box:clone(RFBuildingModel.box(s,id))};
 else if(check&&bUI.child!==null&&check.conditions[Number(bUI.child)])data={kind:'conditions',conditions:[clone(check.conditions[Number(bUI.child)])]};
 else{
  if(bLive.catalog===null&&!bLive.standalone){announce('请先读取游戏记录，再复制建筑内容');return null;}
  data={kind:'nodes',scene:clone(RFBuildingModel.clipboardScene(s,bUI.selected)),nodes:[...bUI.selected],source:{sceneId:s.id,revision:bRow(s.id)?.revision||0}};
 }
 bUI.clip={format:'reality-building-cards',version:2,...data};announce('已复制；粘贴时同时复制已保存建筑内容');return bUI.clip;
}
function bPaste(data=bUI.clip,point=null){
 if(!data||data.format!=='reality-building-cards'||data.version!==2)return;
 try{
  if(JSON.stringify(data).length>250000)throw Error('复制内容过大');
  const next={...model,buildingScenes:[...(model.buildingScenes||[])]},current=bScene();
  let target=current,selected=[],child=null;
  if(target?.pendingCopy)throw Error('请先完成当前内容复制');
  if(target && data.kind!=='building'){
   target=clone(current);next.buildingScenes[next.buildingScenes.indexOf(current)]=target;
  }
  const cleanCondition=c=>({source:c.source,variable:c.variable,op:c.op,value:c.value});
  let copies=[];
  if(['building','nodes'].includes(data.kind)){
   const source=data.scene;RFBuildingModel.validate({...model,buildingScenes:[source]});const ids=new Set(data.nodes),map=new Map();
   if(data.kind==='building'){
    target={id:uid(),name:(source.name+' 副本').slice(0,100),dimension:source.dimension,box:clone(source.box),priority:source.priority,empty:source.empty===true,interactionMode:RFBuildingModel.interactionMode(source),inventoryMode:RFBuildingModel.inventoryMode(source),rootRemoved:source.rootRemoved===true,phases:[],flow:{checks:[],links:[]}};
    (next.buildingScenes??=[]).push(target);next.buildingSceneId=target.id;next.view='buildings';next.canvas={...model.canvas,folderAssignments:{...model.canvas.folderAssignments,['building:'+target.id]:model.canvas.folderAssignments['building:'+source.id]||''}};if(!source.rootRemoved){map.set('root','root');selected=['root'];}
    if(data.source.revision&&!source.rootRemoved)copies.push({...data.source,from:'base',to:'base'});
   }else if(!target)throw Error('请先选择一个建筑画板');
   if(source.dimension!==target.dimension)throw Error('建筑内容复制需在同一维度绑定原坐标');
   if(data.kind==='nodes'&&ids.has('root')&&!source.rootRemoved){const id=uid();map.set('root',id);target.phases.push({id,name:source.name,priority:source.priority,mode:'all',conditions:[],box:clone(source.box),empty:source.empty===true,interactionMode:RFBuildingModel.interactionMode(source),inventoryMode:RFBuildingModel.inventoryMode(source)});if(data.source.revision)copies.push({...data.source,from:'base',to:id});}
   for(const c of source.flow.checks)if(ids.has(c.id)){const id=uid();map.set(c.id,id);target.flow.checks.push({...clone(c),id,conditions:c.conditions.map(cleanCondition)});}
   for(const p of source.phases)if(ids.has(p.id)){const id=uid();map.set(p.id,id);target.phases.push({...clone(p),id,box:clone(p.box||source.box)});if(data.source.revision)copies.push({...data.source,from:p.id,to:id});}
   for(const e of source.flow.links)if(map.has(e.from)&&map.has(e.to))target.flow.links.push({id:uid(),from:map.get(e.from),to:map.get(e.to)});
   selected=data.kind==='nodes'?[...map.values()]:[RFBuildingModel.entry(target)].filter(Boolean);
   const positions=[...map.keys()].map(id=>RFBuildingModel.card(source,id)),minX=Math.min(...positions.map(p=>p.x)),minY=Math.min(...positions.map(p=>p.y));
   for(const [old,id]of map){const pos=RFBuildingModel.card(source,old);RFBuildingModel.editor(target).cards[id]={x:point?point.x+pos.x-minX:pos.x+45,y:point?point.y+pos.y-minY:pos.y+45,collapsed:pos.collapsed};}
   if(!point&&data.kind==='nodes')for(const id of map.values())bPlacePhase(target,id);
  }else if(!target)throw Error('请先选择一个建筑画板');
  else if(data.kind==='conditions'){const c=target.flow.checks.find(c=>bUI.selected.has(c.id));if(!c)throw Error('先选中接收条件的检查卡');child=String(c.conditions.length);c.conditions.push(...data.conditions.map(cleanCondition));selected=[c.id];}
  else if(data.kind==='range'){const id=[...bUI.selected][0];if(id!=='root'&&!target.phases.some(p=>p.id===id))throw Error('请选中接收范围的建筑卡');if(data.dimension!==target.dimension)throw Error('范围来自不同维度');if(id==='root')target.box=clone(data.box);else target.phases.find(p=>p.id===id).box=clone(data.box);selected=[id];child='range';}
  else throw Error('不支持的建筑卡片');
  if(copies.length)target.pendingCopy={id:uid(),copies};
  RFBuildingModel.validate(next);
  change(()=>{model=next;model.buildingPhaseId=selected[0]||'root';bUI.scene=target.id;bUI.selected=new Set(selected);bUI.child=child;bUI.edge=null;});
  requestAnimationFrame(data.kind==='building'?bFit:bReveal);
  if(copies.length)bRetryCopy(target);else announce('已粘贴草稿；未上传到游戏');
 }catch(error){announce('没有粘贴：'+error.message);}
}
function bCanvasMenu(target,x,y){
 if(!bCommitFocus())return;
 const edge=target.closest('[data-b-edge],[data-b-edge-end]'),el=target.closest('[data-b-select],[data-b-node]'),id=el?.dataset.bSelect||el?.dataset.bNode;
 if(edge){bUI.edge=edge.dataset.bEdge||edge.dataset.bEdgeEnd;bUI.selected.clear();bUI.child=null;bWires();bInspector();}
 else if(id)bSelect(id,el.dataset.bChild??null,{keepGroup:true});
 const r=$('b-canvas-stage').getBoundingClientRect(),c=RFBuildingModel.camera(bScene()),point={x:(x-r.left-c.x)/c.zoom,y:(y-r.top-c.y)/c.zoom},items=[];
 if(edge)items.push({...cMenuItem('b-delete','删除连线',bDeleteSelected),danger:true});
 else if(id)items.push(cMenuItem('b-copy','复制选中 · Ctrl+C',bCopy),cMenuItem('b-duplicate','复制一份（包含已保存内容）',()=>{const data=bCopy();if(data)bPaste(data,{x:point.x+40,y:point.y+40});}),cMenuItem('b-fold','折叠 / 展开子卡',()=>bFold(id)),{...cMenuItem('b-delete',bUI.child!==null?'删除选中子卡 · Delete':'删除选中卡片 · Delete',bDeleteSelected),danger:true});
 else items.push(cMenuItem('b-add','添加空白建筑卡',()=>bAddPhase(point)),cMenuItem('b-check','添加检查卡',()=>bAddCheck(point)));
 items.push(cMenuItem('b-paste','在此粘贴 · Ctrl+V',()=>bPaste(bUI.clip,point),!bUI.clip),{separator:true},cMenuItem('b-all','选中全部卡片 · Ctrl+A',()=>{bUI.selected=new Set(bCardIds());bUI.child=null;bUI.edge=null;bRefreshSelection();bInspector();}),cMenuItem('b-fit','查看全图',bFit),cMenuItem('b-undo','撤销 · Ctrl+Z',()=>$('undo').click(),!history.length));
 cContextMenu.show({items,x,y,origin:target,label:'建筑画板操作'});
}

function bCommitFocus(){
  const el=document.activeElement;if(!el?.matches('input,textarea')||!el.closest('#rf-b-inspector,#rf-b-toolbar'))return true;
  el.blur();if(!el.validity.valid){el.focus();return false;}return true;
}
root.addEventListener('pointerdown',event=>{
  if(model.view!=='buildings'||![0,1].includes(event.button)||!event.target.closest('#rf-b-canvas-stage'))return;
  const port=event.target.closest('[data-b-port]'),end=event.target.closest('[data-b-edge-end]'),edge=event.target.closest('[data-b-edge]');
  const selected=event.target.closest('[data-b-select]'),card=event.target.closest('[data-b-node]'),id=selected?.dataset.bSelect||card?.dataset.bNode,child=selected?.dataset.bChild??null,fold=event.target.closest('[data-b-fold]');
  if(!bCommitFocus()){event.preventDefault();return;}cHideMenu();const stage=$('b-canvas-stage'),s=bScene();if(!stage||!s)return;
  if(fold&&event.button!==1)return;
  event.preventDefault();stage.focus({preventScroll:true});const start={x:event.clientX,y:event.clientY,moved:false,scene:s.id,pointer:event.pointerId};
  if(event.button===1)bUI.drag={...start,type:'pan',camera:{...RFBuildingModel.camera(s)}};
  else if(port||end){const linkedPort=port&&s.flow.links.find(e=>e.id===bUI.edge&&(port.dataset.bPort==='out'?e.from:e.to)===port.dataset.bOwner),link=end?s.flow.links.find(e=>e.id===end.dataset.bEdgeEnd):linkedPort,side=end?.dataset.bEnd||(port?.dataset.bPort==='out'?'from':'to'),fixed=link?(side==='to'?link.from:link.to):port.dataset.bOwner,fixedPort=link?(side==='to'?'out':'in'):port.dataset.bPort;bUI.drag={...start,type:'wire',fixed,fixedPort,replaceId:link?.id};}
  else if(edge){bUI.edge=edge.dataset.bEdge;bUI.selected.clear();bUI.child=null;bRefreshSelection();bWires();bInspector();bUI.drag={...start,type:'select'};}
  else if(!id&&(event.ctrlKey||event.metaKey))bUI.drag={...start,type:'box',initial:new Set(event.shiftKey?bUI.selected:[])};
  else if(id){bSelect(id,child,{toggle:event.shiftKey||event.ctrlKey||event.metaKey,keepGroup:true});bUI.drag={...start,type:child===null?'cards':'select',before:clone(model),positions:[...bUI.selected].map(id=>({id,...RFBuildingModel.card(s,id)}))};}
  else {bUI.selected.clear();bUI.child=null;bUI.edge=null;bWires();bRefreshSelection();bInspector();bUI.drag={...start,type:'pan',camera:{...RFBuildingModel.camera(s)}};}
  stage.setPointerCapture(event.pointerId);
});
root.addEventListener('pointermove',event=>{
  const d=bUI.drag,s=bScene();if(!d||model.view!=='buildings'||d.scene!==s?.id)return;const dx=event.clientX-d.x,dy=event.clientY-d.y;if(Math.abs(dx)+Math.abs(dy)>3)d.moved=true;
  if(d.type==='wire'){const r=$('b-canvas-stage').getBoundingClientRect(),c=RFBuildingModel.camera(s);d.point={x:(event.clientX-r.left-c.x)/c.zoom,y:(event.clientY-r.top-c.y)/c.zoom};bWires();}
  if(d.type==='pan'){Object.assign(RFBuildingModel.editor(s).camera,{x:d.camera.x+dx,y:d.camera.y+dy});bCamera();}
  if(d.type==='cards'&&d.moved){const e=RFBuildingModel.editor(s);for(const p of d.positions){e.cards[p.id]={x:p.x+dx/e.camera.zoom,y:p.y+dy/e.camera.zoom,collapsed:p.collapsed};const el=root.querySelector(`[data-b-node="${p.id}"]`);if(el){el.style.left=e.cards[p.id].x+'px';el.style.top=e.cards[p.id].y+'px';}}bWires();}
  if(d.type==='box'){
    const r=$('b-canvas-stage').getBoundingClientRect(),left=Math.min(d.x,event.clientX),top=Math.min(d.y,event.clientY),right=Math.max(d.x,event.clientX),bottom=Math.max(d.y,event.clientY);let box=$('b-marquee');if(!box){box=document.createElement('div');box.id='rf-b-marquee';$('b-canvas-stage').append(box);}Object.assign(box.style,{left:left-r.left+'px',top:top-r.top+'px',width:right-left+'px',height:bottom-top+'px'});
    bUI.selected=new Set(d.initial);bUI.child=null;for(const el of root.querySelectorAll('[data-b-node]')){const b=el.getBoundingClientRect();if(b.left<right&&b.right>left&&b.top<bottom&&b.bottom>top)bUI.selected.add(el.dataset.bNode);}bRefreshSelection();
  }
});
function bEndPointer(cancel=false,event=null){
  const d=bUI.drag;if(!d)return;bUI.drag=null;$('b-marquee')?.remove();
  const stage=$('b-canvas-stage');if(stage?.hasPointerCapture(d.pointer))stage.releasePointerCapture(d.pointer);
  if(cancel){if(d.type==='cards'&&d.moved)model=d.before;else if(d.type==='pan'&&bScene())RFBuildingModel.editor(bScene()).camera=d.camera;renderBuildings();return;}
  if(d.type==='wire'){
    const port=event&&document.elementFromPoint(event.clientX,event.clientY)?.closest('[data-b-port]');
    if(port&&port.dataset.bPort!==d.fixedPort){const other=port.dataset.bOwner;bConnect(d.fixedPort==='out'?d.fixed:other,d.fixedPort==='out'?other:d.fixed,d.replaceId);}
    else if(d.replaceId&&d.moved&&!port)change(()=>{bScene().flow.links=bScene().flow.links.filter(e=>e.id!==d.replaceId);bUI.edge=null;});
    bWires();return;
  }
  if(d.type==='cards'&&d.moved){history.push(d.before);if(history.length>40)history.shift();$('undo').disabled=false;}
  if(d.type==='box')bInspector();persist();
}
root.addEventListener('pointerup',event=>bEndPointer(false,event));root.addEventListener('pointercancel',()=>bEndPointer(true));
root.addEventListener('wheel',event=>{if(model.view!=='buildings'||!event.target.closest('#rf-b-canvas-stage'))return;event.preventDefault();if(!bCommitFocus())return;const r=$('b-canvas-stage').getBoundingClientRect();bZoom(event.deltaY<0?1.1:1/1.1,{x:event.clientX-r.left,y:event.clientY-r.top});},{passive:false});
root.addEventListener('auxclick',event=>{if(event.button===1&&event.target.closest('#rf-b-canvas-stage'))event.preventDefault();});
document.addEventListener('copy',event=>{if(model.view!=='buildings'||cEditing(event.target)||cMigrationError)return;const clip=bCopy();if(clip){event.preventDefault();event.clipboardData?.setData('text/plain',JSON.stringify(clip));}});
document.addEventListener('paste',event=>{if(model.view!=='buildings'||cEditing(event.target)||cMigrationError)return;let clip;try{clip=JSON.parse(event.clipboardData?.getData('text/plain'));}catch{return;}if(clip?.format!=='reality-building-cards')return;event.preventDefault();bPaste(clip);});
document.addEventListener('keydown',event=>{
  if(model.view!=='buildings'||cEditing(event.target)||cMigrationError||cContextMenu.isOpen())return;
  if(['Delete','Backspace'].includes(event.key)){event.preventDefault();if(!event.repeat)bDeleteSelected();}
  if((event.ctrlKey||event.metaKey)&&event.key.toLowerCase()==='a'){event.preventDefault();bUI.selected=new Set(bCardIds());bUI.child=null;bRefreshSelection();bInspector();}
  if((event.ctrlKey||event.metaKey)&&event.key.toLowerCase()==='z'){event.preventDefault();$('undo').click();}
  if(event.key==='Escape'){bEndPointer(true);bUI.selected.clear();bUI.child=null;bUI.edge=null;bWires();bRefreshSelection();bInspector();}
});
