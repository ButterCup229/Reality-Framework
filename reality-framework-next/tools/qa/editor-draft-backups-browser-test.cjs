// Isolated headless Chromium; all game endpoints are a local test double, never a play world.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const root=path.resolve(__dirname,'../..'),uiRoot=path.resolve(root,'../creator-ui-prototype');
const seed=structuredClone(require(path.join(uiRoot,'studio-seed.json')));
seed.view='database';seed.dbDomain='all';seed.variableId='player.sanity';
for(const name of ['free','domain']){seed.variables.push({id:'player.'+name,name:'测试 '+name,domain:'player',initial:2,playerVisible:true});seed.values['player.'+name]=2;seed.otherValues['player.'+name]=3;}
let state={privateContent:{studio:seed},modelContent:{}},revision=0,denySave=false;
const calls=[],records=[],live={definitions:seed.variables.map(v=>({...v,id:'reality:'+v.id})),players:[{id:'qa-player',name:'测试玩家',values:{'reality:player.sanity':30},effectiveValues:{'reality:player.sanity':30}}],self:'qa-player',world:{},item:{},held:'空手'};
const mutationCount=()=>calls.filter(c=>c.path==='/api/variables'&&c.body.operation!=='read').length;
async function poll(check){const end=Date.now()+12000;while(Date.now()<end){if(await check())return;await new Promise(r=>setTimeout(r,40));}assert.fail('timed out: '+check.toString());}
(async()=>{
 const html=fs.readFileSync(path.join(root,'versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')),standalone=fs.readFileSync(path.join(uiRoot,'index.html'));
 const server=http.createServer(async(req,res)=>{
  if(req.url==='/'||req.url==='/standalone'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(req.url==='/'?html:standalone);return;}
  if(req.headers.authorization!=='Bearer draft-qa'){res.writeHead(403);res.end('Forbidden');return;}
  let raw='';for await(const part of req)raw+=part;const body=raw?JSON.parse(raw):null;calls.push({path:req.url,method:req.method,body});res.setHeader('Content-Type','application/json');
  if(req.url==='/api/state'){
   if(req.method==='PUT'){if(denySave||body.revision!==revision){res.writeHead(409);res.end('草稿冲突，原保存保留');return;}state=body.state;revision++;}
   res.end(JSON.stringify({state,revision,format:1}));return;
  }
  if(req.url==='/api/rules'){res.end(JSON.stringify({revision:0,rules:[]}));return;}
  if(req.url==='/api/variables'){
   if(body.operation!=='read')assert.equal(body.revision,revision);
   if(body.operation==='publish')live.definitions=state.privateContent.studio.variables.map(v=>({...v,id:'reality:'+v.id}));
   if(body.operation==='set')live.players[0].values[body.variable]=live.players[0].effectiveValues[body.variable]=body.value;
   res.end(JSON.stringify({...live,message:body.operation==='read'?'已读取游戏数值':body.operation==='publish'?'数值库已发布；未自动给予玩家或世界数值':'已应用游戏数值'}));return;
  }
  if(req.url==='/api/backups'){
   let result;
   if(body.operation==='create'){assert.equal(body.revision,revision);const createdAt=Date.now(),id=createdAt+'-'+records.length;const row={id,createdAt,bytes:JSON.stringify(state).length,backup:{state:structuredClone(state),revision,format:1}};records.unshift(row);result={entry:{id,createdAt,bytes:row.bytes}};}
   else if(body.operation==='read')result={backup:records.find(row=>row.id===body.backupId).backup};
   else result={entries:records.map(({backup,...row})=>row)};
   res.end(JSON.stringify(result));return;
  }
  if(req.url==='/api/diagnostics'){res.end(JSON.stringify({available:true,tick:0,total:0,pending:0,failed:0,uncertain:0,omitted:0,rows:[]}));return;}
  res.writeHead(404);res.end('Not found');
 });
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));const origin='http://127.0.0.1:'+server.address().port;
 let browser;
 try{browser=await chromium.launch({headless:true,channel:'msedge',args:['--disable-gpu']});for(const embedded of [false,true]){
  const context=await browser.newContext({viewport:{width:1650,height:1100}});await context.route(/^https?:\/\//,route=>route.request().url().startsWith(origin)?route.continue():route.abort());
  if(!embedded)await context.addInitScript(initial=>{if(window!==window.top)return;const key='reality:studio-v4:'+JSON.stringify([location.pathname,location.search]);if(!localStorage.getItem(key))localStorage.setItem(key,JSON.stringify(initial));},{privateContent:{studio:seed},modelContent:{}});
  const page=await context.newPage(),errors=[];page.setDefaultTimeout(12000);page.on('pageerror',e=>errors.push(e.message));
  await page.goto(origin+(embedded?'/#draft-qa':'/standalone'));const ui=page.frameLocator('#codex-visualization');
  const saved=async()=>embedded?state.privateContent.studio:await page.evaluate(()=>JSON.parse(localStorage.getItem('reality:studio-v4:'+JSON.stringify([location.pathname,location.search]))).privateContent.studio);
  const row=id=>ui.locator('[data-variable="'+id+'"]');
  async function remove(id){await row(id).click({button:'right'});await ui.getByRole('menuitem',{name:'删除数值草稿…'}).click();}
  await row('player.domain').click();assert.equal(await ui.locator('#rf-var-domain').isDisabled(),false);await ui.locator('#rf-var-domain').selectOption('world');
  await poll(async()=>{const m=await saved();return m.variables.find(v=>v.id==='player.domain').domain==='world'&&!Object.hasOwn(m.values,'player.domain')&&!Object.hasOwn(m.otherValues,'player.domain');});
  await ui.locator('[data-db-domain="all"]').first().click();await remove('player.free');await ui.locator('#rf-library-dialog-confirm').click();
  await poll(async()=>{const m=await saved();return !m.variables.some(v=>v.id==='player.free')&&!Object.hasOwn(m.values,'player.free')&&!Object.hasOwn(m.otherValues,'player.free');});
  await ui.locator('#rf-undo').click();await row('player.free').waitFor();
  await remove('player.sanity');await ui.locator('#rf-library-dialog-title').filter({hasText:'请先处理卡片引用'}).waitFor();
  assert.ok(await ui.locator('#rf-library-dialog .rf-usage').count()>0);assert.ok((await saved()).variables.some(v=>v.id==='player.sanity'));
  await ui.locator('#rf-library-dialog .rf-usage').first().click();await ui.locator('#rf-database').click();await row('player.sanity').click();
  await ui.locator('#rf-var-player-visible').uncheck();await poll(async()=>(await saved()).variables.find(v=>v.id==='player.sanity').playerVisible===false);
  assert.equal(mutationCount(),0);assert.equal(live.players[0].values['reality:player.sanity'],30);
  if(embedded){
   assert.equal(await page.locator('body > details').count(),0);assert.equal(await page.locator('body > [role=alert]').isVisible(),false);
   await ui.locator('[data-db-values="publish"]').click();assert.equal(mutationCount(),0);await ui.locator('#rf-library-dialog-confirm').click();await poll(()=>mutationCount()===1);
   assert.equal(live.definitions.find(v=>v.id==='reality:player.sanity').playerVisible,false);
   await ui.locator('#rf-database-values [role=status]').filter({hasText:'数值库已发布'}).waitFor();
   await ui.locator('[data-db-operation] summary').click();await ui.locator('[data-db-proposal="operation"]').selectOption('set');await ui.locator('[data-db-proposal="value"]').fill('12');await ui.locator('[data-db-proposal="value"]').press('Tab');
   await poll(async()=>(await saved()).variableProposal?.value===12);assert.equal(live.players[0].values['reality:player.sanity'],30);assert.equal(mutationCount(),1);
   await ui.locator('[data-db-publish-operation]').click();await ui.locator('#rf-library-dialog-confirm').click();await poll(()=>live.players[0].values['reality:player.sanity']===12);
   await ui.locator('[data-db-diagnostics]').click();await page.locator('dialog[open]').waitFor();await page.getByRole('button',{name:'关闭运行诊断'}).click();
  }
  // First backup via right-click, second via the toolbar. Both survive reload.
  await ui.locator('#rf-save').click({button:'right'});await ui.getByRole('menuitem',{name:'保存备份记录',exact:true}).click();await ui.locator('#rf-status').filter({hasText:'已保存备份记录'}).waitFor();
  await ui.locator('#rf-var-name').fill('备份后的名字');await ui.locator('#rf-var-name').press('Tab');await poll(async()=>(await saved()).variables.find(v=>v.id==='player.sanity').name==='备份后的名字');
  await ui.locator('#rf-save').click();if(embedded)await poll(()=>records.length===2);else await poll(()=>page.evaluate(()=>new Promise((resolve,reject)=>{const r=indexedDB.open('reality-editor-backups-v1',1);r.onsuccess=()=>{const db=r.result,t=db.transaction('records'),q=t.objectStore('records').count();q.onsuccess=()=>resolve(q.result===2);t.oncomplete=()=>db.close();};r.onerror=reject;})));
  await page.reload();await ui.locator('[data-editor-backups]').click();await ui.locator('[data-backup-restore]').nth(1).waitFor();assert.equal(await ui.locator('[data-backup-restore]').count(),2);
  const beforeRestore=mutationCount();await ui.locator('[data-backup-restore]').nth(1).click();await ui.locator('#rf-library-dialog-confirm').click();await ui.locator('#rf-status').filter({hasText:'已恢复备份为草稿'}).waitFor();
  assert.equal((await saved()).variables.find(v=>v.id==='player.sanity').name,'理智');assert.equal(mutationCount(),beforeRestore);
  await page.reload();await ui.locator('[data-editor-backups]').click();await ui.locator('[data-backup-restore]').nth(2).waitFor();assert.equal(await ui.locator('[data-backup-restore]').count(),3);await ui.locator('[data-backup-close]').click();
  if(embedded){await page.screenshot({path:path.join(root,'evidence/editor-draft-database-p72.png'),fullPage:true});denySave=true;await ui.locator('#rf-var-name').fill('冲突不发布');await ui.locator('#rf-var-name').press('Tab');await page.locator('body > [role=alert]').filter({hasText:'草稿冲突'}).waitFor();await ui.locator('[data-db-values="publish"]').click();await ui.locator('#rf-library-dialog-confirm').click();await ui.locator('#rf-database-values [role=status]').filter({hasText:'未发布'}).waitFor();assert.equal(mutationCount(),beforeRestore);assert.equal((await saved()).variables.find(v=>v.id==='player.sanity').name,'理智');}
  assert.deepEqual(errors,[]);console.log('PASS '+(embedded?'authorized':'standalone')+': silent auto-save, simulation cleanup, real reference guard/location, context deletion+undo, visibility publication separation, timed persistent backups, restore draft only, no page errors');
  await context.close();
 }}finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
