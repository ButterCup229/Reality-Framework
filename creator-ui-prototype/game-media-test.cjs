const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
const board={nodes:[],edges:[]};
const calls={},listeners={};
let selection;
const sandbox={Map,Set,Promise,crypto:require('node:crypto').webcrypto,setTimeout,clearTimeout,
  window:{addEventListener:(name,fn)=>{listeners['window:'+name]=fn;}},
  document:{addEventListener:(name,fn)=>{listeners[name]=fn;},createElement:()=>({files:[{name:'music.ogg'}],addEventListener:(name,fn)=>{calls.selection=fn;},click:()=>{selection=calls.selection();}})},
  root:{contains:()=>true,querySelector:()=>({}),querySelectorAll:()=>[]},parent:{},
  cBoard:()=>board,cCommit:fn=>fn(),announce:message=>{calls.announcement=message;},
  esc:value=>String(value??''),cField:(label,key,value)=>`<input data-c-field="${key}" value="${value}">`,
  opts:(options,value)=>options.map(([id,label])=>`<option value="${id}"${id===value?' selected':''}>${label}</option>`).join(''),
  RFMediaImport:{encode:async(file,kind)=>{calls.kind=kind;return {buffer:new ArrayBuffer(4),seconds:10};}}
};
vm.createContext(sandbox);vm.runInContext(fs.readFileSync(path.join(__dirname,'features/media/canvas-media.js'),'utf8'),sandbox);
let assertions=0;
const check=(condition,message)=>{assert.ok(condition,message);assertions++;};
const equal=(a,b,message)=>{assert.equal(a,b,message);assertions++;};

const audio={id:'audio',effect:'audio'};sandbox.cMediaDefaults(audio);equal(audio.mediaGroup,'card');equal(audio.mediaLoop,false);
audio.mediaHash='a'.repeat(64);audio.mediaResource='reality:media/'+audio.mediaHash+'.rfm';audio.mediaName='music.ogg';
sandbox.cMediaChangeType(audio,'bgm');audio.effect='bgm';sandbox.cMediaDefaults(audio);
equal(audio.mediaChannel,'bgm');equal(audio.mediaLoop,true);equal(audio.mediaRepeat,'ignore');equal(audio.mediaGroup,'');equal(audio.mediaHash,'a'.repeat(64),'audio -> BGM retains the same audio asset');
audio.mediaChannel='custom';audio.mediaLoop=false;sandbox.cMediaDefaults(audio);equal(audio.mediaChannel,'custom','refreshing defaults does not overwrite a configured BGM');equal(audio.mediaLoop,false);
sandbox.cMediaChangeType(audio,'image');audio.effect='image';sandbox.cMediaDefaults(audio);equal(audio.mediaChannel,'main');equal(audio.mediaLoop,false);equal(audio.mediaGroup,'card');equal(audio.mediaHash,undefined,'changing asset kind clears incompatible audio');

const control={id:'control',effect:'media_control',mediaMode:'pause',mediaChannel:'bgm'};sandbox.cMediaDefaults(control);
const controlHtml=sandbox.cMediaEditor(control);check(!controlHtml.includes('data-c-media-import'),'control has no material picker');check(sandbox.cMediaSummary(control,true).includes('暂停通道 · bgm'));check(!sandbox.cMediaSummary(control,true).includes('未选择素材'));
equal(sandbox.cMediaSummary({effect:'media_control'},true),'停止通道 · main');check(sandbox.cMediaSummary({effect:'bgm'},true).endsWith('bgm · 循环'));
const animated={id:'animation',effect:'animation',target:'target'};sandbox.cMediaDefaults(animated);equal(animated.target,'target');equal(animated.mediaVolume,0);check(sandbox.cMediaTypeEditor(animated).includes('value="animation"'));check(sandbox.cAnimationLayoutFields(animated).indexOf('动画大小')<sandbox.cAnimationLayoutFields(animated).indexOf('动画位置'));
const scene={id:'scene',effect:'scene_entry',target:'target',sceneAnimation:'clip/lantern-house-native'};sandbox.cMediaDefaults(scene);equal(scene.target,'target');equal(scene.sceneMode,'replace');check(sandbox.cMediaEditor(scene).includes('sceneAnimation'));check(!sandbox.cMediaEditor(scene).includes('data-c-media-import'));equal(sandbox.cMediaSummary(scene),'播放 clip/lantern-house-native');scene.sceneMode='stop';check(!sandbox.cMediaEditor(scene).includes('sceneAnimation'));equal(sandbox.cMediaSummary(scene),'停止本来源演出');
const old={id:'old',effect:'image',effectHostId:'host',mediaMode:'replace'};
check(sandbox.cMediaEditor(old).includes('<option value="" selected>独立轨道'),'old missing group remains legacy in the inspector');equal(old.mediaGroup,undefined,'inspector does not migrate old drafts');

board.nodes=[{id:'trigger',type:'trigger',event:'eat'},{id:'owner',type:'effect'}];board.edges=[{from:'trigger',to:'owner',port:'next'}];
const screen={id:'new',effect:'screen',screenMode:'condition'};sandbox.cMediaEventDefaults(screen,board.nodes[1]);equal(screen.screenMode,'timed');
const voice={id:'newVoice',effect:'voice',voiceMode:'condition'};sandbox.cMediaEventDefaults(voice,board.nodes[1]);equal(voice.voiceMode,'timed');
board.nodes[0].event='sustain';sandbox.cMediaEventDefaults(voice,board.nodes[1]);equal(voice.voiceMode,'condition');
board.nodes[0]={id:'trigger',type:'function',ability:'interact'};sandbox.cMediaEventDefaults(screen,board.nodes[1]);equal(screen.screenMode,'timed');
board.nodes=[{id:'owner',type:'effect'}];board.edges=[];sandbox.cMediaEventDefaults(screen,board.nodes[0]);equal(screen.screenMode,'condition');

(async()=>{
  const bgm={id:'music',effect:'bgm'};sandbox.cMediaDefaults(bgm);board.nodes=[bgm];
  vm.runInContext("cMediaRequest=async(operation,body)=>({hash:'b'.repeat(64),resource:'reality:media/'+ 'b'.repeat(64)+'.rfm'})",sandbox);
  const element={dataset:{cMediaImport:'music'},disabled:false,hasAttribute:()=>false};
  await listeners.click({target:{closest:()=>element},stopImmediatePropagation(){}});await selection;
  equal(calls.kind,'audio','BGM imports through the actual audio package encoder');equal(bgm.mediaHash,'b'.repeat(64));equal(bgm.mediaName,'music.ogg');equal(element.disabled,false);
  console.log(`game-media-test: ${assertions} assertions passed`);
})().catch(error=>{console.error(error);process.exitCode=1;});
