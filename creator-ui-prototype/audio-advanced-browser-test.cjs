// Production handlers in an isolated browser: no game state or external requests.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
(async()=>{
 const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
 try{
  const page=await browser.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));await page.route(/^https?:\/\//,r=>r.abort());
  await page.setContent('<main id="root"><section id="rf-canvas-app"></section></main>');
  await page.evaluate(()=>{
   window.root=document.querySelector('#root');window.model={view:'canvas',canvas:{boardId:'b',boards:[{id:'b',nodes:[]}]}};
   window.commits=0;window.snapshot=()=>{};window.render=()=>{};window.persist=()=>commits++;window.RFEffectGroups={sync:()=>{}};window.uid=()=>crypto.randomUUID();
   window.esc=v=>String(v??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;');
   window.opts=(list,current)=>list.map(([v,label])=>`<option value="${v}" ${v===current?'selected':''}>${label}</option>`).join('');
   window.cField=(label,key,value)=>`<label>${label}<input data-c-field="${key}" value="${value}"></label>`;
   window.cEffectTargets=()=>[['actor','发起玩家'],['target','目标玩家']];
   for(const name of ['cAssetChange','cTriggerChange','cRangeChange','cMountChange','cAuthorChange','cProjectChange'])window[name]=()=>false;
  });
  for(const f of ['features/media/audio-effects.cjs','features/media/audio-preprocess.cjs','features/media/media-import.cjs','features/workspace/board-components.cjs','features/workspace/canvas-app.js','features/media/canvas-media.js','features/media/canvas-audio-effects.js','features/media/canvas-audio-advanced.js'])await page.addScriptTag({content:fs.readFileSync(path.join(__dirname,f),'utf8')});
  const result=await page.evaluate(async()=>{
   const n={id:'sound',type:'effect',effect:'audio',target:'actor',mediaEffects:RFAudioEffects.makeChain([{type:'gain_db',parameters:{}},{type:'convolution',parameters:{}}])};
   model.canvas.boards[0].nodes=[n];cSelected=new Set([n.id]);const section=document.querySelector('#rf-canvas-app');
   const paint=()=>section.innerHTML=cMediaTypeEditor(n)+cMediaEffectEditor(n);paint();
   section.querySelector('[data-c-curve-add]').click();const curveCreated=n.mediaEffects.effects[0].automation.gainDb.length===2;paint();
   const input=section.querySelector('[data-c-point-value="0"]');input.value='-12';input.dispatchEvent(new Event('change',{bubbles:true}));
   const changed=n.mediaEffects.effects[0].automation.gainDb[0].value===-12;paint();
   const time=section.querySelector('[data-c-point-time="1"]');time.value='0';const before=commits;time.dispatchEvent(new Event('change',{bubbles:true}));
   const rejected=commits===before&&n.mediaEffects.effects[0].automation.gainDb[1].seconds===1;paint();
   const wave=new ArrayBuffer(44+4800*2),v=new DataView(wave),tag=(at,s)=>{for(let i=0;i<s.length;i++)v.setUint8(at+i,s.charCodeAt(i));};
   tag(0,'RIFF');v.setUint32(4,wave.byteLength-8,true);tag(8,'WAVE');tag(12,'fmt ');v.setUint32(16,16,true);v.setUint16(20,1,true);v.setUint16(22,1,true);v.setUint32(24,48000,true);v.setUint32(28,96000,true);v.setUint16(32,2,true);v.setUint16(34,16,true);tag(36,'data');v.setUint32(40,9600,true);v.setInt16(44,30000,true);
   const file=new File([wave],'impulse.wav',{type:'audio/wav'}),dt=new DataTransfer();dt.items.add(file);const ir=section.querySelector('[data-c-ir-file]');ir.files=dt.files;ir.dispatchEvent(new Event('change',{bubbles:true}));
   for(let i=0;i<100&&n.mediaEffects.effects[1].impulse.pcm16==='/38=';i++)await new Promise(r=>setTimeout(r,10));
   const imported=n.mediaEffects.effects[1].impulse.pcm16.length>1000;
   // A pending import must not update another selected card or a changed original chain.
   paint();const staleInput=section.querySelector('[data-c-ir-file]');staleInput.files=dt.files;const saved=JSON.stringify(n.mediaEffects);staleInput.dispatchEvent(new Event('change',{bubbles:true}));cSelected=new Set(['missing']);await new Promise(r=>setTimeout(r,50));const staleSafe=JSON.stringify(n.mediaEffects)===saved;cSelected=new Set([n.id]);
   const encoded=await RFMediaImport.encode(file,'audio',{speed:.5});const reimport=await RFMediaImport.encode(new File([encoded.buffer],'voice.rfmedia'),'audio',{speed:2});
   let videoRejected=false;try{await RFMediaImport.encode(file,'video',{speed:.5});}catch{videoRejected=true;}
   return {curveCreated,changed,rejected,imported,staleSafe,seconds:encoded.seconds,reimportSeconds:reimport.seconds,videoRejected,version:n.mediaEffects.version};
  });
  assert.deepEqual(errors,[]);for(const key of ['curveCreated','changed','rejected','imported','staleSafe','videoRejected'])assert(result[key],key);
  assert.equal(result.version,3);assert(Math.abs(result.seconds-.2)<.01);assert(Math.abs(result.reimportSeconds-.1)<.01);
  const report={passed:true,...result};if(process.env.REPORT_DIR){fs.mkdirSync(process.env.REPORT_DIR,{recursive:true});fs.writeFileSync(path.join(process.env.REPORT_DIR,'audio-advanced-browser.json'),JSON.stringify(report,null,2));}
  console.log('AUDIO_ADVANCED_BROWSER_PASS',JSON.stringify(report));
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
