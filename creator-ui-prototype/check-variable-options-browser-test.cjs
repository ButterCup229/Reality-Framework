// Definition selection is distinct from the source (actor/target/observer).
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const report=process.env.REPORT_DIR?path.resolve(process.env.REPORT_DIR):path.resolve(__dirname,'../deliverables/check-variable-options-20261117/browser');
const seed=structuredClone(require('./studio-seed.json'));
const pv=seed.variables.find(v=>v.domain==='player'),wv=seed.variables.find(v=>v.domain==='world');pv.name=wv.name='重复复现';
const condition=source=>({source,ref:pv.id,op:'>=',right:'number',rightSource:source,value:0});
const board={id:'check-options',name:'检查数值选择',kind:'player',enabled:false,values:{},camera:{x:10,y:10,zoom:1},event:'change',nodes:[
 {id:'root',type:'object',kind:'player',entry:true,name:'玩家',x:20,y:20,props:{},values:{},slots:[]},
 {id:'check',type:'check',name:'检查',x:320,y:20,priority:10,mode:'all',conditions:[condition('observer'),condition('target')],draftChildren:[{id:'blank'}]}
],edges:[{id:'a',from:'root',to:'check',port:'next'}]};
require('./features/workspace/canvas-engine.cjs').validate(board,seed.variables,[board]);
seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
(async()=>{let browser;const errors=[],requests=[];fs.mkdirSync(report,{recursive:true});
 const server=http.createServer(async(req,res)=>{try{
  requests.push(req.method+' '+req.url);
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');return res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));}
  assert.equal(req.headers.authorization,'Bearer check-options-test');
  if(req.url==='/api/rules'&&req.method==='GET'){res.setHeader('Content-Type','application/json');return res.end(JSON.stringify({revision:0,rules:[]}));}
  if(req.url==='/api/context'&&req.method==='GET'){res.setHeader('Content-Type','application/json');return res.end(JSON.stringify({dimension:'minecraft:overworld'}));}
  if(req.url==='/api/skin-preview'&&req.method==='PUT'){res.setHeader('Content-Type','application/json');return res.end(JSON.stringify({available:false,models:[],players:[],message:'isolated test'}));}
  assert.equal(req.url,'/api/state');
  if(req.method==='PUT'){let raw='';for await(const chunk of req)raw+=chunk;const body=JSON.parse(raw);assert.equal(body.revision,revision);state=body.state;revision++;}
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify({state,revision,format:1}));
 }catch(e){errors.push(e.message);res.statusCode=500;res.end(e.message);}});
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
  const context=await browser.newContext({viewport:{width:1600,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());
  const page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#check-options-test');
  const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');
  const node=()=>page.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='check'));
  await ui.locator('[data-c-node="check"] [data-c-draft-select="blank"]').click();
  const options=await inspector.locator('[data-c-draft-kind="blank"] option').evaluateAll(es=>es.filter(e=>e.value).map(e=>({value:e.value,label:e.textContent})));
  assert.equal(options.length,seed.variables.length,'every definition appears exactly once');
  for(const v of seed.variables)assert.equal(options.filter(o=>o.value.endsWith(':'+v.id)).length,1,v.id);
  const search=inspector.locator('[data-c-draft-kind="blank"]').locator('..').locator('input');await search.fill('重复复现');
  const choices=ui.locator('[role="listbox"]:visible [role="option"]');assert.equal(await choices.count(),2,'same-name definitions from two domains both remain');
  assert.deepEqual(await choices.allTextContents(),['玩家 · 重复复现','世界 · 重复复现']);
  await page.screenshot({path:path.join(report,'options.png')});await choices.filter({hasText:'玩家 · 重复复现'}).click();
  let check=await node();assert.equal(check.conditions.length,3);assert.equal(check.conditions[2].source,'actor');assert.equal(check.conditions[2].ref,pv.id);
  assert.deepEqual(check.conditions.slice(0,2),board.nodes[1].conditions,'old observer and target conditions are not migrated');
  await inspector.locator('[data-c-cond="2"][data-field="source"]').selectOption('observer');
  await inspector.locator('[data-c-cond="2"][data-field="ref"]').selectOption(pv.id);
  assert.equal((await node()).conditions[2].source,'observer','source is still editable after selecting a definition');
  await inspector.locator('[data-c-draft-add]').click();await inspector.locator('[data-c-draft-kind]').selectOption('condition:world:'+wv.id);
  check=await node();assert.equal(check.conditions[3].source,'world');assert.equal(check.conditions[3].ref,wv.id);
  await page.waitForTimeout(700);await page.reload();await ui.locator('[data-c-select="check"]').click();
  assert.deepEqual((await node()).conditions,check.conditions,'all sources and identities survive saving and reload');assert.deepEqual(errors,[]);
  fs.writeFileSync(path.join(report,'result.json'),JSON.stringify({passed:true,definitionCount:options.length,requests,errors},null,2));
  console.log('CHECK_VARIABLE_OPTIONS_BROWSER_PASS unique definitions, same-name domains, editable source, old conditions and reload persistence');
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
