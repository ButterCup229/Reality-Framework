const assert=require('node:assert/strict');
const path=require('node:path');
const {pathToFileURL}=require('node:url');
const {chromium}=require(process.env.REALITY_PLAYWRIGHT||'playwright');
const url=pathToFileURL(path.join(__dirname,'index.html')).href;
const key='codex:visualization-widget-state-v2:'+JSON.stringify([new URL(url).pathname,'']);
(async()=>{
 const browser=await chromium.launch({headless:true,channel:'msedge'});
 try{
  const context=await browser.newContext({viewport:{width:1440,height:1100}});
  await context.route(/^https?:\/\//,r=>r.abort());
  const page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.goto(url,{waitUntil:'domcontentloaded'});let ui=page.frameLocator('#codex-visualization');await ui.locator('summary').filter({hasText:'原有配置'}).click();await ui.locator('[data-c-action=legacy]').click();
  const change=async(sel,value)=>{await ui.locator(sel).fill(String(value));await ui.locator(sel).dispatchEvent('change');};
  const saved=()=>page.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState);
  const model=async()=>(await saved()).privateContent.studio;
  const click=id=>ui.locator('#rf-'+id).click();
  const reset=async(value)=>{await page.evaluate(({key,value})=>localStorage.setItem(key,JSON.stringify(value)),{key,value});await page.reload({waitUntil:'domcontentloaded'});ui=page.frameLocator('#codex-visualization');await ui.locator('#rf-status').waitFor();};
  await ui.locator('#rf-state-name').waitFor();await click('save');
  const fresh=await saved();assert.equal(fresh.privateContent.studio.version,3);
  assert.match(await ui.locator('#rf-preview-name').textContent(),/成熟/);
  await click('trigger');assert.equal(await ui.locator('[data-test-ref="item.energy"]').inputValue(),'2');
  await ui.locator('[data-unbind="item.energy"]').click();
  await ui.locator('[data-select-state="base"]').click();await click('add-event');await ui.locator('#rf-event-type').selectOption('use');await click('add-effect');
  await click('trigger');assert.equal((await model()).objects.find(o=>o.id==='fruit').ownValues['item.energy'],undefined);
  assert.match(await ui.locator('#rf-test-result').textContent(),/未绑定，跳过/);
  await ui.locator('[data-effect="0"][data-field="op"]').selectOption('set');await click('trigger');
  assert.equal((await model()).objects[0].ownValues['item.energy'],undefined);
  await ui.locator('[data-effect="0"][data-field="op"]').selectOption('grant');await change('[data-effect="0"][data-field="value"]',8);await click('trigger');
  assert.equal((await model()).objects[0].ownValues['item.energy'],8);
  // The actual active state changed after grant; selected default event cannot continue firing.
  assert.match(await ui.locator('#rf-preview-name').textContent(),/成熟/);
  console.log('PASS bound-only add/set; explicit grant; active-state event ownership');

  await reset(fresh);await ui.locator('[data-select-state="base"]').click();await click('new-flow');
  const second=(await model()).objects.find(o=>o.placementOnly&&o.id!=='fruit-planted');assert.ok(second);
  // Editing default must not affect runtime placement, which currently uses ripe.
  await click('sim-place');assert.equal((await model()).objectId,'fruit-planted');
  assert.equal(await ui.locator('[data-test-ref="item.energy"]').inputValue(),'3');
  assert.match(await ui.locator('#rf-preview-name').textContent(),/能量凝结/);
  await change('[data-test-ref="item.energy"]',0);assert.match(await ui.locator('#rf-preview-name').textContent(),/默认/);
  assert.equal((await model()).objectId,'fruit-planted','Placed workflow stays pinned after held state would change');
  await click('back-source');await click('sim-place');assert.equal((await model()).objectId,second.id);
  await ui.locator('[data-prop="appearance"]').selectOption('glass');
  await ui.locator('[data-prop="visible"]').uncheck();await ui.locator('[data-prop="interactable"]').uncheck();await ui.locator('[data-prop="passable"]').check();
  assert.match(await ui.locator('#rf-preview-reason').textContent(),/不可见.*不可互动.*可穿过/);
  assert.equal(await ui.locator('[data-prop="drop"]').inputValue(),'inherit');
  await change('[data-prop="hardness"]',-5000);assert.equal(await ui.locator('[data-prop="hardness"]').inputValue(),'-5000');
  await click('back-source');await change('[data-test-ref="item.energy"]',3);await click('sim-place');
  assert.equal((await model()).objectId,'fruit-planted');
  assert.equal((await model()).objects.find(o=>o.id===second.id).forms.base.states[0].props.appearance,'glass');
  assert.equal((await model()).objects.find(o=>o.id==='fruit-planted').forms.base.states[0].props.appearance,'dirt');
  await page.screenshot({path:path.join(__dirname,'ui-v3-flow.png'),fullPage:true});
  console.log('PASS current hand stage selects independent workflow; original item data; pinned flow; independent block flags and default drops');

  await reset(fresh);await click('new-flow');let multi=await model();
  assert.equal(multi.objects[0].forms.held.states[1].placementChoice,'ripe-link','Adding a spare flow must not silently change the current link');
  const spare=multi.objects[0].forms.held.states[1].placements.find(l=>l.id!=='ripe-link');
  await ui.locator(`[data-choose-flow="${spare.id}"]`).click();await click('sim-place');assert.equal((await model()).objectId,spare.flowId);
  await click('back-source');await ui.locator(`[data-unlink-flow="${spare.id}"]`).click();
  assert.ok((await model()).objects.some(o=>o.id===spare.flowId),'Unlink must preserve workflow data');
  await click('sim-place');assert.equal((await model()).objectId,'fruit-planted');
  await click('back-source');await page.waitForTimeout(350);await page.screenshot({path:path.join(__dirname,'ui-v3-links.png'),fullPage:true});
  console.log('PASS multiple complete linked workflows; explicit author choice; unlink preserves data');

  await reset(fresh);await click('global');await click('day');let m=await model();
  assert.equal(m.values['player.sanity'],29);assert.equal(m.otherValues['player.sanity'],69);
  await ui.locator('[data-unbind="player.sanity"]').click();await click('day');m=await model();
  assert.equal(m.values['player.sanity'],undefined);assert.equal(m.otherValues['player.sanity'],68);
  await click('travel');m=await model();assert.equal(m.values['player.nether'],1);
  await ui.locator('#rf-destination').selectOption('minecraft:overworld');await click('travel');assert.equal((await model()).values['player.nether'],undefined);
  await ui.locator('[data-bind="player.nether"]').click();await change('[data-test-ref="player.nether"]',9);await click('travel');
  await ui.locator('#rf-destination').selectOption('minecraft:overworld');await click('travel');assert.equal((await model()).values['player.nether'],9,'preexisting variable survives temporary revocation');
  await ui.locator('[data-rule="daily"]').click();await click('add-effect');
  await ui.locator('[data-effect="1"][data-field="ref"]').selectOption('world.pollution');
  await change('[data-effect="1"][data-field="value"]',3);await click('day');assert.equal((await model()).values['world.pollution'],13,'world action executes once, not once per player');
  await page.screenshot({path:path.join(__dirname,'ui-v3-global.png'),fullPage:true});
  console.log('PASS editable global rules: daily, all-player targets, missing skip, dimension grant/revoke, preexisting ownership, once-only world action');

  await reset(fresh);await click('global');await click('add-condition');
  await ui.locator('[data-cond="0"][data-field="ref"]').selectOption('world.pollution');await ui.locator('[data-cond="0"][data-field="op"]').selectOption('<');await change('[data-cond="0"][data-field="value"]',12);
  await click('add-effect');await ui.locator('[data-effect="1"][data-field="ref"]').selectOption('world.pollution');await change('[data-effect="1"][data-field="value"]',3);
  await click('day');assert.equal((await model()).otherValues['player.sanity'],69,'All rule targets evaluated before world outputs');
  await ui.locator('[data-remove-cond="0"]').click();await ui.locator('[data-rule-field="type"]').selectOption('tick');await change('[data-rule-field="ticks"]',5);await click('rule-tick');assert.equal((await model()).values['player.sanity'],28);
  await ui.locator('[data-rule-field="type"]').selectOption('join');await ui.locator('[data-rule-field="scope"]').selectOption('event');await ui.locator('#rf-actor').selectOption('b');await click('join');assert.equal((await model()).values['player.sanity'],28);assert.equal((await model()).otherValues['player.sanity'],67);
  await change('[data-test-ref="world.pollution"]',1e308);await change('[data-effect="1"][data-field="value"]',1e308);await click('join');assert.equal((await model()).otherValues['player.sanity'],67,'Numeric overflow rolls back earlier outputs');assert.match(await ui.locator('#rf-rule-result').textContent(),/数值溢出/);
  console.log('PASS rule edits, condition snapshots, tick/join simulation, event-player targeting and overflow rollback');

  await reset(fresh);await click('player-effects');
  assert.match(await ui.locator('#rf-rule-result').textContent(),/玩家 B.*理智：70.*发光提示/s);
  await ui.locator('#rf-observer').selectOption('b');
  assert.doesNotMatch(await ui.locator('#rf-rule-result').textContent(),/理智：30/);
  assert.match(await ui.locator('#rf-rule-result').textContent(),/没有查看权限/);
  await ui.locator('[data-unbind="player.power"]').click();assert.doesNotMatch(await ui.locator('#rf-rule-result').textContent(),/minecraft:strength/);
  await ui.locator('[data-bind="player.power"]').click();assert.equal((await ui.locator('#rf-rule-result').textContent()).match(/minecraft:strength/g).length,1);
  await ui.locator('#rf-observer').selectOption('a');await ui.locator('[data-unbind="player.sight"]').click();assert.doesNotMatch(await ui.locator('#rf-rule-result').textContent(),/理智：70/);
  await ui.locator('[data-bind="player.sight"]').click();
  await page.screenshot({path:path.join(__dirname,'ui-v3-players.png'),fullPage:true});
  console.log('PASS observer vs subject; private reveal/glow; status withdrawal without repeated stacking');

  await reset(fresh);await click('database');await click('new-variable');await ui.locator('#rf-new-var-name').fill('温度');await ui.locator('#rf-new-var-domain').selectOption('world');await ui.locator('#rf-new-var-initial').fill('12');await click('create-variable');
  const newId=(await model()).variableId;assert.equal((await model()).values[newId],undefined);
  await click('global');await click('add-effect');await ui.locator('[data-effect="1"][data-field="ref"]').selectOption(newId);await click('day');assert.equal((await model()).values[newId],undefined);
  await click('database');await ui.locator(`[data-variable="${newId}"]`).click();assert.equal(await ui.locator('#rf-delete-variable').isDisabled(),true);
  await ui.locator('[data-usage="0"]').click();assert.equal((await model()).view,'global');
  await ui.locator('[data-remove-effect="1"]').click();await click('database');await ui.locator(`[data-variable="${newId}"]`).click();await click('delete-variable');await click('undo');assert.ok((await model()).variables.some(v=>v.id===newId));
  console.log('PASS database definition is not binding; global references and deletion guard; undo');

  await reset(fresh);await ui.locator('[data-object="chest"]').click();await ui.locator('[data-select-state="treasure"]').click();assert.equal(await ui.locator('[data-slot]').count(),27);
  await ui.locator('[data-slot="0"]').click();await ui.locator('#rf-slot-count').fill('7');await click('slot-apply');assert.match(await ui.locator('#rf-container-preview').textContent(),/钻石 × 7/);
  await change('[data-test-ref="player.sanity"]',60);assert.match(await ui.locator('#rf-container-preview').textContent(),/苹果 × 3/);
  await ui.locator('[data-object="fruit"]').click();await ui.locator('[data-form="ground"]').click();assert.equal(await ui.locator('#rf-trigger').isDisabled(),true);await click('ground-independent');await ui.locator('[data-prop="appearance"]').selectOption('diamond');
  await ui.locator('[data-form="held"]').click();assert.match(await ui.locator('#rf-preview-name').textContent(),/泥土/);
  console.log('PASS earlier container and dropped-item regression');

  for(const width of [1440,1024,736,390,320]){await page.setViewportSize({width,height:1100});for(const view of ['object','database','global','players']){
    if(view==='object')await ui.locator('[data-object="fruit"]').click();else await click(view==='players'?'player-effects':view);
    await page.waitForTimeout(80);const size=await page.frames().find(f=>f.parentFrame()).evaluate(()=>[document.documentElement.scrollWidth,innerWidth]);assert.ok(size[0]<=size[1]+1,`${width} ${view} overflow: ${size}`);
  }console.log(`PASS ${width}px all four workspaces`);}
  await page.setViewportSize({width:1440,height:1100});await click('save');await page.reload({waitUntil:'domcontentloaded'});await ui.locator('#rf-rules-view').waitFor();assert.equal(await ui.locator('#rf-load-warning').isVisible(),false);
  console.log('PASS V3 save/reload');

  const oldPage=await context.newPage();await oldPage.goto(pathToFileURL(path.join(__dirname,'.history','before-ui-v3-20260921','index.html')).href,{waitUntil:'domcontentloaded'});const oldUI=oldPage.frameLocator('#codex-visualization');await oldUI.locator('#rf-save').click();await oldUI.locator('#rf-status').filter({hasText:'样稿已保存'}).waitFor();
  const old=await oldPage.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState);
  old.privateContent.studio.objects[0].forms.placed.states[0].props.hardness=-1234;
  old.privateContent.studio.objects[0].ownValues['block.energy']=17;
  await reset(old);assert.equal(await ui.locator('#rf-load-warning').isVisible(),false);await click('save');m=await model();
  assert.equal(m.objects[0].ownValues['item.energy'],undefined,'V2 implicit defaults must NOT become real bindings');
  const oldFlow=m.objects.find(o=>o.placementOnly);assert.equal(oldFlow.forms.base.states[0].props.hardness,-1234);assert.equal(oldFlow.ownValues['block.energy'],17);
  assert.equal(m.objects[0].forms.held.states[1].events.length,1);assert.equal(m.objects[0].forms.held.states[1].placements[0].flowId,oldFlow.id);
  assert.equal(m.rules.length,0,'Migration must not inject example rules into user work');
  console.log('PASS V2 migration preserves complete separate flow, events, block values; no implicit grants or injected example rules');

  await oldPage.goto(pathToFileURL(path.join(__dirname,'.history','before-ui-v2','index.html')).href,{waitUntil:'domcontentloaded'});await oldUI.locator('#rf-save').click();await oldUI.locator('#rf-status').filter({hasText:'样稿已保存'}).waitFor();
  const v1=await oldPage.frames().find(f=>f.parentFrame()).evaluate(()=>window.openai.widgetState);v1.privateContent.studio.values['self.energy']=17;
  await reset(v1);assert.equal(await ui.locator('#rf-load-warning').isVisible(),false);assert.match(await ui.locator('#rf-legacy-events').textContent(),/事件/);assert.equal(await ui.locator('[data-test-ref="item.energy"]').inputValue(),'17');await click('save');assert.equal((await model()).rules.length,0);assert.equal((await model()).values['player.sight'],undefined);
  console.log('PASS V1 retained values and unassigned events');
  const invalid={privateContent:{studio:{version:99}},modelContent:null};await reset(invalid);await click('save');assert.equal(await page.evaluate(key=>localStorage.getItem(key),key),JSON.stringify(invalid));
  assert.equal(await ui.locator('#rf-load-warning').isVisible(),true);
  await page.frames().find(f=>f.parentFrame()).evaluate(()=>window.dispatchEvent(new ErrorEvent('error',{message:'V3_DIAGNOSTIC',error:new Error('V3_DIAGNOSTIC')})));
  assert.match(await ui.locator('#rf-error-report').inputValue(),/V3_DIAGNOSTIC/);
  assert.deepEqual(errors,[]);assert.ok(Buffer.byteLength(JSON.stringify(fresh))<15500);
  console.log('PASS invalid saves are not overwritten; diagnostics');
  console.log('ALL V3 CHECKS PASS. Browser UI simulation only, NOT Minecraft acceptance.');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
