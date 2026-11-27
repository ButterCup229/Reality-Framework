// Isolated browser + mock bridge only; never connects to a playing Minecraft client.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http'),crypto=require('node:crypto');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence=path.resolve(process.env.REALITY_MEDIA_BROWSER_EVIDENCE||path.join(__dirname,'../reality-framework-next/evidence/gameplay-expansion-20261023/media-browser'));fs.mkdirSync(evidence,{recursive:true});
const seed=structuredClone(require('./studio-seed.json')),make=(id,type,extra)=>({id,type,name:id,x:0,y:0,...(type==='effect'?{ref:'',text:'',value:0,enabled:true,color:'#ffffff'}:{}),...extra});
const board={id:'media-check',name:'媒体与身份检查',kind:'player',scope:'event',enabled:true,values:{},camera:{x:10,y:10,zoom:.85},nodes:[
 make('root','object',{kind:'player',entry:true,name:'玩家',x:30,y:30,props:{},values:{},slots:[]}),
 make('eat','trigger',{event:'eat',x:30,y:250}),
 make('restore','trigger',{event:'sneak_use',x:330,y:600}),
 make('gate','check',{x:330,y:30,priority:10,mode:'all',conditions:[]}),
 make('video','effect',{x:650,y:30,effect:'video',target:'actor',text:'',value:0,ref:'',color:'#ffffff',enabled:true,mediaMode:'queue',mediaImportWidth:320,mediaImportFps:10})],
 edges:[{id:'a',from:'root',to:'eat',port:'next'},{id:'b',from:'eat',to:'gate',port:'next'},{id:'c',from:'gate',to:'video',port:'yes'}]};
