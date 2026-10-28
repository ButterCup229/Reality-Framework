// Isolated authorized mock only. Never connects to the actual play client.
const assert=require('node:assert/strict'),fs=require('node:fs'),http=require('node:http'),path=require('node:path');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence=path.resolve(process.env.DATABASE_TEST_REPORT_DIR||path.join(__dirname,'../reality-framework-next/evidence'));fs.mkdirSync(evidence,{recursive:true});
const seed=structuredClone(require('./studio-seed.json')),project=require('./features/workspace/project-model.cjs');
const board={id:'database-test',name:'数值引用测试',kind:'player',enabled:true,values:{},camera:{x:20,y:20,zoom:1},event:'attack',nodes:[
 {id:'player',type:'object',name:'玩家',kind:'player',entry:true,x:20,y:20,props:{},values:{},slots:[]},
 {id:'trigger',type:'trigger',name:'攻击',event:'attack',x:300,y:20},
 {id:'effect',type:'effect',name:'消耗理智',effect:'add',target:'actor',ref:'player.sanity',value:-1,enabled:true,text:'',color:'#ffffff',x:580,y:20}
],edges:[{id:'a',from:'player',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'effect',port:'next'}]};
seed.objects=[];seed.view='database';seed.dbDomain='all';seed.canvas=project.canvas([board]);
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
const calls=[],errors=[],live={message:'已读取模拟游戏数值',self:'tester',definitions:seed.variables.map(v=>({id:'reality:'+v.id,name:v.name})),players:[{id:'tester',name:'模拟在线玩家',values:{'reality:player.health':20},effectiveValues:{'reality:player.health':20}}],world:{'reality:world.pollution':3},effectiveWorld:{'reality:world.pollution':3},item:{},effectiveItem:{}};
const liveWrites=()=>calls.filter(c=>c.url==='/api/variables'&&c.body.operation!=='read');
(async()=>{
 let browser,page;
 const html=fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html'));
 const server=http.createServer(async(req,res)=>{
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(html);return;}
  if(req.headers.authorization!=='Bearer database-test'){res.writeHead(403);res.end('{}');return;}
  let raw='';for await(const chunk of req)raw+=chunk;const body=raw?JSON.parse(raw):null;calls.push({url:req.url,method:req.method,body});res.setHeader('Content-Type','application/json');
  if(req.url==='/api/state'){if(req.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}res.end(JSON.stringify({state,revision,format:1}));return;}
  if(req.url==='/api/rules'){assert.equal(req.method,'GET');res.end(JSON.stringify({rules:[],revision:0}));return;}
  if(req.url==='/api/variables'){if(body.operation==='set'){assert.equal(body.variable,'reality:world.pollution');live.world[body.variable]=body.value;live.effectiveWorld[body.variable]=body.value;}else assert.ok(['read','publish'].includes(body.operation));res.end(JSON.stringify(live));return;}
  res.writeHead(404);res.end('{}');
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
  const context=await browser.newContext({viewport:{width:1600,height:1050}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());
  page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#database-test');
  const ui=page.frameLocator('#codex-visualization'),db=ui.locator('#rf-database-view'),game=ui.locator('#rf-c-game-workbench');
  await db.locator('[data-variable="player.health"]').waitFor();
  assert.equal(await db.locator('[data-db-values],[data-db-diagnostics],[data-db-rules-refresh]').count(),0,'database only edits definitions');
  assert.equal(calls.some(c=>c.url!=='/api/state'),false,'opening database does not contact live data endpoints');
  await db.locator('[data-variable="player.health"]').click({button:'right'});await ui.locator('[data-c-menu="database:delete"]').click();
  assert.equal(await db.locator('[data-variable="player.health"]').count(),0,'unreferenced number deletes immediately');
  assert.equal(await ui.locator('#rf-library-dialog').count(),0,'no deletion confirmation or backup prompt');
  const frame=page.frames().find(f=>f.parentFrame());
  await frame.waitForFunction(()=>!Object.hasOwn(window.openai.widgetState.privateContent.studio.values,'player.health'));
  await ui.locator('#rf-undo').click();await db.locator('[data-variable="player.health"]').waitFor();
  await frame.waitForFunction(()=>window.openai.widgetState.privateContent.studio.values['player.health']===20);
  await db.locator('[data-variable="player.sanity"]').click({button:'right'});await ui.locator('[data-c-menu="database:delete"]').click();
  await ui.getByRole('heading',{name:'请先处理卡片引用'}).waitFor();
  assert.equal(await db.locator('[data-variable="player.sanity"]').count(),1,'real references still prevent deletion');
  assert.match(await ui.locator('#rf-library-dialog').innerText(),/数值引用测试 \/ 消耗理智/);
  await ui.locator('#rf-library-dialog-confirm').click();
  await ui.locator('#rf-var-player-visible').uncheck();assert.equal(liveWrites().length,0,'visibility change is draft only');
  await db.locator('[data-c-test-mode="game"]').click();await game.waitFor();
  await game.locator('[role="status"]').filter({hasText:'已读取模拟游戏数值'}).waitFor();
  assert.equal(await db.isVisible(),false);
  assert.equal(await game.locator('[data-db-values="publish"]').isVisible(),true);
  assert.equal(await game.locator('[data-db-diagnostics]').isVisible(),true);
  assert.equal(await game.locator('[data-db-rules-refresh]').isVisible(),true);
  assert.equal(liveWrites().length,0,'switching to game tests only reads');
  await page.screenshot({path:path.join(evidence,'game-test-workbench-20261014.png'),fullPage:true});
  await game.locator('[data-db-values="publish"]').click();assert.equal(liveWrites().length,0);
  const published=page.waitForResponse(r=>r.url()===url+'/api/variables'&&r.request().postDataJSON().operation==='publish');
  await ui.locator('#rf-library-dialog-confirm').click();await published;
  assert.equal(liveWrites().length,1,'publication remains explicit');
  await game.locator('[data-db-selected-variable]').selectOption('world.pollution');
  await game.locator('[data-db-operation] > summary').click();await game.locator('[data-db-proposal="operation"]').selectOption('set');
  await game.locator('[data-db-proposal="value"]').fill('9');await game.locator('[data-db-proposal="value"]').blur();
  assert.equal(liveWrites().length,1,'editing live proposal is still only a draft');
  await game.locator('[data-db-publish-operation]').click();assert.equal(liveWrites().length,1);
  await ui.locator('#rf-library-dialog-confirm').click();
  await game.getByText(/游戏基础值 9/).waitFor();assert.equal(live.world['reality:world.pollution'],9);
  await game.locator('[data-c-test-return]').click();await db.waitFor();
  assert.equal(await db.locator('[data-db-values],[data-db-diagnostics]').count(),0);
  await db.locator('[data-c-test-mode="game"]').click();await game.locator('[data-c-test-mode="simulation"]').click();
  const simulation=ui.locator('#rf-c-workbench');await simulation.waitFor();
  assert.equal(await simulation.locator('[data-db-values]').count(),0,'simulation contains no live write controls');
  await simulation.locator('[data-c-test-mode="game"]').click();await game.waitFor();
  await game.locator('[data-c-test-return]').click();assert.equal(await ui.locator('#rf-canvas-stage').isVisible(),true,'game tests return to original authoring view');
  assert.deepEqual(errors,[]);

  // Database publication must not require creating a dummy content board.
  await page.waitForTimeout(600);await page.close();
  const empty=structuredClone(seed);empty.canvas=project.canvas([]);empty.view='database';state={privateContent:{studio:empty},modelContent:{}};revision=0;
  page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));page.setDefaultTimeout(10000);await page.goto(url+'/#database-test');
  const emptyUi=page.frameLocator('#codex-visualization');
  await emptyUi.locator('#rf-database-view [data-c-test-mode="game"]').click();
  assert.equal(await emptyUi.locator('#rf-c-game-workbench [data-c-test-mode="simulation"]').isDisabled(),true);
  assert.equal(await emptyUi.locator('#rf-c-game-workbench [data-db-values="publish"]').isVisible(),true);
  await page.waitForTimeout(600);await page.reload();await emptyUi.locator('#rf-c-game-workbench').waitFor();
  assert.deepEqual(errors,[]);
  console.log('DATABASE_WORKBENCH_BROWSER_PASS direct draft deletion+undo, reference protection, no implicit publication, live tools only in game test workspace, explicit publish and value operation, simulation/game navigation, empty-library access and reload');
 }catch(error){console.error('PAGE_ERRORS',errors);if(page&&!page.isClosed()){await page.screenshot({path:path.join(evidence,'database-workbench-failure-20261014.png'),fullPage:true});console.error((await page.frames().find(f=>f.parentFrame())?.locator('body').innerText())?.slice(-4500));}throw error;}
 finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
