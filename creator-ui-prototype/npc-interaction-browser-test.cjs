// Exercise the bundled editor against an in-memory draft and real browser controls.
const assert=require('node:assert/strict');
const fs=require('node:fs'),http=require('node:http'),path=require('node:path');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json'));
const board={id:'npc-ui',name:'NPC',kind:'entity',enabled:true,values:{},camera:{x:10,y:10,zoom:.85},nodes:[
  {id:'root',type:'object',kind:'entity',name:'NPC',x:50,y:50,entry:true,props:{appearance:'minecraft:pig'},values:{},slots:[]}
],edges:[]};
for(const [ability,params] of [['attitude',{attitude:'neutral'}],['entity_ai',{aiMode:'native'}],['npc_dialog',{greeting:'你好'}],['npc_trade',{}]]){
  board.nodes.push({id:ability,type:'function',name:ability,ability,parentId:'root',enabled:true,x:320,y:40,params});
  board.edges.push({id:'edge-'+ability,from:'root',to:ability,port:'next',mount:true});
}
seed.view='canvas';seed.objects=[];seed.variables.push({id:'npc:permit',domain:'player',initial:0,name:'许可'});
seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0;
const report=path.resolve(process.env.NPC_BROWSER_REPORT_DIR||'../reality-framework-next/build/reports/npc-browser');
async function run(){
  const errors=[];
  const server=http.createServer(async(req,res)=>{
    try{
      if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
      assert.equal(req.headers.authorization,'Bearer npc-ui');
      res.setHeader('Content-Type','application/json');
      if(req.url==='/api/context'){res.end(JSON.stringify({dimension:'minecraft:overworld'}));return;}
      if(req.url==='/api/rules'){res.end(JSON.stringify({rules:[],revision:0}));return;}
      if(req.url==='/api/render-preview'){res.end(JSON.stringify({status:'unavailable'}));return;}
      assert.equal(req.url,'/api/state');
      if(req.method==='PUT'){let text='';for await(const chunk of req)text+=chunk;const next=JSON.parse(text);assert.equal(next.revision,revision);state=next.state;revision++;}
      res.end(JSON.stringify({state,revision,format:1}));
    }catch(error){errors.push(error.message);res.statusCode=500;res.end(error.message);}
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));let browser;
  try{
    browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
    const url='http://127.0.0.1:'+server.address().port,ctx=await browser.newContext({viewport:{width:1600,height:1050}});
    await ctx.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());
    const page=await ctx.newPage();page.setDefaultTimeout(9000);page.on('pageerror',e=>errors.push(e.message));
    await page.goto(url+'/#npc-ui');const ui=page.frameLocator('#codex-visualization'),ins=ui.locator('#rf-c-inspector');
    const select=id=>ui.locator('[data-c-node="root"] [data-c-select="'+id+'"]').click();
    const param=k=>ins.locator('[data-c-function-param="'+k+'"]'),field=k=>ins.locator('[data-npc-key="'+k+'"]');
    await select('attitude');assert.deepEqual(await param('attitude').locator('option').allTextContents(),['敌对','中立','友善']);
    await param('attitude').selectOption('friendly');await select('entity_ai');await param('aiMode').selectOption('patrol');
    await param('route').fill('0 0 0; 5 0 3');await param('route').press('Tab');await param('targetPolicy').selectOption('player');
    await param('targetPlayer').fill('CanvasQA');await param('targetPlayer').press('Tab');
    await select('npc_dialog');await ins.locator('[data-npc-add]').click();await field('label').fill('查看许可');await field('label').press('Tab');
    await field('ref').selectOption('npc:permit');await field('op').selectOption('at_least');await field('value').fill('2');await field('value').press('Tab');
    await select('npc_trade');await ins.locator('[data-npc-add]').click();await field('costCount').fill('3');await field('costCount').press('Tab');
    const saved=()=>state.privateContent.studio.canvas.boards[0].nodes;
    const until=Date.now()+8000;while(saved().find(n=>n.id==='npc_trade')?.npcOffers?.[0]?.costCount!==3){assert.ok(Date.now()<until,'trade persisted');await page.waitForTimeout(50);}
    assert.equal(saved().find(n=>n.id==='entity_ai').params.targetPlayer,'CanvasQA');
    assert.equal(saved().find(n=>n.id==='entity_ai').params.route,'0 0 0; 5 0 3');
    assert.deepEqual(saved().find(n=>n.id==='npc_dialog').npcChoices[0].gate,{ref:'npc:permit',op:'at_least',value:2});
    await page.reload();await select('npc_trade');assert.equal(await field('costCount').inputValue(),'3');
    await ins.locator('[data-npc-remove]').click();assert.equal(await field('costCount').count(),0);
    assert.deepEqual(errors,[]);fs.mkdirSync(report,{recursive:true});fs.writeFileSync(path.join(report,'result.json'),JSON.stringify({passed:true,checks:['attitudes','patrol route','target selection','conditional dialogue','trade persistence and removal']},null,2));
    console.log('NPC_INTERACTION_BROWSER_PASS');
  }finally{if(browser)await browser.close();await new Promise(resolve=>server.close(resolve));}
}
run().catch(error=>{console.error(error);process.exitCode=1;});
