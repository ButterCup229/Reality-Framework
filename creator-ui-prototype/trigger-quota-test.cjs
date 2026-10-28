const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs'),Q=require('./features/triggers/trigger-quota-engine.cjs');
function harness(scope='player',minimum=0,capacity=1,initial=1){
 const board={id:'quota',name:'quota',scope:'event',event:'eat',timerElapsed:0,camera:{x:0,y:0,zoom:1},nodes:[
  {id:'root',type:'object',kind:'player',props:{},slots:[]},{id:'use',type:'trigger',event:'eat',mounts:{once:{enabled:true,scope,minimum,capacity,initial,reset:'keep'}}},
  {id:'gate',type:'check',mode:'all',priority:1,conditions:[{source:'actor',ref:'p:x',op:'>=',right:'number',value:1}]},
  {id:'out',type:'effect',effect:'add',target:'actor',ref:'p:x',value:1},
  {id:'restore',type:'trigger',event:'attack',mounts:{restore:{enabled:true,trigger:'use',amount:1,full:false}}}],
  edges:[['root','use','next'],['use','gate','next'],['gate','out','yes'],['root','restore','next']].map(([from,to,port],i)=>({id:'e'+i,from,to,port}))};
 for(const n of board.nodes)Object.assign(n,{name:n.id,x:0,y:0,text:'',enabled:true,color:'#ffffff'});
 const env={RFGraph:G,RFTriggerQuota:Q,RFTriggerMounts:require('./features/triggers/trigger-mount-engine.cjs'),RFTimeBudget:require('./features/triggers/time-budget-engine.cjs'),model:{actor:'a',observer:'a',view:'canvas'},cBoard:()=>board,cTargetPlayer:()=>env.model.actor,cCurrent:()=>board.nodes[1],document:{addEventListener(){}},clone:structuredClone};
 const read=()=>env.score;env.score=1;read.acceptTrigger=()=>true;env.cRead=read;
 vm.createContext(env);for(const f of ['features/triggers/canvas-trigger-mounts.js','features/triggers/canvas-trigger-quota.js'])vm.runInContext(fs.readFileSync(require('node:path').join(__dirname,f),'utf8'),env);
 function run(event,who='a'){board.event=event;board.timerElapsed++;board.simulationSerial=(board.simulationSerial||0)+1;env.model.actor=who;vm.runInContext('cTriggerTransitions=new Map()',env);env.result=G.evaluate(board,read,event);if(env.result.error)throw Error(env.result.error);assert.deepEqual(env.result.blocked,[]);vm.runInContext('cApplyQuotaEffects(result,[])',env);for(const [key,value] of vm.runInContext('cTriggerTransitions',env)){board.triggerRuntime??={};board.triggerRuntime[key]=value;}vm.runInContext('cTriggerTransitions=null',env);return env.result.chosen.filter(p=>!p.node._quotaInternal).length;}
 return {board,env,read,run};
}
let h=harness();h.env.score=0;assert.equal(h.run('eat'),0);h.env.score=1;assert.equal(h.run('eat'),1);assert.equal(h.run('eat'),0);assert.equal(h.run('eat','b'),1);h.run('attack','a');assert.equal(h.run('eat','a'),1);assert.equal(h.run('eat','b'),0);
h=harness('shared');assert.equal(h.run('eat','a'),1);assert.equal(h.run('eat','b'),0);h.run('attack','b');assert.equal(h.run('eat','a'),1);
h=harness('player',3,5,4);assert.equal(h.run('eat'),1);assert.equal(h.run('eat'),0);h.board.nodes.find(n=>n.id==='restore').mounts.restore.full=true;h.run('attack');assert.equal(h.run('eat'),1);assert.equal(h.run('eat'),1);assert.equal(h.run('eat'),0);
h=harness();h.board.nodes.push({...h.board.nodes.find(n=>n.id==='out'),id:'out2'});h.board.edges.push({id:'branch',from:'gate',to:'out2',port:'yes'});assert.equal(h.run('eat'),2);assert.equal(h.run('eat'),0);
const q=Q.defaults('once');assert.deepEqual([q.minimum,q.capacity,q.initial],[0,1,1]);Q.validate({once:q});assert.throws(()=>Q.validate({once:{...q,minimum:2}}));
const draft=JSON.stringify(h.board);Q.materialize(h.board);assert.equal(JSON.stringify(h.board),draft);
let serial=0;const pasted=G.paste(h.board,G.copy(h.board,['use','restore']),()=> 'new'+serial++,[{id:'p:x',domain:'player'}]);assert.equal(pasted.nodes.find(n=>n.name==='restore').mounts.restore.trigger,pasted.nodes.find(n=>n.name==='use').id);
console.log('TRIGGER_QUOTA_PASS bounds 0/1/1, lower-bound stop, restore/full, player/shared, branches debit once, draft unchanged, copy remaps target');
