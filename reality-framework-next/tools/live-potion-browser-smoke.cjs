const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke'),pause=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await pause(1000);assert.ok(fs.existsSync(session),'bridge ready');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin,browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
    page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('药剂浏览器测试');await ui.locator('#rf-create-confirm').click();
    await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select]').first().click();
    for(const key of ['appearance','handSkin']){await ui.locator('[data-c-prop='+key+']').fill('minecraft:lingering_potion');await ui.locator('[data-c-prop='+key+']').press('Tab');}
    await ui.locator('[data-c-attach=potion]').click();await ui.locator('[data-c-function-param=delivery]').selectOption('drink');assert.equal(await ui.locator('[data-c-function-param=radius]').count(),0);
    await ui.locator('#rf-c-event').selectOption('potion_drink');assert.equal(await ui.locator('#rf-c-target').isDisabled(),true,'drinking has no independent target');
    await ui.locator('[data-c-function-param=delivery]').selectOption('lingering');await ui.locator('#rf-c-event').selectOption('potion_pulse');assert.equal(await ui.locator('#rf-c-target').isDisabled(),false);
    for(const [key,value] of [['radius','3'],['duration','60'],['pulseTicks','5']]){await ui.locator('[data-c-function-param='+key+']').fill(value);await ui.locator('[data-c-function-param='+key+']').press('Tab');}
    await ui.locator('#rf-save').click();await page.waitForFunction(async()=>{const r=await fetch('/api/state',{headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session')}});if(!r.ok)return false;const s=(await r.json()).state?.privateContent?.studio,b=s?.canvas.boards.find(x=>x.id===s.canvas.boardId);return b?.nodes.some(n=>n.ability==='potion'&&n.params.delivery==='lingering'&&n.params.radius===3&&n.params.duration===60&&n.params.pulseTicks===5);});
    await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    const log=path.join(directory,'logs/latest.log');let complete=false;for(let i=0;i<250;i++){if(fs.existsSync(log)&&fs.readFileSync(log,'utf8').includes('EXTERNAL_POTION_BROWSER_GAME_PASS')){complete=true;break;}await pause(200);}
    assert.ok(complete,'game throws and replicates the authored potion');assert.deepEqual(errors,[]);passed=true;console.log('PASS real potion editor: drink target identity, mounted fields, save/reload, authenticated give, client use packet, projectile flight/impact and native cloud');
  }catch(error){if(page)await page.screenshot({path:path.join(__dirname,'../evidence/potion-browser-failure.png'),fullPage:true}).catch(()=>{});throw error;}
  finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
