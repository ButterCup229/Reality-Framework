const RFItemArea=(()=>{
  const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  function validate(area){
    if(!area||!Number.isFinite(area.radius)||area.radius<=0)throw Error('物品影响半径 X 必须大于 0');
    if(!['global','view','building'].includes(area.scope))throw Error('物品生效范围类型无效');
    if(area.scope==='building'){
      if(!uuid.test(area.building||''))throw Error('请选择关联建筑');
      if(area.card&&area.card!=='base'&&!uuid.test(area.card))throw Error('关联建筑卡无效');
    }else if(area.building||area.card)throw Error('建筑关联仅用于建筑卡范围');
  }
  function validateBoard(board){
    for(const node of board.nodes||[]){
      if(node.itemArea===undefined)continue;
      validate(node.itemArea);
      if(node.type!=='trigger'||node.event!=='tick'||node.events?.length||node.mounts?.timer?.enabled&&node.mounts.timer.mode!=='interval'||node.mounts?.budget)
        throw Error('物品周围效果使用独立定时触发，可在前面连接数值检查');
      if(board.form==='ground'||!board.nodes.some(n=>n.type==='object'&&n.kind==='item'))throw Error('物品影响范围请配置在物品对象的主流程');
    }
  }
  // Camera and building selection are authoritative game inputs, unavailable in the offline preview.
  function preview(area,read){
    if(area.scope!=='global')return false;
    const source=read.position?.('self'),target=read.position?.('target');
    return !!source&&!!target&&source.loaded!==false&&target.loaded!==false&&source.dimension===target.dimension
      &&Math.hypot(source.x-target.x,source.y-target.y,source.z-target.z)<=area.radius;
  }
  return {validate,validateBoard,preview};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFItemArea;
