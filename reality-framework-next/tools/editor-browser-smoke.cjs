const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
(async()=>{
let state=null,revision=0,enabled=true,ruleRevision=0,deny=false;
const html=fs.readFileSync(path.join(__dirname,'../versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html'));
const server=http.createServer(async(req,res)=>{
if(req.url==='/'){res.setHeader('Content-Type','text/html; charset=utf-8');res.end(html);return;}
if(req.headers.authorization!=='Bearer test-session'){res.writeHead(403);res.end('Forbidden');return;}
let raw='';for await(const chunk of req)raw+=chunk;res.setHeader('Content-Type','application/json');
if(req.url==='/api/rules'){if(req.method==='PUT'){const body=JSON.parse(raw);assert.equal(body.revision,ruleRevision);enabled=body.enabled;ruleRevision++;}res.end(JSON.stringify({revision:ruleRevision,rules:[{id:'rule-1',name:'每天扣理智',enabled}]}));return;}
if(req.method==='PUT'){const body=JSON.parse(raw);if(deny||body.revision!==revision){res.writeHead(409);res.end('其他页面已保存');return;}state=body.state;revision++;res.end(JSON.stringify({revision}));return;}
res.end(JSON.stringify({state,revision,format:1}));
});await new Promise(r=>server.listen(0,'127.0.0.1',r));
const url='http://127.0.0.1:'+server.address().port;
const browser=await chromium.launch({headless:true,channel:'msedge'});
try{
const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url)?route.continue():route.abort());
const page=await context.newPage(),errors=[];page.on('pageerror',e=>{errors.push(e.message);console.error('PAGE ERROR',e.message);});page.on('console',m=>{if(m.type()==='error')console.error('CONSOLE',m.text());});
await page.goto(url+'/#test-session');const ui=page.frameLocator('#codex-visualization');
await ui.locator('#rf-studio-preview').waitFor();await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('world');await ui.locator('#rf-new-name').fill('范围规则');await ui.locator('#rf-create-confirm').click();
await ui.locator('#rf-canvas-stage').click({button:'right',position:{x:500,y:250}});await ui.locator('[data-c-menu="add:trigger"]').click();
await ui.locator('[data-c-field=event]').selectOption('tick');await ui.locator('[data-c-trigger-add=range]').click();await ui.locator('[data-c-region=subject]').selectOption('target');await ui.locator('[data-c-region=shape]').selectOption('sphere');
await ui.locator('[data-c-region=radius]').fill('25');await ui.locator('[data-c-region=radius]').dispatchEvent('change');
await ui.locator('[data-c-trigger-add=timer]').click();await ui.locator('[data-c-trigger-param=ticks]').fill('40');await ui.locator('[data-c-trigger-param=ticks]').dispatchEvent('change');assert.equal(await ui.locator('.rf-c-trigger-mount').count(),2);
const inner=page.frames().find(f=>f.parentFrame());
await inner.evaluate(async()=>{const state=structuredClone(window.openai.widgetState),b=state.privateContent.studio.canvas.boards.find(x=>x.name==='范围规则'),t=b.nodes.find(n=>n.type==='trigger'),o=b.nodes.find(n=>n.type==='object');b.nodes.push({id:'smoke-output',name:'范围定时输出',type:'effect',effect:'glow',target:'actor',ref:'',value:1,text:'',enabled:true,color:'#ff0000',x:700,y:100});b.edges=[{id:'edge-root',from:o.id,to:t.id,port:'next'},{id:'edge-output',from:t.id,to:'smoke-output',port:'next'}];b.event='tick';b.timerElapsed=40;b.positions={target:{dimension:'minecraft:overworld',x:0,y:64,z:0,loaded:true}};await window.openai.setWidgetState(state);});
await ui.locator('[data-c-action=run]').click();await inner.waitForFunction(()=>!document.querySelector('#rf-studio-preview').inert);assert.match(await ui.locator('#rf-c-output').innerText(),/范围定时输出：已模拟/);
await ui.locator('[data-c-action=run]').click();await inner.waitForFunction(()=>!document.querySelector('#rf-studio-preview').inert);assert.doesNotMatch(await ui.locator('#rf-c-output').innerText(),/范围定时输出：已模拟/);
await ui.locator('[data-c-action=toggle-rule]').click();await ui.locator('#rf-save').click();
await page.waitForFunction(()=>document.body.textContent.includes('已保存到当前世界'));
assert.ok(state);let b=state.privateContent.studio.canvas.boards.find(x=>x.name==='范围规则');assert.equal(b.enabled,false);assert.equal(b.nodes.find(n=>n.type==='trigger').mounts.range.region.radius,25);assert.equal(b.nodes.find(n=>n.type==='trigger').mounts.timer.ticks,40);
await page.reload();await ui.locator('[data-c-action=toggle-rule]').waitFor();assert.match(await ui.locator('[data-c-action=toggle-rule]').textContent(),/已停用/);assert.equal(await ui.locator('.rf-c-trigger-mount').count(),2);await ui.locator('[data-c-trigger-select][data-mount-kind=timer]').click();assert.equal(await ui.locator('[data-c-trigger-param=ticks]').inputValue(),'40');
await ui.locator('[data-c-action=fit]').click();await page.screenshot({path:path.join(__dirname,'../evidence/trigger-mounts.png')});await ui.locator('#rf-database').click();await ui.locator('[data-db-rule="rule-1"]').click();await ui.locator('[data-db-rule="rule-1"]').filter({hasText:'启用'}).waitFor();assert.equal(enabled,false);await ui.locator('[data-c-open-board="'+b.id+'"]').click();
// A global combination keeps personal progress and supports a persisted completion delay.
const triggerId=state.privateContent.studio.canvas.boards.find(x=>x.name==='范围规则').nodes.find(n=>n.type==='trigger').id;
await ui.locator('[data-c-select="'+triggerId+'"]').click();await ui.locator('[data-c-trigger-add=timer]').click();await ui.locator('[data-c-trigger-param=enabled]').uncheck();
await ui.locator('[data-c-combination=mode]').selectOption('all');await ui.locator('[data-c-combination-add]').click();await ui.locator('[data-c-combination=event][data-index="1"]').selectOption('attack');
assert.match(await ui.locator('#rf-c-inspector').innerText(),/A 吃过、B 攻击过不能凑成一组/);
await ui.locator('[data-c-trigger-add=timer]').click();await ui.locator('[data-c-trigger-param=mode]').selectOption('delay');await ui.locator('[data-c-trigger-param=enabled]').check();await ui.locator('[data-c-trigger-param=ticks]').fill('5');await ui.locator('[data-c-trigger-param=ticks]').dispatchEvent('change');
await page.waitForFunction(()=>document.body.textContent.includes('已保存到当前世界'));
await page.reload();await ui.locator('[data-c-select="'+triggerId+'"]').click();assert.equal(await ui.locator('[data-c-combination=mode]').inputValue(),'all');
const combinationBoard=state.privateContent.studio.canvas.boards.find(x=>x.name==='范围规则');assert.equal(combinationBoard.scope,'event');assert.deepEqual(combinationBoard.nodes.find(n=>n.id===triggerId).events,['eat','attack']);
assert.equal(combinationBoard.nodes.find(n=>n.id===triggerId).mounts.timer.mode,'delay');assert.equal(combinationBoard.nodes.find(n=>n.id===triggerId).mounts.timer.enabled,true);assert.equal(combinationBoard.triggerRuntime,undefined,'toggle cleared simulated progress');
deny=true;await ui.locator('[data-c-action=toggle-rule]').click();await page.waitForFunction(()=>document.body.textContent.includes('未保存：'));assert.equal(state.privateContent.studio.canvas.boards.find(x=>x.name==='范围规则').enabled,false);
assert.deepEqual(errors,[]);console.log('PASS browser: combined trigger range/timer mounting/inspector, combined execution/dedup, draft switch, server receipt, reload/session token, live rule toggle, save conflict retains server state');
}finally{await browser.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
