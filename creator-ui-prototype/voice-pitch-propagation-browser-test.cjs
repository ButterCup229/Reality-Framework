// Real DOM events through the production canvas root dispatcher. Only local
// fixtures are used: no Minecraft client, rule publishing, or external network.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
(async()=>{
 const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
 try{
  const page=await browser.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.route(/^https?:\/\//,route=>route.abort());
  await page.setContent('<main id="root"><section id="rf-canvas-app"></section></main><aside id="outside"></aside>');
  await page.evaluate(()=>{
   window.root=document.querySelector('#root');window.model={view:'canvas',variables:[],canvas:{boardId:'b',boards:[{id:'b',nodes:[]}]}};
   window.commits=0;window.persisted=null;window.snapshot=()=>{};window.render=()=>{};window.persist=()=>{commits++;persisted=JSON.parse(JSON.stringify(model));};
   window.RFEffectGroups={sync:()=>{}};window.uid=()=>'';
   window.esc=value=>String(value??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;');
   window.opts=(list,current)=>list.map(([value,label])=>`<option value="${value}" ${value===current?'selected':''}>${label}</option>`).join('');
   window.cField=(label,key,value)=>`<label>${label}<input data-c-field="${key}" value="${value}"></label>`;window.cEffectTargets=()=>[['actor','操作玩家'],['target','目标玩家']];
   for(const name of ['cAssetChange','cTriggerChange','cRangeChange','cMountChange','cAuthorChange','cProjectChange'])window[name]=()=>false;
  });
  for(const file of ['features/media/audio-effects.cjs','features/media/voice-engine.cjs','features/workspace/board-components.cjs','features/workspace/canvas-app.js','features/media/canvas-media.js','features/media/canvas-audio-effects.js','features/media/canvas-voice.js'])await page.addScriptTag({content:fs.readFileSync(path.join(__dirname,file),'utf8')});
  const result=await page.evaluate(()=>{
   const n={id:'voice',type:'effect',effect:'voice',target:'actor',voiceSend:'keep',voiceReceive:'keep'};
   model.canvas.boards[0].nodes=[n];cSelected=new Set(['voice']);cVoiceDefaults(n);
   const section=document.querySelector('#rf-canvas-app');section.innerHTML=cVoiceEditor(n);
   const emit=(key,value,container=section)=>{const field=container.querySelector(`[data-c-voice-number="${key}"]`);field.value=value;field.dispatchEvent(new Event('change',{bubbles:true,cancelable:true}));return field.validationMessage;};
   const attrs=['voiceInputPitch','voiceOutputPitch'].map(key=>{const field=section.querySelector(`[data-c-voice-number="${key}"]`);return {key,min:field.min,max:field.max,step:field.step,value:field.value};});
   const initiallyUnset=!Object.hasOwn(n,'voiceInputPitch')&&!Object.hasOwn(n,'voiceOutputPitch');
   emit('voiceInputPitch','-3.5');emit('voiceOutputPitch','2.25');const authored=structuredClone(n),saved=structuredClone(persisted.canvas.boards[0].nodes[0]);
   const beforeInvalid=commits,tooLow=emit('voiceInputPitch','-12.01'),tooHigh=emit('voiceOutputPitch','12.01');const invalidUnchanged=commits===beforeInvalid&&n.voiceInputPitch===-3.5&&n.voiceOutputPitch===2.25;
   emit('voiceInputPitch','-12');emit('voiceOutputPitch','12');const boundaries=structuredClone(n);
   emit('voiceInputPitch','0');emit('voiceOutputPitch','0');const zero=structuredClone(n);
   emit('voiceInputPitch','');emit('voiceOutputPitch','');const clear=structuredClone(n),clearSaved=structuredClone(persisted.canvas.boards[0].nodes[0]);
   const beforeScope=commits;document.querySelector('#outside').innerHTML=cVoiceEditor(n);emit('voiceInputPitch','4',document.querySelector('#outside'));
   model.view='database';emit('voiceOutputPitch','4');model.view='canvas';const scopeProtected=beforeScope===commits;
   const existingBefore=commits;emit('voiceDistance','0');emit('voiceInputGain','1.5');const existingValues={voiceDistance:n.voiceDistance,voiceInputGain:n.voiceInputGain,commits:commits-existingBefore};
   const summary=cVoiceSummary({...n,voiceInputPitch:-3.5,voiceOutputPitch:0});
   return {attrs,initiallyUnset,authored,saved,tooLow,tooHigh,invalidUnchanged,boundaries,zero,clear,clearSaved,scopeProtected,existingValues,summary,help:section.textContent};
  });
  assert.deepEqual(errors,[]);assert.equal(result.initiallyUnset,true);
  for(const row of result.attrs)assert.deepEqual(row,{key:row.key,min:'-12',max:'12',step:'any',value:''});
  assert.equal(result.authored.voiceInputPitch,-3.5);assert.equal(result.authored.voiceOutputPitch,2.25);assert.deepEqual(result.saved,result.authored);
  assert.equal(result.authored.voiceSend,'keep');assert.equal(result.authored.voiceReceive,'keep');
  assert.match(result.tooLow,/-12 至 12/);assert.match(result.tooHigh,/-12 至 12/);assert.equal(result.invalidUnchanged,true);
  assert.equal(result.boundaries.voiceInputPitch,-12);assert.equal(result.boundaries.voiceOutputPitch,12);
  for(const key of ['voiceInputPitch','voiceOutputPitch']){assert.equal(result.zero[key],0);assert.equal(Object.hasOwn(result.clear,key),false);assert.equal(Object.hasOwn(result.clearSaved,key),false);}
  assert.equal(result.scopeProtected,true);assert.deepEqual(result.existingValues,{voiceDistance:0,voiceInputGain:1.5,commits:2});
  assert.match(result.summary,/发言 -3.5 半音/);assert.match(result.summary,/收听 0 半音/);assert.match(result.help,/不改变说话速度，不强制开麦/);
  console.log('VOICE_PITCH_PROPAGATION_BROWSER_PASS production root capture, decimal/negative/zero/boundaries/clear persistence, invalid values rejected, scope isolation, existing distance/gain controls preserved');
 }finally{await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
