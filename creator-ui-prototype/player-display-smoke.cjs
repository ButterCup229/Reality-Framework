const assert=require('node:assert/strict'),path=require('node:path');
const {pathToFileURL}=require('node:url');
const {chromium}=require(process.env.REALITY_PLAYWRIGHT||'playwright');
(async()=>{
 const browser=await chromium.launch({headless:true,channel:'msedge'});
 try{
 const context=await browser.newContext({viewport:{width:1440,height:1150}});await context.route(/^https?:\/\//,r=>r.abort());
 const page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));
 const url=pathToFileURL(path.join(__dirname,'index.html')).href,key='codex:visualization-widget-state-v2:'+JSON.stringify([new URL(url).pathname,'']);
 await page.goto(url,{waitUntil:'domcontentloaded'});let ui=page.frameLocator('#codex-visualization');await ui.locator('summary').filter({hasText:'原有配置'}).click();await ui.locator('[data-c-action=legacy]').click();
 const click=id=>ui.locator('#rf-'+id).click();
 const change=async(s,v)=>{await ui.locator(s).fill(String(v));await ui.locator(s).dispatchEvent('change');};
 const state=()=>page.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState);
 const color=async t=>{if(await ui.locator('[data-player-result]').count()===0)console.log('DIAGNOSTICS',errors,await ui.locator('#rf-error-report').inputValue(),await ui.locator('#rf-rule-result').innerHTML());return ui.locator(`[data-player-result="${t}"]`).getAttribute('data-glow-color');};
 await click('player-effects');await ui.locator('#rf-actor').selectOption('b');
 await change('[data-test-ref="player.sanity"]',20);assert.equal(await color('b'),'#ed6262');
 await change('[data-test-ref="player.sanity"]',50);assert.equal(await color('b'),'#e4b34e');
 await change('[data-test-ref="player.sanity"]',35);assert.equal(await color('b'),'#e4b34e');
 await change('[data-test-ref="player.sanity"]',65);assert.equal(await color('b'),'#45b8a2');
 await ui.locator('[data-unbind="player.sanity"]').click();assert.equal(await color('b'),'#45b8a2');assert.match(await ui.locator('[data-player-result="b"]').textContent(),/未绑定/);
 await ui.locator('[data-bind="player.sanity"]').click();await change('[data-test-ref="player.sanity"]',20);
 await ui.locator('#rf-actor').selectOption('a');await change('[data-test-ref="player.sanity"]',50);assert.equal(await color('b'),'#ed6262','Target SAN, not observer SAN');
 await ui.locator('[data-unbind="player.sight"]').click();assert.equal(await color('b'),'');assert.doesNotMatch(await ui.locator('[data-player-result="b"]').textContent(),/理智：20|#ed6262/);
 await ui.locator('[data-bind="player.sight"]').click();await ui.locator('#rf-observer').selectOption('b');assert.equal(await color('a'),'');await ui.locator('#rf-observer').selectOption('a');
 console.log('PASS target thresholds including boundaries, missing values, observer gate and no cross-view disclosure');
 await ui.locator('[data-display="display-low"]').click();await change('[data-display-field="color"]:not([type="color"])','#123abc');assert.equal(await color('b'),'#123abc');
 await ui.locator('[data-display-field="showValue"]').uncheck();assert.doesNotMatch(await ui.locator('[data-player-result="b"]').textContent(),/理智：20/);assert.equal(await color('b'),'#123abc');
 await ui.locator('[data-display-field="glow"]').uncheck();assert.equal(await color('b'),'');await ui.locator('[data-display-field="glow"]').check();
 await ui.locator('[data-display-cond="0"][data-field="source"]').selectOption('observer');assert.equal(await color('b'),'#45b8a2');
 await change('[data-test-ref="player.sanity"]',20);assert.equal(await color('b'),'#123abc');
 await ui.locator('[data-display-cond="0"][data-field="source"]').selectOption('target');
 await ui.locator('[data-display-cond="0"][data-field="right"]').selectOption('player.sanity');await ui.locator('[data-display-cond="0"][data-field="rightSource"]').selectOption('observer');
 await change('[data-test-ref="player.sanity"]',50);assert.equal(await color('b'),'#123abc');await change('[data-test-ref="player.sanity"]',10);assert.equal(await color('b'),'#45b8a2');
 await ui.locator('[data-display-cond="0"][data-field="right"]').selectOption('number');await change('[data-display-cond="0"][data-field="value"]',35);
 await click('add-display-condition');await ui.locator('[data-display-cond="1"][data-field="ref"]').selectOption('world.pollution');await change('[data-display-cond="1"][data-field="value"]',10);
 await change('[data-test-ref="world.pollution"]',0);assert.equal(await color('b'),'#45b8a2');await change('[data-test-ref="world.pollution"]',10);assert.equal(await color('b'),'#123abc');
 console.log('PASS custom color, glow-only, no-glow, observer/target operands and combined world conditions');
 await click('add-display');await click('add-display-condition');await ui.locator('[data-display-cond="0"][data-field="op"]').selectOption('has');await change('[data-display-field="color"]:not([type="color"])','#abcdef');
 assert.equal(await color('b'),'#123abc');await click('display-up');await click('display-up');assert.equal(await color('b'),'#abcdef');
 await click('delete-display');assert.equal(await color('b'),'#123abc');await click('undo');assert.equal(await color('b'),'#abcdef');
 await ui.locator('[data-display="display-low"]').click();await click('database');await ui.locator('[data-variable="world.pollution"]').click();assert.equal(await ui.locator('#rf-delete-variable').isDisabled(),true);assert.match(await ui.locator('#rf-inspector-content').textContent(),/玩家效果/);
 await click('player-effects');await click('save');await page.reload({waitUntil:'domcontentloaded'});await ui.locator('#rf-display-board').waitFor();assert.equal(await color('b'),'#abcdef');
 console.log('PASS priority conflicts, delete/undo, references and reload');
 const clean=await state();
 for(const width of [1440,1024,736,390,320]){await page.setViewportSize({width,height:1150});await ui.locator('[data-display="display-low"]').click();await page.waitForTimeout(100);const sizes=await page.frames().find(f=>f.parentFrame()).evaluate(()=>[document.documentElement.scrollWidth,innerWidth]);assert.ok(sizes[0]<=sizes[1]+1,`${width}: ${sizes}`);}
 await page.setViewportSize({width:1440,height:1150});await page.emulateMedia({colorScheme:'dark'});await page.waitForTimeout(250);await page.screenshot({path:path.join(__dirname,'qa-player-display-dark.png'),fullPage:true});
 console.log('PASS five responsive widths');
 // Older saved UI must retain exactly its previous single display, without injecting thresholds.
 const legacy=JSON.parse(JSON.stringify(clean));delete legacy.privateContent.studio.playerDisplayVersion;for(const r of legacy.privateContent.studio.playerEffects)delete r.displays;
 await page.evaluate(({key,value})=>localStorage.setItem(key,JSON.stringify(value)),{key,value:legacy});await page.reload({waitUntil:'domcontentloaded'});await ui.locator('#rf-display-board').waitFor();assert.equal(await ui.locator('[data-display]').count(),1);await click('save');assert.equal((await state()).privateContent.studio.playerDisplayVersion,1);
 const bad=JSON.parse(JSON.stringify(clean));bad.privateContent.studio.playerEffects[0].displays[0].color='red; url(example)';await page.evaluate(({key,value})=>localStorage.setItem(key,JSON.stringify(value)),{key,value:bad});await page.reload({waitUntil:'domcontentloaded'});await ui.locator('#rf-load-warning').waitFor();await click('save');assert.equal(await page.evaluate(k=>localStorage.getItem(k),key),JSON.stringify(bad));
 assert.deepEqual(errors,[]);console.log('PASS legacy migration and invalid-color save protection; ALL PLAYER DISPLAY CHECKS PASS');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});