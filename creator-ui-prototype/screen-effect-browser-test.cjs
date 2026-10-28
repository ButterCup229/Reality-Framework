// Isolated mock bridge. No real world, playing client, or external network.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http'),crypto=require('node:crypto');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json')),make=(id,type,extra)=>({id,type,name:id,x:0,y:0,...extra});
seed.view='canvas';seed.objects=[];seed.variables.push({id:'screen:power',name:'屏幕强度测试值',domain:'player',initial:0});
seed.canvas=require('./features/workspace/project-model.cjs').canvas([{id:'screen-test',name:'屏幕效果测试',kind:'player',scope:'event',enabled:false,values:{},camera:{x:20,y:20,zoom:1},nodes:[make('root','object',{kind:'player',props:{},slots:[],values:{}})],edges:[]}]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;const errors=[],blobs=new Map(),chunks=new Map();
(async()=>{let browser;const server=http.createServer(async(req,res)=>{try{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer screen-test');res.setHeader('Content-Type','application/json');if(req.url==='/api/rules'){res.end(JSON.stringify({revision:0,rules:[]}));return;}
 let raw='';for await(const c of req)raw+=c;const body=raw?JSON.parse(raw):null;
 if(req.url==='/api/media'){if(body.operation==='read'){const bytes=blobs.get(body.hash);assert.ok(bytes);res.end(JSON.stringify({parts:1,data:bytes.toString('base64')}));return;}
  const parts=body.part===0?[]:chunks.get(body.hash);assert.equal(parts.length,body.part);parts.push(Buffer.from(body.data,'base64'));chunks.set(body.hash,parts);const complete=body.part+1===body.parts;if(complete){const bytes=Buffer.concat(parts);assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'),body.hash);blobs.set(body.hash,bytes);}res.end(JSON.stringify({complete}));return;}
 if(req.url==='/api/skin-preview'){res.end(JSON.stringify({available:false,models:[],players:[],message:'isolated test'}));return;}
 assert.equal(req.url,'/api/state','no publication or real-game access');if(req.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}res.end(JSON.stringify({state,revision,format:1}));
 }catch(e){errors.push(e.message);res.statusCode=500;res.end(e.message);}});await new Promise(r=>server.listen(0,'127.0.0.1',r));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1650,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());const page=await context.newPage();page.setDefaultTimeout(15000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#screen-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector'),current=()=>state.privateContent.studio.canvas.boards[0];
  const stage=await ui.locator('#rf-canvas-stage').boundingBox();await page.mouse.click(stage.x+400,stage.y+100,{button:'right'});assert.equal(await ui.locator('[data-c-menu="add:screen"]').count(),0);await ui.locator('[data-c-menu="add:media"]').click();await page.waitForTimeout(600);
  const owner=current().nodes.find(n=>n.name==='视听卡');assert.ok(owner?.emptyEffect,JSON.stringify({errors,revision}));assert.equal(owner.draftChildren.length,1);assert.equal(await inspector.locator('[data-c-field="effect"]').count(),0);
  await inspector.locator('[data-c-draft-select]').click();assert.deepEqual(await inspector.locator('[data-c-draft-kind] option').allTextContents(),['请选择…','音频','视频','图片','语音控制 · Simple Voice Chat','屏幕效果 · 暗角','屏幕效果 · 透明图片覆盖']);await inspector.locator('[data-c-draft-kind]').selectOption('screen:vignette');
  await inspector.locator('[data-c-field="screenDriver"]').selectOption('value');await inspector.locator('[data-c-field="screenRef"]').selectOption('screen:power');
  for(const [key,value]of [['screenInputFrom','-20'],['screenInputTo','80'],['screenStrengthFrom','0.2'],['screenStrengthTo','0.9']]){await inspector.locator('[data-c-field="'+key+'"]').fill(value);await inspector.locator('[data-c-field="'+key+'"]').press('Tab');}
  await inspector.locator('[data-c-field="screenMotion"]').selectOption('breathe');await inspector.locator('[data-c-field="screenPeriod"]').fill('6');await inspector.locator('[data-c-field="screenPeriod"]').press('Tab');await page.waitForTimeout(650);
  assert.equal(current().nodes.find(n=>n.id===owner.id).screenRef,'screen:power');assert.equal(current().nodes.find(n=>n.id===owner.id).screenPeriod,6);
  await page.reload();await ui.locator('[data-c-node="'+owner.id+'"] [data-c-effect-select]').click();assert.equal(await inspector.locator('[data-c-field="screenInputTo"]').inputValue(),'80');assert.equal(await inspector.locator('[data-c-field="screenMotion"]').inputValue(),'breathe');
  await page.screenshot({path:path.join(__dirname,'../reality-framework-next/evidence/media-p79/screen-effects.png'),fullPage:true});
  await inspector.locator('[data-c-effect-add]').click();await inspector.locator('[data-c-draft-kind]').selectOption('screen:image');assert.equal(await inspector.locator('[data-c-media-import]').count(),1);assert.equal(await inspector.locator('[data-c-field="mediaMode"]').count(),0,'no media queue in screen effect');
  const chooser=page.waitForEvent('filechooser');await inspector.locator('[data-c-media-import]').click();await(await chooser).setFiles(path.join(__dirname,'../reality-framework-next/evidence/media-p79/converted-image.rfmedia'));
  for(let i=0;i<100&&!current().nodes.some(n=>n.screenType==='image'&&n.mediaHash);i++)await page.waitForTimeout(100);assert.ok(current().nodes.some(n=>n.screenType==='image'&&n.mediaHash));
  await inspector.locator('[data-c-field="screenMode"]').selectOption('timed');await inspector.locator('[data-c-field="screenDuration"]').fill('3');await inspector.locator('[data-c-field="screenDuration"]').press('Tab');await page.waitForTimeout(600);
  assert.equal(current().nodes.filter(n=>n.effect==='screen').length,2);await inspector.locator('[data-c-effect-remove]').last().click();await inspector.locator('[data-c-effect-remove]').click();await page.waitForTimeout(600);assert.ok(current().nodes.find(n=>n.id===owner.id).emptyEffect,'deleting every screen child keeps main card');assert.deepEqual(errors,[]);
  console.log('SCREEN_EFFECT_BROWSER_PASS media parent, screen subcards, numeric binding, breath settings, autosave/reload, image import, timed mode, child deletion');
 }finally{await browser?.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
