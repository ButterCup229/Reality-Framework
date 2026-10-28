const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const root={id:'root',name:'Player',type:'object',kind:'player',x:0,y:0,props:{},slots:[]};
const event={id:'event',type:'trigger',event:'change',name:'check',x:0,y:0};
const skin=id=>({id,name:id,type:'effect',effect:'appearance',target:'target',text:'',value:1,color:'#ffffff',enabled:true,x:0,y:0,skinSource:'ysm',ysmModel:'wine_fox/01_taisho_maid'});
const a=skin('a'),b=skin('b'),board={id:'ysm',name:'YSM',camera:{x:0,y:0,zoom:1},nodes:[root,event,a,b],edges:[{id:'re',from:'root',to:'event',port:'next'},{id:'ea',from:'event',to:'a',port:'next'},{id:'eb',from:'event',to:'b',port:'next'}]};
assert.equal(G.validate(board,[]),true);assert.equal(G.playerDisplayError(board),null);
assert.equal(G.evaluate(board,()=>0,'change').chosen.length,1);
b.ysmTexture='default';assert.equal(G.evaluate(board,()=>0,'change').chosen.length,1);
b.ysmModel='other';assert.equal(G.evaluate(board,()=>0,'change').blocked.length,1);
b.ysmModel=a.ysmModel;b.ysmTexture='red';assert.equal(G.evaluate(board,()=>0,'change').blocked.length,1);
b.ysmTexture='default';a.ysmModel='';assert.throws(()=>G.validate(board,[]),/YSM/);a.ysmModel=b.ysmModel;
a.textureAsset='mixed';assert.throws(()=>G.validate(board,[]),/YSM/);delete a.textureAsset;
a.target='world';assert.throws(()=>G.validate(board,[]),/只能作用于玩家/);a.target='target';
event.event='eat';assert.equal(G.playerDisplayError(board),null,'event branch keeps event semantics');
for(const trigger of ['change','eat']){
  event.event=trigger;
  for(const range of ['view','distance']){a.range=range;assert.ok(G.playerDisplayError(board),'skin qualification belongs to upstream checks/ranges');}
  a.range='loaded';a.requireSight=true;assert.ok(G.playerDisplayError(board),'skin must not silently ignore a sight gate');
  a.requireSight=false;assert.equal(G.playerDisplayError(board),null);
}
const copy=structuredClone(board);let i=0;const pasted=G.paste(copy,G.copy(board,['a']),()=>`copied${++i}`,[]);pasted.nodes[0].ysmModel='changed';assert.notEqual(a.ysmModel,'changed');
root.props={skinSource:'ysm',ysmModel:'fox'};assert.equal(G.playerDisplayError(board),null);
root.props.ysmModel='a\n';assert.ok(G.playerDisplayError(board));
console.log('PASS YSM: root/event compilation, conflicts, exclusive source, copy isolation, exact identifiers');
