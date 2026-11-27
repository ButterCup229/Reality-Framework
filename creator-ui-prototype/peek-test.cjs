const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const defs=[{id:'player.sanity',domain:'player'},{id:'world.age',domain:'world'}];
const owner={id:'o',type:'object',kind:'item',name:'镜片',entry:true,x:0,y:0,props:{},slots:[]};
const child={id:'p',type:'function',ability:'peek',parentId:'o',name:'窥视',x:0,y:0,enabled:true,params:{},peekOverrides:[{source:'observer',ref:'player.sanity',value:20},{source:'world',ref:'world.age',value:-999}]};
const board={id:'b',name:'窥视',camera:{x:0,y:0,zoom:1},nodes:[owner,child],edges:[{id:'e',from:'o',to:'p',port:'next',mount:true}]};
assert.equal(G.validate(board,defs),true);
const asEffect=structuredClone(board),effect=asEffect.nodes[1];delete effect.ability;delete effect.parentId;delete asEffect.edges[0].mount;
Object.assign(effect,{type:'effect',effect:'peek',target:'self',text:'',value:0,color:'#ffffff'});
assert.equal(G.validateDraft(asEffect,defs),true);const prepared=G.executable(asEffect);
assert.equal(prepared.nodes[1].ability,'peek');assert.equal(prepared.edges[0].mount,true);assert.equal(effect.type,'effect');
assert.deepEqual(prepared.nodes[1].peekOverrides,child.peekOverrides);
assert.ok(G.edgeError({...asEffect,nodes:[...asEffect.nodes,{id:'ev',type:'trigger'}],edges:[]},'ev','p'));
let seq=0;const pasted=G.paste(board,G.copy(board,['o']),()=>`new${++seq}`,defs);const copy=pasted.nodes.find(n=>n.ability==='peek');assert.deepEqual(copy.peekOverrides,child.peekOverrides);copy.peekOverrides[0].value=70;assert.equal(child.peekOverrides[0].value,20);
assert.ok(G.edgeError(board,'p','o'));
for(const mutate of [n=>n.peekOverrides.push({...n.peekOverrides[0]}),n=>n.peekOverrides[0].value=NaN,n=>n.peekOverrides[0].ref='missing',n=>n.peekOverrides[0].source='world']){const b=structuredClone(board);mutate(b.nodes[1]);assert.throws(()=>G.validate(b,defs));}
const read=()=>50,result=G.evaluate(board,read,'use');assert.equal(result.chosen.length,0);assert.equal(child.peekOverrides[0].value,20);
console.log('PASS peek: multiple scopes, deep clipboard copy, no event output/actions, invalid/duplicate/missing variable rejection');
child.peekSurface={mode:'model',modelAsset:'asset-a',parts:['node:1/primitive:0','node:2/primitive:0']};
assert.equal(G.validate(board,defs),true);
const copied=G.paste(board,G.copy(board,['o']),()=>`surface${++seq}`,defs).nodes.find(n=>n.ability==='peek');
assert.deepEqual(copied.peekSurface,child.peekSurface);copied.peekSurface.parts.pop();assert.equal(child.peekSurface.parts.length,2);
for(const value of [null,[],{mode:'default'}, {...child.peekSurface,modelAsset:''},{...child.peekSurface,parts:['node:1/primitive:0','node:1/primitive:0']},{...child.peekSurface,parts:['<script>']},{...child.peekSurface,parts:[42]}]){const b=structuredClone(board);b.nodes[1].peekSurface=value;assert.throws(()=>G.validate(b,defs));}
const empty=structuredClone(board);empty.nodes[1].peekSurface.parts=[];assert.equal(G.validate(empty,defs),true,'unfinished selection can be saved');
const conflict=structuredClone(board);conflict.nodes[0].groupId='same';conflict.nodes.push({...structuredClone(conflict.nodes[0]),id:'o2'},{...structuredClone(child),id:'p2',parentId:'o2',peekSurface:{...child.peekSurface,parts:['node:2/primitive:0']}});conflict.edges.push({id:'e2',from:'o2',to:'p2',port:'next',mount:true});
assert.ok(G.evaluate(conflict,read,'use').blocked.some(b=>b.key==='object:same'),'different windows conflict even when numeric conditions match');
console.log('PASS custom windows: validation, independent clipboard, empty drafts, conflicting object states');
