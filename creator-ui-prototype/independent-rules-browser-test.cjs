// Mock loopback endpoints: no live game, saves or real network publication.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const reportDir=process.env.REPORT_DIR||path.join(__dirname,'../deliverables/multi-item-food-20261029/browser');fs.mkdirSync(reportDir,{recursive:true});
const seed=structuredClone(require('./studio-seed.json'));
const n=(id,type,more={})=>({id,type,name:id,x:0,y:0,...more}),e=(from,to,more={})=>({id:from+'-'+to,from,to,port:'next',...more});
const b={id:'multi',name:'独立玩家与物品',kind:'player',form:'held',enabled:true,values:{},camera:{x:10,y:10,zoom:.75},nodes:[
 n('p','object',{kind:'player',entry:true,props:{},slots:[],values:{},x:30,y:40}),n('jump','trigger',{event:'jump',x:340,y:40}),n('p-out','effect',{effect:'add',target:'world',ref:'qa:count',value:1,text:'',color:'#ffffff',enabled:true,x:650,y:40}),
 n('i','object',{kind:'item',entry:true,props:{appearance:'minecraft:stick'},slots:[],values:{},x:30,y:400}),n('use','function',{ability:'use',enabled:true,parentId:'i',params:{},x:40,y:410}),n('i-out','effect',{effect:'add',target:'world',ref:'qa:count',value:2,text:'',color:'#ffffff',enabled:true,x:650,y:400}),
 n('j','object',{kind:'item',entry:true,props:{appearance:'minecraft:apple'},slots:[],values:{},x:1000,y:400})
],edges:[e('p','jump'),e('jump','p-out'),e('i','use',{mount:true}),e('use','i-out')]};
const target={...structuredClone(b),id:'target',name:'粘贴目标',nodes:[],edges:[]};seed.variables.push({id:'qa:count',name:'独立计数',domain:'world',initial:0});seed.objects=[];seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([b,target]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0,ruleRevision=0;const live=new Map(),requests=[],errors=[];
(async()=>{let browser,page;const server=http.createServer(async(req,res)=>{try{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer independent-test');let raw='';for await(const chunk of req)raw+=chunk;const body=raw?JSON.parse(raw):null;let result;
 if(req.url==='/api/context' && req.method==='GET'){result={dimension:'minecraft:overworld'};}
 else if(['/api/skin-preview','/api/render-preview','/api/ysm-models'].includes(req.url)){result={available:false,message:'isolated test',models:[],players:[]};}
 else if(req.url==='/api/state'){if(req.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}result={state,revision,format:1};}
 else if(req.url==='/api/rules'){
   if(req.method==='PUT'){assert.equal(body.revision,ruleRevision);assert.equal(body.boardId,'multi');assert.equal(body.id,undefined);for(const row of live.values())row.enabled=body.enabled;ruleRevision++;requests.push({op:'toggle',board:body.boardId,enabled:body.enabled});}
   result={revision:ruleRevision,rules:[...live.values()]};
 }else if(req.url==='/api/publish'||req.url==='/api/give'){
   assert.equal(body.boardId,'multi');assert.ok(['p','i','j'].includes(body.entryId));const key=body.boardId+':'+body.entryId;
   if(req.url==='/api/give'){assert.ok(['i','j'].includes(body.entryId));assert.ok(live.has(key));}
   else if(body.operation==='withdraw')live.delete(key);
   else{assert.equal(body.revision,revision);live.set(key,{id:(body.entryId==='p'?'external:':'content:')+key,boardId:body.boardId,entryId:body.entryId,enabled:live.get(key)?.enabled||false,applied:true,name:body.entryId});ruleRevision++;}
   requests.push({op:req.url==='/api/give'?'give':body.operation,entry:body.entryId});result={id:key,message:'已处理当前规则'};
 }else throw Error('Unexpected endpoint '+req.url);
 res.setHeader('Content-Type','application/json');res.end(JSON.stringify(result));
 }catch(error){errors.push(error.message);res.statusCode=500;res.end(error.message);}});await new Promise(r=>server.listen(0,'127.0.0.1',r));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1650,height:1100}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#independent-test');
  const ui=page.frameLocator('#codex-visualization'),frame=()=>page.frames().find(f=>f.parentFrame());
  const switchReady=(label,enabled=true)=>frame().waitForFunction(({label,enabled})=>{const b=document.querySelector('[data-c-live-rule]');return b&&b.textContent===label&&b.disabled!==enabled;},{label,enabled});
  await ui.locator('[data-c-live-rule]').waitFor();await switchReady('开启',false);assert.equal(await ui.locator('[data-c-rule-entry]').count(),0);assert.equal(await ui.locator('[data-c-live-rule-state],[data-c-live-rule-refresh]').count(),0);
  const publish=async()=>{await ui.locator('[data-c-publish]').click();await ui.getByRole('button',{name:'知道了',exact:true}).click();};
  await publish();await switchReady('开启');assert.equal(live.size,3);assert.ok([...live.values()].every(r=>!r.enabled));
  await ui.locator('[data-c-live-rule]').click();await switchReady('关闭');assert.ok([...live.values()].every(r=>r.enabled));
  // Simulate an old saved split state: the UI must offer one whole-board repair.
  if(!requests.some(r=>r.op==='mixed-check')){live.get('multi:i').enabled=false;await page.reload();await switchReady('开启全部');const before=requests.filter(r=>r.op==='toggle').length;await ui.locator('[data-c-live-rule]').click();await switchReady('关闭');assert.equal(requests.filter(r=>r.op==='toggle').length,before+1);assert.ok([...live.values()].every(r=>r.enabled));requests.push({op:'mixed-check'});}
  await ui.locator('[data-c-node="i"] [data-c-select="i"]').click();await switchReady('关闭');assert.ok(await ui.locator('[data-c-deliver]').isVisible());
  await ui.locator('[data-c-deliver]').click();await ui.getByRole('button',{name:'知道了',exact:true}).click();
  assert.deepEqual(requests.filter(r=>r.op==='give').map(r=>r.entry),['i','j']);assert.equal(await ui.locator('[data-c-deliver]').textContent(),'生成全部物品');
  await ui.locator('[data-c-reload]').click();await ui.getByRole('button',{name:'知道了',exact:true}).click();await switchReady('关闭');assert.ok([...live.values()].every(r=>r.enabled));assert.deepEqual(requests.filter(r=>r.op==='reload').map(r=>r.entry),['p','i','j']);
  // Selecting a player does not hide the board's physical generation action.
  await ui.locator('[data-c-live-rule]').click();await switchReady('开启');assert.ok([...live.values()].every(r=>!r.enabled));
  await ui.locator('[data-c-node="p"] [data-c-select="p"]').click();assert.ok(await ui.locator('[data-c-deliver]').isVisible());
  await ui.locator('[data-c-live-rule]').click();await switchReady('关闭');assert.ok([...live.values()].every(r=>r.enabled));
  await publish();await switchReady('开启',false);assert.equal(live.size,0);
  // Use real editor toolbar copying, navigation and paste; no injected replacement graph.
  await ui.locator('[data-c-node="p"] [data-c-select="p"]').click();await page.keyboard.press('Control+a');await ui.locator('[data-c-action="copy"]').click();
  const sourceBefore=JSON.stringify(state.privateContent.studio.canvas.boards[0]);
  await ui.locator('[data-c-nav="library"]').first().click();await ui.locator('[data-c-open-board="target"]').first().click();await ui.locator('[data-c-action="paste"]').click();
  await new Promise(r=>setTimeout(r,800));const pasted=state.privateContent.studio.canvas.boards.find(b=>b.id==='target');assert.equal(pasted.nodes.length,7);assert.equal(pasted.edges.length,4);assert.equal(require('./features/workspace/canvas-engine.cjs').components(pasted).length,3);assert.equal(JSON.stringify(state.privateContent.studio.canvas.boards[0]),sourceBefore);
  assert.ok(pasted.nodes.every(n=>!b.nodes.some(old=>old.id===n.id)));assert.equal(pasted.nodes.find(n=>n.type==='function').parentId,pasted.nodes.find(n=>n.kind==='item').id);
  await page.reload();await ui.locator('[data-c-node]').first().waitFor();const persisted=await frame().evaluate(()=>window.openai.widgetState.privateContent.studio.canvas.boards.find(b=>b.id==='target'));assert.equal(persisted.nodes.length,7);assert.equal(persisted.edges.length,4);
  fs.writeFileSync(path.join(reportDir,'browser-requests.json'),JSON.stringify(requests,null,2));await page.screenshot({path:path.join(reportDir,'browser-pass.png'),fullPage:true});assert.deepEqual(errors,[]);
  console.log('INDEPENDENT_RULES_BROWSER_PASS board generation of two distinct items, player exclusion, apply/reload/withdraw, cross-board copy/paste and persistence');
 }catch(error){await page?.screenshot({path:path.join(reportDir,'browser-failure.png'),fullPage:true});console.error(errors);throw error;}
 finally{await browser?.close();await new Promise(r=>server.close(r));}
})().catch(error=>{console.error(error);process.exitCode=1;});
