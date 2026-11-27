  // These are mounted capabilities, not alternative names for the editor's cards.
  Object.assign(cAbilities,{name:'名称与描述',book:'书籍',stack:'堆叠数量'});
  Object.assign(cAbilities,{sneak_use:'Shift＋右键',attack_air:'空中左键',sneak_attack_air:'Shift＋空中左键'});
  Object.assign(cEvents,{sneak_use:'Shift＋右键',attack_air:'空中左键',sneak_attack_air:'Shift＋空中左键'});
  cMountPresets.push({title:'组合操作',items:[['sneak_use','Shift＋右键','蹲下时右键使用，不重复普通右键效果',['item']],['attack_air','空中左键','未指向方块或实体时，点击左键触发',['item']],['sneak_attack_air','Shift＋空中左键','蹲下且未指向目标时点击左键触发',['item']]]});
  cPassiveAbilities.push('name','book','stack');
  cFunctionFields.stack=[['maxStackSize','每格最大数量',64]];
  cMountPresets.unshift({title:'物品存放',items:[['stack','堆叠数量','设置每格上限；有独立数据的物品仍需单件保存',['item']]]});
  cFunctionFields.name=[['displayName','游戏中显示的名称','新内容'],['description','游戏中显示的描述','']];
  cFunctionFields.book=[['editable','允许普通玩家编辑这件书籍',false]];
  cMountPresets.unshift({title:'文字与阅读',items:[
    ['name','名称与描述','只改变游戏中的名称和描述，不改变画板卡片标题',['item','entity']],
    ['book','书籍','右键阅读；在这里编辑正文，默认玩家只读',['item']]
  ]});
  const cBookPages=new Map();
  function cObjectContentEditor(n){
    if(n.ability==='stack')return '<p>默认每格 64 个，可输入正整数，不设额外上限（游戏数量用 32 位整数保存）。由入口对象决定，所有形态共用；独立数值、耐久、装备及可编辑书籍只支持 1。降低上限不删除已有物品，原有超量堆叠可手动拆分。</p>';
    if(n.ability==='name')return '<p>画板上的卡片名称只用于说明用途。这里的文字只显示在游戏中；没有名称卡时沿用内容默认名称。描述支持换行。</p>';
    if(n.ability!=='book')return '';
    const pages=n.pages||[''],page=Math.min(cBookPages.get(n.id)||0,pages.length-1);
    cBookPages.set(n.id,page);
    return `<section class="rf-c-book-editor"><h4>书籍正文</h4><div class="rf-actions"><button data-c-book-step="-1" ${page===0?'disabled':''}>上一页</button><span>第 ${page+1} / ${pages.length} 页</span><button data-c-book-step="1" ${page===pages.length-1?'disabled':''}>下一页</button></div><label>第 ${page+1} 页<textarea data-c-book-text="${page}" maxlength="1024" rows="12" spellcheck="false">${esc(pages[page])}</textarea></label><div class="rf-actions"><button data-c-book-add ${pages.length>=100?'disabled':''}>＋ 添加页</button><button data-c-book-remove ${pages.length===1?'disabled':''}>删除本页</button></div><p>每页最多 1024 字符，共 100 页；整本正文最多 30000 UTF-8 字节（中文约 1 万字）。草稿自动保存，发布后游戏才更新。开启玩家编辑时，修改只保存在这件原物品里，不回写模板；只读书籍始终使用创作者发布的正文。书籍占用右键，不能在同一阶段同时挂食用、药剂、装备或另一种右键能力。</p></section>`;
  }
  function cObjectContentClick(button){
    if(!button?.matches('[data-c-book-step],[data-c-book-add],[data-c-book-remove]'))return false;
    const n=cCurrent();if(n?.ability!=='book')return true;
    const pages=n.pages||[''],page=cBookPages.get(n.id)||0;
    if(button.hasAttribute('data-c-book-step')){cBookPages.set(n.id,Math.max(0,Math.min(pages.length-1,page+Number(button.dataset.cBookStep))));cInspector();return true;}
    cCommit(()=>{n.pages??=[''];if(button.hasAttribute('data-c-book-add')&&n.pages.length<100){n.pages.splice(page+1,0,'');cBookPages.set(n.id,page+1);}else if(button.hasAttribute('data-c-book-remove')&&n.pages.length>1){n.pages.splice(page,1);cBookPages.set(n.id,Math.max(0,page-1));}});return true;
  }
  function cObjectContentChange(el){
    if(!el.hasAttribute('data-c-book-text'))return false;
    const n=cCurrent(),index=Number(el.dataset.cBookText);
    if(n?.ability!=='book'||!Number.isInteger(index)||index<0||index>=(n.pages||['']).length)return true;
    const pages=[...(n.pages||[''])];pages[index]=el.value;
    const bytes=pages.reduce((sum,page)=>sum+new TextEncoder().encode(page).length,0);
    if(el.value.length>1024||bytes>30000){el.setCustomValidity('每页最多 1024 字符，整本正文最多 30000 UTF-8 字节（中文约 1 万字）');el.reportValidity();return true;}
    el.setCustomValidity('');cCommit(()=>{n.pages=pages;},true);
    return true;
  }
