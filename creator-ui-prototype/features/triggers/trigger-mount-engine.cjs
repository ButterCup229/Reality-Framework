const RFTriggerMounts=(()=>{
  function validate(m){
    if(m===undefined)return;if(!m||typeof m!=='object'||Array.isArray(m)||Object.keys(m).some(k=>!['range','timer','window','budget','once','restore'].includes(k)))throw Error('无效触发挂载');
    (typeof RFTriggerQuota!=='undefined'?RFTriggerQuota:require('./trigger-quota-engine.cjs')).validate(m);
    if(m.budget!==undefined)(typeof RFTimeBudget!=='undefined'?RFTimeBudget:require('./time-budget-engine.cjs')).binding(m.budget);
    if(m.budget?.enabled&&(m.timer?.enabled&&m.timer.mode!=='delay'||m.range?.enabled&&m.range.mode!=='inside'))throw Error('计时储量不能同时挂另一周期或进入／离开范围事件；显式延迟还需校验支持的来源');
    if(m.range){if(!['inside','enter','leave','events'].includes(m.range.mode)||typeof m.range.enabled!=='boolean'||(typeof RFGraph!=='undefined'?RFGraph:require('../workspace/canvas-engine.cjs')).regionError(m.range.region))throw Error('无效范围挂载');}
    if(m.timer){const t=m.timer;if(typeof t.enabled!=='boolean'||!['interval','delay','window'].includes(t.mode)||!['tick','second','day'].includes(t.unit)||!Number.isSafeInteger(t.ticks)||t.ticks<1||!['cancel','continue'].includes(t.exit)||!Number.isSafeInteger(t.ticks*({tick:1,second:20,day:24000}[t.unit])))throw Error('无效定时挂载');if(t.mode==='window'){if(!['windowStart','windowEnd'].every(k=>Number.isSafeInteger(t[k])&&t[k]>=0&&t[k]<=23999))throw Error('时间窗需要 0–23999 的 Minecraft 日内 tick 坐标');}else if(t.windowStart!=null||t.windowEnd!=null)throw Error('非时间窗挂载不能附带窗口参数');}
    if(m.window!==undefined){const w=m.window;if(!w||typeof w!=='object'||Array.isArray(w)||Object.keys(w).some(key=>!['enabled','startTick','endTick'].includes(key))||typeof w.enabled!=='boolean'||!['startTick','endTick'].every(key=>Number.isSafeInteger(w[key])&&w[key]>=0&&w[key]<=23999))throw Error('每日时段需要启用状态及 0–23999 的整数起止 tick');}
    if(m.window?.enabled&&m.timer?.enabled&&m.timer.mode==='window')throw Error('独立每日时段与旧定时窗口不能同时启用；请停用其中一个或显式转换旧窗口');
    if(m.range?.enabled&&m.range.mode!=='inside'&&m.timer?.enabled&&m.timer.mode==='interval')throw Error('进入或离开是单次事件，请选择延迟；周期检查请使用范围内模式');
  }
  function validateEvent(event,m,{spatialCombination=false,periodicCombination=false,globalSinglePeriodic=false,objectSinglePeriodic=false,reactiveWindow=false}={}){
    validate(m);if(spatialCombination){if(!m?.range?.enabled||m.range.mode!=='events')throw Error('范围组合需要启用事件范围');if(m.timer?.enabled&&m.timer.mode==='interval')throw Error('组合周期请放在事件列表');return;}const mode={enter_range:'enter',leave_range:'leave'}[event];
    const singlePeriodic=(globalSinglePeriodic||objectSinglePeriodic)&&m?.window?.enabled&&(!m.timer?.enabled||m.timer.mode==='interval'||m.timer.mode==='delay');
    const reactive=reactiveWindow&&m?.window?.enabled&&(!m.timer?.enabled||event==='change'&&m.timer.mode==='delay');
    if(activeWindow(m)&&(['change','sustain'].includes(event)&&!reactive||event==='tick'&&!periodicCombination&&!singlePeriodic))throw Error('单周期时间窗需要直接对象触发或全局规则的独立每日时段；周期与等待分别设置；数值改变／持续检查只支持独立每日时段及范围内检查，不能另挂时钟；旧定时窗口请显式转换');
    if(mode){if(!m?.range?.enabled||m.range.mode!==mode)throw Error('进入 / 离开范围事件需要匹配且启用的范围挂载');}
    else if(m?.range?.enabled&&m.range.mode!=='inside')throw Error('旧配置需要确认：进入 / 离开范围是独立事件；吃完等动作上的范围只检查是否在里面。请重新选择触发事件。');
  }
  // Pure transition: rendering never advances history, starts timers, or consumes an event.
  function activeWindow(m){return m?.window?.enabled?m.window:m?.timer?.enabled&&m.timer.mode==='window'?{startTick:m.timer.windowStart,endTick:m.timer.windowEnd}:null;}
  function acceptsTime(m,worldDayTime){const w=activeWindow(m);if(!w)return true;if(!Number.isSafeInteger(worldDayTime))throw Error('时间窗需要实际世界时间，不能使用经过 tick 代替');const clock=((worldDayTime%24000)+24000)%24000;return w.startTick<=w.endTick?clock>=w.startTick&&clock<=w.endTick:clock>=w.startTick||clock<=w.endTick;}
  function step(m,{event,baseEvent,baseAccepted=true,inside=null,now,worldDayTime,spatialCombination=false,periodicCombination=false,globalSinglePeriodic=false,objectSinglePeriodic=false,objectActionInterval=false,reactiveWindow=false,intervalTicks=20,inheritedClock=false,conditionalClockDue=null},previous={}){
    if(m?.budget?.enabled)throw Error('计时储量需要独立储量结算，不能作为普通周期脉冲模拟');
    validateEvent(baseEvent,m,{spatialCombination,periodicCombination,globalSinglePeriodic,objectSinglePeriodic,reactiveWindow});const r=m?.range?.enabled?m.range:null,t=m?.timer?.enabled?m.timer:null;
    const singlePeriodic=baseEvent==='tick'&&(globalSinglePeriodic&&m?.window?.enabled||objectSinglePeriodic&&(m?.window?.enabled||t?.mode==='delay'));
    const maximum=globalSinglePeriodic?2147483647:Number.MAX_SAFE_INTEGER;
    if(singlePeriodic&&!inheritedClock&&(!t||t.mode==='delay'||globalSinglePeriodic)&&(!Number.isSafeInteger(intervalTicks)||intervalTicks<1||intervalTicks>maximum))throw Error('Tick 间隔必须是 1–'+maximum+' 的整数');
    if(!Number.isSafeInteger(now)||now<0)throw Error('模拟时间必须为非负整数 tick');
    let next={...previous};if(next.time!==undefined&&now<next.time)next={};
    const mode=r?.mode||'inside',wait=t?t.ticks*({tick:1,second:20,day:24000}[t.unit]):0;
    const changed=!!r&&next.time===now-1&&inside!==null&&typeof next.inside==='boolean'&&inside!==next.inside;
    const sampling=event==='tick'||event===baseEvent;
    let source=mode==='enter'?sampling&&baseAccepted&&changed&&inside===true:mode==='leave'?sampling&&baseAccepted&&changed&&inside===false:event===baseEvent&&baseAccepted;
    if(singlePeriodic&&!inheritedClock)source=source&&(conditionalClockDue??(now>0&&now%(t?.mode==='interval'?wait:intervalTicks)===0));
    if(r&&mode==='inside')source=source&&inside===true;
    if(r){if(inside===null){delete next.inside;}else next.inside=inside;}
    // A lost position cannot manufacture a leave event, nor complete a delayed spatial effect.
    if(r&&inside===null){next.time=now;return {fire:false,next};}
    // The daily clock gates new input only. Accepted waits keep their original due time,
    // including after the daily window closes; range cancel/continue still applies below.
    if(source&&next.due===undefined)source=acceptsTime(m,worldDayTime);
    let fire=false;
    if(!t)fire=source;
    else if(t.mode==='window')fire=source;
    else if(t.mode==='interval')fire=source&&(conditionalClockDue??(now>0&&now%wait===0));
    else {
      const allowedInside=mode==='events'?(next.acceptedInside??inside):mode!=='leave';
      if(next.due!==undefined&&r&&inside!==allowedInside&&t.exit==='cancel')delete next.due;
      if(source&&next.due===undefined&&previous.last!==now){next.due=now+wait;if(mode==='events')next.acceptedInside=inside;if(!Number.isSafeInteger(next.due))throw Error('延迟时间超出可表示范围');}
      if(next.due!==undefined&&now>=next.due){fire=!r||inside===allowedInside||t.exit==='continue';delete next.due;}
    }
    // Physical action identity is deduplicated by the caller, not by suppressing all
    // genuine actions/recipients in the same clock tick. Old global semantics stay intact.
    if(!objectActionInterval&&(singlePeriodic||!(activeWindow(m)&&(!t||t.mode==='window')))){if(fire&&(singlePeriodic?next.last:previous.last)===now)fire=false;if(fire)next.last=now;}next.time=now;
    return {fire,next};
  }
  return {validate,validateEvent,step,acceptsTime,activeWindow};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFTriggerMounts;
