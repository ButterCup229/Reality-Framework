  // Opt-in metadata shared by numeric BUFFs, potion states and player behavior controls.
  // It never changes the target, permission decision, duration or underlying amount.
  function cStatusPresentationEditor(n){
    if(!['buff','status','behavior'].includes(n.effect))return '';
    const p=n.presentation||{},field=(key,value,max)=>`data-c-status-node="${esc(n.id)}" data-c-status-presentation="${key}" maxlength="${max}" value="${esc(value||'')}"`;
    return `<details class="rf-c-effect-help"><summary>游戏 HUD / O 窗口展示${p.visible?' · 已开启':''}</summary><label class="rf-check"><input type="checkbox" data-c-status-node="${esc(n.id)}" data-c-status-presentation="visible" ${p.visible?'checked':''}>在受影响玩家的游戏 HUD 和 O 窗口中显示</label><label>显示名称<input ${field('name',p.name,128)} placeholder="留空使用状态默认名称"></label><label>描述<textarea data-c-status-node="${esc(n.id)}" data-c-status-presentation="description" maxlength="1024" rows="3" placeholder="游戏 HUD 显示图标，O 窗口可查看完整描述">${esc(p.description||'')}</textarea></label><label>图标<input ${field('icon',p.icon,256)} placeholder="item:minecraft:apple"></label><p>物品图标：item:模组:物品ID。自定义 PNG：texture:模组:textures/gui/图标.png（需资源包提供，可用任意 PNG 尺寸，图标自动适配显示区域）。不接受网址或电脑文件路径。留空使用默认图标。</p><p>关闭只隐藏游戏 HUD 和 O 详情，不会停止 BUFF 或解除交互限制。只向受影响的玩家同步；过期、清除、规则关闭后移除。按 F1 隐藏游戏 HUD，打开 O 窗口仍可查看详情。条件行为显示当前有效的最高优先级控制；限定目标的行为仍按原名单检查。</p></details>`;
  }
  // Capture above the shared root dispatcher: it consumes every canvas change.
  document.addEventListener('change',event=>{
    const el=event.target,key=el.dataset?.cStatusPresentation;if(model.view!=='canvas'||!root.contains(el)||!key||!['visible','name','description','icon'].includes(key))return;
    const n=cBoard().nodes.find(node=>node.id===el.dataset.cStatusNode);if(!n||!['buff','status','behavior'].includes(n.effect))return;
    event.stopImmediatePropagation();
    const value=key==='visible'?el.checked:el.value;
    cCommit(()=>{n.presentation={visible:false,name:'',description:'',icon:'',...n.presentation,[key]:value};});
  },true);
