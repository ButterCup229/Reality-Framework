// One accessible menu implementation for the library and canvas. Labels are text, not HTML.
(function(root,factory){const api=factory();if(typeof module==='object'&&module.exports)module.exports=api;else root.RFContextMenu=api;})(globalThis,()=>{
  function create(root){
    const doc=root.ownerDocument,view=doc.defaultView;let menu=null,anchor=null,point=null,viewport=null;
    function close(restoreFocus=false){menu?.remove();menu=null;if(restoreFocus&&anchor?.isConnected)anchor.focus({preventScroll:true});anchor=null;}
    function position(){
      if(!menu)return;
      const box=viewport||{left:0,top:0,right:view.innerWidth,bottom:view.innerHeight};
      menu.style.maxWidth=Math.max(40,box.right-box.left-16)+'px';
      menu.style.maxHeight=Math.max(40,box.bottom-box.top-16)+'px';
      menu.style.left=Math.max(box.left+8,Math.min(point.x,box.right-menu.offsetWidth-8))+'px';
      menu.style.top=Math.max(box.top+8,Math.min(point.y,box.bottom-menu.offsetHeight-8))+'px';
    }
    function show({items,x,y,origin,label='操作菜单'}){
      close();anchor=origin||doc.activeElement;const rect=anchor?.getBoundingClientRect();point={x:Number.isFinite(x)?x:rect?.left||8,y:Number.isFinite(y)?y:rect?.bottom||8};menu=doc.createElement('div');menu.id='rf-c-context-menu';menu.setAttribute('role','menu');menu.setAttribute('aria-label',label);
      for(const item of items){
        if(item.separator){const line=doc.createElement('hr');line.setAttribute('role','separator');menu.append(line);continue;}
        const button=doc.createElement('button');button.type='button';button.setAttribute('role','menuitem');button.dataset.cMenu=item.id;button.textContent=item.label;button.disabled=!!item.disabled;button.tabIndex=-1;if(item.danger)button.classList.add('rf-danger');
        button.addEventListener('click',event=>{event.stopImmediatePropagation();if(button.disabled)return;close();item.run?.();});menu.append(button);
      }
      menu.addEventListener('keydown',event=>{
        const buttons=[...menu.querySelectorAll('button:not(:disabled)')],index=buttons.indexOf(doc.activeElement);
        if(['ArrowDown','ArrowUp','Home','End','Escape','Tab'].includes(event.key)){
          event.stopImmediatePropagation();if(event.key==='Tab'){close(true);return;}event.preventDefault();
          if(event.key==='Escape'){close(true);return;}
          const next=event.key==='Home'?0:event.key==='End'?buttons.length-1:(index+(event.key==='ArrowUp'?-1:1)+buttons.length)%buttons.length;buttons[next]?.focus();
        }else if(['Delete','Backspace'].includes(event.key)||event.ctrlKey||event.metaKey)event.stopPropagation();
      });
      root.append(menu);position();
      menu.querySelector('button:not(:disabled)')?.focus({preventScroll:true});
    }
    doc.addEventListener('pointerdown',event=>{if(menu&&!menu.contains(event.target))close();},true);
    // Inspector reflow can scroll the page after a card is selected. Dismiss on
    // user scrolling, not layout-generated scroll events. Scrollbar clicks are
    // already covered by the outside-pointer handler.
    const userScroll=event=>{if(menu&&!menu.contains(event.target))close();};
    doc.addEventListener('wheel',userScroll,{capture:true,passive:true});
    doc.addEventListener('touchmove',userScroll,{capture:true,passive:true});
    // The host expands the opaque iframe to fit its content. Reposition instead
    // of closing, and use the visible outer viewport rather than the full frame.
    view.addEventListener('resize',position);
    view.addEventListener('message',event=>{
      if(event.source!==view.parent||event.data?.type!=='reality-editor-viewport')return;
      const box=event.data.bounds;
      if(!box||!['left','top','right','bottom'].every(k=>Number.isFinite(box[k])&&box[k]>=0&&box[k]<=100000)||box.right<=box.left||box.bottom<=box.top)return;
      viewport=box;position();
    });
    if(view.parent!==view)view.parent.postMessage({type:'reality-editor-viewport-request'},'*');
    return {show,close,isOpen:()=>!!menu};
  }
  return {create};
});
