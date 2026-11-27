// Regression for losing an inspector edit when pointerdown redraws the canvas.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json'));
const check=(id,y,value)=>({id,type:'check',name:id,x:300,y,priority:10,mode:'all',conditions:[{source:'actor',ref:'player.sanity',op:'>=',right:'number',rightSource:'actor',value}]});
const board={id:'input-test',name:'输入保存测试',kind:'player',enabled:true,values:{},camera:{x:10,y:10,zoom:1},event:'attack',nodes:[
 {id:'root',type:'object',kind:'player',entry:true,name:'玩家',x:20,y:20,props:{},values:{},slots:[]},
 {id:'trigger',type:'trigger',event:'attack',name:'攻击',x:20,y:300},check('first',20,-2),check('second',350,40),
 {id:'effect',type:'effect',effect:'add',target:'actor',ref:'player.sanity',name:'效果',text:'',color:'#ffffff',value:1,enabled:true,x:580,y:20}
],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'first',port:'next'},{id:'c',from:'first',to:'effect',port:'yes'}]};
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser,page;const errors=[],server=http.createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer input-test');
 if(req.url==='/api/context'&&req.method==='GET'){res.setHeader('Content-Type','application/json');return res.end(JSON.stringify({dimension:'minecraft:overworld'}));}
 if(req.url==='/api/skin-preview'&&req.method==='PUT'){res.setHeader('Content-Type','application/json');return res.end(JSON.stringify({available:false,models:[],players:[]}));}
 if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({revision:0,rules:[]}));return;}
 assert.equal(req.url,'/api/state','no live game mutations');
 if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;const body=JSON.parse(raw);assert.equal(body.revision,revision);state=body.state;revision++;}
 res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#input-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector'),value=inspector.locator('[data-c-cond="0"][data-field="value"]'),frame=page.frames().find(f=>f.parentFrame());
  const select=id=>ui.locator(`[data-c-node="${id}"] [data-c-condition-select]`).click();
  const saved=async(id,key,value)=>frame.waitForFunction(({id,key,value})=>{const n=window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id===id);return (key==='value'?n.conditions[0].value:n[key])===value;},{id,key,value},{timeout:2500});
  const blank=async button=>{const box=await ui.locator('#rf-canvas-stage').boundingBox();await page.mouse.click(box.x+box.width-15,box.y+box.height-15,{button:button||'left'});};
  await select('first');
  assert.deepEqual(await inspector.locator('[data-field="op"] option').evaluateAll(es=>es.map(e=>[e.value,e.textContent])),[['<','<'],['<=','<='],['==','=='],['!=','≠'],['>=','>='],['>','>'],['has','已拥有'],['missing','尚未拥有']]);
  await value.fill('-7.5');await blank();await saved('first','value',-7.5);
  await select('first');assert.equal(await value.inputValue(),'-7.5','canvas click commits pending value');
  await value.fill('11');await select('second');await saved('first','value',11);
  assert.equal(await value.inputValue(),'40','pending edit belongs to original card, not newly selected card');
  await select('first');await inspector.locator('[data-c-field="priority"]').fill('13');await blank();await saved('first','priority',13);
  await select('first');await value.fill('0');await blank('middle');await saved('first','value',0);
  await value.fill('');await blank();assert.equal(await value.isVisible(),true,'invalid edit remains visible');
  assert.equal(await value.evaluate(el=>el.validity.valid),false,'invalid numeric draft is not silently converted');
  await value.fill('-3');await blank();await saved('first','value',-3);
  await page.waitForTimeout(600);await page.reload();await select('first');assert.equal(await value.inputValue(),'-3','committed value survives reload');
  assert.equal(await inspector.locator('[data-c-field="priority"]').inputValue(),'13');assert.deepEqual(errors,[]);
  console.log('CANVAS_INPUT_COMMIT_BROWSER_PASS real canvas blur, correct card ownership, priority, middle-button pan, zero/negative/fraction values, invalid-value protection, refresh persistence and comparison symbols');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
