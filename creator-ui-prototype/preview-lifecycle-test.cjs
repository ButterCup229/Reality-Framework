const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
test('native preview cache changes when same-ID asset bytes or metadata change',()=>{
  const sent=[],assets=[{id:'tex',kind:'texture',data:'old',width:16}],timers=new Map();let timer=0;
  const ctx=vm.createContext({Map,Set,WeakSet,JSON,innerHeight:1000,innerWidth:1000,performance:{now:()=>0},crypto:{randomUUID:()=>String(++timer)},setTimeout:f=>{timers.set(++timer,f);return timer;},clearTimeout:id=>timers.delete(id),parent:{postMessage:m=>sent.push(m)},window:{addEventListener(){}},document:{hidden:false,addEventListener(){}},root:{querySelectorAll:()=>[]},IntersectionObserver:class{observe(){}},MutationObserver:class{observe(){}},cAssets:()=>assets});
  vm.runInContext(fs.readFileSync(__dirname+'/features/player/canvas-skin-preview.js','utf8'),ctx);
  ctx.el={dataset:{cSkinPreview:JSON.stringify({kind:'item',props:{textureAsset:'tex'}})},isConnected:true,hasAttribute:()=>false,getBoundingClientRect:()=>({width:100,height:100,bottom:100,right:100,top:0,left:0}),querySelector:()=>({}),classList:{add(){}}};
  vm.runInContext('cSkinVisible.add(el);cSkinEnqueue(el);cSkinFinish({ready:true,image:"data:image/png;base64,AAAA",revision:"old"});cSkinEnqueue(el)',ctx);
  assert.equal(sent.filter(m=>m.type==='reality-render-preview').length,1);
  assets[0].data='new';vm.runInContext('cSkinEnqueue(el)',ctx);
  let request=sent.at(-1).request;assert.equal(request.assets[0].data,'new');assert.equal(request.known,'');
  vm.runInContext('cSkinFinish({ready:true,image:"data:image/png;base64,BBBB",revision:"new"})',ctx);
  assets[0].width=32;vm.runInContext('cSkinEnqueue(el)',ctx);assert.equal(sent.at(-1).request.assets[0].width,32);
  assert.equal(sent.filter(m=>m.type==='reality-render-preview').length,3);
});
test('hidden media preview stops its timer and audio clock, pagehide releases it',async()=>{
  const listeners=new Map(),timers=new Map(),contexts=[],elements=[];let serial=0;
  const events={addEventListener:(k,f)=>listeners.set(k,f),removeEventListener:(k,f)=>{if(listeners.get(k)===f)listeners.delete(k);}};
  class AudioContext{constructor(){this.currentTime=0;this.state='suspended';contexts.push(this);}async resume(){this.state='running';}async suspend(){this.state='suspended';}async close(){this.state='closed';}createBuffer(){return {getChannelData:()=>new Float32Array(2)};}createBufferSource(){return {connect(){},start(){},stop(){}};}}
  const document={...events,hidden:false,body:{append(){}},getElementById:()=>({contentWindow:{}}),createElement:()=>{const e={style:{},append(){},showModal(){},remove(){this.removed=true;},getContext:()=>({clearRect(){},drawImage(){}})};elements.push(e);return e;}};
  const ctx=vm.createContext({window:{...events},document,AudioContext,RFMediaImport:{inspect(){}},DataView,Blob,Uint8Array,setInterval:f=>{timers.set(++serial,f);return serial;},clearInterval:id=>timers.delete(id),createImageBitmap:async()=>({close(){}})});
  vm.runInContext(fs.readFileSync(__dirname+'/features/media/host-media.js','utf8').replace(/\}\)\(\);\s*$/,'globalThis.previewForTest=preview;})();'),ctx);
  const buffer=new ArrayBuffer(41),v=new DataView(buffer);v.setUint32(4,1);v.setUint32(8,1);v.setUint32(12,1);v.setUint32(16,4000);v.setUint32(20,1);v.setUint32(24,48000);v.setUint32(28,4);v.setUint32(36,1);
  await ctx.previewForTest(buffer);assert.equal(timers.size,1);assert.equal(contexts[0].state,'running');
  document.hidden=true;await listeners.get('visibilitychange')();assert.equal(timers.size,0);assert.equal(contexts[0].state,'suspended');
  document.hidden=false;await listeners.get('visibilitychange')();assert.equal(timers.size,1);assert.equal(contexts[0].state,'running');
  listeners.get('pagehide')();assert.equal(timers.size,0);assert.equal(contexts[0].state,'closed');assert.ok(elements[0].removed);assert.equal(listeners.has('visibilitychange'),false);
});
