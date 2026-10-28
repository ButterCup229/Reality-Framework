// Exercise the delivered editor with its real save bridge on an isolated local HTTP host.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json'));
const board={id:'input-test',name:'按键与跳跃测试',kind:'player',enabled:true,scope:'event',values:{},camera:{x:10,y:10,zoom:1},event:'key_press',nodes:[
 {id:'root',type:'object',kind:'player',entry:true,name:'玩家',x:20,y:20,props:{},values:{},slots:[]},
 {id:'trigger',type:'trigger',event:'key_press',keyCode:71,name:'按键',x:20,y:280},
 {id:'buff',type:'effect',effect:'native_value',nativeOperation:'heal',target:'actor',name:'回血',text:'',color:'#ffffff',value:1,enabled:true,x:390,y:20}
],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'buff',port:'next'}]};
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser;const errors=[],server=http.createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer input-test');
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
  const options=await inspector.locator('[data-c-field="event"] option').evaluateAll(es=>es.map(e=>e.value));for(const e of ['key_press','key_release','jump','sneak_start','sneak_end','sprint_start','sprint_end'])assert.ok(options.includes(e),e);
  assert.equal(await inspector.locator('[data-c-input-key]').inputValue(),'71');
  await inspector.locator('[data-c-record-key]').click();await page.keyboard.press('h');assert.equal(await inspector.locator('[data-c-input-key]').inputValue(),'72');
  // Backspace must be captured as a key, never delete the parent or child.
  await inspector.locator('[data-c-record-key]').click();await page.keyboard.press('Backspace');assert.equal(await inspector.locator('[data-c-input-key]').inputValue(),'259');
  await inspector.locator('[data-c-input-key]').selectOption('71');
  await inspector.locator('[data-c-draft-add="trigger"]').click();await inspector.locator('[data-c-draft-kind]').selectOption('event:jump');
  const frame=page.frames().find(f=>f.parentFrame());await frame.waitForFunction(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='trigger').events?.includes('jump'));
  const saved=await frame.evaluate(()=>structuredClone(window.openai.widgetState.privateContent.studio.canvas.boards[0]));require('./features/workspace/canvas-engine.cjs').validate(saved,seed.variables,[saved]);assert.equal(saved.nodes.length,3);assert.equal(saved.nodes.find(n=>n.id==='trigger').keyCode,71);
  await new Promise(resolve=>setTimeout(resolve,650));await page.reload();await ui.locator('[data-c-node="trigger"] [data-c-trigger-event-select="trigger"][data-event-index="0"]').click();
  assert.equal(await inspector.locator('[data-c-input-key]').inputValue(),'71');
  await page.screenshot({path:path.join(__dirname,'../deliverables/player-input-triggers-20261027/editor.png'),fullPage:true});
  assert.deepEqual(errors,[]);console.log('PASS bundled input editor: seven events, key select/capture, Backspace safe, jump child, autosave/reload');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(e=>{console.error(e);process.exitCode=1;});
