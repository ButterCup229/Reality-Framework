  function cTimeFieldVisible(n,key){if(n.ability!=='tick')return true;const mode=n.params?.timerMode||'interval';if(['timerMode','repeat'].includes(key))return true;if(mode==='daily')return key==='dayTime';if(['windowStart','windowEnd'].includes(key))return mode==='window';if(key==='dayTime')return false;if(key==='interval')return mode!=='once';return true;}
  
  function cTimerDue(n){const p=n.params,b=cBoard(),elapsed=b.timerElapsed??0,clock=((b.worldDayTime??elapsed)%24000+24000)%24000,run=b.timerRuns?.[n.id],scale={tick:1,second:20,day:24000}[p.timeUnit||'tick'];if(!Number.isSafeInteger(elapsed)||elapsed<0||run?.last===elapsed||p.repeat>0&&(run?.count||0)>=p.repeat)return false;if(p.timerMode==='daily')return clock===p.dayTime&&run?.day!==Math.floor((b.worldDayTime??elapsed)/24000);if(p.timerMode==='once')return elapsed>=p.delay*scale&&!(run?.count>0);const interval=p.interval*scale,delay=p.delay*scale;if(!Number.isSafeInteger(interval)||interval<=0||elapsed<delay||elapsed===0&&delay===0||(elapsed-delay)%interval!==0)return false;if(p.timerMode==='window'){return p.windowStart<=p.windowEnd?clock>=p.windowStart&&clock<=p.windowEnd:clock>=p.windowStart||clock<=p.windowEnd;}return true;}
  function cWorldPreviewPlan(b,result){
    const changes=RFGraph.worldChanges(result.chosen||[]),plan={};
    if(Object.keys(changes).length&&(result.error||result.blocked?.length))throw Error('世界设置存在冲突，整次输出未执行');
    for(const [key,v] of Object.entries(changes)){
      if(key==='time'){const next=v.operation==='add'?(b.worldDayTime??b.worldPreview?.time??0)+v.number:v.number;if(!Number.isSafeInteger(next))throw Error('世界时间超出可精确模拟的整数范围');plan[key]=next;}
      else if(key==='weather')plan[key]={weather:v.text,duration:v.number};else plan[key]=v.flag;
    }return plan;
  }
  function cPrepareWorldBatch(b,evaluations){
    const accepted=new Map(),claimed=new Set();for(const evaluation of evaluations){const plan=cWorldPreviewPlan(b,evaluation.result);evaluation.worldChanges=plan;
      for(const [key,value] of Object.entries(plan)){const signature=JSON.stringify(value);if(accepted.has(key)&&accepted.get(key)!==signature)throw Error('不同玩家产生冲突的世界设置，整批未执行：'+key);accepted.set(key,signature);}}
    for(const evaluation of evaluations)for(const key of Object.keys(evaluation.worldChanges)){if(claimed.has(key))delete evaluation.worldChanges[key];else claimed.add(key);}
  }
  function cApplyWorldPreview(b,plan,lines){
    if(!Object.keys(plan).length)return;const w=b.worldPreview??={time:b.worldDayTime??0,weather:'clear',rules:{}};w.rules??={};
    for(const [key,value] of Object.entries(plan)){
      if(key==='time'){w.time=value;b.worldDayTime=value;lines.push('世界时间：'+value+' tick');}
      else if(key==='weather'){w.weather=value.weather;w.weatherDuration=value.duration;lines.push('世界天气：'+value.weather+'，持续 '+value.duration+' tick');}
      else{const rule=key.slice(5);w.rules[rule]=value;if(rule==='doDaylightCycle')w.cycle=value;lines.push('游戏规则 '+rule+'：'+(value?'开启':'关闭'));}
    }
  }
  document.addEventListener('change',event=>{const el=event.target;if(!['rf-c-timer-elapsed','rf-c-world-daytime'].includes(el.id))return;event.stopImmediatePropagation();const value=numberFrom(el,{integer:true});if(value===null||value<0){el.setCustomValidity('请填写非负整数 tick');return;}cCommit(()=>{for(const b of typeof cBudgetTimeline==='function'?cBudgetTimeline():[cBoard()])b[el.id==='rf-c-timer-elapsed'?'timerElapsed':'worldDayTime']=value;},true);},true);
  document.addEventListener('click',event=>{const act=event.target.closest('[data-c-time-action]')?.dataset.cTimeAction;if(!act)return;event.stopImmediatePropagation();cCommit(()=>{const current=cBoard(),elapsed=current.timerElapsed||0,day=current.worldDayTime||0;for(const b of typeof cBudgetTimeline==='function'?cBudgetTimeline():[current]){if(act==='reset'){b.timerElapsed=0;b.worldDayTime=0;delete b.simObjectStages;delete b.timerRuns;delete b.triggerRuntime;delete b.periodicSimulationTick;delete b.itemPeriodicSimulationTick;delete b.objectPeriodicSimulationTick;}else{b.timerElapsed=elapsed+20;b.worldDayTime=day+20;}}if(act!=='reset')current.event='tick';});},true);

  function cTimeInputError(n,key,value,el){if(n.ability!=='tick'&&!(n.ability==='world_weather'&&key==='weatherDuration'))return false;let error='';if(['interval','weatherDuration'].includes(key)&&(!Number.isSafeInteger(value)||value<1))error='时间间隔使用至少 1 的整数';if(['delay','repeat'].includes(key)&&(!Number.isSafeInteger(value)||value<0))error='请填写非负整数';if(['dayTime','windowStart','windowEnd'].includes(key)&&(!Number.isSafeInteger(value)||value<0||value>23999))error='每天的时间位置为 0–23999 tick';if(error){el.setCustomValidity(error);el.reportValidity();return true;}return false;}
