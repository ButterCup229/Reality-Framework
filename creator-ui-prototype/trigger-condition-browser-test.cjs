const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json')),ref=seed.variables.find(v=>v.domain==='player').id;
const node=(id,type,more)=>({id,name:id,type,x:20,y:40,...more}),edge=(from,to,port='next')=>({id:from+'-'+to,from,to,port});
const b={id:'gate-browser',name:'前置条件编辑',kind:'player',form:'held',enabled:false,values:{},camera:{x:5,y:5,zoom:1},nodes:[node('root','object',{kind:'player',entry:true,props:{},values:{},slots:[]}),node('pre','check',{x:230,mode:'all',priority:0,conditions:[{source:'actor',ref,op:'has',right:'number',rightSource:'actor',value:0}]}),node('gate','trigger',{event:'tick',ticks:20,x:440}),node('out','effect',{effect:'add',target:'actor',ref,value:1,text:'',color:'#ffffff',enabled:true,x:650})],edges:[edge('root','pre'),edge('pre','gate','yes'),edge('gate','out')]};
seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([b]);seed.assets=[];
let state={privateContent:{studio:seed},modelContent:{}},revision=0;const errors=[];
(async()=>{let browser;const server=http.createServer(async(req,res)=>{try{
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');return res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));}
  assert.equal(req.headers.authorization,'Bearer condition-browser');let raw='';for await(const chunk of req)raw+=chunk;const body=raw?JSON.parse(raw):null;let result;
  if(req.url==='/api/state'){if(req.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}result={state,revision,format:1};}
  else if(req.url==='/api/rules')result={revision:0,rules:[]};else if(req.url==='/api/skin-preview')result={available:false,models:[],players:[],message:'isolated'};else throw Error('Unexpected '+req.url);
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify(result));
 }catch(e){errors.push(e.message);res.statusCode=500;res.end(e.message);}});await new Promise(r=>server.listen(0,'127.0.0.1',r));
 try{browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1650,height:1100}}),url='http://127.0.0.1:'+server.address().port;await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());const page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#condition-browser');const ui=page.frameLocator('#codex-visualization');await ui.locator('#rf-canvas-stage').waitFor();
  await ui.locator('[data-c-node="gate"] [data-c-select="gate"]').first().click();await ui.locator('[data-c-draft-add="gate"]').click();
  assert.equal(await ui.locator('[data-c-draft-kind] option[value="mount:condition"]').count(),0);
  assert.equal(await ui.locator('[data-c-trigger-add="condition"]').count(),0);await ui.locator('[data-c-draft-remove]').click();
  await ui.locator('[data-c-node="pre"] [data-c-condition-select="pre"]').click();assert.equal(await ui.locator('[data-c-cond][data-field="op"]').inputValue(),'has');
  await ui.locator('[data-c-cond][data-field="op"]').selectOption('>=');await ui.locator('[data-c-cond][data-field="value"]').fill('5');await ui.locator('[data-c-cond][data-field="value"]').press('Tab');
  await ui.locator('[data-c-field="mode"]').selectOption('any');
  const frame=page.frames().find(f=>f.parentFrame());await frame.waitForFunction(()=>document.body.textContent.includes('已保存'));
  await new Promise(r=>setTimeout(r,650));const savedBoard=state.privateContent.studio.canvas.boards[0],saved=savedBoard.nodes.find(n=>n.id==='pre');assert.equal(saved.conditions[0].value,5);assert.equal(saved.mode,'any');assert.ok(savedBoard.edges.some(e=>e.from==='pre'&&e.to==='gate'&&e.port==='yes'));assert.equal(savedBoard.nodes.find(n=>n.id==='gate').mounts?.condition,undefined);
  await page.reload();await ui.locator('#rf-canvas-stage').waitFor();await ui.locator('[data-c-node="pre"] [data-c-condition-select="pre"]').click();assert.equal(await ui.locator('[data-c-cond][data-field="value"]').inputValue(),'5');
  await page.screenshot({path:path.join(__dirname,'../deliverables/prefix-conditions-only-20261028/browser.png'),fullPage:true});assert.deepEqual(errors,[]);console.log('PASS browser: removed trigger subcard absent; explicit prerequisite compare, ANY, autosave/reload and edge preserved; no UI errors');
 }finally{if(browser)await browser.close();await new Promise(r=>server.close(r));}})().catch(e=>{console.error(e);process.exitCode=1;});
