/** Authored random outputs lower to private event guards, never database variables. */
const RFRandom=(()=>{
  const eventAbilities=new Set(['eat','drop','use_air','sneak_use','attack_air','sneak_attack_air','use','attack','interact','pickup','hurt','die','tick','equipment','potion','world_event']);
  function validate(n){
    if(!['exclusive','independent'].includes(n.randomMode)||!Array.isArray(n.results)||n.results.length>32)throw Error('随机卡需要选择抽取方式，最多 32 个结果');
    const ids=new Set();let total=0;
    for(const r of n.results){if(!r||typeof r.id!=='string'||!/^[A-Za-z0-9_-]{1,80}$/.test(r.id)||ids.has(r.id)||typeof r.name!=='string'||r.name.length>128||!Number.isFinite(r.probability)||r.probability<0||r.probability>100)throw Error('随机结果名称最多 128 字符，概率须为 0～100 的有限数字');ids.add(r.id);total+=r.probability;}
    if(n.randomMode==='exclusive'&&total>100+1e-9)throw Error('互斥抽取的概率总和不能超过 100%');
    return total;
  }
  function issue(b){
    const nodes=new Map((b.nodes||[]).map(n=>[n.id,n])),inputs=new Map(),outputs=new Map();
    for(const e of b.edges||[]){if(!inputs.has(e.to))inputs.set(e.to,[]);inputs.get(e.to).push(e.from);if(!outputs.has(e.from))outputs.set(e.from,[]);outputs.get(e.from).push(e.to);}
    const afterEvent=(id,path=new Set())=>{if(path.has(id))return false;const n=nodes.get(id);if(!n)return false;if(n.type==='trigger'){const events=n.events||[n.event];return events.length>0&&events.every(e=>e&&e!=='sustain');}if(n.type==='function')return eventAbilities.has(n.ability);if(!['check','range','random'].includes(n.type))return false;const parents=inputs.get(id)||[];return parents.length>0&&parents.every(p=>afterEvent(p,new Set([...path,id])));};
    for(const n of nodes.values())if(n.type==='random'){
      try{validate(n);}catch(error){return error.message;}
      const parents=inputs.get(n.id)||[];if(parents.length&&!parents.every(p=>afterEvent(p)))return '随机卡「'+n.name+'」须连接在真实触发之后，不能用于持续外观检查';
      const seen=new Set(),pending=[...(outputs.get(n.id)||[])];while(pending.length){const id=pending.pop();if(seen.has(id))continue;seen.add(id);const next=nodes.get(id);if(!next)continue;
        if(next.type==='trigger'||next.type==='object'||next.type==='function'&&!['world_time','world_weather','world_rules'].includes(next.ability))return '随机结果之后请接检查、效果或高级代码；新的触发等待应放在随机卡之前';
        pending.push(...(outputs.get(id)||[]));
      }
    }return null;
  }
  function materialize(b){
    if(!b.nodes.some(n=>n.type==='random'))return b;
    const nodes=[],edges=[],ids=new Set(b.nodes.map(n=>n.id)),ports=new Map();
    for(const n of b.nodes){if(n.type!=='random'){nodes.push(n);continue;}validate(n);
      nodes.push({...n,type:'check',conditions:[],mode:'all',priority:-2147483648,_randomInternal:true});let start=0;
      for(const r of n.results){const id=n.id+':random:'+r.id;if(ids.has(id))throw Error('随机结果内部身份冲突');ids.add(id);
        const key=n.id+(n.randomMode==='independent'?':'+r.id:''),min=n.randomMode==='exclusive'?start:0,max=Math.min(100,min+r.probability);start=max;
        const condition=(op,value)=>({source:'random',ref:key,op,right:'number',value});
        nodes.push({id,name:n.name+' / '+(r.name||'结果'),type:'check',x:n.x,y:n.y,priority:-2147483648,mode:'all',conditions:[condition('>=',min),condition('<',max)],_randomInternal:true});
        ports.set(n.id+'|result:'+r.id,id);edges.push({id:id+':input',from:n.id,to:id,port:'yes'});
      }
    }
    for(const e of b.edges){const n=b.nodes.find(n=>n.id===e.from);if(n?.type==='random'){const from=ports.get(e.from+'|'+e.port);if(!from)throw Error('随机结果出口已不存在');edges.push({...e,from,port:'yes'});}else edges.push(e);}
    return {...b,nodes,edges};
  }
  function reader(read,draw=Math.random){const cache=new Map(),copy=(...args)=>read(...args);Object.assign(copy,read,{randomSample:key=>{if(!cache.has(key)){const value=draw(key);if(!Number.isFinite(value)||value<0||value>=1)throw Error('随机源必须返回 [0, 1)');cache.set(key,value*100);}return cache.get(key);}});return copy;}
  return {validate,issue,materialize,reader};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFRandom;
