// Isolated mock game bridge: edits save only to this in-memory test state.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json'));
const board={id:'identity',name:'玩家身份与皮肤',kind:'player',enabled:true,values:{},camera:{x:10,y:10,zoom:1},nodes:[
 {id:'root',type:'object',kind:'player',entry:true,name:'玩家对象',x:40,y:40,props:{},skinCard:true,values:{},slots:[]}
],edges:[]};
seed.view='canvas';seed.objects=[];seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser,page;const errors=[],server=http.createServer(async(req,res)=>{
 try{
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
  assert.equal(req.headers.authorization,'Bearer identity-test');
  if(req.url==='/api/rules'){assert.equal(req.method,'GET');res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
  assert.equal(req.url,'/api/state','must not call the real game');
  if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;const body=JSON.parse(raw);assert.equal(body.revision,revision);state=body.state;revision++;}
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 }catch(error){errors.push(error.message);res.statusCode=500;res.end(error.message);}
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
  const context=await browser.newContext({viewport:{width:1600,height:1050}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());
  page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#identity-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');
  await ui.locator('[data-c-node="root"]').click({position:{x:80,y:25}});
  const identity=inspector.locator('[data-player-object-id]');
  await identity.fill('PlayerX');await identity.press('Tab');
  await ui.locator('[data-c-node="root"] [data-c-skin-select]').click();
  await inspector.locator('[data-player-skin="skinSource"]').selectOption('fixed_player');
  await inspector.locator('[data-player-skin="skinPlayer"]').fill('PlayerY');
  // Click the canvas, not a save button: commit must keep owner and source distinct.
  const box=await ui.locator('#rf-canvas-stage').boundingBox();await page.mouse.click(box.x+box.width-15,box.y+box.height-15);
  await page.waitForTimeout(700);
  let root=state.privateContent.studio.canvas.boards[0].nodes[0];
  assert.equal(root.playerId,'PlayerX');assert.equal(root.props.skinPlayer,'PlayerY');assert.equal(root.props.skinSource,'fixed_player');
  await page.reload();await ui.locator('[data-c-node="root"] [data-c-skin-select]').click();
  assert.equal(await identity.inputValue(),'PlayerX');assert.equal(await inspector.locator('[data-player-skin="skinPlayer"]').inputValue(),'PlayerY');
  await page.screenshot({path:path.join(__dirname,'../reality-framework-next/evidence/player-identity-lock-20261015.png'),fullPage:true});
  await identity.fill('');await identity.press('Tab');await page.waitForTimeout(600);
  root=state.privateContent.studio.canvas.boards[0].nodes[0];assert.equal(root.playerId,'');assert.equal(root.props.skinPlayer,'PlayerY','clearing target must not clear source');
  await inspector.locator('[data-player-skin="skinSource"]').selectOption('online_random');await page.waitForTimeout(600);
  assert.equal(state.privateContent.studio.canvas.boards[0].nodes[0].props.skinPlayer,undefined,'changing source clears stale fixed ID');
  assert.deepEqual(errors,[]);console.log('PLAYER_IDENTITY_BROWSER_PASS separate target/source, canvas blur save, reload, clear lock, switch source, mock bridge only');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
