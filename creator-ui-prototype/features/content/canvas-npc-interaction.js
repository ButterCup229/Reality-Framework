Object.assign(cAbilities,{npc_dialog:'NPC 对话',npc_trade:'NPC 交易'});
cFunctionFields.npc_dialog=[['greeting','开场对白','']];
cFunctionFields.npc_trade=[];
cPassiveAbilities.push('npc_dialog','npc_trade');
cMountPresets.find(g=>g.title==='使用方式').items.push(
  ['npc_dialog','NPC 对话','玩家右键后可选择对话分支',['entity']],
  ['npc_trade','NPC 交易','按玩家或世界条件显示交易',['entity']]);

function cNpcRows(n){return n.ability==='npc_dialog'?'npcChoices':'npcOffers';}
function cNpcInteraction(n){
  if(!['npc_dialog','npc_trade'].includes(n.ability))return '';
  const dialog=n.ability==='npc_dialog',rows=n[cNpcRows(n)]||[];
  const vars=model.variables.filter(v=>['world','player'].includes(v.domain)).map(v=>[v.id,variableLabel(v.id)]);
  const field=(i,key,label,value,num=false)=>`<label>${label}<input data-npc-row="${i}" data-npc-key="${key}" type="${num?'number':'text'}" ${num?'step="1" min="1"':''} value="${esc(String(value??''))}"></label>`;
  return '<section class="rf-npc-interaction">'+rows.map((row,i)=>{
    const content=dialog?field(i,'label','选项文字',row.label)+field(i,'reply','NPC 回答',row.reply):
      field(i,'cost','玩家交付的物品 ID',row.cost)+field(i,'costCount','交付数量',row.costCount,true)+
      field(i,'result','玩家得到的物品 ID',row.result)+field(i,'resultCount','得到数量',row.resultCount,true);
    const gate=row.gate||{};
    return `<fieldset><legend>${dialog?'选项':'交易'} ${i+1}</legend>${content}<label>显示条件<select data-npc-row="${i}" data-npc-key="ref">${opts([['','所有玩家'],...vars],gate.ref||'')}</select></label>${gate.ref?`<label>判断方式<select data-npc-row="${i}" data-npc-key="op">${opts([['has','已拥有'],['missing','未拥有'],['at_least','数值至少为']],gate.op)}</select></label>${gate.op==='at_least'?`<label>最低数值<input type="number" step="any" data-npc-row="${i}" data-npc-key="value" value="${esc(String(gate.value??0))}"></label>`:''}`:''}<button type="button" data-npc-remove="${i}">移除此${dialog?'选项':'交易'}</button></fieldset>`;
  }).join('')+`<button type="button" data-npc-add>添加${dialog?'对话选项':'交易'}</button></section>`;
}
document.addEventListener('click',event=>{
  const button=event.target.closest('[data-npc-add],[data-npc-remove]');
  if(!button||!root.contains(button))return;
  const n=cCurrent();if(!n||!['npc_dialog','npc_trade'].includes(n.ability))return;
  event.stopImmediatePropagation();const key=cNpcRows(n);
  cCommit(()=>{n[key]??=[];
    if(button.hasAttribute('data-npc-remove'))n[key].splice(Number(button.dataset.npcRemove),1);
    else if(n[key].length<32)n[key].push(n.ability==='npc_dialog'?{label:'询问',reply:'你好。'}:{cost:'minecraft:emerald',costCount:1,result:'minecraft:bread',resultCount:1});
  });
},true);
document.addEventListener('change',event=>{
  const el=event.target;if(!root.contains(el)||!el.hasAttribute('data-npc-key'))return;
  const n=cCurrent(),key=el.dataset.npcKey,row=n?.[cNpcRows(n||{})]?.[Number(el.dataset.npcRow)];if(!row)return;
  event.stopImmediatePropagation();
  if(el.type==='number'&&(!el.value.trim()||!el.checkValidity()||!Number.isFinite(Number(el.value)))){el.reportValidity();return;}
  cCommit(()=>{
    if(key==='ref'){if(el.value)row.gate={ref:el.value,op:row.gate?.op||'has',value:row.gate?.value||0};else delete row.gate;}
    else if(key==='op'||key==='value'){if(row.gate)row.gate[key]=key==='value'?Number(el.value):el.value;}
    else row[key]=el.type==='number'?Number(el.value):el.value;
  });
},true);
