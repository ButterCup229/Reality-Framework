// Isolated browser + in-memory API. Never reads or launches the actual play client.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence=path.resolve(process.env.BUILDING_TEST_REPORT_DIR||path.join(__dirname,'../reality-framework-next/evidence'));fs.mkdirSync(evidence,{recursive:true});
const seed=structuredClone(require('./studio-seed.json'));seed.view='library';seed.buildingScenes=[];
const world='buildingqa:world',player='buildingqa:player';seed.variables.push({id:world,domain:'world',name:'年代',initial:0},{id:player,domain:'player',name:'视角',initial:0});
let state={privateContent:{studio:seed},modelContent:{}},revision=0,recording='',recordingCard='',previewScene='',previewCard='',entries=[],operations=[],failClone=false,failDelete=false,scanReads=0,simulateScan=true,uploadReads=0,uploadScene='',editingOriginal=false,holdNextRead=false,releaseRead=null,externalEdit=null,failNextRead=false;
(async()=>{
 let browser,page;const errors=[];const server=http.createServer(async(req,res)=>{
  try{
   res.setHeader('Content-Type',req.url==='/'?'text/html;charset=utf-8':'application/json');
   if(req.url==='/'){res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
   assert.equal(req.headers.authorization,'Bearer buildings');let body={};if(req.method==='PUT'){let text='';for await(const chunk of req)text+=chunk;body=JSON.parse(text);assert.equal(body.revision,revision);}
   if(req.url==='/api/state'){if(req.method==='PUT'){state=body.state;revision++;
    // Simulate in-game autosaves/configuration updates while a copied card waits in the UI.
    for(const id of new Set((state.privateContent.studio.buildingScenes||[]).flatMap(s=>(s.pendingCopy?.copies||[]).map(c=>c.sceneId)))){const entry=entries.find(e=>e.id===id);if(entry)entry.revision++;}
   }res.end(JSON.stringify({state,revision,format:1}));return;}
   if(req.url==='/api/rules'){res.end(JSON.stringify({revision:0,rules:[]}));return;}
   if(req.url==='/api/context'){res.end(JSON.stringify({dimension:'minecraft:overworld'}));return;}
   assert.equal(req.url,'/api/instance');assert.equal(body.kind,'building');operations.push(structuredClone(body));
   if(body.operation==='read'&&failNextRead){failNextRead=false;holdNextRead=true;res.statusCode=503;res.end('模拟读取中断');return;}
   if(body.operation==='read'&&holdNextRead){holdNextRead=false;await new Promise(resolve=>{releaseRead=resolve;});releaseRead=null;}
   if(body.operation==='locate'){res.end(JSON.stringify({dimension:'minecraft:overworld',position:{x:100,y:64,z:200},message:'已读取准星'}));return;}
   if(body.operation==='clone'&&failClone){res.statusCode=409;res.end('模拟复制失败');return;}
   if(body.operation==='restore'){
    const e=entries.find(e=>e.id===body.sceneId);assert.ok(e?.published&&e.enabled);assert.equal(body.expectedRevision,e.revision);assert.ok(body.cardId);assert.equal(recording,'');
    e.revision++;e.hasPlayChanges=false;e.restorePending=false;e.restoreError='';
   }
   if(body.operation==='clone')for(const copy of body.copies)assert.equal(copy.revision,entries.find(e=>e.id===copy.sceneId)?.revision,'copy source revision must be refreshed AFTER draft autosave');
   if(['record','publish','reload','withdraw','enable','capture','clone','preview'].includes(body.operation)){
    let e=entries.find(e=>e.id===body.sceneId);assert.equal(body.expectedRevision,e?.revision||0);
    if(!e){e={id:body.sceneId,revision:0,cells:0,cards:{},published:false,enabled:false,activePhase:'base',hasUnpublishedChanges:true};entries.push(e);}e.revision++;
    const config=state.privateContent.studio.buildingScenes.find(s=>s.id===body.sceneId);assert.ok(config);
    if(body.operation==='preview'){recording='';recordingCard='';previewScene=body.sceneId;previewCard=body.cardId;if(simulateScan){scanReads=2;simulateScan=false;}}
    if(body.operation==='record'){if(simulateScan){scanReads=2;simulateScan=false;}assert.ok(!config.pendingCopy);recording=body.sceneId;recordingCard=body.cardId;e.cards[body.cardId]??=4;e.cells=4;}
    if(body.operation==='publish'){assert.ok(!config.pendingCopy);uploadReads=2;uploadScene=e.id;}
    if(body.operation==='reload'){assert.ok(e.published,'Reload requires an applied building');assert.ok(!config.pendingCopy);}
    if(body.operation==='enable')e.enabled=body.enabled;if(body.operation==='withdraw'){e.published=false;e.enabled=false;recording='';recordingCard='';}
    if(body.operation==='capture'){if(body.cardId==='base')scanReads=2;recording='';recordingCard='';assert.ok(body.cardId);e.cards[body.cardId]=8;e.cells=8;e.hasUnpublishedChanges=true;}
    if(body.operation==='clone'){assert.equal(config.pendingCopy.id,body.copyId);for(const copy of body.copies){const source=entries.find(e=>e.id===copy.sceneId);assert.ok(source);e.cards[copy.to]=source.cards[copy.from]||0;}e.cells=Math.max(0,...Object.values(e.cards));e.lastCopyId=body.copyId;}
   }
   if(body.operation==='delete'){
    if(failDelete){res.statusCode=409;res.end('模拟删除失败');return;}
    const e=entries.find(e=>e.id===body.sceneId);assert.equal(body.expectedRevision,e?.revision||0);
    if(body.all)entries=entries.filter(e=>e.id!==body.sceneId);else if(e){e.revision++;for(const id of body.cardIds)delete e.cards[id];}
    if(recording===body.sceneId&&(body.all||body.cardIds.includes(recordingCard))){recording='';recordingCard='';}
    if(previewScene===body.sceneId&&(body.all||body.cardIds.includes(previewCard))){previewScene='';previewCard='';}
    scanReads=0;
   }
   if(body.operation==='read'&&uploadReads>0&&--uploadReads===0){const e=entries.find(e=>e.id===uploadScene);e.published=true;e.enabled=true;e.hasUnpublishedChanges=false;recording='';recordingCard='';}
   if(body.operation==='original'){editingOriginal=true;recording='';recordingCard='';}if(body.operation==='resume'){editingOriginal=false;recording='';recordingCard='';previewScene='';previewCard='';scanReads=0;}const finishedScan=body.operation==='read' && scanReads===1;
   if(body.operation==='read'&&scanReads>0)scanReads--;if(body.operation==='stop'){recording='';recordingCard='';scanReads=0;}if(body.operation==='preview_stop'){previewScene='';previewCard='';}res.end(JSON.stringify({entries,recording,recordingCard,previewScene,previewCard,editingOriginal,externalEdit,upload:uploadReads?{sceneId:uploadScene,phase:'saving'}:null,scan:scanReads?{visited:1024,total:70000,completedSections:3-scanReads,totalSections:24}:null,message:scanReads?'正在导入建筑：'+(3-scanReads)+' / 24 切片':finishedScan?'已导入 · 24 / 24 切片':uploadReads?'建筑正在后台上传':'操作已确认'}));
  }catch(error){errors.push(error.stack);res.statusCode=500;res.end(String(error));}
 });await new Promise(r=>server.listen(0,'127.0.0.1',r));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1080},colorScheme:'dark'}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#buildings');
  const ui=page.frameLocator('#codex-visualization'),scene=()=>state.privateContent.studio.buildingScenes[0];
  const click=async action=>{
   if(['phase-add','check-add'].includes(action)){
    const stage=ui.locator('#rf-b-canvas-stage');
    const point=await stage.evaluate(el=>{
     const area=el.getBoundingClientRect();
     const cards=[...el.querySelectorAll('[data-b-node]')].map(card=>card.getBoundingClientRect());
     for(let y=16;y<area.height-280;y+=60)for(let x=16;x<area.width-250;x+=60){
      const left=area.left+x,top=area.top+y;
      if(cards.some(card=>left<card.right+10&&left+250>card.left&&top<card.bottom+10&&top+280>card.top))continue;
      const target=el.ownerDocument.elementFromPoint(left,top);
      if(target&&el.contains(target)&&!target.closest('[data-b-node],[data-b-edge]'))return {x,y};
     }
     throw Error('No empty canvas area for the right-click add action');
    });
    await stage.click({button:'right',position:point});
    await ui.locator('[data-c-menu="'+(action==='phase-add'?'b-add':'b-check')+'"]').click();
    await ui.locator('[data-b-action="fit"]').click();return;
   }
   await ui.locator('[data-b-action="'+action+'"]').first().click();
  };
  const select=async id=>{await click('fit');await ui.locator('[data-b-node="'+id+'"] > .rf-c-node-head').click();};
  const child=async(id,key)=>{await click('fit');await ui.locator('[data-b-node="'+id+'"] [data-b-child="'+key+'"]').click();};
  const settled=async predicate=>{const deadline=Date.now()+5000;while(!predicate()){assert.ok(Date.now()<deadline,'mock persistence did not settle');await page.waitForTimeout(25);}};
  const connect=async(from,to)=>{const a=await ui.locator('[data-b-owner="'+from+'"][data-b-port="out"]').boundingBox(),b=await ui.locator('[data-b-owner="'+to+'"][data-b-port="in"]').boundingBox();await page.mouse.move(a.x+a.width/2,a.y+a.height/2);await page.mouse.down();await page.mouse.move(b.x+b.width/2,b.y+b.height/2,{steps:6});await page.mouse.up();};
  await ui.locator('[data-c-nav="building-library"]').click();await ui.locator('[data-c-new-content="building-library"]').first().click();await ui.locator('#rf-library-dialog-input').fill('新建筑');await ui.locator('#rf-library-dialog-confirm').click();await settled(()=>scene());
  assert.equal(scene().empty,true);assert.equal(await ui.locator('[data-b-node="base"]').count(),0);assert.equal(scene().priority,-2147483648);
  assert.equal(await ui.locator('#rf-b-name').count(),1);assert.equal(await ui.locator('[data-b-scene],.rf-b-heading').count(),0);
  await ui.locator('#rf-b-name').fill('中庭 · 多套年代');await click('phase-add');await settled(()=>scene().name==='中庭 · 多套年代'&&scene().phases.length===1);
  const phase=scene().phases[0].id;assert.deepEqual(scene().phases[0].conditions,[]);assert.equal(scene().phases[0].empty,true);assert.deepEqual(scene().flow.links,[]);
  assert.equal(await ui.locator('[data-b-action="mode"]').textContent(),'开启单独编辑模式');
  assert.equal(scene().phases[0].priority,-2147483648);assert.equal(await ui.locator('[data-b-field="priority"]').count(),0);const cardPriority=ui.locator('[data-b-phase-field="priority"]');await cardPriority.fill('30');await cardPriority.press('Tab');await settled(()=>scene().phases[0].priority===30);assert.equal(scene().priority,-2147483648,'editing this building must preserve the starting building priority');
  // Two corners are kept as entered. Large and reversed bounds must not disable authoring.
  await child(phase,'range');
  for(const [field,value]of [['min.x',2000],['min.y',100],['min.z',500],['max.x',-2000],['max.y',0],['max.z',-500]]){const input=ui.locator('[data-b-coordinate="'+field+'"]');await input.fill(String(value));await input.press('Tab');}
  await settled(()=>scene().phases[0].box.max.z===-500);assert.equal(scene().phases[0].box.min.x,2000);
  assert.equal(await ui.locator('[data-b-action="mode"]').isDisabled(),false);assert.equal(await ui.locator('[data-b-action="record"],[data-b-action="preview"]').count(),0);assert.equal(await ui.locator('[data-b-action="resume"]').textContent(),'退出当前建筑卡');
  for(const action of ['enable','publish','reload','resume','original','read'])assert.equal(await ui.locator('#rf-b-context [data-b-action="'+action+'"]').count(),1,'game actions share the top board context row');
  assert.equal(await ui.locator('#rf-b-toolbar .rf-b-game-actions').count(),0);
  assert.equal(await ui.locator('#rf-b-toolbar [data-b-action="delete"]').count(),1);
  await click('reset');assert.equal(await ui.locator('#rf-b-zoom').textContent(),'100%');
  assert.equal(await ui.locator('[data-b-action="reload"]').isDisabled(),true,'unapplied building cannot Reload');
  assert.doesNotMatch(await ui.locator('[data-b-node="'+phase+'"]').innerText(),/方块：|不含空气/);
  assert.equal(await ui.locator('[data-b-node="root"] [data-b-port="in"]').count(),1);assert.equal(await ui.locator('[data-b-node="'+phase+'"] [data-b-port="out"]').count(),1);
  assert.match(await ui.locator('#rf-b-inspector').innerText(),/点 A/);
  for(const [field,value]of [['min.x',0],['min.y',64],['min.z',0],['max.x',15],['max.y',80],['max.z',15]]){const input=ui.locator('[data-b-coordinate="'+field+'"]');await input.fill(String(value));await input.press('Tab');}
  await click('check-add');await settled(()=>scene().flow.checks.length===1);const check=scene().flow.checks[0].id;
  await ui.locator('[data-b-condition="0"][data-b-key="variable"]').selectOption(world);await ui.locator('[data-b-condition="0"][data-b-key="value"]').fill('1200');await select(phase);
  await settled(()=>scene().flow.checks[0].conditions[0].value===1200);assert.equal(await ui.locator('[data-b-condition]').count(),0,'building does not own check fields');
  await select(check);await ui.locator('[data-b-check-field="playerId"]').fill('PlayerX');await select(phase);await settled(()=>scene().flow.checks[0].playerId==='PlayerX');
  await select(check);await ui.locator('[data-b-check-field="playerId"]').fill('');await select(phase);await settled(()=>scene().flow.checks[0].playerId==='');
  await click('fit');await connect('root',check);await connect(check,phase);await settled(()=>scene().flow.links.length===2);
  await child(phase,'range');await ui.locator('[data-b-coordinate="max.x"]').fill('5');await select(check);await settled(()=>scene().phases[0].box.max.x===5);assert.equal(scene().box.max.x,15);
  await child(phase,'range');await ui.locator('[data-b-locate="max"]').click();await settled(()=>scene().phases[0].box.max.x===100);assert.deepEqual(scene().box.max,{x:15,y:80,z:15},'locate writes only selected card');
  for(const [field,value]of [['max.x',5],['max.y',65],['max.z',5]]){await ui.locator('[data-b-coordinate="'+field+'"]').fill(String(value));await ui.locator('[data-b-coordinate="'+field+'"]').press('Tab');}
  await click('mode');await settled(()=>recordingCard===phase);assert.equal(entries[0].published,false);
  const typing=ui.locator('[data-b-phase-field="name"]'),beforeTyping=await typing.inputValue();await typing.fill('输入中的名称');await page.waitForTimeout(2400);assert.equal(await typing.inputValue(),'输入中的名称','automatic block-count polling must not replace a focused field');await typing.fill(beforeTyping);
  const cardBeforePoll=await ui.locator('[data-b-node="'+phase+'"]').elementHandle();
  const wireBeforePoll=await ui.locator('[data-b-edge]').first().elementHandle();
  const fieldBeforePoll=await typing.elementHandle();
  const modeBeforePoll=await ui.locator('[data-b-action="mode"]').elementHandle();
  const messageBeforePoll=await ui.locator('.rf-b-message').textContent();
  const actionRow=await ui.locator('#rf-b-game-actions').elementHandle();
  const actionButtons=await ui.locator('#rf-b-game-actions button').elementHandles();
  const actionLabels=await ui.locator('#rf-b-game-actions').innerText();
  holdNextRead=true;await settled(()=>releaseRead);
  assert.ok(await cardBeforePoll.evaluate(el=>el.isConnected),'automatic read must retain card DOM while waiting');
  assert.ok(await wireBeforePoll.evaluate(el=>el.isConnected),'automatic read must retain wire DOM');
  assert.ok(await fieldBeforePoll.evaluate(el=>el.isConnected),'automatic read retains the active field');
  assert.equal(await ui.locator('[data-b-action="mode"]').isDisabled(),false,'background read does not flash the editing button disabled');
  assert.equal(await ui.locator('.rf-b-message').textContent(),messageBeforePoll,'background read does not replace status with a waiting message');
  releaseRead();await page.waitForTimeout(200);
  assert.ok(await cardBeforePoll.evaluate(el=>el.isConnected),'read completion retains card DOM');
  assert.ok(await wireBeforePoll.evaluate(el=>el.isConnected),'read completion retains wire DOM');
  assert.ok(await modeBeforePoll.evaluate(el=>el.isConnected),'read completion retains the mode button');
  assert.ok(await actionRow.evaluate(el=>el.isConnected),'poll keeps the whole application/Reload/exit row');
  for(const button of actionButtons)assert.ok(await button.evaluate(el=>el.isConnected),'poll keeps each game action button');
  assert.equal(await ui.locator('#rf-b-game-actions').innerText(),actionLabels,'idle poll keeps application/Reload/exit labels stable');
  await ui.locator('#rf-b-canvas-stage').focus();
  const unfocusedField=await typing.elementHandle();
  const fieldValue=await typing.inputValue();
  holdNextRead=true;await settled(()=>releaseRead);releaseRead();await page.waitForTimeout(200);
  assert.ok(await unfocusedField.evaluate(el=>el.isConnected),'idle poll also retains an unfocused inspector field');
  assert.equal(await typing.inputValue(),fieldValue);
  externalEdit={pending:1,phase:'preparing',blocking:true};
  await click('read');await ui.locator('[data-b-action="mode"][disabled]').waitFor();
  assert.equal(await ui.locator('[data-b-action="resume"]').isDisabled(),false,'active paste remains cancellable');
  failNextRead=true;await ui.locator('.rf-b-message').filter({hasText:'模拟读取中断'}).waitFor();
  // Hold the recovery receipt until the failed-read message was observed; the
  // background poll must not erase the assertion window on a busy machine.
  externalEdit={pending:1,phase:'correcting',blocking:false};await settled(()=>releaseRead);releaseRead();
  await ui.locator('[data-b-action="mode"]:not([disabled])').waitFor();
  assert.equal(await ui.locator('[data-b-action="publish"]').isDisabled(),false,'failed batch corrections do not lock the board');
  externalEdit=null;await click('read');
  await select('root');assert.equal(recordingCard,phase,'selection alone never changes active edit target');assert.equal(await ui.locator('[data-b-action="mode"]').count(),1);await ui.locator('[data-b-action="capture"]:not([disabled])').waitFor();// Exercise an action arriving during automatic polling: it still saves before switching.
  holdNextRead=true;await ui.locator('[data-b-field="name"]').focus();await settled(()=>releaseRead);
  assert.equal(await ui.locator('[data-b-action="mode"]').isDisabled(),false);
  const revisionBeforeQueued=revision;await click('mode');
  assert.equal(await ui.locator('[data-b-action="mode"]').isDisabled(),true,'an explicit queued action disables controls once');
  assert.equal(recordingCard,phase,'switch waits for the in-flight read');
  releaseRead();await settled(()=>recordingCard==='base');assert.ok(revision>revisionBeforeQueued,'switch saves draft before requesting fresh revision');await click('resume');await settled(()=>!recording);
  await click('capture');
  await ui.locator('#rf-status').filter({hasText:'1 / 24 切片'}).waitFor();
  await ui.locator('#rf-status').filter({hasText:'2 / 24 切片'}).waitFor();
  await ui.locator('#rf-status').filter({hasText:'24 / 24 切片'}).waitFor();
  await settled(()=>entries[0].cards.base===8);assert.equal(entries[0].published,false);
  await select(phase);await click('capture');await settled(()=>entries[0].cards[phase]===8);
  await click('mode');await settled(()=>recordingCard===phase);assert.equal(entries[0].published,false);
  await click('mode');await settled(()=>previewCard===phase&&!recording);assert.match(await ui.locator('[data-b-action="mode"]').textContent(),/^开启单独编辑模式/);
  await click('mode');await settled(()=>recordingCard===phase);assert.match(await ui.locator('[data-b-action="mode"]').textContent(),/^单独编辑模式/);
  await click('resume');await settled(()=>!recording);assert.equal(entries[0].published,false);
  await click('publish');await settled(()=>uploadReads>0);assert.equal(entries[0].published,false);assert.equal(await ui.locator('[data-b-action="publish"]').isDisabled(),true);await ui.locator('[data-b-action="read"]:not([disabled])').waitFor();await click('read');await settled(()=>entries[0].published);assert.equal(await ui.locator('[data-b-action="publish"]').textContent(),'撤销应用');
  await select('root');await ui.locator('[data-b-field="interactionMode"]').selectOption('edit');await settled(()=>scene().interactionMode==='edit');
  assert.equal(await ui.locator('[data-b-field="inventoryMode"]').inputValue(),'shared');
  await ui.locator('[data-b-field="inventoryMode"]').selectOption('card');await settled(()=>scene().inventoryMode==='card');
  await select(phase);assert.equal(await ui.locator('[data-b-phase-field="interactionMode"]').inputValue(),'view','phase mode is independent of entry');
  assert.equal(await ui.locator('[data-b-phase-field="inventoryMode"]').inputValue(),'shared','public phase stays shared above independent entry');
  await ui.locator('[data-b-phase-field="inventoryMode"]').selectOption('card');await settled(()=>scene().phases.find(p=>p.id===phase).inventoryMode==='card');
  await ui.locator('[data-b-phase-field="inventoryMode"]').selectOption('shared');await settled(()=>scene().phases.find(p=>p.id===phase).inventoryMode==='shared');
  await select('root');assert.equal(await ui.locator('[data-b-field="inventoryMode"]').inputValue(),'card','entry mode survives phase changes and autosave');
  await select(phase);
  const beforeRestore=operations.filter(op=>op.operation==='restore').length;
  await click('restore');assert.equal(operations.filter(op=>op.operation==='restore').length,beforeRestore,'restore waits for the explicit confirmation');
  await ui.locator('#rf-library-dialog-confirm').click();await settled(()=>operations.filter(op=>op.operation==='restore').length===beforeRestore+1);
  assert.equal(operations.filter(op=>op.operation==='restore').at(-1).cardId,phase);
  await ui.locator('[data-b-action="restore"]:not([disabled])').waitFor();await page.screenshot({path:path.join(evidence,'building-play-mode-restore.png'),fullPage:true});
  await click('mode');await settled(()=>recordingCard===phase);
  let reloadCount=operations.filter(op=>op.operation==='reload').length;
  await click('reload');await settled(()=>operations.filter(op=>op.operation==='reload').length===reloadCount+1);await ui.locator('[data-b-action="reload"]:not([disabled])').waitFor();
  assert.equal(recordingCard,phase,'Reload keeps the edited card');assert.equal(entries[0].enabled,true);
  await click('mode');await settled(()=>previewCard===phase&&!recording);assert.equal(entries[0].enabled,true);assert.equal(await ui.locator('[data-b-action="mode"]').isDisabled(),false);await click('resume');await settled(()=>!previewScene);assert.equal(entries[0].enabled,true,'exit only clears personal mode');
  await click('original');await settled(()=>editingOriginal);assert.equal(await ui.locator('[data-b-action="original"]').isDisabled(),true);assert.match(await ui.locator('.rf-b-game-actions .rf-secondary').textContent(),/仅自己绕过建筑规则/);await click('resume');await settled(()=>!editingOriginal);await click('publish');await settled(()=>!entries[0].published);assert.equal(await ui.locator('[data-b-action="publish"]').textContent(),'应用到游戏');await click('publish');await settled(()=>entries[0].published);await click('enable');await settled(()=>!entries[0].enabled);assert.equal(await ui.locator('[data-b-action="enable"]').textContent(),'开启');
  reloadCount=operations.filter(op=>op.operation==='reload').length;await click('reload');await settled(()=>operations.filter(op=>op.operation==='reload').length===reloadCount+1);await ui.locator('[data-b-action="reload"]:not([disabled])').waitFor();assert.equal(entries[0].enabled,false,'Reload preserves disabled building state');
  const inner=page.frames().find(f=>f!==page.mainFrame());
  const copy=()=>page.frames().find(f=>f!==page.mainFrame()).evaluate(()=>{const data=new DataTransfer();document.dispatchEvent(new ClipboardEvent('copy',{clipboardData:data,bubbles:true,cancelable:true}));return data.getData('text/plain');});
  const paste=text=>page.frames().find(f=>f!==page.mainFrame()).evaluate(text=>{const data=new DataTransfer();data.setData('text/plain',text);document.dispatchEvent(new ClipboardEvent('paste',{clipboardData:data,bubbles:true,cancelable:true}));},text);
  const clip=await copy();assert.equal(JSON.parse(clip).kind,'nodes');const payload=JSON.parse(clip);assert.deepEqual(payload.scene.phases.map(p=>p.id),[phase]);assert.equal(payload.scene.flow.checks.length,0);assert.equal(payload.scene.flow.links.length,0);await paste(clip);await settled(()=>scene().phases.length===2&&!scene().pendingCopy);
  const duplicate=scene().phases[1].id;assert.equal(entries[0].cards[duplicate],8);assert.ok(operations.some(op=>op.operation==='clone'&&op.copies[0].from===phase&&op.copies[0].to===duplicate));assert.equal(entries[0].enabled,false,'copy never uploads or enables');
  await ui.locator('[data-b-phase-field="name"]').fill('1300 年');await select(check);await settled(()=>scene().phases[1].name==='1300 年');assert.notEqual(scene().phases[0].name,'1300 年');
  await child(check,'0');const cond=await copy();await paste(cond);await settled(()=>scene().flow.checks[0].conditions.length===2);
  await page.keyboard.press('Backspace');await settled(()=>scene().flow.checks[0].conditions.length===1);await page.keyboard.press('Backspace');assert.equal(scene().flow.checks.length,1);
  await click('fit');await select(check);await ui.locator('[data-b-fold="'+check+'"]').click();await settled(()=>scene().editor.cards[check].collapsed);assert.equal(await ui.locator('[data-b-node="'+check+'"] [data-b-child]').count(),0);await ui.locator('[data-b-fold="'+check+'"]').click();
  await child(check,'0');await ui.locator('[data-b-condition="0"][data-b-key="value"]').fill('1300');await select(duplicate);await settled(()=>scene().flow.checks[0].conditions[0].value===1300);
  const old=scene().editor.cards[duplicate],head=await ui.locator('[data-b-node="'+duplicate+'"] > .rf-c-node-head').boundingBox();await page.mouse.move(head.x+25,head.y+15);await page.mouse.down();await page.mouse.move(head.x+55,head.y+40,{steps:5});await page.mouse.up();await settled(()=>scene().editor.cards[duplicate].x>old.x);
  const savedPosition=structuredClone(scene().editor.cards[duplicate]),camera=structuredClone(scene().editor.camera);await page.mouse.move(head.x+25,head.y+15);await page.mouse.down({button:'middle'});await page.mouse.move(head.x+60,head.y+30,{steps:4});await page.mouse.up({button:'middle'});await settled(()=>scene().editor.camera.x!==camera.x);assert.equal(await ui.locator('[data-b-node].selected').getAttribute('data-b-node'),duplicate);
  await click('fit');
  // Select a wire, then drag its destination handle to a different building.
  const wireId=scene().flow.links.find(e=>e.to===phase).id;
  const line=ui.locator('[data-b-edge="'+wireId+'"]');await line.evaluate(el=>{el.dispatchEvent(new PointerEvent('pointerdown',{bubbles:true,button:0,pointerId:1,clientX:0,clientY:0}));el.dispatchEvent(new PointerEvent('pointerup',{bubbles:true,button:0,pointerId:1}));});
  const end=await ui.locator('[data-b-edge-end="'+wireId+'"][data-b-end="to"]').boundingBox(),dest=await ui.locator('[data-b-port="in"][data-b-owner="'+duplicate+'"]').boundingBox();
  await page.mouse.move(end.x+end.width/2,end.y+end.height/2);await page.mouse.down();await page.mouse.move(dest.x+dest.width/2,dest.y+dest.height/2,{steps:5});await page.mouse.up();await settled(()=>scene().flow.links.some(e=>e.id===wireId&&e.to===duplicate));
  await ui.locator('[data-b-edge="'+wireId+'"]').evaluate(el=>{el.dispatchEvent(new PointerEvent('pointerdown',{bubbles:true,button:0,pointerId:1}));el.dispatchEvent(new PointerEvent('pointerup',{bubbles:true,button:0,pointerId:1}));});await page.keyboard.press('Backspace');await settled(()=>scene().flow.links.length===1);assert.equal(scene().phases.length,2);
  await connect(check,phase);await settled(()=>scene().flow.links.length===2);
  await select(duplicate);await ui.locator('[data-b-node="'+duplicate+'"] > .rf-c-node-head').click({button:'right'});await ui.locator('[role="menu"]').waitFor();assert.equal(await ui.locator('[data-c-menu="b-copy"]').count(),1);await page.keyboard.press('Escape');
  await select(phase);failClone=true;await paste(await copy());await settled(()=>!!scene().pendingCopy);await ui.locator('.rf-b-message').filter({hasText:'模拟复制失败'}).waitFor();assert.equal(await ui.locator('[data-b-action="publish"]').isDisabled(),false,'withdraw remains available even if new draft is invalid');assert.equal(await ui.locator('[data-b-action="mode"]').isDisabled(),true);
  failClone=false;await click('copy-retry');await settled(()=>!scene().pendingCopy);
  await click('fit');const stage=await ui.locator('#rf-b-canvas-stage').boundingBox();await page.keyboard.down('Control');await page.mouse.move(stage.x+3,stage.y+3);await page.mouse.down();await page.mouse.move(stage.x+stage.width-3,stage.y+stage.height-3,{steps:5});await page.mouse.up();await page.keyboard.up('Control');assert.equal(await ui.locator('[data-b-node].selected').count(),5);
  await ui.locator('#rf-database').click();await ui.locator('[data-variable="'+world+'"]').click();await ui.locator('[data-usage]').filter({hasText:'中庭'}).first().click();await ui.locator('[data-b-condition="0"]').first().waitFor();
  await click('fit');await page.screenshot({path:path.join(evidence,'building-canvas-dark-20261015.png'),fullPage:true});
  await page.reload();await ui.locator('#rf-buildings-view').waitFor();await ui.locator('.rf-b-game-actions .rf-secondary').filter({hasText:'已关闭'}).waitFor();assert.deepEqual(scene().editor.cards[duplicate],savedPosition);assert.equal(scene().flow.checks[0].conditions[0].value,1300);
  await page.emulateMedia({colorScheme:'light'});await ui.locator('#rf-scale').selectOption('compact');await page.screenshot({path:path.join(evidence,'building-canvas-light-20261015.png'),fullPage:true});
  // A later-created building can be the entry; the former first card can be downstream.
  for(const edge of [...scene().flow.links]){await ui.locator('[data-b-edge="'+edge.id+'"]').evaluate(el=>{el.dispatchEvent(new PointerEvent('pointerdown',{bubbles:true,button:0,pointerId:1}));el.dispatchEvent(new PointerEvent('pointerup',{bubbles:true,button:0,pointerId:1}));});await page.keyboard.press('Backspace');}
  await click('fit');await connect(phase,check);await connect(check,'root');await settled(()=>scene().flow.links.length===2&&scene().flow.links.some(e=>e.to==='root'));
  assert.match(await ui.locator('[data-b-node="'+phase+'"] .rf-b-card-foot').innerText(),/起始建筑/);assert.doesNotMatch(await ui.locator('[data-b-node="root"] .rf-b-card-foot').innerText(),/起始建筑/);
  await child(phase,'range');await page.screenshot({path:path.join(evidence,'building-p82-two-points-any-entry.png'),fullPage:true});
  await select('root');const rootClip=await copy();assert.equal(JSON.parse(rootClip).kind,'nodes');assert.deepEqual(JSON.parse(rootClip).nodes,['root']);const beforeCards=scene().phases.length;await paste(rootClip);await settled(()=>scene().phases.length===beforeCards+1&&!scene().pendingCopy);assert.equal(state.privateContent.studio.buildingScenes.length,1,'copying the first card never duplicates the whole board');assert.equal(scene().flow.checks.length,1);assert.ok(operations.some(op=>op.operation==='clone'&&op.copies.some(c=>c.from==='base'&&c.to!=='base')));
  await click('fit');await select('root');await click('mode');await settled(()=>recordingCard==='base');
  await ui.locator('[data-b-action="read"]:not([disabled])').waitFor();await select('root');failDelete=true;await page.keyboard.press('Backspace');await ui.locator('.rf-b-message').filter({hasText:'模拟删除失败'}).waitFor();assert.notEqual(scene().rootRemoved,true,'failed runtime deletion keeps the UI card');assert.equal(recordingCard,'base');
  failDelete=false;await select('root');await page.keyboard.press('Backspace');await settled(()=>scene().rootRemoved===true);assert.equal(recording,'','deleting an active card exits editing');assert.ok(operations.some(op=>op.operation==='delete'&&op.cardIds.includes('base')));assert.equal(await ui.locator('[data-b-node="root"]').count(),0);assert.equal(state.privateContent.studio.buildingScenes.length,1);assert.equal(scene().phases.length,beforeCards+1);await page.reload();await ui.locator('#rf-buildings-view').waitFor();assert.equal(await ui.locator('[data-b-node="root"]').count(),0,'deleted first card stays deleted');
  await ui.locator('[data-c-nav="building-library"]').first().click();const key='building:'+scene().id;await ui.locator('.rf-library [data-c-nav="library"]').click();assert.equal(await ui.locator('.rf-content-tile[data-c-content-key^="building:"]').count(),0);assert.equal(await ui.locator('#rf-new-kind option[value="building"]').count(),0);await ui.locator('.rf-library [data-c-nav="building-library"]').click();await ui.locator('.rf-content-tile[data-c-content-key="'+key+'"]').waitFor();assert.equal(await ui.locator('.rf-library [data-c-nav="building-library"]').count(),1);assert.equal(await ui.locator('.rf-content-tile:not([data-c-content-key^="building:"])').count(),0);await ui.locator('[data-c-folder-action="new"]').first().click();await ui.locator('#rf-library-dialog-input').fill('建筑场景');await ui.locator('#rf-library-dialog-confirm').click();await settled(()=>state.privateContent.studio.canvas.folders.some(f=>f.name==='建筑场景'));const folder=state.privateContent.studio.canvas.folders.find(f=>f.name==='建筑场景').id;
  await ui.locator('[data-c-folder="all"]').click();await ui.locator('.rf-content-tile [data-c-move="'+key+'"]').selectOption(folder);await settled(()=>state.privateContent.studio.canvas.folderAssignments[key]===folder);await page.screenshot({path:path.join(evidence,'building-p85-library-layout.png'),fullPage:true});await ui.locator('.rf-content-tile[data-c-content-key="'+key+'"] [data-c-library-action="open"]').click();await ui.locator('#rf-buildings-view').waitFor();await click('fit');await select(phase);await page.screenshot({path:path.join(evidence,'building-p85-separate-editor.png'),fullPage:true});
  assert.equal(await ui.locator('#rf-b-context [data-c-move]').inputValue(),folder,'building folder label stays in sync');
  await ui.locator('[data-c-nav="building-library"]').first().click();await ui.locator('.rf-content-tile[data-c-content-key="'+key+'"]').click({button:'right'});await ui.locator('[data-c-menu="content:duplicate"]').click();await settled(()=>state.privateContent.studio.buildingScenes.length===2&&!state.privateContent.studio.buildingScenes[1].pendingCopy);
  const duplicated=state.privateContent.studio.buildingScenes[1];assert.equal(duplicated.rootRemoved,true);assert.equal(duplicated.phases.length,scene().phases.length);assert.equal(duplicated.flow.checks.length,1);assert.equal(await ui.locator('[data-b-node="root"]').count(),0);assert.equal(state.privateContent.studio.canvas.folderAssignments['building:'+duplicated.id],folder);
  await ui.locator('[data-c-nav="building-library"]').first().click();await ui.locator('.rf-content-tile[data-c-content-key="building:'+duplicated.id+'"]').click({button:'right'});await ui.locator('[data-c-menu="content:delete"]').click();await ui.locator('#rf-library-dialog-confirm').click();await settled(()=>state.privateContent.studio.buildingScenes.length===1);assert.ok(operations.some(op=>op.operation==='delete'&&op.all&&op.sceneId===duplicated.id));assert.ok(!entries.some(e=>e.id===duplicated.id));await ui.locator('.rf-content-tile[data-c-content-key="'+key+'"] [data-c-library-action="open"]').click();await click('fit');await select(phase);
  await page.frames().find(f=>f!==page.mainFrame()).evaluate(()=>{window.openai.setWidgetState=undefined;});const captures=operations.filter(op=>op.operation==='capture').length;await click('capture');await ui.locator('.rf-b-message').filter({hasText:'草稿未保存'}).waitFor();assert.equal(operations.filter(op=>op.operation==='capture').length,captures);
  assert.deepEqual(errors,[]);fs.writeFileSync(path.join(evidence,'result.json'),JSON.stringify({passed:true,checks:['independent per-card gameplay mode','restore confirmation and selected-card request','automatic read preserves card/wire/inspector DOM','focused and unfocused field retention','stable idle status and buttons','user action queued during automatic read','scan/upload progress','edit/view/exit modes','graph/connect/rewire/delete','ranges, subcards, clipboard and server content clone','copy failure and retry','reload and themes','failed save never sent'],errors},null,2));console.log('BUILDING_SCENES_BROWSER_PASS stable background polls and queued actions, real graph/connect/rewire/delete, independent ranges, explicit blank/import/edit target, server content clone, copy failure guard/retry, subcards/drag/pan/marquee/clipboard, references, reload, themes, failed save never sent');
 }catch(error){console.error('BUILDING_UI_DIAGNOSTICS',JSON.stringify({errors,operations:operations.slice(-10),live:await page?.frames().find(f=>f!==page.mainFrame())?.evaluate(()=>({status:document.querySelector('#rf-b-status')?.textContent,buttons:[...document.querySelectorAll('[data-b-action]')].map(b=>({action:b.dataset.bAction,disabled:b.disabled}))})).catch(()=>null)}));await page?.screenshot({path:path.join(evidence,'building-scenes-ui-failure.png'),fullPage:true});throw error;}
 finally{releaseRead?.();await browser?.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
