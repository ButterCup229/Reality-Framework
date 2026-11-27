  function cItemAreaInspector(n){
    if(n.type!=='trigger'||n.event!=='tick'||n.events?.length||cBoard().form==='ground'||cPhysicalTrigger(n)||RFGraph.globalCombination(cBoard()))return '';
    const area=n.itemArea,scenes=model.buildingScenes||[];
    let html=`<label>处理对象<select data-c-item-area-mode>${opts([['source','物品原事件'],['area','物品周围的玩家']],area?'area':'source')}</select></label>`;
    if(!area)return html;
    const scene=scenes.find(s=>s.id===area.building);
    html+=`<label>影响半径 X（格）<input type="number" min="0" step="any" data-c-item-area="radius" value="${area.radius??''}"></label><label>生效范围<select data-c-item-area="scope">${opts([['global','全局 · 半径内均生效'],['view','可视范围 · 同发光视野判断'],['building','指定建筑卡']],area.scope)}</select></label>`;
    if(area.scope==='building')html+=`<label>关联建筑<select data-c-item-area="building">${opts([['','请选择'],...scenes.map(s=>[s.id,s.name])],area.building)}</select></label><label>建筑卡<select data-c-item-area="card">${opts([['','该建筑的任意生效卡'],...(scene&&!scene.rootRemoved?[['base',scene.name||'入口卡']]:[]),...(scene?.phases||[]).map(p=>[p.id,p.name])],area.card)}</select></label>`;
    return html+'<p class="rf-help">以物品所在位置为中心，箱内物品使用箱子位置。前置检查可读取物品自身数值，效果的作用玩家选择“目标玩家”。全局模式包括被建筑隐藏的箱子；可视范围使用玩家当前画面，建筑卡模式按每名玩家当前生效的关联卡判断。每个人分别计时，离开范围后重新计时。网页测试区可模拟全局半径；可视范围和建筑卡筛选在游戏内验证。</p>';
  }
  document.addEventListener('change',event=>{
    const element=event.target;
    if(!element.hasAttribute('data-c-item-area')&&!element.hasAttribute('data-c-item-area-mode')||!root.contains(element))return;
    event.stopImmediatePropagation();const node=cCurrent();if(node?.type!=='trigger')return;
    cCommit(()=>{
      if(element.hasAttribute('data-c-item-area-mode')){
        if(element.value==='source')delete node.itemArea;
        else node.itemArea??={radius:8,scope:'global',building:'',card:''};
      }else{
        const key=element.dataset.cItemArea;
        node.itemArea[key]=key==='radius'?(element.value.trim()===''?null:Number(element.value)):element.value;
        if(key==='scope'&&element.value!=='building'){node.itemArea.building='';node.itemArea.card='';}
        if(key==='building')node.itemArea.card='';
      }
      delete cBoard().triggerRuntime;
    });
  },true);
