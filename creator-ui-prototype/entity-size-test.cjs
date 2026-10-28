const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const root={id:'root',type:'object',kind:'entity',name:'entity',entry:true,groupId:'root',x:0,y:0,props:{visualScale:.5},slots:[],sharedBody:{mode:'custom',width:1.25,height:2.5}};
const state={...structuredClone(root),id:'state',entry:false,props:{visualScale:3}};delete state.sharedBody;
const board={id:'board',name:'body',nodes:[root,state],edges:[],camera:{x:0,y:0,zoom:1}};
assert.equal(G.validate(board,[]),true);
const copy=G.copy(board,['state']);assert.deepEqual(copy.nodes[0].sharedBody,root.sharedBody);let seq=0;const pasted=G.paste(board,copy,()=>`copy${++seq}`,[]);assert.notEqual(pasted.nodes[0].groupId,'root');pasted.nodes[0].sharedBody.width=9;assert.equal(root.sharedBody.width,1.25);
for(const bad of [0,-1,Infinity,NaN]){const b=structuredClone(board);b.nodes[0].props.visualScale=bad;assert.throws(()=>G.validate(b,[]));b.nodes[0].props.visualScale=1;b.nodes[0].sharedBody.height=bad;assert.throws(()=>G.validate(b,[]));}
assert.equal(root.props.speed,undefined);assert.equal(state.props.visualScale,3);
console.log('PASS size: valid independent scales, invalid dimensions rejected, shared body copied with isolated state, copied identity/body independent');