seed.view='canvas';seed.objects=[];seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0,uploaded=0;const blobs=new Map(),partials=new Map(),errors=[];
(async()=>{let browser,page;const server=http.createServer(async(req,res)=>{try{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer media-check-test');res.setHeader('Content-Type','application/json');
 if(req.url==='/api/rules'){res.end(JSON.stringify({revision:0,rules:[]}));return;}
 if(['/api/skin-preview','/api/render-preview'].includes(req.url)){assert.equal(req.method,'PUT');res.end(JSON.stringify({ready:false,pending:false,message:'隔离浏览器测试不连接 MC 渲染'}));return;}
 let raw='';for await(const c of req)raw+=c;const body=raw?JSON.parse(raw):null;
 if(req.url==='/api/media'){
  assert.equal(req.method,'PUT');
  if(body.operation==='read'){const bytes=blobs.get(body.hash);assert.ok(bytes);res.end(JSON.stringify({parts:Math.ceil(bytes.length/524288),data:bytes.subarray(body.part*524288,(body.part+1)*524288).toString('base64')}));return;}
  const chunks=body.part===0?[]:partials.get(body.hash);assert.equal(chunks.length,body.part);chunks.push(Buffer.from(body.data,'base64'));partials.set(body.hash,chunks);
  const complete=body.part+1===body.parts;if(complete){const bytes=Buffer.concat(chunks);assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'),body.hash);require('./features/media/media-import.cjs').inspect(bytes.buffer.slice(bytes.byteOffset,bytes.byteOffset+bytes.length));blobs.set(body.hash,bytes);uploaded++;}
  res.end(JSON.stringify({complete}));return;
 }
 assert.equal(req.url,'/api/state','no publish or real game mutation');if(req.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}res.end(JSON.stringify({state,revision,format:1}));
 }catch(e){errors.push(e.message);res.statusCode=500;res.end(e.message);}});await new Promise(r=>server.listen(0,'127.0.0.1',r));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu','--autoplay-policy=no-user-gesture-required']});let context=await browser.newContext({viewport:{width:1650,height:1100},acceptDownloads:true});const url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(15000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#media-check-test');
  let ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');const current=()=>state.privateContent.studio.canvas.boards[0];
  async function settleAfterFullPageCapture(locator){
    // A full-page screenshot briefly changes the host viewport. The srcdoc frame
    // reports its content height asynchronously, so wait for stable hit geometry
    // before the next real mouse click (never replace it with DOM el.click()).
    await locator.scrollIntoViewIfNeeded();let previous='',stable=0;
    for(let frame=0;frame<120;frame++){
      await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(resolve)));
      const geometry=JSON.stringify([await locator.boundingBox(),await page.locator('#codex-visualization').boundingBox()]);
      if(geometry===previous){if(++stable===3)return;}else{previous=geometry;stable=0;}
    }
    throw Error('Screenshot/frame hit geometry did not settle before the mouse action');
  }
  async function openFixture(next){await page.waitForTimeout(700);await context.close();state.privateContent.studio.canvas=require('./features/workspace/project-model.cjs').canvas([next]);revision++;context=await browser.newContext({viewport:{width:1650,height:1100},acceptDownloads:true});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(15000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#media-check-test');ui=page.frameLocator('#codex-visualization');inspector=ui.locator('#rf-c-inspector');}
  await ui.locator('[data-c-node="gate"] [data-c-select="gate"]').click();
  await inspector.locator('[data-c-field="playerId"]').fill('PlayerX');await inspector.locator('[data-c-field="playerIdSource"]').selectOption('actor');
  const stage=await ui.locator('#rf-canvas-stage').boundingBox();await page.mouse.click(stage.x+stage.width-20,stage.y+stage.height-20);await page.waitForTimeout(650);
  assert.equal(current().nodes.find(n=>n.id==='gate').playerId,'PlayerX');await page.reload();
  await ui.locator('[data-c-node="gate"] [data-c-select="gate"]').click();assert.equal(await inspector.locator('[data-c-field="playerId"]').inputValue(),'PlayerX');
  await page.screenshot({path:path.join(evidence,'check-id.png'),fullPage:true});
  await inspector.locator('[data-c-field="playerId"]').fill('');await inspector.locator('[data-c-field="playerId"]').press('Tab');await page.waitForTimeout(600);assert.equal(current().nodes.find(n=>n.id==='gate').playerId,'');
  await ui.locator('[data-c-node="eat"] [data-c-select="eat"]').click();await inspector.locator('[data-c-draft-add="eat"]').click();await inspector.locator('[data-c-draft-kind]').selectOption('mount:once');
  for(const [key,value]of [['minimum','0'],['capacity','1'],['initial','1']])assert.equal(await inspector.locator('[data-c-trigger-param="'+key+'"]').inputValue(),value);
  assert.equal(await inspector.locator('[data-c-trigger-param="minimum"]').getAttribute('type'),'number');
  await inspector.locator('[data-c-trigger-param="capacity"]').fill('4');await inspector.locator('[data-c-trigger-param="capacity"]').press('Tab');
  await inspector.locator('[data-c-trigger-param="initial"]').fill('3');await inspector.locator('[data-c-trigger-param="initial"]').press('Tab');await page.waitForTimeout(600);
  await page.reload();await ui.locator('[data-c-node="eat"] [data-c-select="eat"]').click();await inspector.locator('[data-c-trigger-select="eat"][data-mount-kind="once"]').click();assert.equal(await inspector.locator('[data-c-trigger-param="initial"]').inputValue(),'3');
  await page.screenshot({path:path.join(evidence,'trigger-quota.png'),fullPage:true});
  await ui.locator('[data-c-node="restore"] [data-c-select="restore"]').click();await inspector.locator('[data-c-draft-add="restore"]').click();await inspector.locator('[data-c-draft-kind]').selectOption('mount:restore');await inspector.locator('[data-c-trigger-param="trigger"]').selectOption('eat');await page.waitForTimeout(600);assert.equal(current().nodes.find(n=>n.id==='restore').mounts.restore.trigger,'eat');
  await ui.locator('[data-c-node="video"] [data-c-effect-select="video"]').click();
  const chooser=page.waitForEvent('filechooser');await inspector.locator('[data-c-media-import="video"]').click();await(await chooser).setFiles(path.join(__dirname,'../reality-framework-next/evidence/media-p79/import-test.mp4'));
  await page.waitForFunction(()=>document.querySelector('#codex-visualization'),null,{timeout:1000});
  for(let i=0;i<150&&!current().nodes.find(n=>n.id==='video').mediaHash;i++)await page.waitForTimeout(200);
  let video=current().nodes.find(n=>n.id==='video');assert.ok(video.mediaHash,'conversion and autosave completed');assert.equal(uploaded,1);assert.ok(video.mediaSeconds>=1.19&&video.mediaSeconds<1.4);
  const openMediaPanel=async id=>{const panel=inspector.locator(`[data-c-media-panel="${id}"]`);if(!await panel.evaluate(n=>n.open))await panel.locator(':scope > summary').click();};
  const openMediaLayout=()=>openMediaPanel('layout');
  await inspector.locator('[data-c-field="mediaMode"]').selectOption('overlay');await openMediaLayout();await inspector.locator('[data-c-field="mediaOpacity"]').fill('0.45');await inspector.locator('[data-c-field="mediaOpacity"]').press('Tab');await page.waitForTimeout(600);
  video=current().nodes.find(n=>n.id==='video');assert.equal(video.mediaMode,'overlay');assert.equal(video.mediaOpacity,.45);const hash=video.mediaHash;
  await inspector.locator('[data-c-media-preview="video"]').click();await page.locator('dialog[open]').waitFor();await page.waitForTimeout(350);assert.ok(await page.locator('dialog[open] canvas').evaluate(c=>c.width===320&&c.height===180));await page.locator('dialog[open] button').click();
  await openMediaPanel('asset-tools');const [pack]=await Promise.all([page.waitForEvent('download'),inspector.locator('[data-c-media-export="video"]').click()]);assert.ok(pack.suggestedFilename().endsWith('.rfmedia'));await pack.saveAs(path.join(evidence,'converted.rfmedia'));
  await page.reload();await ui.locator('[data-c-node="video"] [data-c-effect-select="video"]').click();assert.equal(await inspector.locator('[data-c-field="mediaOpacity"]').inputValue(),'0.45');assert.equal(current().nodes.find(n=>n.id==='video').mediaHash,hash);
  await page.screenshot({path:path.join(evidence,'video-editor.png'),fullPage:true});
  const viewport=await ui.locator('#rf-canvas-stage').boundingBox();await page.mouse.click(viewport.x+viewport.width-40,viewport.y+viewport.height-40,{button:'right'});
  await ui.locator('[data-c-menu="add:media"]').click();await page.waitForTimeout(650);
  const media=current().nodes.find(n=>n.name==='视听卡');assert.ok(media?.emptyEffect);assert.equal(media.draftChildren.length,1);
  await inspector.locator('[data-c-draft-select]').click();await inspector.locator('[data-c-draft-kind]').selectOption('effect:audio');
  await inspector.locator('[data-c-effect-add]').click();await inspector.locator('[data-c-draft-kind]').selectOption('effect:video');await page.waitForTimeout(650);
  assert.equal(current().nodes.filter(n=>n.id===media.id||n.effectHostId===media.id).length,2);
  assert.deepEqual(await inspector.locator('[data-c-media-type] option').evaluateAll(options=>options.map(o=>o.value)),['audio','bgm','video','image','media_control','voice','screen']);
  await page.screenshot({path:path.join(evidence,'audiovisual-card.png'),fullPage:true});
  const removedChild=await inspector.locator('[data-c-effect-remove]').last().getAttribute('data-c-effect-remove');
  await settleAfterFullPageCapture(inspector.locator('[data-c-effect-remove="'+removedChild+'"]'));
  if(process.env.REALITY_MEDIA_TRACE_DELETE)await ui.locator('body').evaluate(()=>{
    window.__deleteTrace=[];
    for(const name of ['pointerdown','mousedown','blur','change','pointerup','mouseup','click'])window.addEventListener(name,event=>{
      const target=event.target;window.__deleteTrace.push({name,target:target.outerHTML?.slice(0,500),active:document.activeElement?.outerHTML?.slice(0,300),connected:target.isConnected});
    },true);
  });
  if(process.env.REALITY_MEDIA_TRACE_DELETE)await page.evaluate(()=>{window.__outerDeleteTrace=[];for(const name of ['pointerdown','pointerup','click'])window.addEventListener(name,event=>window.__outerDeleteTrace.push({name,target:event.target.outerHTML?.slice(0,500),x:event.clientX,y:event.clientY}),true);});
  await inspector.locator('[data-c-effect-remove="'+removedChild+'"]').click();
  try{await inspector.locator('[data-c-effect-remove="'+removedChild+'"]').waitFor({state:'detached'});}
  catch(error){if(process.env.REALITY_MEDIA_TRACE_DELETE)console.error('Delete event trace:',await ui.locator('body').evaluate(()=>window.__deleteTrace),await page.evaluate(()=>window.__outerDeleteTrace));throw error;}
  await inspector.locator('[data-c-effect-remove="'+media.id+'"]').click();await page.waitForTimeout(650);
  assert.ok(current().nodes.find(n=>n.id===media.id)?.emptyEffect,'deleting every child keeps the audiovisual parent');
  await inspector.locator('[data-c-effect-add]').click();await inspector.locator('[data-c-draft-kind]').selectOption('effect:image');
  assert.equal(await inspector.locator('[data-c-field="mediaWidth"]').inputValue(),'100');assert.equal(await inspector.locator('[data-c-field="mediaHeight"]').inputValue(),'100');assert.equal(await inspector.locator('[data-c-field="mediaFit"]').inputValue(),'cover');
  const png=await page.evaluate(()=>{const c=document.createElement('canvas');c.width=64;c.height=32;const ctx=c.getContext('2d');ctx.fillStyle='#19e27b';ctx.fillRect(0,0,64,32);return c.toDataURL('image/png').split(',')[1];});
  const imageChooser=page.waitForEvent('filechooser');await inspector.locator('[data-c-media-import]').click();await(await imageChooser).setFiles({name:'overlay.png',mimeType:'image/png',buffer:Buffer.from(png,'base64')});
  for(let i=0;i<100&&!current().nodes.find(n=>n.id===media.id)?.mediaHash;i++)await page.waitForTimeout(100);
  const picture=current().nodes.find(n=>n.id===media.id);assert.equal(picture.effect,'image');assert.ok(picture.mediaHash);assert.equal(uploaded,2);
  await openMediaLayout();
  for(const [key,value]of [['mediaX','10'],['mediaY','20'],['mediaWidth','30'],['mediaHeight','40'],['mediaDuration','2.5']]){await inspector.locator('[data-c-field="'+key+'"]').fill(value);await inspector.locator('[data-c-field="'+key+'"]').press('Tab');}
  await page.waitForTimeout(600);await page.reload();await ui.locator('[data-c-node="'+media.id+'"] [data-c-effect-select="'+media.id+'"]').click();assert.equal(await inspector.locator('[data-c-field="mediaWidth"]').inputValue(),'30');assert.equal(await inspector.locator('[data-c-field="mediaDuration"]').inputValue(),'2.5');
  await openMediaLayout();await inspector.locator('[data-c-media-fullscreen]').click();assert.equal(await inspector.locator('[data-c-field="mediaWidth"]').inputValue(),'100');assert.equal(await inspector.locator('[data-c-field="mediaX"]').inputValue(),'0');
  await openMediaPanel('asset-tools');const [imageDownload]=await Promise.all([page.waitForEvent('download'),inspector.locator('[data-c-media-export]').click()]);await imageDownload.saveAs(path.join(evidence,'converted-image.rfmedia'));
  await page.screenshot({path:path.join(evidence,'image-fullscreen.png'),fullPage:true});
  const expansion={id:'expansion',name:'游戏能力测试',kind:'player',scope:'event',enabled:true,camera:{x:10,y:10,zoom:.7},nodes:[
    make('player','object',{kind:'player',entry:true,props:{},values:{},slots:[],x:20,y:20}),
    make('mobility','function',{parentId:'player',ability:'player_mobility',enabled:true,params:{gravity:.04}}),
    make('event','trigger',{event:'eat',x:380,y:20}),
    make('status','effect',{effect:'status',target:'actor',text:'minecraft:speed',value:1,duration:200,enabled:true,x:700,y:20}),
    make('behavior','effect',{effect:'behavior',target:'actor',behaviorAction:'jump',behaviorDecision:'deny',behaviorMode:'timed',behaviorTicks:200,x:700,y:350})
  ],edges:[{from:'player',to:'mobility',port:'next',mount:true},{from:'player',to:'event',port:'next'},{from:'event',to:'status',port:'next'},{from:'event',to:'behavior',port:'next'}]};
  expansion.values={};expansion.edges.forEach((edge,index)=>edge.id='expanded-edge-'+index);await openFixture(expansion);
  await ui.locator('[data-c-node="mobility"] [data-c-select="mobility"]').click();
  assert.equal(await inspector.locator('[data-c-function-param="gravity"]').inputValue(),'0.04');
  await inspector.locator('[data-c-function-param="gravity"]').fill('-0.02');await inspector.locator('[data-c-function-param="gravity"]').press('Tab');
  for(const id of ['status','behavior']){
    await ui.locator('[data-c-node="'+id+'"] [data-c-effect-select="'+id+'"]').click();
    await inspector.locator('summary').filter({hasText:'游戏 HUD / O 窗口展示'}).click();
    await inspector.locator('[data-c-status-presentation="visible"]').check();
    await inspector.locator('[data-c-status-presentation="name"]').fill(id+'自定义名称');await inspector.locator('[data-c-status-presentation="name"]').press('Tab');
    await inspector.locator('[data-c-status-presentation="description"]').fill('自己的说明，不改变实际效果');await inspector.locator('[data-c-status-presentation="description"]').press('Tab');
    await inspector.locator('[data-c-status-presentation="icon"]').fill('item:minecraft:apple');await inspector.locator('[data-c-status-presentation="icon"]').press('Tab');
    await page.waitForTimeout(650);assert.deepEqual(current().nodes.find(n=>n.id===id).presentation,{visible:true,name:id+'自定义名称',description:'自己的说明，不改变实际效果',icon:'item:minecraft:apple'});
  }
  await page.reload();assert.equal(current().nodes.find(n=>n.id==='mobility').params.gravity,-.02);assert.equal(current().nodes.find(n=>n.id==='behavior').presentation.visible,true);
  await ui.locator('[data-c-node="behavior"] [data-c-effect-select="behavior"]').click();await page.screenshot({path:path.join(evidence,'behavior-presentation.png'),fullPage:true});
  const entity={...expansion,id:'entity-expansion',kind:'entity',nodes:[make('mob','object',{kind:'entity',entry:true,props:{},slots:[],values:{},x:20,y:20}),make('ai','function',{parentId:'mob',ability:'entity_ai',enabled:true,params:{aiMode:'follow'}})],edges:[{from:'mob',to:'ai',port:'next',mount:true}]};
  entity.edges.forEach((edge,index)=>edge.id='entity-edge-'+index);await openFixture(entity);
  await ui.locator('[data-c-node="ai"] [data-c-select="ai"]').click();assert.equal(await inspector.locator('[data-c-function-param="aiMode"]').inputValue(),'follow');
  await inspector.locator('[data-c-function-param="aiMode"]').selectOption('flee');await page.waitForTimeout(650);assert.equal(current().nodes.find(n=>n.id==='ai').params.aiMode,'flee');
  await page.screenshot({path:path.join(evidence,'entity-ai.png'),fullPage:true});
  assert.deepEqual(errors,[]);console.log('MEDIA_CHECK_BROWSER_PASS media import/export; seven child types; blank children; player mobility; status and behavior custom presentation; entity AI; save/reload; mock bridge only, no publish');
 }catch(error){if(page&&!page.isClosed()){await page.screenshot({path:path.join(evidence,'failure.png'),fullPage:true});console.error('Browser errors:',errors);console.error('Visible test UI:',await page.frameLocator('#codex-visualization').locator('body').innerText().catch(()=>''));}throw error;
 }finally{await browser?.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
