const assert=require('node:assert/strict'),voice=require('./features/media/voice-engine.cjs'),screen=require('./features/media/screen-engine.cjs'),graph=require('./features/workspace/canvas-engine.cjs'),groups=require('./features/effects/effect-groups.cjs');
const node=(id,type,data)=>({id,type,name:id,x:0,y:0,...data}),out=node('voice','effect',{effect:'voice',target:'actor',value:0,text:'',ref:'',enabled:true,color:'#ffffff',voiceSend:'deny'});
const board={id:'voice',name:'voice',kind:'player',scope:'event',values:{},camera:{x:0,y:0,zoom:1},nodes:[node('root','object',{kind:'player',props:{},slots:[],values:{}}),node('check','check',{priority:2,mode:'all',conditions:[{source:'actor',ref:'x:san',right:'number',op:'<',value:20}]}),out],edges:[{id:'a',from:'root',to:'check',port:'next'},{id:'b',from:'check',to:'voice',port:'yes'}]};
const defs=[{id:'x:san',name:'SAN',domain:'player',initial:0}],original=structuredClone(board);
graph.validate(board,defs);assert.deepEqual(graph.conflicts(board),[]);assert.deepEqual(board,original);const compiled=graph.executable(board);assert.deepEqual(graph.executable(compiled),compiled);assert.equal(compiled.nodes.filter(n=>n.event==='sustain').length,1);
assert.equal(graph.evaluate(board,()=>10,'sustain').chosen.length,1);assert.equal(graph.evaluate(board,()=>30,'sustain').chosen.length,0);assert.equal(groups.family(out),'media');assert.equal(groups.accepts(board,{...out,id:'audio',effect:'audio'},out),true);
const timed=structuredClone(board);timed.nodes.push(node('trigger','trigger',{event:'eat'}));timed.edges[1].to='trigger';timed.edges.push({id:'c',from:'trigger',to:'voice',port:'next'});assert.match(screen.issue(timed),/触发后计时/);timed.nodes[2].voiceMode='timed';assert.equal(screen.issue(timed),null);assert.equal(graph.evaluate(timed,()=>10,'eat').chosen.length,1);
for(const invalid of [{voiceInputGain:5},{voiceDistance:-1},{voiceGroupMode:'join',voiceGroupName:''},{voiceLockGroup:true},{mediaMode:'queue'},{target:'world'}])assert.throws(()=>voice.validate({...out,...invalid}));
voice.validate({...out,voiceGroupMode:'join',voiceGroupName:'A',voiceLockGroup:true,voiceInputGain:0});voice.validate({...out,voiceInputGain:null});
voice.validate({...out,voiceDistance:0,voiceWhisperDistance:0,voiceSendTo:'PlayerB，PlayerC',voiceReceiveFrom:'PlayerB'});voice.validate({...out,voiceSendTo:'',voiceReceiveFrom:''});
for(const value of ['bad!','a'.repeat(17),Array(33).fill('PlayerB').join(',')])assert.throws(()=>voice.validate({...out,voiceSendTo:value}));
assert.notEqual(voice.signature(out),voice.signature({...out,voiceSendTo:'PlayerB'}));
for(const key of ['voiceInputPitch','voiceOutputPitch']){
 for(const value of [-12,-3.5,0,4.25,12,null,undefined])voice.validate({...out,[key]:value});
 for(const value of [-12.01,12.01,Infinity,NaN,'2',true])assert.throws(()=>voice.validate({...out,[key]:value}),/变调/);
 assert.notEqual(voice.signature(out),voice.signature({...out,[key]:0}),'explicit natural pitch is not the same as no takeover');
 assert.notEqual(voice.signature({...out,[key]:-2}),voice.signature({...out,[key]:2}));
}
const pitched=structuredClone(board);Object.assign(pitched.nodes[2],{voiceInputPitch:-4.5,voiceOutputPitch:2.25});
graph.validate(pitched,defs);const executable=graph.executable(pitched).nodes.find(n=>n.id==='voice');
assert.equal(executable.voiceInputPitch,-4.5);assert.equal(executable.voiceOutputPitch,2.25);
let serial=0;const copied=graph.copy(pitched,pitched.nodes.map(n=>n.id)),pasted=graph.paste({...pitched,nodes:[],edges:[]},copied,()=>`pitch-copy-${++serial}`,defs);
const clone=pasted.nodes.find(n=>n.effect==='voice');assert.equal(clone.voiceInputPitch,-4.5);assert.equal(clone.voiceOutputPitch,2.25);
clone.voiceInputPitch=8;assert.equal(pitched.nodes[2].voiceInputPitch,-4.5,'copied parameters stay independent');
const transfer=require('./features/content/studio-transfer.cjs'),project=require('./features/workspace/project-model.cjs'),state={...structuredClone(require('./studio-seed.json')),objects:[],variables:defs,rules:[],playerEffects:[],assets:[],buildingScenes:[],canvas:project.canvas([pitched])};
const exported=transfer.exportConfig(state),imported=transfer.parse(JSON.stringify(exported)),merged=transfer.plan(state,imported).next;
for(const data of [exported,imported,merged]){const n=data.canvas.boards[0].nodes.find(n=>n.id==='voice');assert.equal(n.voiceInputPitch,-4.5);assert.equal(n.voiceOutputPitch,2.25);}
const empty=structuredClone(board);empty.nodes[2].emptyEffect=true;assert.equal(graph.executable(empty).nodes.length,1);
console.log('VOICE_CONTROL_TEST_PASS condition/timed graph, no draft mutation, independent media family, optional field validation, pitch bounds/signatures, compile/copy/paste/export/import preservation, empty child');
