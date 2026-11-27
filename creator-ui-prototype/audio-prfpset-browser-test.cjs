// Isolated production handlers: no live game editor, network or audio device.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const {sample}=require('./audio-presets-v2-test.cjs');
(async()=>{
 const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
 try{
  const page=await browser.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));await page.route(/^https?:\/\//,r=>r.abort());
  await page.setContent('<main id="root"><section id="rf-canvas-app"></section></main>');
  await page.evaluate(()=>{
   window.root=document.querySelector('#root');window.model={view:'canvas',canvas:{boardId:'b',boards:[{id:'b',nodes:[]}]}};
   window.commits=0;window.snapshot=()=>{};window.render=()=>{};window.persist=()=>{commits++;};window.RFEffectGroups={sync:()=>{}};window.uid=()=>crypto.randomUUID();
   window.esc=v=>String(v??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;');
   window.opts=(list,current)=>list.map(([v,label])=>`<option value="${v}" ${v===current?'selected':''}>${esc(label)}</option>`).join('');
   for(const name of ['cAssetChange','cTriggerChange','cRangeChange','cMountChange','cAuthorChange','cProjectChange'])window[name]=()=>false;
  });
  for(const f of ['features/media/audio-effects.cjs','features/media/prfpset-import.cjs','features/workspace/board-components.cjs','features/workspace/canvas-app.js','features/media/canvas-audio-effects.js','features/media/canvas-prfpset-import.js'])await page.addScriptTag({content:fs.readFileSync(path.join(__dirname,f),'utf8')});
  const result=await page.evaluate(async xml=>{
   const n={id:'sound',type:'effect',effect:'audio',mediaPitch:6,mediaEffectGain:.5};model.canvas.boards[0].nodes=[n];cSelected=new Set([n.id]);
   const section=document.querySelector('#rf-canvas-app'),paint=()=>section.innerHTML=cAudioEffectsEditor(n,'Media');paint();
   const change=(selector,value)=>{const el=document.querySelector(selector);el.value=value;el.dispatchEvent(new Event('change',{bubbles:true}));};
   change('[data-c-voice-preset]','hall');const hall=structuredClone(n.mediaEffects);paint();
   const data=new DataTransfer();data.items.add(new File([xml],'test.prfpset',{type:'application/xml'}));const input=section.querySelector('[data-c-voice-effect-import]');input.files=data.files;input.dispatchEvent(new Event('change',{bubbles:true}));
   for(let i=0;i<100&&!document.querySelector('dialog');i++)await new Promise(r=>setTimeout(r,10));
   const before=commits;document.querySelector('[data-pr-apply]').click();
   const incompleteRejected=commits===before&&document.querySelector('[data-pr-status]').textContent.includes('补齐');
   const noExecution=!document.querySelector('dialog img');
   change('[data-pr-param="frequencyHz"]','650');document.querySelector('[data-pr-apply]').click();
   const imported=structuredClone(n),closed=!document.querySelector('dialog');
   paint();const container=section.querySelector('[data-voice-effects-side]');cPrImportOpen({n,side:'Media',container},xml);const saved=JSON.stringify(n),prior=commits;
   document.querySelector('[data-pr-close]').click();const cancelled=JSON.stringify(n)===saved&&commits===prior;
   cPrImportOpen({n,side:'Media',container},xml);change('[data-pr-param="frequencyHz"]','800');cSelected=new Set(['another']);document.querySelector('[data-pr-apply]').click();
   const staleRejected=commits===prior&&document.querySelector('[data-pr-status]').textContent.includes('已切换');document.querySelector('[data-pr-close]').click();
   cSelected=new Set([n.id]);n.mediaEffects={version:2,effects:[{type:'lowpass',parameters:{cutoffHz:850}},{type:'reverb',parameters:{}}]};paint();
   section.querySelector('[data-c-voice-effect-remove="1"]').click();const keptVersion=n.mediaEffects.version;
   return {hall,incompleteRejected,noExecution,imported,closed,cancelled,staleRejected,keptVersion};
  },sample({normalized:true,escape:true}));
  assert.deepEqual(errors,[]);assert.equal(result.hall.version,2);assert.equal(result.hall.effects[0].type,'reverb');
  for(const k of ['incompleteRejected','noExecution','closed','cancelled','staleRejected'])assert(result[k],k);
  assert.equal(result.imported.mediaEffects.effects[0].parameters.frequencyHz,650);assert.equal(result.imported.mediaEffectGain,1);assert.equal(result.imported.mediaPitch,0);
  assert.equal(result.keptVersion,2,'Removing the last new stage preserves v2 headroom');
  console.log('PRFPSET_BROWSER_PASS actual file import, v2 effect editor, normalized-value completion, no silent commit, escaped text, cancel and stale-card protection');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
