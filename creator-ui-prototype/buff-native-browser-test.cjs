// Full bundled editor, isolated local HTTP host, no game/client endpoints.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const reportDir=process.env.REPORT_DIR||path.join(__dirname,'../deliverables/multi-item-food-20261029/buff-browser');fs.mkdirSync(reportDir,{recursive:true});
const seed=structuredClone(require('./studio-seed.json'));
const board={id:'buff-test',name:'Buff 子卡测试',kind:'block',enabled:true,values:{},camera:{x:10,y:10,zoom:1},event:'interact',nodes:[
 {id:'root',type:'object',kind:'block',entry:true,name:'方块',x:20,y:20,props:{appearance:'minecraft:stone'},values:{},slots:[]},
 {id:'trigger',type:'trigger',event:'interact',name:'右键',x:20,y:300},
 {id:'buff',type:'effect',effect:'status',target:'actor',ref:'',name:'Buff 卡',text:'minecraft:strength',duration:200,color:'#ffffff',value:1,enabled:true,x:380,y:20}
],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'buff',port:'next'}]};
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser;const errors=[],server=http.createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer buff-test');
 if(req.url.startsWith('/api/render-preview')){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({available:false,message:'isolated test'}));return;}
 if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
 assert.equal(req.url,'/api/state','must not call actual game');
 if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;const body=JSON.parse(raw);state=body.state;revision++;}
 res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());const page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#buff-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');
  await ui.locator('[data-c-node="buff"] [data-c-effect-select="buff"]').click();
  assert.deepEqual(await inspector.locator('[data-c-buff-category] option').evaluateAll(es=>es.map(e=>e.textContent)),['原版 Buff','数值修改','属性修改']);
  assert.equal(await inspector.locator('[data-c-status-preset] option').count(),40);
  await inspector.locator('[data-c-status-preset]').selectOption('minecraft:instant_health');
  assert.match(await inspector.textContent(),/瞬时效果/);
  assert.equal(await inspector.locator('[data-c-field="duration"]').count(),0);
  await inspector.locator('[data-c-status-preset]').selectOption('minecraft:wind_charged');
  assert.equal(await inspector.locator('[data-c-field="duration"]').inputValue(),'200');
  await inspector.locator('[data-c-buff-category]').selectOption('native_value');
  await inspector.locator('[data-c-native-operation]').selectOption('food_add');
  await inspector.locator('[data-c-field="value"]').fill('-4');await inspector.locator('h3').click();
  const frame=page.frames().find(f=>f.parentFrame());
  await frame.waitForFunction(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='buff').value===-4);
  await inspector.locator('[data-c-effect-add="buff"]').click();
  assert.deepEqual(await inspector.locator('[data-c-draft-kind] option').evaluateAll(es=>es.filter(e=>e.value).map(e=>e.textContent)),['原版 Buff','数值修改','属性修改']);
  await inspector.locator('[data-c-draft-kind]').selectOption('effect:attribute');
  await inspector.locator('[data-c-native-attribute]').selectOption('block_interaction_range');
  await inspector.locator('[data-c-field="value"]').fill('8');await inspector.locator('h3').click();
  await frame.waitForFunction(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.some(n=>n.effect==='attribute'&&n.value===8));
  assert.equal(await inspector.locator('[data-c-field="attributeDurationMode"]').inputValue(),'timed');
  await inspector.locator('[data-c-field="attributeDurationMode"]').selectOption('permanent');
  assert.equal(await inspector.locator('[data-c-field="duration"]').count(),0);
  await inspector.locator('[data-c-field="attributeDurationMode"]').selectOption('timed');
  await inspector.locator('[data-c-field="duration"]').fill('60');await inspector.locator('h3').click();
  await frame.waitForFunction(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.some(n=>n.effect==='attribute'&&n.duration===60));
  const saved=await frame.evaluate(()=>structuredClone(window.openai.widgetState.privateContent.studio.canvas.boards[0]));
  require('./features/workspace/canvas-engine.cjs').validate(saved,seed.variables,[saved]);require('./features/effects/effect-groups.cjs').validate(saved);
  const attr=saved.nodes.find(n=>n.effect==='attribute');assert.equal(attr.effectHostId,'buff');assert.equal(saved.nodes.find(n=>n.id==='buff').value,-4);
  // Allow the host's debounce save to finish before reloading the real editor.
  await page.waitForFunction(()=>true);await new Promise(resolve=>setTimeout(resolve,650));await page.reload();
  await ui.locator(`[data-c-node="buff"] [data-c-effect-select="${attr.id}"]`).click();
  assert.equal(await inspector.locator('[data-c-native-attribute]').inputValue(),'block_interaction_range');assert.equal(await inspector.locator('[data-c-field="value"]').inputValue(),'8');
  assert.equal(await inspector.locator('[data-c-field="attributeDurationMode"]').inputValue(),'timed');
  assert.equal(await inspector.locator('[data-c-field="duration"]').inputValue(),'60');
  await inspector.locator('[data-c-native-attribute]').selectOption('movement_speed');
  await inspector.locator('[data-c-field="attributeMode"]').selectOption('add');
  await inspector.locator('[data-c-field="value"]').fill('-0.25');await inspector.locator('h3').click();
  await page.frames().find(f=>f.parentFrame()).waitForFunction(id=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id===id).value===-0.25,attr.id);
  assert.match(await inspector.textContent(),/绝对数值，不是百分比/);assert.match(await inspector.textContent(),/本次整组效果/);assert.match(await inspector.textContent(),/-0.025/);
  await page.screenshot({path:path.join(reportDir,'buff-editor.png'),fullPage:true});
  assert.deepEqual(errors,[]);console.log('PASS bundled Buff editor: three types, real selectors/inputs, same host, autosave/reload, no page errors');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(e=>{console.error(e);process.exitCode=1;});
