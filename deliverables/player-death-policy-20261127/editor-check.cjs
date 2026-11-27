const uiRoot=require('node:path').resolve(__dirname,'../../creator-ui-prototype');
// Exercise the delivered editor with its real save bridge on an isolated local HTTP host.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require(path.join(uiRoot,'studio-seed.json')));
const board={id:'input-test',name:'按键与跳跃测试',kind:'player',enabled:true,scope:'event',values:{},camera:{x:10,y:10,zoom:1},event:'key_press',nodes:[
 {id:'root',type:'object',kind:'player',entry:true,name:'玩家',x:20,y:20,props:{},values:{},slots:[]},
 {id:'trigger',type:'trigger',event:'key_press',keyCode:71,name:'按键',x:20,y:280},
 {id:'buff',type:'effect',effect:'native_value',nativeOperation:'heal',target:'actor',name:'回血',text:'',color:'#ffffff',value:1,enabled:true,x:390,y:20}
, {id:'policy',type:'effect',effect:'behavior',behaviorAction:'jump',behaviorDecision:'deny',behaviorMode:'condition',target:'actor',name:'行为',text:'',color:'#ffffff',value:1,enabled:true,x:650,y:100}
],edges:[{id:'p',from:'root',to:'policy',port:'next'},{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'buff',port:'next'}]};
require(path.join(uiRoot,'features/workspace/canvas-engine.cjs')).validate(board,seed.variables,[board]);seed.objects=[];seed.view='canvas';seed.canvas=require(path.join(uiRoot,'features/workspace/project-model.cjs')).canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser;const errors=[],server=http.createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(uiRoot,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer input-test');
 if(req.url==='/api/context'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({dimension:'minecraft:overworld'}));return;}
 if(req.url.startsWith('/api/render-preview')||req.url==='/api/skin-preview'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({available:false,message:'isolated test'}));return;}
 if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
 assert.equal(req.url,'/api/state','no real game request');
 if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;state=JSON.parse(raw).state;revision++;}
 res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());const page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#input-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');
  await ui.locator('[data-c-node="trigger"] [data-c-trigger-event-select="trigger"]').click();
  await inspector.locator('[data-c-field="event"]').selectOption('death_intercepted');
  await ui.locator('[data-c-node="policy"] [data-c-effect-select="policy"]').click();
  await inspector.locator('[data-c-effect-add="policy"]').click();
  await inspector.locator('[data-c-draft-kind]').selectOption('behavior:death');
  await page.waitForFunction(() => !!document.querySelector('iframe'));
  for (let i=0;i<50 && !state.privateContent.studio.canvas.boards[0].nodes.some(n=>n.behaviorAction==='death');i++) await page.waitForTimeout(100);
  const saved=state.privateContent.studio.canvas.boards[0];
  assert.equal(saved.nodes.find(n=>n.id==='trigger').event,'death_intercepted');
  assert.equal(saved.nodes.find(n=>n.behaviorAction==='death').behaviorDecision,'deny');
  const graph=require(path.join(uiRoot,'features/workspace/canvas-engine.cjs'));
  graph.validate(saved,seed.variables,[saved]);
  assert.deepEqual(graph.conflicts(saved).filter(c=>c.kind==='error'),[]);
  await page.reload();
  await ui.locator('[data-c-node="trigger"] [data-c-trigger-event-select="trigger"]').click();
  assert.equal(await inspector.locator('[data-c-field="event"]').inputValue(),'death_intercepted');
  assert.equal(await ui.locator('[data-c-node="policy"]').getByText('死亡',{exact:true}).count(),1);
  assert.equal(await inspector.getByText(/需要回血或切换数值时/).count(),1);
  await ui.locator('[data-c-node="policy"]').getByText('死亡',{exact:true}).click();
  await inspector.locator('[data-c-inspector-help] > summary').click();
  await inspector.getByText(/拦截时生命归零会留下半颗心/).first().waitFor();
  assert.deepEqual(errors,[]);
  console.log('PASS bundled editor: death action from blank child, rescue event, save, reload, conflict check');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(e=>{console.error(e);process.exitCode=1;});
