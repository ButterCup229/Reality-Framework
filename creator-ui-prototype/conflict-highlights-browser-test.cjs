// Packaged editor + isolated HTTP bridge. No real game state or game operations.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const report=path.resolve(process.env.REPORT_DIR||path.join(__dirname,'../deliverables/card-conflict-highlights-20261031/browser'));fs.mkdirSync(report,{recursive:true});
const {fixture,checkFixture}=require('./graph-diagnostics-test.cjs'),board=fixture(),seed=structuredClone(require('./studio-seed.json'));
Object.assign(board,{name:'冲突定位测试',kind:'item',form:'held',enabled:false,values:{},camera:{x:20,y:20,zoom:0.85}});
for(const [i,n] of board.nodes.entries()){n.x=i<2?30:360+Math.floor((i-2)/2)*310;n.y=i<2?30:30+(i%2)*280;n.text='';n.color='#ffffff';if(n.type==='object'){n.props={appearance:'minecraft:stick'};n.values={};}}
Object.assign(board.nodes.find(n=>n.id==='a'),{name:'冲突效果',childrenCollapsed:true});Object.assign(board.nodes.find(n=>n.id==='b'),{name:'冲突子卡',effectHostId:'a'});board.nodes.find(n=>n.id==='root').childrenCollapsed=true;
seed.variables.push(...['test','other'].map(k=>({id:'qa:'+k,name:k,domain:'player',initial:0})));seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;const errors=[];
(async()=>{let browser,page;const server=http.createServer(async(req,res)=>{try{
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');return res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));}
  assert.equal(req.headers.authorization,'Bearer diagnostic-test');let raw='';for await(const chunk of req)raw+=chunk;let result;
  if(req.url==='/api/state'){if(req.method==='PUT'){const body=JSON.parse(raw);assert.equal(body.revision,revision);state=body.state;revision++;}result={state,revision,format:1};}
  else if(req.url==='/api/rules')result={revision:0,rules:[]};else if(['/api/skin-preview','/api/render-preview'].includes(req.url))result={available:false,models:[],players:[],message:'isolated'};else throw Error('Unexpected endpoint '+req.url);
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify(result));
}catch(e){errors.push(e.message);res.statusCode=500;res.end(e.message);}});await new Promise(r=>server.listen(0,'127.0.0.1',r));
try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1700,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#diagnostic-test');
  const ui=page.frameLocator('#codex-visualization');await ui.locator('[data-c-node="a"].rf-c-conflict').waitFor();
  assert.equal(await ui.locator('[data-c-node="independent"].rf-c-conflict,[data-c-node="safe"].rf-c-conflict').count(),0);
  await ui.locator('[data-c-wire="use-a"].conflict-wire').waitFor();assert.equal(await ui.locator('[data-c-wire="use-safe"].conflict-wire').count(),0);
  assert.equal(await ui.locator('[data-c-node="root"].rf-c-conflict').count(),0,'upstream object is not faulty');
  await page.screenshot({path:path.join(report,'conflicts.png'),fullPage:true});
  await ui.locator('[data-c-diagnostic-node="b"]').first().click();
  assert.ok(await ui.locator('[data-c-effect-row="b"].rf-c-conflict.expanded').isVisible());
  assert.match(await ui.locator('#rf-c-inspector .rf-c-diagnostic-detail').textContent(),/同优先级/);
  const field=ui.locator('[data-c-effect-row="b"] [data-c-field="value"]');await field.fill('1');await field.press('Tab');
  await ui.locator('[data-c-node="a"].rf-c-conflict').waitFor({state:'detached'});
  assert.equal(await ui.locator('.conflict-wire,#rf-c-inspector .rf-c-diagnostic-detail,#rf-c-inspector .rf-c-conflict').count(),0,'live edit clears card, wire and inspector marks');
  // Undo must restore both the conflict and its visual state, including hidden child ownership.
  await ui.locator('#rf-undo').click();await ui.locator('[data-c-node="a"].rf-c-conflict').waitFor();
  await ui.locator('[data-c-diagnostic-node="a"]').first().click();await ui.locator('[data-c-node="a"] [data-c-fold-children="a"]').click();
  assert.ok(await ui.locator('[data-c-node="a"] [data-c-effect-select="b"].rf-c-conflict').isVisible());
  const wire=ui.locator('[data-c-edge="use-a"]');await wire.focus();
  // Select via DOM pointer activation to avoid depending on a Bézier curve's bounding-box center.
  await wire.dispatchEvent('click');assert.match(await ui.locator('#rf-c-inspector .rf-c-diagnostic-detail').textContent(),/相关流程/);
  assert.equal(await ui.locator('[data-c-wire="use-a"]').evaluate(el=>getComputedStyle(el).stroke),'rgb(223, 76, 87)');
  await page.screenshot({path:path.join(report,'selected-wire.png'),fullPage:true});
  await page.waitForTimeout(800);await page.reload();await ui.locator('[data-c-node="a"].rf-c-conflict').waitFor();
  await context.close();
  const checkBoard=checkFixture(),checkSeed=structuredClone(seed);checkBoard.enabled=false;
  for(const [i,n] of checkBoard.nodes.entries()){n.x=30+(i%3)*370;n.y=30+Math.floor(i/3)*310;}
  checkSeed.canvas=require('./features/workspace/project-model.cjs').canvas([checkBoard]);
  state={privateContent:{studio:checkSeed},modelContent:{}};revision++;
  const checkContext=await browser.newContext({viewport:{width:1700,height:1100}});
  await checkContext.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());
  page=await checkContext.newPage();page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#diagnostic-test');
  const checks=page.frameLocator('#codex-visualization');await checks.locator('[data-c-node="bad"].rf-c-conflict').waitFor();
  assert.equal(await checks.locator('[data-c-node].rf-c-conflict').count(),1,'one invalid check does not mark its root, earlier check, outputs or sibling branch');
  assert.equal(await checks.locator('[data-c-diagnostic-node]').count(),1,'only the faulty card has a focus button');
  assert.equal(await checks.locator('[data-c-wire="root-safe-check"].conflict-wire,[data-c-wire="bad-output"].conflict-wire').count(),0);
  await checks.locator('[data-c-diagnostic-node="bad"]').click();
  await checks.locator('#rf-c-inspector [data-c-condition-select="bad"]').click();
  await page.screenshot({path:path.join(report,'single-check.png'),fullPage:true});
  await checks.locator('[data-c-cond="0"][data-field="source"]').selectOption('actor');
  await checks.locator('[data-c-node="bad"].rf-c-conflict').waitFor({state:'detached'});
  assert.equal(await checks.locator('.conflict-wire,#rf-c-inspector .rf-c-diagnostic-detail').count(),0);
  await checks.locator('#rf-undo').click();await checks.locator('[data-c-node="bad"].rf-c-conflict').waitFor();
  assert.equal(await checks.locator('[data-c-node].rf-c-conflict').count(),1,'undo restores only the faulty check');
  await page.waitForTimeout(800);await page.reload();await checks.locator('[data-c-node="bad"].rf-c-conflict').waitFor();
  assert.equal(await checks.locator('[data-c-node].rf-c-conflict').count(),1);
  assert.deepEqual(errors,[]);fs.writeFileSync(path.join(report,'result.json'),JSON.stringify({passed:true,checks:['card and wire colors','folded child propagation','independent rule isolation','focus child inspector','live repair clearing','undo','expanded child marking','selected wire visibility','reload','single faulty check','upstream and sibling isolation','single focus target','check repair/undo/reload'],errors},null,2));
  console.log('CONFLICT_HIGHLIGHTS_BROWSER_PASS');
}catch(e){await page?.screenshot({path:path.join(report,'failure.png'),fullPage:true});console.error(errors);throw e;}
finally{await browser?.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
