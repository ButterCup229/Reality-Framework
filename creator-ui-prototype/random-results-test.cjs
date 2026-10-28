const assert=require('node:assert/strict'),random=require('./features/triggers/random-engine.cjs'),g=require('./features/workspace/canvas-engine.cjs');
const defs=[{id:'r:x',name:'X',domain:'world'},{id:'r:y',name:'Y',domain:'world'}];
const edge=(from,to,port='next')=>({id:from+'-'+port+'-'+to,from,to,port});
function board(mode='exclusive',a=25,b=50){const node=(id,type,extra)=>({id,type,name:id,x:0,y:0,...extra});return {id:'random-board',name:'Random',camera:{x:0,y:0,zoom:1},nodes:[node('o','object',{kind:'item',entry:true,props:{appearance:'minecraft:apple'},slots:[]}),node('t','trigger',{event:'use'}),node('r','random',{randomMode:mode,results:[{id:'a',name:'A',probability:a},{id:'b',name:'B',probability:b}]}),...['a','b'].map((id,i)=>node(id,'effect',{effect:'set',target:'world',ref:i?'r:y':'r:x',value:i+1,text:'',color:'#ffffff',enabled:true}))],edges:[edge('o','t'),edge('t','r'),edge('r','a','result:a'),edge('r','b','result:b')]};}
function run(b,samples,event='use'){let draws=0;const read=random.reader(()=>0,()=>{draws++;return samples[(draws-1)%samples.length];});const result=g.evaluate(b,read,event);assert.equal(result.error,undefined);return {ids:result.chosen.map(p=>p.node.id),draws,result};}
assert.ok(g.validate(board(),defs));
assert.deepEqual(run(board(),[.1]).ids,['a']);assert.deepEqual(run(board(),[.25]).ids,['b']);assert.deepEqual(run(board(),[.75]).ids,[]);
assert.equal(run(board(),[.1,.9]).draws,1,'exclusive branches share one draw');
assert.deepEqual(run(board('independent',100,100),[.999]).ids,['a','b']);assert.equal(run(board('independent'),[.1]).draws,2);
assert.deepEqual(run(board('exclusive',0,100),[0]).ids,['b']);assert.deepEqual(run(board('exclusive',.125,0),[.001]).ids,['a']);
assert.equal(run(board(),[.1],'eat').draws,0,'wrong event does not roll');
assert.equal(g.evaluate(board(),()=>0,'use').chosen.length,0,'inspection does not roll');
let invalid=board('exclusive',60,60);assert.throws(()=>g.validate(invalid,defs),/100/);assert.match(random.issue(invalid),/100/);
for(const bad of [NaN,Infinity,-1,101]){invalid=board();invalid.nodes[2].results[0].probability=bad;assert.throws(()=>g.validate(invalid,defs));}
invalid=board();invalid.edges=invalid.edges.filter(e=>e.from!=='t');invalid.edges.push(edge('o','r'));assert.match(random.issue(invalid),/真实触发/);
invalid=board();invalid.nodes[1].event='sustain';assert.match(random.issue(invalid),/真实触发/);
invalid=board();invalid.edges.push(edge('r','t','result:a'));assert.match(random.issue(invalid),/触发等待/);
const conflict=board();conflict.nodes[4].ref='r:x';assert.equal(g.conflicts(conflict).filter(i=>i.a==='a'&&i.b==='b').length,0,'exclusive branches cannot conflict');
conflict.nodes[2].randomMode='independent';assert.ok(g.conflicts(conflict).some(i=>i.a==='a'&&i.b==='b'&&i.kind==='error'));
const fanout=board();fanout.edges[3]=edge('r','b','result:a');assert.deepEqual(run(fanout,[.1]).ids,['a','b']);assert.equal(run(fanout,[.1]).draws,1);
const priority=board();priority.nodes.splice(2,0,{id:'c',type:'check',name:'priority',x:0,y:0,priority:42,mode:'all',conditions:[]});priority.edges[1]=edge('t','c');priority.edges.push(edge('c','r','yes'));assert.equal(run(priority,[.1]).result.chosen[0].priority,42);
const round=JSON.parse(JSON.stringify(board()));assert.deepEqual(run(round,[.4]).ids,['b']);let serial=0;const pasted=g.paste(round,g.copy(round,['r','a','b']),()=>`new${++serial}`,defs);assert.ok(pasted.edges.some(e=>e.port==='result:a'));assert.deepEqual(pasted.nodes.find(n=>n.type==='random').results,round.nodes[2].results);
const empty=board();empty.nodes[2].results=[];empty.edges=empty.edges.filter(e=>e.from!=='r');assert.ok(g.validate(empty,defs));assert.equal(run(empty,[.1]).draws,0);
const emptyTrigger=board();emptyTrigger.nodes[1].event='';assert.equal(run(emptyTrigger,[.1]).draws,0,'empty trigger stays inert and can save');assert.equal(g.triggerChainIssues(emptyTrigger).length,0);
const script=board('exclusive',100,0);script.kind='world';script.scope='world';script.nodes[0].kind='world';script.nodes[0].props={};script.nodes[1].event='tick';script.nodes[1].ticks=20;script.nodes[3]={id:'a',type:'script',name:'Code',x:0,y:0,language:'javascript',source:'world.add("r:x", 1);',published:'world.add("r:x", 1);',enabled:true,permissions:{world:{read:['r:x'],write:['r:x']}}};assert.equal(run(script,[0],'tick').result.scriptCalls.length,1,'world-only random guards do not invent a player requirement');
console.log('RANDOM_RESULTS_PASS');
