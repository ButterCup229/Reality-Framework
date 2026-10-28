  function cEffectRecipientFields(n,html){
    if(!RFEffectRecipients.supported(n))return html;
    const p=n.recipients||{mode:'event',players:[],excluded:[]},selected=p.mode==='event'?n.target:p.mode;
    const targets=[...cEffectTargets(n),['named','指定玩家'],['all','全部在线玩家（包含自己）']];
    const player=['actor','target','named','all'].includes(selected);
    const excluded=`<label>黑名单 · 排除玩家<textarea data-c-recipients="excluded" rows="2" placeholder="留空不排除；每行一名玩家或 UUID">${esc((p.excluded||[]).join('\n'))}</textarea></label>`,media=RFEffectGroups.family(n)==='media';
    const replacement=`<label>作用对象<select data-c-recipient-target>${opts(targets,selected)}</select></label>${selected==='named'?`<label>接收玩家<textarea data-c-recipients="players" rows="2" placeholder="游戏用户名或 UUID；每行一名，也可用逗号分隔">${esc((p.players||[]).join('\n'))}</textarea></label>`:''}${player?(media?cMediaPanel(n,'recipients','排除玩家',excluded,(p.excluded||[]).length?'已排除 '+p.excluded.length+' 人':'未设置'):excluded+'<p>黑名单优先排除。执行到本效果时选择在线玩家，离线玩家跳过。模拟使用玩家 A／B 的 ID。</p>'):''}`;
    html=html.replace(/<label>[^<]*<select data-c-field="target">[\s\S]*?<\/select><\/label>|<div class="rf-c-effect-target" data-c-target-label>[\s\S]*?<\/div>/,()=>replacement);
    if(selected==='named'||selected==='all')html=html.replace(/<p class="rf-c-target-help"[^>]*>[\s\S]*?<\/p>/,'');
    return html;
  }
  document.addEventListener('change',event=>{
    const el=event.target;if(!root.contains(el))return;
    if(el.hasAttribute('data-c-recipient-target')){
      event.stopImmediatePropagation();const n=cCurrent(),value=el.value;
      cCommit(()=>{const old=n.recipients||{players:[],excluded:[]};n.target=['named','all'].includes(value)?'actor':value;
        if(['actor','target','named','all'].includes(value)){const mode=['named','all'].includes(value)?value:'event';n.recipients={mode,players:mode==='named'?old.players||[]:[],excluded:old.excluded||[]};if(mode==='event'&&!n.recipients.excluded.length)delete n.recipients;}else delete n.recipients;
        if(n.ref&&!cRefs(n.target).some(x=>x.id===n.ref))n.ref=cRefs(n.target)[0]?.id||'';
      });return;
    }
    if(el.hasAttribute('data-c-recipients')){
      event.stopImmediatePropagation();const n=cCurrent(),key=el.dataset.cRecipients;
      const values=el.value.split(/[\s,，;；]+/).filter(Boolean);
      try{RFEffectRecipients.normalize({...(n.recipients||{mode:'event',players:[],excluded:[]}),[key]:values},false);}catch(error){announce(error.message);return;}
      cCommit(()=>{n.recipients??={mode:'event',players:[],excluded:[]};n.recipients[key]=values;if(n.recipients.mode==='event'&&!n.recipients.excluded.length)delete n.recipients;},true);
    }
  },true);
