// Tests the generated page in an isolated browser; never uses the user's profile or world.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const {chromium} = require(process.env.REALITY_PLAYWRIGHT || 'C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const embedded = process.argv.includes('--embedded');
const source = path.join(__dirname, embedded
  ? '../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html'
  : 'index.html');
const evidence = path.join(__dirname, '../reality-framework-next/evidence');

(async () => {
  let remote = null, revision = 0;
  const requests = [];
  const html = fs.readFileSync(source);
  const server = http.createServer(async (req, res) => {
    if (req.url === '/') {res.setHeader('Content-Type','text/html; charset=utf-8');res.end(html);return;}
    requests.push(req.method + ' ' + req.url);
    if (req.headers.authorization !== 'Bearer library-test') {res.writeHead(403);res.end();return;}
    res.setHeader('Content-Type','application/json');
    if(req.url==='/api/rules'){assert.equal(req.method,'GET');res.end(JSON.stringify({revision:0,rules:[]}));return;}
    if(req.url==='/api/variables'){let raw='';for await(const chunk of req)raw+=chunk;assert.equal(JSON.parse(raw).operation,'read','library edits must never publish or change live values');res.end(JSON.stringify({message:'只读',definitions:[],players:[],world:{},item:{}}));return;}
    if (req.url !== '/api/state') {res.writeHead(404);res.end('{}');return;}
    if (req.method === 'PUT') {
      let raw='';for await (const chunk of req) raw+=chunk;
      const body=JSON.parse(raw);
      if(body.revision!==revision){res.writeHead(409);res.end('revision conflict');return;}
      remote=body.state;revision++;res.end(JSON.stringify({revision}));return;
    }
    res.end(JSON.stringify({state:remote,revision,format:1}));
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const url='http://127.0.0.1:'+server.address().port;
  let browser;
  try {
    browser=await chromium.launch({headless:true,channel:'msedge'});
    const context=await browser.newContext({viewport:{width:1650,height:1100}});
    await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());
    const page=await context.newPage(), errors=[];
    page.on('pageerror',error=>{errors.push(error.stack||error.message);console.error('PAGE_ERROR',error.message);});
    page.setDefaultTimeout(10000);
    await page.goto(url+'/#library-test');
    const ui=page.frameLocator('#codex-visualization');
    const frame=()=>page.frames().find(f=>f.parentFrame());
    const tile=key=>ui.locator(`.rf-content-tile[data-c-content-key="${key}"]`);
    const state=async()=>{
      // Flush the same rolling draft channel without creating a historical backup.
      await frame().evaluate(async()=>window.openai.setWidgetState(window.openai.widgetState));
      return frame().evaluate(()=>structuredClone(window.openai.widgetState.privateContent.studio));
    };
    const all=async()=>{await ui.locator('[data-c-folder="all"]').click();};
    const menu=async(key,action,more=false)=>{
      if(more)await tile(key).locator('[data-c-content-menu]').click();
      else await tile(key).click({button:'right'});
      await ui.locator(`[data-c-menu="content:${action}"]`).click();
    };
    const confirm=async()=>{await ui.locator('#rf-library-dialog-confirm').click();if(await ui.locator('#rf-library-dialog-error').count())assert.equal(await ui.locator('#rf-library-dialog-error').textContent(),'','dialog operation rejected');await ui.locator('#rf-library-dialog').waitFor({state:'detached'});};
    const cancel=async()=>{await ui.locator('[data-library-dialog-cancel]').click();await ui.locator('#rf-library-dialog').waitFor({state:'detached'});};
    const create=async(kind,name)=>{
      await all();await ui.locator('[data-c-new-content="library"]').click();
      assert.equal(await ui.locator('#rf-library-dialog').evaluate(el=>el.open),true,'content creation uses the same modal as buildings');
      await ui.locator('#rf-new-kind').selectOption(kind);await ui.locator('#rf-new-name').fill(name);
      await ui.locator('#rf-create-confirm').click();await ui.locator('#rf-canvas-stage').waitFor();
      return state();
    };
    await ui.locator('#rf-canvas-stage').waitFor();await all();let s=await state();
    const variables=structuredClone(s.variables), assets=structuredClone(s.assets||[]);
    assert.equal(await ui.locator('#rf-new,#rf-create').count(),0,'no side-by-side quick-create or sidebar form');
    assert.ok(await ui.locator('.rf-library > [data-c-nav="library"]').evaluate(el=>el.classList.contains('rf-db-nav')));
    const beforeCancel=structuredClone(s.objects);
    await ui.locator('[data-c-new-content="library"]').click();
    await ui.locator('#rf-new-kind').selectOption('block');assert.equal(await ui.locator('#rf-new-name').inputValue(),'新方块');
    await ui.locator('#rf-new-name').fill('我的内容');await ui.locator('#rf-new-kind').selectOption('entity');assert.equal(await ui.locator('#rf-new-name').inputValue(),'我的内容');
    await page.screenshot({path:path.join(evidence,'content-create-dialog-p88.png')});
    await cancel();assert.deepEqual((await state()).objects,beforeCancel,'cancel never creates a project');
    if(!process.argv.includes('--canvas-only')) {
    const original=s.objects.find(o=>!o.placementOnly), key='object:'+original.id;

    // Mouse, keyboard and overflow entry all reach the same menu.
    await tile(key).click({button:'right'});await ui.locator('[role="menu"]').waitFor();
    await page.keyboard.press('End');assert.equal(await frame().evaluate(()=>document.activeElement.dataset.cMenu),'library:export','keyboard skips unavailable undo');
    await page.keyboard.press('Escape');assert.equal(await ui.locator('[role="menu"]').count(),0);
    await tile(key).focus();await page.keyboard.press('Shift+F10');await ui.locator('[role="menu"]').waitFor();await page.keyboard.press('Escape');
    assert.equal(await frame().evaluate(()=>document.activeElement.dataset.cContentKey),key);

    await menu(key,'rename',true);await ui.locator('#rf-library-dialog-input').fill('<石果> & 测试');await confirm();
    s=await state();assert.equal(s.objects.find(o=>o.id===original.id).name,'<石果> & 测试');
    assert.match(await tile(key).textContent(),/<石果> & 测试/);
    const sourceBoards=s.canvas.boards.filter(b=>b.ownerId===original.id);
    await menu(key,'duplicate');s=await state();
    const copied=s.objects.find(o=>o.name==='<石果> & 测试 · 副本'), copiedKey='object:'+copied.id;
    assert.ok(copied);assert.notEqual(copied.id,original.id);
    const copiedBoards=s.canvas.boards.filter(b=>b.ownerId===copied.id);
    assert.equal(copiedBoards.length,sourceBoards.length);
    assert.equal(copiedBoards.find(b=>b.form==='ground').inheritBoardId,copiedBoards.find(b=>b.form==='held').id);
    assert.deepEqual(s.canvas.boards.filter(b=>b.ownerId===original.id),sourceBoards);

    await ui.locator('[data-c-folder-action="new"]').click();await ui.locator('#rf-library-dialog-input').fill('右键测试夹');await confirm();
    s=await state();const folder=s.canvas.folders.find(f=>f.name==='右键测试夹');await all();
    await menu(copiedKey,'move');await ui.locator('#rf-library-dialog-input').selectOption(folder.id);await confirm();
    s=await state();assert.equal(s.canvas.folderAssignments[copiedKey],folder.id);
    await ui.locator(`[data-c-folder="${folder.id}"]`).click({button:'right'});await ui.locator('[data-c-menu="folder:rename"]').click();
    await ui.locator('#rf-library-dialog-input').fill('重命名测试夹');await confirm();
    await ui.locator(`[data-c-folder="${folder.id}"]`).click({button:'right'});await ui.locator('[data-c-menu="folder:delete"]').click();await cancel();
    assert.ok((await state()).canvas.folders.some(f=>f.id===folder.id));
    await ui.locator(`[data-c-folder="${folder.id}"]`).click({button:'right'});await ui.locator('[data-c-menu="folder:delete"]').click();await confirm();
    s=await state();assert.ok(s.objects.some(o=>o.id===copied.id));assert.equal(s.canvas.folderAssignments[copiedKey],undefined);

    await menu(copiedKey,'delete',true);assert.equal(await frame().evaluate(()=>document.activeElement.hasAttribute('data-library-dialog-cancel')),true);
    assert.match(await ui.locator('#rf-library-dialog').textContent(),/已发布规则需要另外停用/);await cancel();
    assert.ok((await state()).objects.some(o=>o.id===copied.id));
    await menu(copiedKey,'delete');await confirm();s=await state();assert.ok(!s.objects.some(o=>o.id===copied.id));
    await ui.locator('#rf-undo').click();assert.ok((await state()).objects.some(o=>o.id===copied.id));
    await menu(copiedKey,'delete');await confirm();await state();await page.reload();await all();s=await state();
    assert.ok(!s.objects.some(o=>o.id===copied.id),'deleted content must not revive after reload');
    assert.equal(await ui.locator('#rf-undo').isDisabled(),true);

    // Last-item deletion, empty-library persistence and the database must work together.
    const count=await ui.locator('.rf-content-tile').count();
    for(let i=0;i<count;i++){
      await ui.locator('.rf-content-tile [data-c-content-menu]').first().click();
      await ui.locator('[data-c-menu="content:delete"]').click();await confirm();
    }
    assert.equal(await ui.locator('.rf-content-tile').count(),0);s=await state();
    assert.deepEqual(s.variables,variables);assert.deepEqual(s.assets||[],assets);
    assert.equal(s.canvas.boardId,null);assert.equal(s.objectId,null);
    await page.reload();await ui.locator('.rf-library-empty').waitFor();await ui.locator('#rf-database').click();
    await ui.locator('#rf-variable-rows').waitFor();assert.ok(await ui.locator('[data-variable]').count()>0);
    s=await create('world','仅世界规则');assert.equal(s.objects.filter(o=>!o.placementOnly).length,0);
    assert.equal(s.canvas.boards.find(b=>b.id===s.canvas.boardId).kind,'world');
    await page.reload();await ui.locator('#rf-canvas-stage').waitFor();await all();
    await ui.locator('.rf-content-tile [data-c-content-menu]').click();await ui.locator('[data-c-menu="content:delete"]').click();await confirm();
    }

    if(process.argv.includes('--library-only')){
      for(const kind of ['item','block','entity','player']){s=await create(kind,'弹窗验证 '+kind);assert.equal(s.canvas.boards.find(b=>b.id===s.canvas.boardId).kind,kind);}
      await page.reload();await ui.locator('#rf-canvas-stage').waitFor();
      assert.deepEqual(errors,[]);assert.ok(requests.every(r=>r.startsWith('GET ')||r.endsWith(' /api/state')||r==='PUT /api/variables'||r==='PUT /api/skin-preview'),JSON.stringify(requests));
      console.log('CONTENT_DIALOG_PASS rectangle navigation; modal create all five kinds; preserved name; cancel; folder context; duplicate; rename; delete; reload; no live publication');return;
    }
    // Canvas actions use the same menu without swallowing native text editing.
    s=await create('item','画板菜单验证');const boardId=s.canvas.boardId, rootId=s.canvas.boards.find(b=>b.id===boardId).nodes[0].id;
    await ui.locator(`[data-c-select="${rootId}"]`).click();await ui.locator('[data-c-attach="eat"]').click();
    s=await state();const child=s.canvas.boards.find(b=>b.id===boardId).nodes.find(n=>n.ability==='eat');
    await ui.locator(`[data-c-node="${child.id}"]`).click({button:'right'});await ui.locator('[data-c-menu="detach"]').click();
    s=await state();assert.ok(!s.canvas.boards.find(b=>b.id===boardId).nodes.find(n=>n.id===child.id).parentId);
    await ui.locator('#rf-undo').click();s=await state();assert.equal(s.canvas.boards.find(b=>b.id===boardId).nodes.find(n=>n.id===child.id).parentId,rootId);
    await ui.locator(`[data-c-select="${rootId}"]`).click({button:'right'});
    if(!await ui.locator('[data-c-menu="collapse"]').count()){
      console.error('Canvas context diagnostic',await ui.locator('[role="menu"]').allTextContents(),errors,await ui.locator('#rf-status').textContent());
      await page.screenshot({path:path.join(evidence,'library-context-failure.png')});
    }
    await ui.locator('[data-c-menu="collapse"]').click();
    s=await state();assert.equal(s.canvas.boards.find(b=>b.id===boardId).nodes[0].collapsed,true);
    await ui.locator(`[data-c-select="${rootId}"]`).click({button:'right'});await ui.locator('[data-c-menu="duplicate"]').click();
    s=await state();assert.equal(s.canvas.boards.find(b=>b.id===boardId).nodes.length,4);
    await ui.locator('#rf-undo').click();await state();
    await ui.locator('#rf-c-name').click({button:'right'});assert.equal(await ui.locator('[role="menu"]').count(),0);
    await page.keyboard.press('Escape');
    // Delete selected card through menu and restore through Ctrl+Z.
    await ui.locator(`[data-c-select="${rootId}"]`).click({button:'right'});await ui.locator('[data-c-menu="delete"]').click();
    s=await state();assert.equal(s.canvas.boards.find(b=>b.id===boardId).nodes.length,0);
    await ui.locator('#rf-canvas-stage').click();await page.keyboard.press('Control+z');await state();
    const stage=await ui.locator('#rf-canvas-stage').boundingBox();await page.mouse.click(stage.x+stage.width-5,stage.y+stage.height-5,{button:'right'});
    await ui.locator('[data-c-menu="add:check"]').click();s=await state();assert.equal(s.canvas.boards.find(b=>b.id===boardId).nodes.length,3);
    const check=s.canvas.boards.find(b=>b.id===boardId).nodes.find(n=>n.type==='check');
    await ui.locator(`[data-c-out="${rootId}"]`).first().click();await ui.locator(`[data-c-in="${check.id}"]`).click();
    s=await state();const wire=s.canvas.boards.find(b=>b.id===boardId).edges.find(e=>e.to===check.id);
    assert.ok(wire);await ui.locator(`[data-c-edge="${wire.id}"]`).first().evaluate(el=>{
      const r=el.getBoundingClientRect();el.dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,cancelable:true,clientX:r.left+4,clientY:r.top+4}));
    });
    assert.match(await ui.locator('[data-c-menu="delete"]').textContent(),/连线/);await ui.locator('[data-c-menu="delete"]').click();
    assert.ok(!(await state()).canvas.boards.find(b=>b.id===boardId).edges.some(e=>e.id===wire.id));
    await ui.locator('#rf-undo').click();assert.ok((await state()).canvas.boards.find(b=>b.id===boardId).edges.some(e=>e.id===wire.id));
    await ui.locator('[data-c-object-form="ground"]').click();
    await ui.locator('#rf-canvas-stage').click({button:'right'});await ui.locator('[data-c-menu="edit-held"]').click();
    assert.equal((await state()).canvas.boardId,boardId);

    // A menu opened near the edge must remain within the viewport.
    await all();await ui.locator('.rf-content-grid').evaluate(el=>el.dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,cancelable:true,clientX:1648,clientY:1098})));
    // The opaque frame reports its visible bounds over the host message bridge.
    await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
    const box=await ui.locator('[role="menu"]').boundingBox();
    await page.screenshot({path:path.join(evidence,`library-context-${embedded?'embedded':'standalone'}-20261012.png`)});
    assert.ok(box.x>=0&&box.y>=0&&box.x+box.width<=1650&&box.y+box.height<=1100,JSON.stringify(box));
    await page.keyboard.press('Escape');assert.deepEqual(errors,[]);
    assert.ok(requests.every(request=>request.endsWith(' /api/state')||request==='GET /api/rules'||request==='PUT /api/variables'||request.endsWith(' /favicon.ico')),'draft operations must not publish or write to world rules');
    console.log(`PASS library/context generated ${embedded?'embedded (mock authorized HTTP)':'standalone'}: ${process.argv.includes('--canvas-only')?'canvas-only debug':'rename, duplicate forms, folder move/rename/delete, cancel/confirm/undo, reload, empty library, database, world-only, recreate'}, canvas detach/collapse/copy/delete/paste/wire-delete-undo, keyboard and bounds; zero page errors; no publish requests`);
  } finally {
    await browser?.close();await new Promise(resolve=>server.close(resolve));
  }
})().catch(error=>{console.error(error);process.exitCode=1;});
