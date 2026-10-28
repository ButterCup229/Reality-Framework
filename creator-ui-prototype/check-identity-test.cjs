const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const node=(id,type,props)=>({id,type,name:id,x:0,y:0,...props});
const output=(id,effect)=>node(id,'effect',{effect,target:'actor',value:1,text:'',enabled:true,color:'#ffffff',ref:'san'});
const b={id:'check-id',name:'check id',kind:'player',enabled:true,scope:'event',camera:{x:0,y:0,zoom:1},values:{},nodes:[
 node('root','object',{kind:'player',props:{},values:{},slots:[]}),node('eat','trigger',{event:'eat'}),
 node('check','check',{priority:5,mode:'any',conditions:[{source:'actor',ref:'san',op:'>=',right:'number',value:1}],playerId:'PlayerX',playerIdSource:'actor'}),
 output('yes','add'),output('no','add')],edges:[{id:'a',from:'root',to:'eat',port:'next'},{id:'b',from:'eat',to:'check',port:'next'},{id:'c',from:'check',to:'yes',port:'yes'},{id:'d',from:'check',to:'no',port:'no'}]};
const defs=[{id:'san',name:'SAN',domain:'player',initial:0}],read=()=>10;read.playerIdentity=role=>role==='actor'?'PlayerX':'Other';
G.validate(b,defs);assert.equal(G.evaluate(b,read,'eat').chosen[0].node.id,'yes');
read.playerIdentity=role=>role==='target'?'PlayerX':'Other';assert.equal(G.evaluate(b,read,'eat').chosen[0].node.id,'no','ANY cannot bypass identity');
read.playerIdentity=()=>null;assert.equal(G.evaluate(b,read,'eat').chosen.length,0,'missing player does not take NO effects');
const check=b.nodes[2];check.playerId='';assert.equal(G.evaluate(b,read,'eat').chosen[0].node.id,'yes');
check.playerId='PlayerX';check.playerIdSource='world';assert.throws(()=>G.validate(b,defs),/角色/);check.playerIdSource='actor';
check.conditions=[];check.mode='all';read.playerIdentity=()=> 'playerx';assert.equal(G.evaluate(b,read,'eat').chosen[0].node.id,'yes');
check.mode='any';assert.equal(G.evaluate(b,read,'eat').chosen[0].node.id,'no');
let i=0;const pasted=G.paste(b,G.copy(b,['check']),()=> 'copy'+(++i),defs);assert.equal(pasted.nodes[0].playerId,'PlayerX');
const audio=output('audio','audio');Object.assign(audio,{mediaHash:'a'.repeat(64),mediaResource:'reality:media/'+'a'.repeat(64)+'.rfm',mediaMode:'queue'});
const media={...b,nodes:[b.nodes[0],b.nodes[1],audio],edges:[b.edges[0],{id:'media',from:'eat',to:'audio',port:'next'}]};
G.validate(media,defs);assert.equal(G.evaluate(media,read,'eat').chosen.length,1);audio.target='world';assert.throws(()=>G.validate(media,defs),/媒体/);
console.log('CHECK_IDENTITY_MEDIA_JS_PASS AND, roles, missing player, clear, empty rows, copy, media validation');
