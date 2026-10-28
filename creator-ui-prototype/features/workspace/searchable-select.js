  // Keep the original select as the only source of legal values and change events.
  // The text field searches labels/IDs; arbitrary text never becomes an enum value.
  const cSearchControls=new WeakMap();let cSearchOpen=null,cSearchSerial=0;
  function cSearchClose(revert=true){const c=cSearchOpen;if(!c)return;c.list.hidden=true;c.input.setAttribute('aria-expanded','false');if(revert)c.input.value=c.select.selectedOptions[0]?.textContent||'';cSearchOpen=null;}
  function cSearchChoose(c,option){if(!option||option.disabled||option.parentElement?.disabled||c.select.disabled)return;const value=option.value;cSearchClose(false);c.input.value=option.textContent;c.input.setCustomValidity('');if(c.select.value!==value){c.select.value=value;c.select.dispatchEvent(new Event('change',{bubbles:true}));}}
  function cSearchList(c,query=''){
    if(c.select.disabled)return;if(cSearchOpen!==c)cSearchClose();cSearchOpen=c;
    const q=query.trim().toLocaleLowerCase();c.matches=[...c.select.options].filter(o=>!o.disabled&&!o.parentElement?.disabled&&(!q||(o.textContent+' '+o.value).toLocaleLowerCase().includes(q)));c.active=0;c.list.replaceChildren();
    for(const [index,o]of c.matches.entries()){const row=document.createElement('button');row.type='button';row.role='option';row.id=c.list.id+'-'+index;row.textContent=o.textContent;row.tabIndex=-1;row.setAttribute('aria-selected',String(index===0));row.addEventListener('pointerdown',e=>{e.preventDefault();e.stopPropagation();cSearchChoose(c,o);});c.list.append(row);}
    if(!c.matches.length){const empty=document.createElement('small');empty.textContent='没有匹配选项；可继续输入或清空搜索';c.list.append(empty);}
    c.list.hidden=false;c.input.setAttribute('aria-expanded','true');cSearchPosition(c);cSearchActive(c);
  }
  function cSearchPosition(c){const r=c.input.getBoundingClientRect();c.list.style.left=r.left+'px';c.list.style.width=Math.max(220,r.width)+'px';const below=innerHeight-r.bottom-12,above=r.top-12;const up=below<170&&above>below;c.list.style.top=up?'auto':r.bottom+3+'px';c.list.style.bottom=up?innerHeight-r.top+3+'px':'auto';c.list.style.maxHeight=Math.max(60,Math.min(290,up?above:below))+'px';}
  function cSearchActive(c){[...c.list.children].forEach((el,i)=>el.setAttribute('aria-selected',String(i===c.active)));if(c.matches.length){c.input.setAttribute('aria-activedescendant',c.list.id+'-'+c.active);c.list.children[c.active]?.scrollIntoView({block:'nearest'});}else c.input.removeAttribute('aria-activedescendant');}
  function cSearchEnhance(select){
    if(select.multiple||select.size>1||cSearchControls.has(select))return;
    const wrap=document.createElement('span');wrap.className='rf-search-select';const input=document.createElement('input');input.type='text';input.autocomplete='off';input.spellcheck=false;input.role='combobox';input.setAttribute('aria-autocomplete','list');input.setAttribute('aria-expanded','false');input.placeholder='输入名称搜索…';input.dataset.searchSelect=String(++cSearchSerial);
    const label=select.getAttribute('aria-label')||select.closest('label')?.firstChild?.textContent?.trim()||'选项';input.setAttribute('aria-label',label);input.value=select.selectedOptions[0]?.textContent||'';input.disabled=select.disabled;
    const list=document.createElement('div');list.id='rf-select-options-'+cSearchSerial;list.role='listbox';list.className='rf-search-options';list.hidden=true;input.setAttribute('aria-controls',list.id);const c={select,input,list,wrap,matches:[],active:0,composing:false};cSearchControls.set(select,c);
    // A stable source selector also lets draft-receipt rerenders restore an in-progress search.
    input.dataset.searchSource=select.id?'#'+CSS.escape(select.id):'select'+[...select.attributes].filter(a=>a.name.startsWith('data-')).map(a=>'['+a.name+'="'+CSS.escape(a.value)+'"]').join('');
    select.before(wrap);wrap.append(input,select);select.classList.add('rf-search-source');select.tabIndex=-1;select.setAttribute('aria-hidden','true');(select.closest('dialog')||root).append(list);
    input.addEventListener('focus',()=>{cSearchList(c);input.select();});input.addEventListener('click',()=>{if(cSearchOpen!==c)cSearchList(c);});
    input.addEventListener('compositionstart',()=>c.composing=true);input.addEventListener('compositionend',()=>{c.composing=false;cSearchList(c,input.value);});
    input.addEventListener('input',e=>{e.stopPropagation();if(!c.composing)cSearchList(c,input.value);});
    input.addEventListener('change',e=>e.stopPropagation());
    input.addEventListener('keydown',e=>{
      if(e.isComposing||c.composing)return;
      if(e.key==='Escape'){e.preventDefault();e.stopPropagation();cSearchClose();return;}
      if(e.key==='ArrowDown'||e.key==='ArrowUp'){e.preventDefault();e.stopPropagation();if(cSearchOpen!==c)cSearchList(c);else{c.active=Math.max(0,Math.min(c.matches.length-1,c.active+(e.key==='ArrowDown'?1:-1)));cSearchActive(c);}return;}
      if(e.key==='Enter'){e.preventDefault();e.stopPropagation();if(cSearchOpen!==c)cSearchList(c);else cSearchChoose(c,c.matches[c.active]);}
    });
    input.addEventListener('blur',()=>{if(cSearchOpen!==c)return;const exact=[...select.options].filter(o=>!o.disabled&&!o.parentElement?.disabled&&(o.textContent.trim()===input.value.trim()||o.value===input.value.trim()));if(exact.length===1)cSearchChoose(c,exact[0]);else cSearchClose();});
    select.addEventListener('change',()=>{input.value=select.selectedOptions[0]?.textContent||'';});
  }
  const cSearchObserver=new MutationObserver(records=>{
    if(cSearchOpen&&!cSearchOpen.select.isConnected)cSearchClose();
    for(const r of records){const changed=r.target.nodeType===1?r.target:r.target.parentElement;const source=changed?.closest('select');if(source){const c=cSearchControls.get(source);if(c){c.input.disabled=c.select.disabled;if(document.activeElement!==c.input)c.input.value=c.select.selectedOptions[0]?.textContent||'';}}if(r.type==='attributes'||r.type==='characterData')continue;
      for(const node of r.addedNodes)if(node.nodeType===1){if(node.matches('select'))cSearchEnhance(node);for(const select of node.querySelectorAll('select'))cSearchEnhance(select);}
      for(const node of r.removedNodes)if(node.nodeType===1){const selects=node.matches('select')?[node]:[...node.querySelectorAll('select')];for(const select of selects)if(!select.isConnected)cSearchControls.get(select)?.list.remove();}
    }
  });
  cSearchObserver.observe(root,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:['disabled','selected']});for(const select of root.querySelectorAll('select'))cSearchEnhance(select);
  document.addEventListener('scroll',()=>{if(cSearchOpen)cSearchPosition(cSearchOpen);},true);window.addEventListener('resize',()=>{if(cSearchOpen)cSearchPosition(cSearchOpen);});document.addEventListener('visibilitychange',()=>{if(document.hidden)cSearchClose();});
