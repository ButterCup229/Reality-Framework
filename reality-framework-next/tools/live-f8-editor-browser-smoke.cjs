// Exercises the real preview renderer, editor and instance service in the opt-in CanvasQA client.
const assert=require('node:assert/strict');
const fs=require('node:fs/promises'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const run=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke');
const report=path.resolve(process.env.F8_EDITOR_REPORT_DIR||path.join(__dirname,'../build/reports/f8-editor'));
const sleep=ms=>new Promise(resolve=>setTimeout(resolve,ms));
async function sessionFor(id){
  const deadline=Date.now()+150000;
  while(Date.now()<deadline){
    const [item,address]=(await fs.readFile(path.join(run,'f8-editor-session.local'),'utf8').catch(()=>'' )).split('\n');
    if(item===id&&address){const uri=new URL(address);assert.equal(uri.hostname,'127.0.0.1');return uri;}
    await sleep(200);
  }
  throw Error('Isolated F8 selection timed out for '+id);
}
// The page, not the fixture, makes the first instance read. No prior apply or binding source is seeded.
async function freshEntry(browser,id){
  const uri=await sessionFor(id),headers={Authorization:'Bearer '+uri.hash.slice(1),'Content-Type':'application/json'};
  const api=async(route,body)=>{
    const response=await fetch(uri.origin+'/api/'+route,{method:body?'PUT':'GET',headers,...(body?{body:JSON.stringify(body)}:{})});
    if(!response.ok)throw Error(route+' '+response.status+' '+await response.text());
    return response.json();
  };
  const normal=id.startsWith('studio-');
  if(id==='studio-first'&&process.env.F8_EDITOR_FIXTURE_DRAFT){
    const isolated=JSON.parse(await fs.readFile(process.env.F8_EDITOR_FIXTURE_DRAFT,'utf8'));
    const snapshot=await api('state');await api('state',{revision:snapshot.revision,state:isolated.state});
  }
  const ctx=await browser.newContext({viewport:{width:1640,height:1050}}),page=await ctx.newPage(),errors=[];
  page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));
  await ctx.route(/^https?:\/\//,r=>r.request().url().startsWith(uri.origin+'/')?r.continue():r.abort());
  const ui=page.frameLocator('#codex-visualization'),ins=ui.locator('#rf-c-inspector');
  try{
    await page.goto(uri.href);
    const nav=ui.locator('.rf-library #rf-database');await nav.waitFor();assert.ok(await nav.isVisible());
    const context=await api('context');
    if(normal){
      assert.ok(!context.nativeSelection,'ordinary wand opened the world studio independently of the last held item');
      await nav.click();await ui.locator('#rf-database-view').waitFor();
      assert.equal(await ui.locator('[data-c-instance="apply"]:visible').count(),0);
      assert.deepEqual(errors,[]);return {id,worldNavigation:true};
    }
    assert.equal(context.nativeSelection.itemId,id);
    const apply=ui.locator('[data-c-instance="apply"]');await apply.waitFor();
    const root=ui.locator('[data-c-node="root"]'),preview=root.locator('[data-c-skin-preview]');
    await preview.locator('img:not([hidden])').waitFor();
    assert.equal(JSON.parse(await preview.getAttribute('data-c-skin-preview')).resource,id);
    assert.ok(await preview.locator('img').evaluate(el=>el.naturalWidth>0&&el.src.startsWith('data:image/png')));
    await root.locator('[data-c-select="root"]').click();await ins.locator('[data-c-draft-add="root"]').click();
    await ins.locator('[data-c-draft-kind]').selectOption('use');
    const stage=ui.locator('#rf-canvas-stage'),box=await stage.boundingBox();
    await page.mouse.click(box.x+box.width-12,box.y+box.height-18,{button:'right'});
    await ui.locator('[data-c-menu="add:check"]').click();
    const check=ui.locator('[data-c-node]').filter({has:ui.locator('[data-c-out][data-port="yes"]')}).first();
    await check.waitFor();await check.locator('[data-c-select]').first().click({button:'right'});
    await ui.locator('[data-c-menu="delete"]').click();
    const response=page.waitForResponse(r=>r.url().endsWith('/api/instance')&&r.request().postDataJSON()?.operation==='apply');
    await apply.click();const first=await(await response).json();assert.equal(first.mode,'override',first.message);
    const after=await api('instance',{kind:'item',operation:'read',revision:(await api('state')).revision,locator:first.locator});
    assert.ok(after.document.privateContent.studio.canvas.boards[0].nodes.some(n=>n.ability==='use'));
    const restored=page.waitForResponse(r=>r.url().endsWith('/api/instance')&&r.request().postDataJSON()?.operation==='restore');
    await ui.locator('[data-c-instance="restore"]').click();assert.equal((await(await restored).json()).mode,'inherited');
    assert.deepEqual(errors,[]);return {id,fresh:true,preview:true,contextMenu:true,addedRule:true,firstApplyReadback:true};
  }catch(error){await page.screenshot({path:path.join(report,'fresh-failure.png')}).catch(()=>{});await fs.writeFile(path.join(report,'fresh-failure.txt'),JSON.stringify({id,errors,screen:(await ui.locator('body').innerText().catch(()=>'' )).slice(0,1400)}));throw error;}
  finally{await ctx.close();}
}
async function scenario(browser,id){
  const uri=await sessionFor(id),headers={Authorization:'Bearer '+uri.hash.slice(1),'Content-Type':'application/json'};
  async function api(route,body){
    const response=await fetch(uri.origin+'/api/'+route,{method:body?'PUT':'GET',headers,...(body?{body:JSON.stringify(body)}:{})});
    if(!response.ok)throw Error(route+' '+response.status+' '+await response.text());
    return response.json();
  }
  const snapshot=await api('state');
  snapshot.state??={privateContent:{studio:structuredClone(require('../../creator-ui-prototype/studio-seed.json'))},modelContent:{}};
  const studio=snapshot.state.privateContent.studio;
  for(const domain of ['player','world'])if(!studio.variables.some(v=>v.id==='f8qa:'+domain))studio.variables.push({id:'f8qa:'+domain,name:'F8 '+domain,initial:0,domain});
  await api('state',{revision:snapshot.revision,state:snapshot.state});
  const selection=(await api('context')).nativeSelection;assert.equal(selection.itemId,id);assert.ok(selection.itemLocator);
  const operation=async(op,extra={})=>api('instance',{kind:'item',operation:op,revision:(await api('state')).revision,locator:selection.itemLocator,...extra});
  const initial=await operation('read'),doc=initial.document,board=doc.privateContent.studio.canvas.boards[0];
  const root=board.nodes[0];assert.equal(root.props.appearance,id);
  board.nodes.push({id:'peek',type:'effect',name:'窥视',effect:'peek',target:'self',peekOverrides:[],x:400,y:100});
  board.edges.push({id:'window',from:root.id,to:'peek',port:'next'});
  const empty=await operation('apply',{document:doc,boardId:initial.boardId,expectedRevision:initial.revision,expectedHash:initial.effectiveHash});
  assert.equal(empty.document.privateContent.studio.variables.length,0,'source stores only referenced variables');
  const ctx=await browser.newContext({viewport:{width:1640,height:1050}}),page=await ctx.newPage();
  const errors=[];page.on('pageerror',e=>errors.push(e.message));page.setDefaultTimeout(12000);
  await ctx.route(/^https?:\/\//,route=>route.request().url().startsWith(uri.origin+'/')?route.continue():route.abort());
  const ui=page.frameLocator('#codex-visualization'),ins=ui.locator('#rf-c-inspector');
  try{
    await page.goto(uri.href);
    const apply=ui.locator('[data-c-instance="apply"]');await apply.waitFor();
    assert.ok(await ui.locator('.rf-library').isVisible(),'the world sidebar is visible while editing the selected item');
    const model=ui.locator('[data-c-node="root"] [data-c-skin-preview]').first();
    await model.locator('img:not([hidden])').waitFor();assert.equal(JSON.parse(await model.getAttribute('data-c-skin-preview')).resource,id);
    assert.ok(await model.locator('img').evaluate(img=>img.naturalWidth>0&&img.src.startsWith('data:image/png')),'real Minecraft preview pixels');
    await ui.locator('[data-c-select="root"]').click();await ins.locator('[data-c-draft-add="root"]').click();
    await ins.locator('[data-c-draft-kind]').selectOption('use');
    const stage=ui.locator('#rf-canvas-stage');const box=await stage.boundingBox();
    await page.mouse.click(box.x+box.width-12,box.y+box.height-18,{button:'right'});
    await ui.locator('[data-c-menu="add:check"]').click();
    const check=ui.locator('[data-c-node]').filter({has:ui.locator('[data-c-out][data-port="yes"]')}).first();
    await check.waitFor();await check.locator('[data-c-select]').first().click({button:'right'});await ui.locator('[data-c-menu="delete"]').click();
    await ui.locator('[data-c-effect-select="peek"]').first().click();
    await ins.locator('[data-peek-add]').click();
    const source=ins.locator('[data-peek-key="source"]');await source.selectOption('world');
    await ins.locator('[data-peek-key="ref"]').selectOption('f8qa:world');
    await ins.locator('[data-peek-key="value"]').fill('17');await ins.locator('[data-peek-key="value"]').press('Tab');
    await ui.locator('.rf-library #rf-database').click();await ui.locator('#rf-database-view').waitFor();
    await ui.locator('#rf-instance-resume').click();await apply.waitFor();
    let response=page.waitForResponse(r=>r.url().endsWith('/api/instance')&&r.request().postDataJSON()?.operation==='apply');
    await apply.click();const written=await (await response).json();
    assert.equal(written.mode,'override',JSON.stringify(written.message));
    const saved=await operation('read'),nodes=saved.document.privateContent.studio.canvas.boards[0].nodes;
    assert.ok(nodes.some(n=>n.ability==='use'&&n.parentId===root.id));
    assert.deepEqual(nodes.find(n=>n.effect==='peek').peekOverrides,[{source:'world',ref:'f8qa:world',value:17}]);
    assert.deepEqual(saved.document.privateContent.studio.variables.map(v=>v.id),['f8qa:world']);
    await page.screenshot({path:path.join(report,id.split(':')[1]+'.png')});assert.deepEqual(errors,[]);
    return {id,preview:true,subcard:true,contextMenu:true,sidebar:true,appliedAndReread:true};
  }catch(err){await page.screenshot({path:path.join(report,'failure.png')}).catch(()=>{});await fs.writeFile(path.join(report,'failure.txt'),await ui.locator('body').innerText().catch(()=>''));throw err;}
  finally{await ctx.close();}
}
(async()=>{
  await fs.mkdir(report,{recursive:true});const browser=await chromium.launch({headless:true,channel:'msedge'});const rows=[];
  const cases=['studio-first','minecraft:stick','minecraft:stripped_spruce_log','reality:timepiece'];
  if(process.env.F8_EDITOR_EXTRA_ITEM)cases.push(process.env.F8_EDITOR_EXTRA_ITEM);
  cases.push('studio-last');
  try{for(const id of cases){
    rows.push(await freshEntry(browser,id));
    if(id==='reality:timepiece')rows.push(await scenario(browser,id));await fs.writeFile(path.join(run,'f8-editor-browser.done'),'PASS '+id);
  }await fs.writeFile(path.join(report,'result.json'),JSON.stringify(rows,null,2));console.log('F8_BROWSER_PASS',rows.map(row=>row.id));}
  catch(error){await fs.writeFile(path.join(run,'f8-editor-browser.done'),'FAIL');throw error;}
  finally{await browser.close();}
})().catch(error=>{console.error(error.message);process.exitCode=1;});
