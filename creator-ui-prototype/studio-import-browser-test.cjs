// Isolated draft store only. Never connect to a game, publish rules or generate items.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const T=require('./features/content/studio-transfer.cjs'),seed=structuredClone(require('./studio-seed.json'));seed.view='library';seed.libraryFolder='all';
const imported=T.exportConfig(seed),ref=imported.variables.find(v=>v.domain==='player').id;
Object.assign(imported.variables.find(v=>v.id===ref),{name:'导入的理智',min:0,max:100,playerVisible:false});
imported.canvas.folders=[{id:'import-folder',name:'导入文件夹'}];imported.canvas.folderAssignments={'object:fruit':'import-folder'};
imported.assets=[{id:'import-png',kind:'texture',name:'一像素贴图',width:1,height:1,data:'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aJr8AAAAASUVORK5CYII='}];
imported.canvas.boards.push({id:'import-rule',name:'导入规则',kind:'player',enabled:false,values:{},camera:{x:10,y:10,zoom:.75},nodes:[
 {id:'i-player',type:'object',name:'玩家',kind:'player',entry:true,skinCard:false,props:{},values:{},slots:[],x:20,y:20},
 {id:'i-event',type:'trigger',name:'吃完',event:'eat',x:280,y:20},
 {id:'i-output',type:'effect',name:'理智增加',effect:'add',target:'actor',ref,value:1,text:'',enabled:true,color:'#ffffff',x:540,y:20}
],edges:[{id:'ie1',from:'i-player',to:'i-event',port:'next'},{id:'ie2',from:'i-event',to:'i-output',port:'next'}]});
let state={privateContent:{studio:seed},modelContent:{}},revision=0,rejectSaves=false;const errors=[],requests=[];
(async()=>{
 let browser,page;const server=http.createServer(async(req,res)=>{
  requests.push(req.method+' '+req.url);
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
  if(req.url==='/favicon.ico'){res.statusCode=204;res.end();return;}
  if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
  assert.equal(req.url,'/api/state','must not call publication, give, backup or live-value APIs');assert.equal(req.headers.authorization,'Bearer file-import');
  if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;if(rejectSaves){res.statusCode=409;res.end('test save conflict');return;}const request=JSON.parse(raw);assert.equal(request.revision,revision);state=request.state;revision++;}
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1020}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.emulateMedia({colorScheme:'dark'});await page.goto(url+'/#file-import');
  const ui=page.frameLocator('#codex-visualization'),dialog=ui.locator('#rf-import-dialog');await ui.locator('[data-c-import]').waitFor();
  const doc=()=>page.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState.privateContent.studio);
  const open=()=>ui.locator('[data-c-import]:visible').first().click(),choose=async raw=>{await dialog.locator('[data-import-file]').setInputFiles({name:'reality-canvas.json',mimeType:'application/json',buffer:Buffer.from(typeof raw==='string'?raw:JSON.stringify(raw))});};
  const before=await doc();await open();await choose(imported);await dialog.locator('[data-import-preview]').getByText(/新增/).waitFor();assert.equal(await dialog.locator('[data-import-apply]').isDisabled(),true);await page.keyboard.press('Backspace');assert.deepEqual(await doc(),before,'preview and keyboard do not mutate the draft');await dialog.locator('[data-import-cancel]').click();assert.deepEqual(await doc(),before,'cancel leaves the draft unchanged');
  await open();await choose('{broken JSON');await dialog.locator('[data-import-error]').getByText(/无法读取 JSON/).waitFor();assert.equal(await dialog.locator('[data-import-apply]').isDisabled(),true);assert.deepEqual(await doc(),before);
  await choose(imported);await dialog.locator('[data-import-preview]').getByText(/新增/).waitFor();await dialog.locator('[data-import-overwrite]').check();await page.screenshot({path:path.join(__dirname,'../reality-framework-next/evidence/studio-import-20261014.png'),fullPage:true});await dialog.locator('[data-import-apply]').click();await dialog.waitFor({state:'detached'});
  let saved=state.privateContent.studio;assert.equal(saved.canvas.boards.length,seed.canvas.boards.length+1);assert.equal(saved.variables.find(v=>v.id===ref).name,'导入的理智');assert.equal(saved.variables.find(v=>v.id===ref).playerVisible,false);assert.equal(saved.variables.find(v=>v.id===ref).max,100);assert.equal(saved.assets[0].data,imported.assets[0].data);assert.equal(saved.canvas.folderAssignments['object:fruit'],'import-folder');assert.equal(saved.canvas.boards.find(b=>b.form==='ground').inheritBoardId,seed.canvas.boards.find(b=>b.form==='ground').inheritBoardId);assert.deepEqual(saved.values,seed.values);assert.equal(saved.canvas.boards.find(b=>b.id==='import-rule').enabled,false);
  const missing=structuredClone(imported);missing.canvas.boards[1].inheritBoardId='missing';await open();await choose(missing);await dialog.locator('[data-import-error]').getByText(/缺失的流程/).waitFor();assert.equal(await dialog.locator('[data-import-apply]').isDisabled(),true);await dialog.locator('[data-import-cancel]').click();
  await page.reload();await ui.locator('[data-c-import]').waitFor();assert.equal((await doc()).variables.find(v=>v.id===ref).name,'导入的理智');
  await ui.locator('[data-c-open-board="import-rule"]').first().click();await ui.locator('#rf-canvas-stage').waitFor();assert.equal(await ui.locator('.rf-c-context [data-c-import]').count(),1);
  const downloadEvent=page.waitForEvent('download');await ui.locator('[data-c-action="export"]').click();const download=await downloadEvent,stream=await download.createReadStream(),chunks=[];for await(const chunk of stream)chunks.push(chunk);const reexported=JSON.parse(Buffer.concat(chunks).toString('utf8'));
  assert.equal(reexported.format,'reality-canvas-project');assert.equal(reexported.objects.length,saved.objects.length);assert.ok(reexported.canvas.boards.some(b=>b.id==='import-rule'));assert.equal(T.parse(JSON.stringify(reexported)).objects.length,saved.objects.length);
  // A failed save must not report success or overwrite the server's original draft.
  const oldServer=structuredClone(state);rejectSaves=true;const conflict=structuredClone(reexported);conflict.variables.find(v=>v.id===ref).name='未保存的修改';await open();await choose(conflict);await dialog.locator('[data-import-preview]').getByText(/新增/).waitFor();await dialog.locator('[data-import-overwrite]').check();await dialog.locator('[data-import-apply]').click();await dialog.locator('[data-import-error]').getByText(/保存尚未确认/).waitFor();assert.deepEqual(state,oldServer);assert.equal(await dialog.locator('[data-import-apply]').isDisabled(),true);
  assert.deepEqual(errors,[]);assert.ok(!requests.some(r=>/\/api\/(publish|give|variables|backups|instance)/.test(r)));
  console.log('STUDIO_IMPORT_BROWSER_PASS library/canvas entry, preview/cancel, explicit conflict consent, bad JSON/reference rejection, bounds/visibility/assets/folder/ground roundtrip, autosave/reload/export, save-failure report, no live-world mutation');
 }catch(e){console.error('STUDIO_IMPORT_ERRORS',errors);await page?.screenshot({path:path.join(__dirname,'../reality-framework-next/evidence/studio-import-failure.png'),fullPage:true});throw e;}
 finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(e=>{console.error(e);process.exitCode=1;});
