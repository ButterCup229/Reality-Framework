// Isolated browser and in-memory draft. No game, real world, or publication endpoint.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const reportDir=process.env.REPORT_DIR||path.join(__dirname,'../deliverables/unified-appearance-20261029/browser-extra');fs.mkdirSync(reportDir,{recursive:true});
const seed=structuredClone(require('./studio-seed.json'));
const object=(id,kind,x=20)=>({id,name:id,type:'object',kind,entry:true,props:kind==='item'?{appearance:'minecraft:paper',handSkin:'minecraft:apple'}:kind==='entity'?{appearance:'minecraft:villager'}:{},values:{},slots:[],x,y:20});
const component=(id,ability,parentId,params={})=>({id,name:ability,type:'function',ability,parentId,enabled:true,params,x:20,y:50});
const item=object('item','item'),player=object('player','player'),entity=object('entity','entity');
const board=(id,kind,nodes,edges=[])=>({id,name:id,kind,enabled:false,form:'held',values:{},camera:{x:5,y:5,zoom:.75},nodes,edges:[...edges,...nodes.filter(n=>n.parentId).map(n=>({id:'mount-'+n.id,from:n.parentId,to:n.id,port:'next',mount:true}))]});
const trigger={id:'events',name:'事件组合',type:'trigger',event:'eat',events:['eat','attack'],eventMode:'ordered',eventWindow:0,x:380,y:20,mounts:{timer:{enabled:true,mode:'delay',ticks:10,unit:'tick',exit:'cancel'},window:{enabled:false,startTick:0,endTick:23999}}};
const boards=[board('items','item',[item,component('model','model','item'),component('texture','texture','item'),component('food','eat','item',{food:6,useTicks:32,saturation:0,alwaysEdible:false,consumeItem:true}),trigger],[{id:'input',from:'item',to:'events',port:'next'}]),board('players','player',[player]),board('entities','entity',[entity,component('entity-model','model','entity')])];
const effect=(id,kind,x)=>({id,type:'effect',name:id,effect:kind,target:'actor',ref:seed.variables.find(v=>v.domain==='player').id,value:1,text:'minecraft:strength',duration:200,enabled:true,color:'#ffffff',behaviorAction:'move',behaviorDecision:'deny',x,y:20});
boards.push(board('effects','player',[object('effects-player','player'),effect('status','status',340),effect('numbers','add',650),effect('behavior','behavior',960)]));
seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas(boards);seed.assets=[];
let state={privateContent:{studio:seed},modelContent:{}},revision=0;const errors=[];
(async()=>{
 let browser,page;const server=http.createServer(async(req,res)=>{
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
  if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
  if(['/api/skin-preview','/api/render-preview'].includes(req.url)){assert.equal(req.headers.authorization,'Bearer subcards');assert.equal(req.method,'PUT');res.setHeader('Content-Type','application/json');res.end(JSON.stringify({available:false,ready:false,pending:false,message:'isolated test'}));return;}
  assert.equal(req.url,'/api/state','must not publish or touch game');assert.equal(req.headers.authorization,'Bearer subcards');
  if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;const request=JSON.parse(raw);assert.equal(request.revision,revision);state=request.state;revision++;}
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1650,height:1080}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(7000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#subcards');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');await ui.locator('#rf-canvas-stage').waitFor();
  const doc=()=>page.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState.privateContent.studio),select=id=>ui.locator(`[data-c-node="${id}"] > .rf-c-node-head`).click();
  const blank=async()=>{const rect=await ui.locator('#rf-canvas-stage').boundingBox();await page.mouse.click(rect.x+rect.width-8,rect.y+rect.height-8);};
  await select('item');assert.equal(await inspector.locator('[data-c-appearance-owner],[data-vanilla-pick],[data-c-prop],[data-c-appearance]').count(),0,'no editable appearance on parent');assert.equal(await inspector.locator('.rf-c-effect-row-fields').count(),0,'children start collapsed');
  assert.equal(await inspector.locator('.rf-c-effect-card-settings').getAttribute('open'),'');assert.equal(await inspector.locator('.rf-c-inspector-help').getAttribute('open'),null);
  const colors=await inspector.locator('[data-c-subcard-row]').evaluateAll(rows=>rows.map(el=>getComputedStyle(el).borderLeftColor));assert.equal(new Set(colors).size,2,'colors belong to child rows');
  await inspector.locator('[data-c-child-select="model"]').click();await inspector.locator('[data-c-appearance-owner="appearance"]').fill('anothermod:marble');await blank();
  let saved=(await doc()).canvas.boards[0];assert.equal(saved.nodes.find(n=>n.id==='item').props.appearance,'anothermod:marble');assert.equal(saved.nodes.find(n=>n.id==='model').props,undefined,'ID belongs to object, not function node');
  await select('model');assert.equal(await inspector.locator('[data-c-skin-preview]').count(),1);await inspector.locator('[data-c-appearance-owner="appearance"]').fill('minecraft:stone');await blank();
  await select('model');assert.equal(await inspector.locator('[data-c-appearance="textureInventory"]').count(),1);assert.equal(await inspector.locator('[data-c-appearance="modelInventory"]').count(),1,'model and texture share one card with distinct fields');
  await select('food');await inspector.locator('[data-c-function-param="food"]').fill('12');await blank();assert.equal((await doc()).canvas.boards[0].nodes.find(n=>n.id==='food').params.food,12);
  await select('food');await inspector.locator('[data-c-draft-add]').click();assert.equal(await inspector.locator('[data-c-draft-kind]').inputValue(),'');assert.equal((await doc()).canvas.boards[0].nodes.some(n=>n.ability==='durability'),false,'blank has no default capability');await inspector.locator('[data-c-draft-kind]').selectOption('durability');assert.ok((await doc()).canvas.boards[0].nodes.some(n=>n.ability==='durability'&&n.parentId==='item'),'can attach from another child inspector');
  await select('events');assert.equal(await inspector.locator('[data-c-combination="event"],[data-c-trigger-param]').count(),0,'no child parameters on parent');
  await inspector.locator('[data-c-trigger-event-select="events"][data-event-index="1"]').click();assert.equal(await inspector.locator('[data-c-combination="event"]').inputValue(),'attack');
  await inspector.locator('[data-c-event-move="-1"][data-event-index="1"]').click();assert.deepEqual((await doc()).canvas.boards[0].nodes.find(n=>n.id==='events').events,['attack','eat']);
  await inspector.locator('[data-c-trigger-select="events"][data-mount-kind="timer"]').click();await inspector.locator('[data-c-trigger-param="ticks"]').fill('23');await blank();
  await select('events');await inspector.locator('[data-c-trigger-select="events"][data-mount-kind="window"]').click();await inspector.locator('[data-c-window-param="startTick"]').fill('12000');await blank();
  await select('events');await inspector.locator('[data-c-draft-add]').click();assert.deepEqual((await doc()).canvas.boards[0].nodes.find(n=>n.id==='events').events,['attack','eat']);await inspector.locator('[data-c-draft-kind]').selectOption('event:change');
  await inspector.locator('[data-c-watch-mode]').selectOption('all');assert.equal((await doc()).canvas.boards[0].nodes.find(n=>n.id==='events').watchMode,'all');
  await inspector.locator('[data-c-event-remove="2"]').click();assert.deepEqual((await doc()).canvas.boards[0].nodes.find(n=>n.id==='events').events,['attack','eat']);
  await ui.locator('[data-c-open-board="players"]').click();await select('player');assert.equal(await inspector.locator('[data-player-skin]').count(),0,'skin not on player parent');
  await inspector.locator('[data-c-skin-select="player"]').click();assert.equal(await inspector.locator('[data-player-skin="skinSource"] option:checked').textContent(),'保持玩家自己的外观');
  await inspector.locator('[data-player-skin="skinSource"]').selectOption('online_random');await inspector.locator('[data-player-skin="skinExcludeSelf"]').uncheck();
  await inspector.locator('[data-player-skin="skinSource"]').selectOption('ysm');assert.match(await inspector.locator('[data-player-skin="skinSource"] option:checked').textContent(),/兼容/);await inspector.locator('[data-player-skin="ysmModel"]').fill('test_model');await blank();
  await ui.locator('[data-c-skin-select="player"]').first().click();await inspector.locator('[data-player-skin="skinSource"]').selectOption('original');assert.equal(await inspector.locator('[data-player-skin="ysmModel"]').count(),0);
  await page.screenshot({path:path.join(reportDir,'subcards-player-20261014.png'),fullPage:true});
  await ui.locator('[data-c-open-board="entities"]').click();await select('entity-model');await inspector.locator('[data-entity-scale]').fill('1.5');await blank();assert.equal((await doc()).canvas.boards[2].nodes.find(n=>n.id==='entity').props.visualScale,1.5);
  await ui.locator('[data-c-open-board="items"]').click();await select('events');await inspector.locator('[data-c-trigger-select="events"][data-mount-kind="timer"]').click();await page.emulateMedia({colorScheme:'dark'});await page.screenshot({path:path.join(reportDir,'subcards-trigger-20261014.png'),fullPage:true});
  // Empty rows persist without changing the executable event/function/effect graph.
  await inspector.locator('[data-c-draft-add]').click();const eventBlank=(await doc()).canvas.boards[0].nodes.find(n=>n.id==='events').draftChildren[0].id;
  await ui.locator('[data-c-open-board="effects"]').click();
  for(const [owner,choice] of [['status','effect:status'],['numbers','effect:set'],['behavior','behavior:eat_item']]){
    await select(owner);let b=(await doc()).canvas.boards[3],count=b.nodes.length;
    await inspector.locator('[data-c-effect-add]').click();assert.equal((await doc()).canvas.boards[3].nodes.length,count,'adding empty row never creates runtime effects');assert.equal(await inspector.locator('[data-c-draft-kind]').inputValue(),'');assert.equal(await ui.getByRole('menu').count(),0,'no preselection menu');
    if(owner==='numbers')assert.equal(await inspector.locator('[data-c-draft-kind] option[value^="status:"]').count(),0,'categories remain separate');
    await inspector.locator('[data-c-draft-kind]').selectOption(choice);if(owner==='status')await inspector.locator('[data-c-status-preset]').selectOption('minecraft:hunger');b=(await doc()).canvas.boards[3];assert.equal(b.nodes.length,count+1);assert.equal(b.nodes.find(n=>n.id===owner).draftChildren.length,0);assert.equal(b.nodes.at(-1).effectHostId,owner);assert.equal(await inspector.locator('.rf-c-effect-row.expanded').count(),1,'newly configured child opens its own fields');
    await inspector.locator('[data-c-effect-add]').click();assert.equal((await doc()).canvas.boards[3].nodes.length,count+1);
    await inspector.locator('[data-c-draft-remove]').click();assert.equal((await doc()).canvas.boards[3].nodes.find(n=>n.id===owner).draftChildren.length,0);
  }
  await select('status');await inspector.locator('[data-c-effect-add]').click();await page.screenshot({path:path.join(reportDir,'subcards-empty-20261014.png'),fullPage:true});
  await page.waitForTimeout(700);await page.reload();await ui.locator('#rf-canvas-stage').waitFor();saved=(await doc()).canvas.boards[0];assert.equal(saved.nodes.find(n=>n.id==='item').props.appearance,'minecraft:stone');assert.deepEqual(saved.nodes.find(n=>n.id==='events').events,['attack','eat']);assert.equal(saved.nodes.find(n=>n.id==='events').mounts.timer.ticks,23);assert.equal(saved.nodes.find(n=>n.id==='events').mounts.window.startTick,12000);assert.equal((await doc()).canvas.boards[1].nodes[0].props.skinSource,'original');assert.equal(saved.nodes.find(n=>n.id==='events').draftChildren[0].id,eventBlank);assert.equal((await doc()).canvas.boards[3].nodes.find(n=>n.id==='status').draftChildren.length,1);
  await ui.locator('[data-c-open-board="items"]').click();await select('events');await inspector.locator('[data-c-draft-select]').click();await inspector.locator('[data-c-draft-kind]').selectOption('mount:range');assert.ok((await doc()).canvas.boards[0].nodes.find(n=>n.id==='events').mounts.range);assert.equal((await doc()).canvas.boards[0].nodes.find(n=>n.id==='events').draftChildren.length,0);assert.deepEqual(errors,[]);
  console.log('SUBCARDS_BROWSER_PASS compact children, native Mod ID ownership, skin options, blank-first objects/events/effects/behavior/numbers, category isolation, blank persistence/deletion, own fields, autosave/reload, no publication');
 }catch(error){console.error('SUBCARDS_BROWSER_DIAGNOSTIC',errors);await page?.screenshot({path:path.join(reportDir,'subcards-failure-20261014.png'),fullPage:true});throw error;
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
