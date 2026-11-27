const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json'));
const board={id:'regions-test',name:'触发组合与范围',kind:'item',enabled:true,scope:'event',values:{},camera:{x:10,y:10,zoom:1},event:'change',nodes:[
 {id:'root',type:'object',kind:'item',entry:true,name:'物品',x:20,y:20,props:{appearance:'minecraft:stick'},values:{},slots:[]},
 {id:'trigger',type:'trigger',event:'change',watchMode:'all',watches:[],name:'触发卡',x:20,y:280},
 {id:'out',type:'effect',effect:'add',target:'world',ref:'qa:out',name:'效果',text:'',color:'#ffffff',value:1,enabled:true,x:390,y:20}
],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'out',port:'next'}]};seed.variables.push({id:'qa:out',name:'计数',domain:'world',initial:0});
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0,currentDimension='ad_astra:earth_orbit';
(async()=>{let browser;const errors=[],server=http.createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer regions-test');
 if(req.url.startsWith('/api/render-preview')||req.url==='/api/skin-preview'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({available:false,message:'isolated test'}));return;}
 if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
 if(req.url==='/api/context'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({dimension:currentDimension}));return;}
 assert.equal(req.url,'/api/state','no real game request');
 if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;state=JSON.parse(raw).state;revision++;}
 res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());const page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#regions-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');

  await ui.locator('[data-c-node="trigger"] [data-c-trigger-event-select="trigger"]').click();
  await inspector.locator('[data-c-draft-add="trigger"]').click();await inspector.locator('[data-c-draft-kind]').selectOption('event:tick');
  await inspector.locator('[data-c-combination="mode"]').selectOption('all');
  await inspector.locator('[data-c-draft-add="trigger"]').click();await inspector.locator('[data-c-draft-kind]').selectOption('mount:range');
  for(const key of ['minX','minY','minZ','maxX','maxY','maxZ'])assert.equal(await inspector.locator('[data-c-region-coordinate="0:'+key+'"]').inputValue(),'');
  const frame=page.frames().find(f=>f.parentFrame());
  const save=async()=>{await new Promise(resolve=>setTimeout(resolve,750));};
  const coords=async(index,values)=>{for(const [key,value] of Object.entries(values)){const field=inspector.locator('[data-c-region-coordinate="'+index+':'+key+'"]');await field.fill(String(value));await field.dispatchEvent('change');}};
  // Half-configured drafts survive autosave/reload without becoming a default box.
  await coords(0,{minX:8,minY:8,minZ:8});await save();await page.reload();await ui.locator('[data-c-node="trigger"] [data-mount-kind="range"]').click();
  assert.equal(await inspector.locator('[data-c-region-coordinate="0:minX"]').inputValue(),'8');assert.equal(await inspector.locator('[data-c-region-coordinate="0:maxX"]').inputValue(),'');
  await coords(0,{maxX:0,maxY:0,maxZ:0});await inspector.locator('[data-c-region-add]').click();
  for(const key of ['minX','minY','minZ','maxX','maxY','maxZ'])assert.equal(await inspector.locator('[data-c-region-coordinate="1:'+key+'"]').inputValue(),'');
  const regionPanel=i=>inspector.locator('[data-c-region-fold="'+i+'"]');
  assert.equal(await regionPanel(0).evaluate(e=>e.open),true);assert.equal(await regionPanel(1).evaluate(e=>e.open),true);
  const beforeFold=await page.frames().find(f=>f.parentFrame()).evaluate(()=>JSON.stringify(window.openai.widgetState.privateContent.studio.canvas.boards[0]));
  await regionPanel(0).locator('summary').click();assert.equal(await inspector.locator('[data-c-region-coordinate="0:minX"]').isVisible(),false);assert.equal(await inspector.locator('[data-c-region-coordinate="1:minX"]').isVisible(),true);
  assert.equal(await page.frames().find(f=>f.parentFrame()).evaluate(()=>JSON.stringify(window.openai.widgetState.privateContent.studio.canvas.boards[0])),beforeFold,'fold must not alter coordinates, rules or runtime progress');
  await coords(1,{minX:8,minY:0,minZ:0,maxX:16,maxY:8,maxZ:8});await inspector.locator('[data-c-region-mode]').selectOption('subtract');
  assert.equal(await regionPanel(0).evaluate(e=>e.open),false,'fold survives inspector rerenders');
  await regionPanel(1).locator('summary').click();await regionPanel(1).locator('summary').press('Enter');assert.equal(await regionPanel(1).evaluate(e=>e.open),true,'keyboard expands region');
  await save();await page.reload();await ui.locator('[data-c-node="trigger"] [data-mount-kind="range"]').click();
  assert.equal(await inspector.locator('[data-c-region-mode]').inputValue(),'subtract');
  const data=await page.frames().find(f=>f.parentFrame()).evaluate(()=>structuredClone(window.openai.widgetState.privateContent.studio.canvas.boards[0]));const t=data.nodes.find(n=>n.id==='trigger');
  assert.deepEqual(t.events,['change','tick']);assert.equal(t.eventMode,'all');assert.equal(data.nodes.filter(n=>n.type==='trigger').length,1);assert.equal(t.mounts.range.region.boxes.length,1);assert.equal(t.mounts.range.region.dimension,'ad_astra:earth_orbit');assert.equal(t.mounts.range.region.minX,8);assert.equal(t.mounts.range.region.maxX,0);require('./features/workspace/canvas-engine.cjs').validate(data,seed.variables,[data]);
  const layout=await inspector.locator('.rf-region-xyz').first().locator('input').evaluateAll(es=>es.map(e=>({x:e.getBoundingClientRect().x,y:e.getBoundingClientRect().y,w:e.getBoundingClientRect().width})));
  assert.equal(layout.length,3);assert.ok(layout.every(e=>Math.abs(e.y-layout[0].y)<1),'XYZ must share a row');assert.ok(layout[1].x>layout[0].x&&layout[2].x>layout[1].x);

  assert.ok(await inspector.evaluate(e=>e.scrollWidth<=e.clientWidth+2),'inspector must not overflow');
  await regionPanel(1).locator('summary').click();
  await page.screenshot({path:path.join(__dirname,'../deliverables/region-fold-20261028/editor.png'),fullPage:true});
  await inspector.locator('[data-c-region-remove="0"]').click();assert.equal(await inspector.locator('[data-c-region-coordinate="0:minX"]').inputValue(),'8');assert.equal(await inspector.locator('[data-c-region-coordinate="0:maxX"]').inputValue(),'16');assert.equal(await inspector.locator('[data-c-region-mode]').count(),0);
  assert.equal(await regionPanel(0).evaluate(e=>e.open),false,'remaining region keeps its own folding state after deletion');await regionPanel(0).locator('summary').click();assert.equal(await inspector.locator('[data-c-region-coordinate="0:minX"]').isVisible(),true);
  await inspector.locator('[data-c-region-add]').click();assert.equal(await regionPanel(1).evaluate(e=>e.open),true,'new regions always start expanded');
  currentDimension='ad_astra:moon';
  await inspector.getByRole('button',{name:'移除此范围挂载',exact:true}).click();
  await ui.locator('[data-c-node="trigger"] [data-c-trigger-event-select="trigger"][data-event-index="0"]').click();
  await inspector.locator('[data-c-combination="event"][data-index="0"]').selectOption('enter_range');
  await page.frames().find(f=>f.parentFrame()).waitForFunction(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='trigger').mounts?.range?.region.dimension==='ad_astra:moon');
  assert.deepEqual(errors,[]);console.log('PASS bundled trigger/region editor: independent folding, keyboard expansion, partial drafts, whole-cell regions, current dimension on explicit range and automatic spatial-event creation, fresh dimension after travel');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(e=>{console.error(e);process.exitCode=1;});
