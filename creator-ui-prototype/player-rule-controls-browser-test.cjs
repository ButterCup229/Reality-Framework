// Isolated mock endpoints only: verify upload vs hot switch and timed behavior editing.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const reportDir=process.env.REPORT_DIR||path.join(__dirname,'../deliverables/board-controls-20261028');fs.mkdirSync(reportDir,{recursive:true});
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json')),ref=seed.variables.find(v=>v.domain==='player').id;
const node=(id,type,more)=>({id,name:id,type,x:20,y:30,...more}),edge=(from,to,port='next')=>({id:from+'-'+to,from,to,port});
const b={id:'r1',name:'行为与时间',kind:'player',form:'held',enabled:false,values:{},camera:{x:5,y:5,zoom:.8},nodes:[
 node('root','object',{kind:'player',entry:true,props:{},values:{},slots:[]}),node('eat','trigger',{event:'eat',x:270}),
 node('check','check',{priority:5,mode:'all',conditions:[{source:'target',ref,op:'>=',right:'number',value:2}],x:500}),
 node('deny','effect',{effect:'behavior',target:'actor',behaviorAction:'eat_item',behaviorDecision:'deny',behaviorMode:'condition',enabled:true,value:1,text:'',color:'#ffffff',x:730})
],edges:[edge('root','eat'),edge('eat','check'),edge('check','deny','yes')]};
seed.view='canvas';seed.canvas=require('./features/workspace/project-model.cjs').canvas([b]);seed.assets=[];
let state={privateContent:{studio:seed},modelContent:{}},revision=0,ruleRevision=0,uploaded=null,uploads=0,withdrawals=0,switches=0,enabled=false;
const errors=[];
(async()=>{
 let browser,page;const server=http.createServer(async(req,res)=>{
  try{
   if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
   assert.equal(req.headers.authorization,'Bearer rule-controls');let raw='';for await(const chunk of req)raw+=chunk;const body=raw?JSON.parse(raw):null;
   let result;switch(req.url){
    case '/api/context':assert.equal(req.method,'GET');result={dimension:'minecraft:overworld'};break;
    case '/api/state':if(req.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}result={state,revision,format:1};break;
    case '/api/rules':if(req.method==='PUT'){assert.equal(body.revision,ruleRevision);assert.equal(body.boardId,'r1');assert.equal(body.id,undefined);enabled=body.enabled;ruleRevision++;switches++;}result={revision:ruleRevision,rules:uploaded?[{id:'external:real-r1',boardId:'r1',name:'游戏里的名称',enabled}]:[]};break;
    case '/api/publish':assert.equal(req.method,'PUT');assert.equal(body.revision,revision);assert.ok(['apply','reload','withdraw'].includes(body.operation));if(body.operation==='withdraw'){uploaded=null;enabled=false;withdrawals++;}else{uploaded=structuredClone(state);uploads++;}ruleRevision++;result={id:'real-r1',kind:'rule',enabled,message:'应用状态已更新'};break;
    case '/api/render-preview':assert.equal(req.method,'PUT');result={status:'unavailable'};break;
    case '/api/skin-preview':result={available:false,models:[],players:[],message:'isolated test'};break;
    default:throw Error('Unexpected endpoint: '+req.url);
   }
   res.setHeader('Content-Type','application/json');res.end(JSON.stringify(result));
  }catch(error){errors.push(error.message);res.statusCode=500;res.end(error.message);}
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1650,height:1080}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());
  page=await context.newPage();page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));await page.goto(url+'/#rule-controls');
  const ui=page.frameLocator('#codex-visualization'),frame=()=>page.frames().find(f=>f.parentFrame());const switchReady=(label,enabled=true)=>frame().waitForFunction(({label,enabled})=>{const b=document.querySelector('[data-c-live-rule]');return b&&b.textContent===label&&b.disabled!==enabled;},{label,enabled});await ui.locator('#rf-canvas-stage').waitFor();
  await switchReady('开启',false);assert.ok(await ui.locator('[data-c-live-rule]').isDisabled());
  assert.equal(await ui.locator('[data-c-publication-enabled]').count(),0,'old next-publication switch removed');assert.equal(await ui.locator('[data-c-publish]').textContent(),'应用到游戏');
  // Correct the intentionally event-linked behavior with the new time option, without uploading.
  await ui.locator('[data-c-node="deny"] [data-c-effect-select="deny"]').click();
  await ui.locator('[data-c-field="behaviorMode"]').selectOption('timed');await ui.locator('[data-c-behavior-seconds]').fill('2.5');await ui.locator('[data-c-behavior-seconds]').press('Tab');
  await page.waitForTimeout(600);assert.equal(state.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='deny').behaviorTicks,50);assert.equal(uploads,0);
  await ui.locator('[data-c-publish]').click();await ui.getByRole('button',{name:'知道了',exact:true}).click();await switchReady('开启');assert.equal(uploads,1);
  await ui.locator('[data-c-live-rule]').click();await switchReady('关闭');assert.equal(switches,1);assert.equal(uploads,1,'start must not upload');
  await ui.locator('[data-c-behavior-seconds]').fill('4');await ui.locator('[data-c-behavior-seconds]').press('Tab');await page.waitForTimeout(600);
  assert.equal(state.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='deny').behaviorTicks,80);assert.equal(uploaded.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='deny').behaviorTicks,50,'draft remains private until upload');
  await ui.locator('[data-c-live-rule]').click();await switchReady('开启');assert.equal(switches,2);assert.equal(uploads,1);
  await ui.locator('[data-c-live-rule]').click();await switchReady('关闭');await ui.locator('[data-c-reload]').click();await ui.getByRole('button',{name:'知道了',exact:true}).click();
  assert.equal(uploads,2);assert.equal(switches,3);assert.equal(uploaded.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='deny').behaviorTicks,80);assert.equal(enabled,true);
  await page.reload();await switchReady('关闭');assert.equal(uploads,2,'reload reads runtime state without upload');
  await ui.locator('[data-c-node="deny"] [data-c-effect-select="deny"]').click();assert.equal(await ui.locator('[data-c-behavior-seconds]').inputValue(),'4');
  await ui.locator('[data-c-publish]').click();await ui.getByRole('button',{name:'知道了',exact:true}).click();await switchReady('开启',false);assert.equal(withdrawals,1);assert.equal(uploads,2);assert.ok(await ui.locator('[data-c-live-rule]').isDisabled());
  await page.screenshot({path:path.join(reportDir,'single-rule-browser.png'),fullPage:true});assert.deepEqual(errors,[]);
  // Edit and reload a real hide inspector, independently of an upstream observer check.
  const until=async ready=>{const end=Date.now()+5000;while(!ready()){assert.ok(Date.now()<end,'visibility changes persisted');await new Promise(resolve=>setTimeout(resolve,40));}};
  const current=state.privateContent.studio.canvas.boards[0];
  current.nodes=[current.nodes.find(n=>n.id==='root'),current.nodes.find(n=>n.id==='eat'),
    node('hidden','effect',{x:560,effect:'hide',target:'target',enabled:true,value:1,text:'',color:'#ffffff',hideMode:'timed',displayTicks:20,hideTargetMode:'value',hideVariable:ref})];
  current.edges=[edge('root','eat'),edge('eat','hidden')];
  require('./features/workspace/canvas-engine.cjs').validate(current,seed.variables);revision++;
  await page.reload();await ui.locator('[data-c-node="hidden"] [data-c-effect-select="hidden"]').click();
  let editor=ui.locator('#rf-c-inspector');
  assert.equal(await editor.locator('[data-c-field="audience"]').count(),0);
  await editor.locator('[data-hide-add]').click();
  await editor.locator('[data-hide-key="ref"]').selectOption(ref);
  await editor.locator('[data-hide-add]').click();await editor.locator('[data-hide-mode]').selectOption('any');
  await editor.locator('[data-hide-row="1"][data-hide-key="op"]').selectOption('>=');
  await editor.locator('[data-hide-row="1"][data-hide-key="rightKind"]').selectOption('ref');
  await editor.locator('[data-c-field="hideMode"]').selectOption('permanent');
  await until(()=>state.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='hidden')?.hideMode==='permanent');
  const saved=state.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='hidden').hideViewerCheck;
  assert.equal(saved.mode,'any');assert.equal(saved.conditions.length,2);
  assert.deepEqual(saved.conditions.map(c=>[c.source,c.op]),[['observer','has'],['observer','>=']]);assert.equal(saved.conditions[1].rightSource,'observer');
  await page.reload();await ui.locator('[data-c-node="hidden"] [data-c-effect-select="hidden"]').click();
  assert.equal(await editor.locator('[data-c-field="displayTicks"]').count(),0);
  assert.equal(await editor.locator('[data-hide-key="ref"]').count(),2);
  await editor.locator('[data-hide-remove="1"]').click();await editor.locator('[data-c-field="hideMode"]').selectOption('timed');
  await editor.locator('[data-c-field="displayTicks"]').fill('27');await editor.locator('[data-c-field="displayTicks"]').press('Tab');
  await until(()=>state.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='hidden')?.displayTicks===27);
  assert.deepEqual(errors,[]);console.log('VIEWER_CHECK_INSPECTOR_PASS timed, permanent, two viewer rows, any, compare with viewer value, save/reload');
  console.log('PLAYER_RULE_CONTROLS_BROWSER_PASS upload separate from hot switch, live status/reload, private draft edits, seconds saved, empty first-upload state, no real game requests');
 }catch(error){await page?.screenshot({path:path.join(reportDir,'single-rule-browser-failure.png'),fullPage:true});console.error('Browser errors:',errors);throw error;}
 finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
