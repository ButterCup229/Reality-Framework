const RFTimeBudget=(()=>{
  const MAX=Number.MAX_SAFE_INTEGER;
  function decimal(value){if(!Number.isFinite(value))throw Error('储量必须为有限数值');const [m,e='0']=String(value).toLowerCase().split('e'),parts=m.split('.');let scale=(parts[1]?.length||0)-Number(e),n=BigInt(parts.join(''));if(scale<0){n*=10n**BigInt(-scale);scale=0;}return {n,scale};}
  function pair(a,b){a=decimal(a);b=decimal(b);const s=Math.max(a.scale,b.scale);return [a.n*10n**BigInt(s-a.scale),b.n*10n**BigInt(s-b.scale),s];}
  function number(n,s){const value=Number(n+'e-'+s);if(!Number.isFinite(value))throw Error('储量计算溢出');return value;}
  function add(a,b){const [x,y,s]=pair(a,b);return number(x+y,s);}
  function multiply(a,b){const d=decimal(a);return number(d.n*BigInt(b),d.scale);}
  function pulses(c,balance){const [x,y]=pair(add(Math.max(c.threshold,c.cost),-balance),c.increment);return x<=0n?0n:(x+y-1n)/y;}
  function clock(n){if(!Number.isSafeInteger(n)||n<0)throw Error('计时需要可精确表示的游戏 tick');}
  function period(c){return c.interval*({tick:1,second:20,day:24000}[c.unit]);}
  function validate(c){if(!c||Object.keys(c).some(k=>!['mode','scope','unit','interval','increment','threshold','capacity','cost','initial'].includes(k))||!['pause_ready','fixed'].includes(c.mode)||!['player','shared'].includes(c.scope)||!['tick','second','day'].includes(c.unit)||!Number.isSafeInteger(c.interval)||c.interval<1||!Number.isSafeInteger(period(c)))throw Error('计时模式、归属或间隔无效');if(!['increment','threshold','capacity','cost','initial'].every(k=>Number.isFinite(c[k]))||c.increment<=0||c.threshold<=0||c.capacity<c.threshold||c.cost<0||c.cost>c.capacity||c.initial<0||c.initial>c.capacity)throw Error('增加量和门槛须为正数；上限须容纳门槛、消耗和初始储量');}
  function binding(b){if(!b||Object.keys(b).some(k=>!['enabled','id','name','value','display'].includes(k))||typeof b.enabled!=='boolean'||b.display!==undefined&&typeof b.display!=='boolean'||!/^([a-z0-9_.-]+:)?[a-z0-9_./-]+$/.test(b.id)||b.display===true&&b.id.length>160||typeof b.name!=='string'||!b.name.trim()||b.name.length>80)throw Error('请填写计时储量名称；玩家显示授权必须是开关');validate(b.value);}
  function presentation(b,s){binding(b);if(!b.enabled||b.display!==true)return null;const value=advance(b.value,s,s.time);return {name:b.name,shared:b.value.scope==='shared',balance:value.balance,capacity:b.value.capacity,ready:ready(b.value,value)};}
  function ready(c,s){return s.balance>=Math.max(c.threshold,c.cost);}
  function paused(c,s){return c.mode==='pause_ready'&&ready(c,s);}
  function future(now,delta){return delta>MAX-now?null:now+delta;}
  function start(c,now=0){validate(c);clock(now);const s={balance:c.initial,time:now,nextTick:null};if(!paused(c,s))s.nextTick=future(now,period(c));return s;}
  function advance(c,previous,now){validate(c);clock(now);const s={...previous};if(!Number.isFinite(s.balance)||s.balance<0||s.balance>c.capacity||!Number.isSafeInteger(s.time)||s.time<0||now<s.time||s.nextTick!==null&&(!Number.isSafeInteger(s.nextTick)||s.nextTick<=s.time)||paused(c,s)&&s.nextTick!==null)throw Error('计时储量状态无效或时间倒退');if(s.nextTick!==null&&now>=s.nextTick){let count=BigInt(Math.floor((now-s.nextTick)/period(c))+1);if(c.mode==='pause_ready'){const need=pulses(c,s.balance);if(need<count)count=need;}const [v,inc,scale]=pair(s.balance,c.increment);const full=decimal(c.capacity),cap=full.n*10n**BigInt(Math.max(scale,full.scale)-full.scale),amount=(v+inc*count)*10n**BigInt(Math.max(scale,full.scale)-scale);s.balance=number(amount>cap?cap:amount,Math.max(scale,full.scale));s.nextTick=paused(c,s)?null:future(s.nextTick,Number(count)*period(c));}s.time=now;return s;}
  function debit(c,previous,now){const s=advance(c,previous,now);if(!ready(c,s))return {accepted:false,next:s};s.balance=add(s.balance,-c.cost);if(c.mode==='pause_ready')s.nextTick=paused(c,s)?null:future(now,period(c));return {accepted:true,next:s};}
  function change(c,previous,operation,value,now){if(!['add','set'].includes(operation)||!Number.isFinite(value))throw Error('计时储量只支持增减或设置');const s=advance(c,previous,now),was=paused(c,s);s.balance=Math.max(0,Math.min(c.capacity,operation==='add'?add(s.balance,value):value));if(c.mode==='pause_ready'){if(paused(c,s))s.nextTick=null;else if(was)s.nextTick=future(now,period(c));}return s;}
  return {validate,binding,presentation,start,advance,debit,change,ready,period};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFTimeBudget;
