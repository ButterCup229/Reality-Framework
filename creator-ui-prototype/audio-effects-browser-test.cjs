// Isolated production DOM handlers, no game requests or external network.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
(async()=>{
 const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
 try{
  const page=await browser.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));await page.route(/^https?:\/\//,r=>r.abort());
  await page.setContent('<main id="root"><section id="rf-canvas-app"></section></main>');
  await page.evaluate(()=>{
   window.root=document.querySelector('#root');window.model={view:'canvas',canvas:{boardId:'b',boards:[{id:'b',nodes:[]}]}};
   window.commits=0;window.snapshot=()=>{};window.render=()=>{};window.persist=()=>{commits++;};window.RFEffectGroups={sync:()=>{}};window.uid=()=>crypto.randomUUID();
   window.esc=v=>String(v??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;');
   window.opts=(list,current)=>list.map(([v,label])=>`<option value="${v}" ${v===current?'selected':''}>${label}</option>`).join('');
   window.cField=(label,key,value)=>`<label>${label}<input data-c-field="${key}" value="${value}"></label>`;
   window.cEffectTargets=()=>[['actor','发起玩家'],['target','目标玩家']];
   for(const name of ['cAssetChange','cTriggerChange','cRangeChange','cMountChange','cAuthorChange','cProjectChange'])window[name]=()=>false;
  });
  for(const f of ['features/media/audio-effects.cjs','features/workspace/board-components.cjs','features/workspace/canvas-app.js','features/media/canvas-media.js','features/media/canvas-audio-effects.js'])await page.addScriptTag({content:fs.readFileSync(path.join(__dirname,f),'utf8')});
  const result=await page.evaluate(async()=>{
   const n={id:'sound',type:'effect',effect:'game_sound',target:'target',audioCategories:['music','record']};
   model.canvas.boards[0].nodes=[n];cSelected=new Set([n.id]);cGameSoundDefaults(n);
   const section=document.querySelector('#rf-canvas-app'),paint=()=>section.innerHTML=cMediaTypeEditor(n)+cMediaEffectEditor(n);paint();
   const total=section.querySelectorAll('[data-c-audio-category]').length;
   const change=(selector,value)=>{const el=section.querySelector(selector);if(el.type==='checkbox')el.checked=value;else el.value=value;el.dispatchEvent(new Event('change',{bubbles:true}));return el;};
   change('[data-c-audio-category="voice_chat"]',true);change('[data-c-audio-category="music"]',false);change('[data-c-audio-category="record"]',false);
   const selected=structuredClone(n.audioCategories);paint();change('[data-c-field="audioVoiceDirection"]','send');const direction=n.audioVoiceDirection,beforeEmpty=commits;
   const last=change('[data-c-audio-category="voice_chat"]',false);const emptyRejected=last.checked&&commits===beforeEmpty;
   change('[data-c-voice-preset="Game"]','underwater');const preset=structuredClone(n.mediaEffects);paint();
   const presetFile=new File([JSON.stringify({format:'reality.audio-preset',version:1,gain:.75,effects:[{type:'highpass',parameters:{cutoffHz:400}}]})],'preset.json',{type:'application/json'});
   const dt=new DataTransfer();dt.items.add(presetFile);const input=section.querySelector('[data-c-voice-effect-import]');input.files=dt.files;input.dispatchEvent(new Event('change',{bubbles:true}));
   for(let i=0;i<100&&n.mediaEffectGain!==.75;i++)await new Promise(r=>setTimeout(r,10));
   const imported=structuredClone(n);let exported;const original=URL.createObjectURL;URL.createObjectURL=blob=>{exported=blob;return 'blob:fixture';};HTMLAnchorElement.prototype.click=function(){};
   section.querySelector('[data-c-voice-effect-export]').click();const exportedJson=JSON.parse(await exported.text());URL.createObjectURL=original;
   n.mediaMode='stop';cGameSoundDefaults(n);const stopKept=n.mediaMode==='stop'&&n.target==='target';
   n.mediaMode='replace';n.mediaEffects={version:1,effects:[{type:'bad',parameters:{}}]};paint();const badDraftVisible=section.textContent.includes('不支持的音效类型');
   change('[data-c-voice-preset="Game"]','none');const repaired=n.mediaEffects.effects.length===0;
   return {total,selected,direction,emptyRejected,preset,imported,exportedJson,stopKept,badDraftVisible,repaired,typeFirst:section.firstElementChild.classList.contains('rf-media-type')};
  });
  assert.deepEqual(errors,[]);assert.equal(result.total,12);assert.deepEqual(result.selected,['voice_chat']);assert(result.emptyRejected);
  assert.equal(result.direction,'send');assert.equal(result.imported.audioVoiceDirection,'send');
  assert.equal(result.preset.effects[0].type,'lowpass');assert.equal(result.imported.mediaEffectGain,.75);assert.equal(result.imported.mediaEffects.effects[0].type,'highpass');
  assert.deepEqual(result.imported.audioCategories,['voice_chat']);assert.equal(result.imported.target,'target');assert.equal(result.exportedJson.gain,.75);
  for(const key of ['stopKept','badDraftVisible','repaired','typeFirst'])assert(result[key],key);
  console.log('AUDIO_EFFECTS_BROWSER_PASS category selection, empty rollback, real JSON file import/export, stop/target preserved, malformed draft repair, type stays first');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
