const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json'));
const board={id:'recipients-test',name:'效果接收者测试',kind:'item',enabled:true,scope:'event',values:{},camera:{x:10,y:10,zoom:1},event:'use_air',nodes:[
 {id:'root',type:'object',kind:'item',entry:true,name:'物品',x:20,y:20,props:{appearance:'minecraft:stick'},values:{},slots:[]},
 {id:'trigger',type:'trigger',event:'use_air',name:'右键',x:20,y:280},
 {id:'buff',type:'effect',effect:'native_value',nativeOperation:'heal',target:'actor',name:'回血',text:'',color:'#ffffff',value:1,enabled:true,x:390,y:20},
 {id:'second',type:'effect',effect:'native_value',nativeOperation:'food_add',target:'actor',name:'饥饿',text:'',color:'#ffffff',value:2,enabled:true,x:590,y:20,effectHostId:'buff'}
],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'buff',port:'next'},{id:'c',from:'trigger',to:'second',port:'next'}]};
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser;const errors=[],server=http.createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer recipients-test');
 if(req.url.startsWith('/api/render-preview')||req.url==='/api/skin-preview'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({available:false,message:'isolated test'}));return;}
 if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
 assert.equal(req.url,'/api/state','no real game request');
 if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;state=JSON.parse(raw).state;revision++;}
 res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());const page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#recipients-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');
  await ui.locator('[data-c-node="buff"] [data-c-effect-select="buff"]').click();
  await inspector.locator('[data-c-recipient-target]').selectOption('all');
  await inspector.locator('[data-c-recipients="excluded"]').fill('PlayerB');await inspector.locator('[data-c-recipients="excluded"]').press('Tab');
  assert.ok(!(await inspector.innerText()).includes('谁发起动作，就对谁产生效果'));
  await ui.locator('[data-c-node="buff"] [data-c-effect-select="second"]').click();
  await inspector.locator('[data-c-recipient-target]').selectOption('named');
  await inspector.locator('[data-c-recipients="players"]').fill('PlayerB, PlayerC');await inspector.locator('[data-c-recipients="players"]').press('Tab');
  const frame=page.frames().find(f=>f.parentFrame());
  await frame.waitForFunction(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='second').recipients?.players?.length===2);
  await new Promise(resolve=>setTimeout(resolve,700));await page.reload();
  await ui.locator('[data-c-node="buff"] [data-c-effect-select="second"]').click();
  assert.equal(await inspector.locator('[data-c-recipient-target]').inputValue(),'named');assert.equal(await inspector.locator('[data-c-recipients="players"]').inputValue(),'PlayerB\nPlayerC');
  await ui.locator('[data-c-node="buff"] [data-c-effect-select="buff"]').click();assert.equal(await inspector.locator('[data-c-recipient-target]').inputValue(),'all');assert.equal(await inspector.locator('[data-c-recipients="excluded"]').inputValue(),'PlayerB');
  await page.screenshot({path:path.join(__dirname,'../deliverables/effect-player-recipients-20261027/editor.png'),fullPage:true});
  assert.deepEqual(errors,[]);console.log('PASS bundled recipients editor: two independent children, all/named, blacklist, autosave/reload, corrected help');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(e=>{console.error(e);process.exitCode=1;});
