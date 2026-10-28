// Isolated real editor, production events and persistence. Never talks to Minecraft.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence=path.resolve(process.env.APPEARANCE_TEST_REPORT_DIR||path.join(__dirname,'../deliverables/appearance-subcards-fix-20261029'));
const seed=structuredClone(require('./studio-seed.json'));
const object={id:'object',type:'object',name:'外观测试',kind:'item',entry:true,x:20,y:30,props:{appearance:'minecraft:apple',handSkin:'minecraft:apple'},values:{},slots:[]};
const model={id:'model',type:'function',name:'模型',ability:'model',parentId:'object',enabled:false,x:20,y:30,params:{inventory:'mesh'}};
const texture={id:'texture',type:'function',name:'材质',ability:'texture',parentId:'object',enabled:false,x:20,y:30,params:{inventory:'image',held:'$inherit',ground:''}};
const eat={id:'eat',type:'function',name:'食用',ability:'eat',parentId:'object',enabled:false,x:20,y:30,params:{food:6}};
const media=['audio','bgm','video','image','media_control','voice','screen'].map((effect,i)=>({id:'media-'+effect,type:'effect',effect,name:'视听测试',x:360,y:30,enabled:true,color:'#ffffff',target:'actor',ref:'',value:1,text:'',mediaMode:effect==='media_control'?'stop':'replace',mediaChannel:'main',...(i?{effectHostId:'media-audio'}:{}),...(effect==='screen'?{screenType:'vignette'}:{})}));
const board={id:'qa',name:'外观与视听检查',kind:'item',form:'held',enabled:true,values:{},camera:{x:0,y:0,zoom:1},nodes:[object,model,texture,eat,...media],edges:[model,texture,eat].map(n=>({id:'mount-'+n.id,from:object.id,to:n.id,port:'next',mount:true}))};
seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
const positions=Buffer.alloc(36);[0,0,0,1,0,0,0,1,0].forEach((v,i)=>positions.writeFloatLE(v,i*4));
const gltf={asset:{version:'2.0'},scene:0,scenes:[{nodes:[0]}],nodes:[{mesh:0}],meshes:[{primitives:[{attributes:{POSITION:0}}]}],accessors:[{bufferView:0,componentType:5126,count:3,type:'VEC3'}],bufferViews:[{buffer:0,byteLength:36}],buffers:[{byteLength:36,uri:'data:application/octet-stream;base64,'+positions.toString('base64')}]};
seed.assets=[{id:'mesh',name:'三角模型',kind:'model',data:'data:application/octet-stream;base64,'+Buffer.from(JSON.stringify(gltf)).toString('base64')},{id:'image',name:'测试贴图',kind:'texture',width:1,height:1,data:'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII='}];
let saved={state:{privateContent:{studio:seed},modelContent:{}},revision:0};const results=[],errors=[];
(async()=>{let browser;const server=http.createServer(async(req,res)=>{try{
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');return res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));}
  assert.equal(req.headers.authorization,'Bearer isolated-editor');let raw='';for await(const chunk of req)raw+=chunk;
  let result;if(req.url==='/api/state'){if(req.method==='PUT'){const data=JSON.parse(raw);assert.equal(data.revision,saved.revision);saved={state:data.state,revision:saved.revision+1};}result={...saved,format:1};}
  else if(req.url==='/api/rules')result={revision:0,rules:[]};else if(req.url==='/api/skin-preview'||req.url==='/api/render-preview')result={available:false,models:[],players:[],message:'isolated'};else throw Error('Unexpected '+req.url);
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify(result));
 }catch(error){errors.push(error.message);res.statusCode=500;res.end(error.message);}});await new Promise(r=>server.listen(0,'127.0.0.1',r));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const page=await browser.newPage({viewport:{width:1800,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await page.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page.on('pageerror',e=>errors.push(e.message));page.setDefaultTimeout(6000);
  await page.goto(url+'/#isolated-editor');const ui=page.frameLocator('#codex-visualization'),ins=ui.locator('#rf-c-inspector');await ui.locator('#rf-canvas-stage').waitFor();
  const current=()=>page.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0]);
  const select=async id=>{const el=ui.locator(`[data-c-node="${id}"] [data-c-select="${id}"]`).first();await el.click();};
  const openPanel=async id=>{const el=ins.locator(`[data-c-media-panel="${id}"]`);if(!await el.evaluate(n=>n.open))await el.locator(':scope > summary').click();};
  const field=key=>ins.locator(`[data-c-field="${key}"]`);
  const change=async(el,value)=>{await el.fill(value);await el.press('Tab');};
  await select('model');assert.equal(await ins.locator('[data-c-field="enabled"]').count(),0);assert.equal(await ins.locator('[data-c-appearance-role="model"]').count(),1);
  assert.equal(await ins.locator('[data-c-appearance-owner="appearance"]').count(),1);assert.equal(await ins.locator('[data-c-appearance="inventory"] option[value="image"]').count(),0);
  assert.equal(await ins.locator('[data-c-appearance="inventory"] option[value=""]').textContent(),'使用基础模型');
  await ins.locator('[data-asset-library]').click();assert.equal(await ui.locator('[data-asset-use="image"]').count(),0);assert.equal(await ui.locator('[data-asset-use="mesh"]').textContent(),'用作模型');await ui.locator('[data-asset-close]').click();
  await select('model');await change(ins.locator('[data-c-appearance-owner="appearance"]'),'minecraft:diamond');
  assert.equal((await current()).nodes.find(n=>n.id==='texture').params.inventory,'image');await page.screenshot({path:path.join(evidence,'model-card.png')});results.push('model controls and library isolated; changing base model preserves texture');
  await select('texture');assert.equal(await ins.locator('[data-c-appearance-owner]').count(),0);assert.equal(await ins.locator('[data-c-appearance="rotationX"]').count(),0);assert.equal(await ins.locator('[data-c-appearance="inventory"] option[value="mesh"]').count(),0);
  assert.equal(await ins.locator('[data-c-appearance="inventory"] option[value=""]').textContent(),'沿用模型自带材质');
  await ins.locator('[data-asset-library]').click();assert.equal(await ui.locator('[data-asset-use="mesh"]').count(),0);assert.equal(await ui.locator('[data-asset-use="image"]').textContent(),'用作贴图');assert.doesNotMatch(await ui.locator('#rf-asset-library').textContent(),/当前对象不支持/);await ui.locator('[data-asset-close]').click();
  await select('texture');await ins.locator('[data-c-appearance="held"]').selectOption('');await ins.locator('[data-c-appearance="inventory"]').selectOption('');assert.equal((await current()).nodes.find(n=>n.id==='model').params.inventory,'mesh');
  await ins.locator('[data-c-appearance="inventory"]').selectOption('image');await page.screenshot({path:path.join(evidence,'texture-card.png')});results.push('texture controls and library isolated; clearing texture preserves model');
  await select('eat');assert.equal(await ins.locator('[data-c-field="enabled"]').count(),0);assert.ok((await current()).nodes.filter(n=>n.type==='function').every(n=>n.enabled));results.push('legacy object subcards active without extra checkbox');
  await ui.locator('[data-c-node="eat"] [data-c-select="eat"]').first().click({button:'right'});
  await ui.locator('[data-c-menu="copy"]').waitFor();
  assert.equal(await ui.locator('[data-c-menu="toggle-function"]').count(),0);
  await ui.locator('[data-c-menu="copy"]').press('Escape');
  results.push('object subcard context menu has no retired activation switch');
  for(const effect of ['audio','bgm','video','image','media_control','voice','screen']){
    await ui.locator(`#rf-canvas-stage [data-c-effect-select="media-${effect}"]`).click();
    const help=ins.locator('[data-c-media-panel="help"]');assert.equal(await help.evaluate(n=>n.open),false);assert.equal(await ins.locator('[data-c-media-panel="card-settings"]').evaluate(n=>n.open),false);
    if(effect==='audio'){await openPanel('channel');await change(field('mediaChannel'),'scene');assert.equal(await ins.locator('[data-c-media-panel="channel"]').evaluate(n=>n.open),true);await field('mediaGroup').selectOption('card');await page.screenshot({path:path.join(evidence,'media-audio.png')});}
    if(effect==='video'||effect==='image'){await openPanel('layout');await change(field('mediaWidth'),'60');assert.equal((await current()).nodes.find(n=>n.id==='media-'+effect).mediaWidth,60);await ins.locator('[data-c-media-fullscreen]').click();assert.equal((await current()).nodes.find(n=>n.id==='media-'+effect).mediaWidth,100);}
    if(effect==='voice'){await openPanel('voice-distance');await change(ins.locator('[data-c-voice-number="voiceDistance"]'),'0');await openPanel('voice-sound');await change(ins.locator('[data-c-voice-number="voiceInputPitch"]'),'-3.5');await openPanel('voice-players');await change(ins.locator('[data-c-voice-players="voiceSendTo"]'),'Alex');}
    if(effect==='screen'){await openPanel('strength');await field('screenDriver').selectOption('value');assert.equal(await field('screenRef').count(),1);await field('screenDriver').selectOption('fixed');await openPanel('motion');await field('screenMotion').selectOption('breathe');await change(field('screenPeriod'),'3');}
    results.push(effect+' inspector opens, advanced settings fold, help stays separate');
  }
  await page.waitForTimeout(1000);await page.reload();await ui.locator('#rf-canvas-stage').waitFor();const restored=await current();assert.equal(restored.nodes.find(n=>n.id==='object').props.appearance,'minecraft:diamond');assert.equal(restored.nodes.find(n=>n.id==='model').params.inventory,'mesh');assert.equal(restored.nodes.find(n=>n.id==='texture').params.inventory,'image');assert.equal(restored.nodes.find(n=>n.id==='texture').params.held,'');
  assert.equal(restored.nodes.find(n=>n.id==='media-audio').mediaChannel,'scene');assert.equal(restored.nodes.find(n=>n.id==='media-audio').mediaGroup,'card');assert.equal(restored.nodes.find(n=>n.id==='media-voice').voiceDistance,0);assert.equal(restored.nodes.find(n=>n.id==='media-voice').voiceInputPitch,-3.5);assert.equal(restored.nodes.find(n=>n.id==='media-voice').voiceSendTo,'Alex');assert.equal(restored.nodes.find(n=>n.id==='media-screen').screenPeriod,3);results.push('autosave and reload preserve independent appearance and media parameters');
  assert.deepEqual(errors,[]);console.log(JSON.stringify({results,errors},null,2));
 }finally{fs.writeFileSync(path.join(evidence,'browser-results.json'),JSON.stringify({results,errors},null,2));if(browser)await browser.close();await new Promise(r=>server.close(r));}
})().catch(error=>{console.error(error);process.exitCode=1;});
