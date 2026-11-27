// Pure preview counterpart of CanvasConditionalClocks; never rewrites authored connections.
const RFConditionalClocks=(()=>{
  function plan(board,trigger,graph){
    if(trigger.type!=='trigger'||!(trigger.events||[trigger.event]).includes('tick'))return null;
    const nodes=new Map(board.nodes.map(n=>[n.id,n])),ids=new Set([trigger.id]),pending=[trigger.id];
    while(pending.length){const id=pending.pop();for(const e of board.edges.filter(e=>e.to===id)){if(!ids.has(e.from)){ids.add(e.from);pending.push(e.from);}}}
    const prefix=board.nodes.filter(n=>ids.has(n.id)&&n.id!==trigger.id);
    if(prefix.some(n=>!['object','check','range'].includes(n.type))||!trigger.itemArea&&!prefix.some(n=>n.type==='range'||n.type==='check'&&n.conditions?.length))return null;
    const view={...board,nodes:board.nodes.filter(n=>ids.has(n.id)),edges:board.edges.filter(e=>ids.has(e.from)&&ids.has(e.to))};
    const topology=graph.topology(view);if(topology.cycle)return null;
    const timer=trigger.mounts?.timer;
    if(timer?.enabled&&!['interval','delay','window'].includes(timer.mode))return null;
    const period=timer?.enabled&&timer.mode==='interval'?timer.ticks*({tick:1,second:20,day:24000}[timer.unit]):trigger.ticks??20;
    if(!Number.isSafeInteger(period)||period<1)return null;
    return {period,signature:JSON.stringify([prefix.map(n=>[n.id,n.type,n.kind,n.conditions,n.mode,n.region]),view.edges,period,trigger.mounts?.range,trigger.players,trigger.itemArea]),open(read){
      const reached=new Set();for(const n of topology.order){
        if(n.type==='object'&&n.entry!==false&&!view.edges.some(e=>e.to===n.id))reached.add(n.id);
        if(!reached.has(n.id))continue;if(n.id===trigger.id)return !trigger.mounts?.range?.enabled||graph.inRegion(trigger.mounts.range.region,read)===true;
        const result=n.type==='check'?graph.check(n,read):n.type==='range'?graph.inRegion(n.region,read):true;if(result==null)continue;
        for(const e of view.edges.filter(e=>e.from===n.id))if(!['check','range'].includes(n.type)||e.port===(result?'yes':'no'))reached.add(e.to);
      }return false;
    }};
  }
  function observe(open,now,before){if(!before||now<before.time)return {started:open?now:null,time:now,last:null};return {started:open?(before.started??now):null,time:now,last:before.last};}
  function sample(open,now,period,before){const next=observe(open,now,before),fire=next.started!=null&&now-next.started>=period&&(next.last==null||now-next.last>=period);if(fire)next.last=now;return {fire,next};}
  return {plan,observe,sample};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFConditionalClocks;
