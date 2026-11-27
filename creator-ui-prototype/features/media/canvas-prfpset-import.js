  // A local conversion workbench: reads a file, then commits once after all slots
  // have a deliberate outcome. It never publishes content or contacts Adobe.
  function cPrImportOpen(context,source){
    const report=RFPrfpset.inspect(source),{n,side,container}=context;
    const dialog=document.createElement('dialog');dialog.style.cssText='width:min(900px,90vw);max-height:85vh;overflow:auto;padding:20px';
    let selected=0;const edits=new Map();
    const finish=()=>{dialog.close();dialog.remove();};
    const live=()=>model.view==='canvas'&&cCurrent()===n&&root.contains(container);
    const selections=()=>{const id=report.presets[selected].id;if(!edits.has(id))edits.set(id,{});return edits.get(id);};
    const download=(value,name)=>{const url=URL.createObjectURL(new Blob([JSON.stringify(value,null,2)],{type:'application/json'})),a=document.createElement('a');a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
    function renderPr(){
      const preset=report.presets[selected];
      dialog.innerHTML='<h3>PR 音效预设转换</h3><p>选择一套声道版本，再处理下面的缺项。这里只编辑和导出 JSON，尚未应用到游戏。</p>'+
        '<label>预设／原声道<select data-pr-preset>'+opts(report.presets.map((p,i)=>[String(i),p.name+' · '+({'0':'单声道','1':'立体声','2':'5.1','video':'视觉效果'}[p.channel]??p.channel)]),String(selected))+'</select></label>'+
        '<p>转换后使用我们的单声道音效算法。未知归一化数值需要填写实际参数；手动替代不会保证还原 PR 听感。</p>'+
        preset.sourceEffects.map(slot=>{
          const chosen=selections()[slot.id],manual=chosen!==undefined&&chosen!==null,required=slot.required.length>0;
          const mode=chosen===null?'skip':manual?'manual':required?'required':'original';
          const type=manual?chosen.type:slot.targetType,parameters=manual?chosen.parameters:{};
          const fields=(manual||required)&&type?Object.entries(RFAudioEffects.specs[type].params).map(([key,[label,min,max,fallback]])=>
            `<label>${esc(label)}<input type="number" step="${['stages','bits','holdSamples'].includes(key)?'1':'any'}" min="${min}" max="${max}" data-pr-param="${key}" value="${parameters[key]??(slot.required.some(r=>r.key===key)?'':fallback)}"></label>`).join(''):'';
          return `<fieldset data-pr-slot="${esc(slot.id)}"><legend>${esc(slot.name)}</legend><p>${esc([...slot.issues,...slot.required.map(r=>r.reason)].join('；')||(slot.bypass?'原预设已旁路':'可转换；使用我们的对应算法'))}</p>`+
            `<label>处理方式<select data-pr-mode>${opts([['original','使用可转换的原参数'],...(required?[['required','补齐实际参数']]:[]),['manual','手动替代为其他音效'],['skip','明确跳过这个效果']],mode)}</select></label>`+
            ((manual||required)?`<label>音效<select data-pr-type ${required&&!manual?'disabled':''}>${opts(Object.entries(RFAudioEffects.specs).map(([k,s])=>[k,s.label]),type)}</select></label><div class="rf-media-grid">${fields}</div>`:'')+
            `<details><summary>查看原参数</summary><pre style="white-space:pre-wrap">${esc(JSON.stringify({matchName:slot.matchName,parameters:slot.parameters},null,2))}</pre></details></fieldset>`;
        }).join('')+'<p data-pr-status role="status"></p><div class="rf-media-grid"><button type="button" data-pr-apply>使用转换结果</button><button type="button" data-pr-export>导出音效 JSON</button><button type="button" data-pr-report>导出原参数与转换报告</button><button type="button" data-pr-close>取消</button></div>';
    }
    function readResult(){
      const preset=report.presets[selected],resolutions={};
      for(const fieldset of dialog.querySelectorAll('[data-pr-slot]')){
        const id=fieldset.dataset.prSlot,mode=fieldset.querySelector('[data-pr-mode]').value;
        if(mode==='skip'){resolutions[id]=null;continue;}
        if(!['manual','required'].includes(mode))continue;
        const type=fieldset.querySelector('[data-pr-type]').value,parameters={};
        for(const input of fieldset.querySelectorAll('[data-pr-param]')){
          if(input.value.trim()===''||!input.checkValidity())throw Error('请补齐有效的实际参数');
          parameters[input.dataset.prParam]=Number(input.value);
        }
        resolutions[id]=RFAudioEffects.effect({type,parameters});
      }
      const result=RFPrfpset.convert(preset,resolutions);
      if(!result.preset)throw Error(result.unresolved.join('；'));
      return {...result,resolutions};
    }
    dialog.addEventListener('change',event=>{
      const el=event.target;
      if(el.hasAttribute('data-pr-preset')){selected=Number(el.value);renderPr();return;}
      const group=el.closest('[data-pr-slot]');if(!group)return;const id=group.dataset.prSlot;
      if(el.hasAttribute('data-pr-mode')){
        if(el.value==='skip')selections()[id]=null;
        else if(el.value==='manual')selections()[id]=RFAudioEffects.effect({type:'lowpass2',parameters:{}});
        else delete selections()[id];renderPr();
      }else if(el.hasAttribute('data-pr-type')){selections()[id]=RFAudioEffects.effect({type:el.value,parameters:{}});renderPr();}
      else if(el.hasAttribute('data-pr-param')){
        // Preserve typed values when a different slot's selector causes a repaint.
        const type=group.querySelector('[data-pr-type]').value,parameters={};
        for(const input of group.querySelectorAll('[data-pr-param]'))parameters[input.dataset.prParam]=input.value.trim()===''?'':Number(input.value);
        selections()[id]={type,parameters};
      }
    });
    dialog.addEventListener('click',event=>{
      const el=event.target.closest('button');if(!el)return;
      if(el.hasAttribute('data-pr-close')){finish();return;}
      try{
        if(el.hasAttribute('data-pr-report')){download({...report,manualEdits:Object.fromEntries(edits)},'prfpset-report.json');return;}
        const result=readResult();
        if(el.hasAttribute('data-pr-export')){download(result.preset,'converted-audio.json');return;}
        if(el.hasAttribute('data-pr-apply')){
          if(!live())throw Error('原卡片已切换或发生变化，请重新导入');
          const next=RFAudioEffects.apply(n,side,result.preset);
          if(n.effect==='voice')RFVoice.validate(next);else RFAudioEffects.validateNode(next);
          cCommit(()=>Object.assign(n,next));finish();
        }
      }catch(error){dialog.querySelector('[data-pr-status]').textContent=error.message;}
    });
    dialog.addEventListener('close',()=>dialog.remove(),{once:true});renderPr();document.body.append(dialog);dialog.showModal();
  }
