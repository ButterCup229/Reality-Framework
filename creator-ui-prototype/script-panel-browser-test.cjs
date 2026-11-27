// Isolated packaged editor: editing/validation must not silently execute or grant code.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const report=process.env.REPORT_DIR?path.resolve(process.env.REPORT_DIR):path.resolve(__dirname,'../deliverables/advanced-code-panel-20261117/browser');
const seed=structuredClone(require('./studio-seed.json'));
const source='actor.add("player.sanity", 1);',permissions={actor:{read:['player.sanity'],write:['player.sanity']}};
const board={id:'script-panel',name:'代码面板测试',scope:'event',kind:'world',enabled:false,values:{},camera:{x:10,y:10,zoom:1},event:'eat',nodes:[
 {id:'root',type:'object',kind:'world',entry:true,name:'世界',x:20,y:20,props:{},values:{},slots:[]},
 {id:'trigger',type:'trigger',event:'eat',name:'吃完',x:300,y:20},
 {id:'code',type:'script',name:'代码',x:580,y:20,language:'javascript',source,published:source,enabled:false,permissions}
],edges:[{id:'a',from:'root',to:'trigger',port:'next'},{id:'b',from:'trigger',to:'code',port:'next'}]};
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);
seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser;const errors=[],requests=[];fs.mkdirSync(report,{recursive:true});
 const server=http.createServer(async(req,res)=>{try{
  requests.push(req.method+' '+req.url);
  if(req.url==='/preview-test'){res.setHeader('Content-Type','text/html;charset=utf-8');return res.end('<!doctype html><body></body>');}
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');return res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));}
  assert.equal(req.headers.authorization,'Bearer script-panel-test');
  if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');return res.end(JSON.stringify({revision:0,rules:[]}));}
  if(req.url==='/api/context'&&req.method==='GET'){res.setHeader('Content-Type','application/json');return res.end(JSON.stringify({dimension:'minecraft:overworld'}));}
  assert.equal(req.url,'/api/state','no game publication or generated items');
  if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;const body=JSON.parse(raw);assert.equal(body.revision,revision);state=body.state;revision++;}
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 }catch(e){errors.push(e.message);res.statusCode=500;res.end(e.message);}});
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
  const context=await browser.newContext({viewport:{width:1600,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());
  const preview=await context.newPage();
  await preview.goto(url+'/preview-test');
  await preview.addScriptTag({path:path.join(__dirname,'features/scripts/script-engine.cjs')});
  const turns=await preview.evaluate(()=>RFScript.execute('actor.setRotation(180,0);'));
  assert.deepEqual(turns,[{target:'actor',effect:'rotation',yaw:180,pitch:0}]);
  await preview.close();
  const page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#script-panel-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');
  await ui.locator('[data-c-select="code"]').click();
  const frame=page.frames().find(f=>f.parentFrame()),node=()=>page.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='code'));
  const waitMessage=text=>frame.waitForFunction(text=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='code').scriptMessage?.includes(text),text);
  assert.equal(await inspector.locator('[data-c-field="enabled"],[data-c-action="script-insert"],#rf-c-script-subject,#rf-c-script-ref').count(),0);
  assert.equal(await inspector.locator('[data-c-script-access],[data-c-script-help],[data-c-script-permission],[data-c-script-status-list],.rf-c-inspector-help').count(),0);
  assert.equal((await node()).enabled,false,'opening legacy card does not enable it');
  await inspector.locator('[data-c-action="script-check"]').click();await waitMessage('语法检查通过');
  assert.equal((await node()).enabled,false,'syntax-only check does not enable code');
  const draft=inspector.locator('[data-c-script-source]');await draft.fill('if (');await inspector.locator('[data-c-action="script-publish"]').click();await waitMessage('未替换');
  assert.equal((await node()).published,source);assert.equal((await node()).enabled,false,'bad syntax preserves disabled version');
  const next='actor.add("player.sanity", 2);';await draft.fill(next);await inspector.locator('[data-c-action="script-publish"]').click();await waitMessage('已选用');
  assert.equal((await node()).published,next);assert.equal((await node()).enabled,true);assert.deepEqual((await node()).permissions,permissions,'using checked code does not grant new rights');
  assert.equal(await frame.evaluate(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].enabled),false,'using code does not start the board');
  const declaration='// @reality-access '+JSON.stringify({actor:{read:['player.sanity'],write:[]}})+'\n'+next;
  await draft.fill(declaration);await inspector.locator('[data-c-action="script-publish"]').click();await waitMessage('已选用');
  assert.deepEqual((await node()).permissions.actor.write,[],'code declaration supports revoking rights');
  await page.waitForTimeout(700);await page.reload();await ui.locator('[data-c-select="code"]').click();
  assert.equal((await node()).published,declaration);assert.deepEqual((await node()).permissions.actor.write,[]);
  await page.screenshot({path:path.join(report,'panel.png')});assert.deepEqual(errors,[]);
  fs.writeFileSync(path.join(report,'result.json'),JSON.stringify({passed:true,requests,errors,checks:['actor rotation without ID in preview','compact panel','legacy disabled retained','syntax failure retained','explicit selection activates','no privilege widening','no board start','code-only permission declaration','reload persistence']},null,2));
  console.log('SCRIPT_PANEL_BROWSER_PASS compact panel, legacy activation, syntax failure, grants, board state and persistence');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
