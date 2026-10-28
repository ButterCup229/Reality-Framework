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
await ui.locator('#rf-studio-preview').waitFor();await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('player');await ui.locator('#rf-new-name').fill('在线随机换肤');await ui.locator('#rf-create-confirm').click();
await ui.locator('.object-card .rf-c-node-head').first().click();await ui.locator('[data-player-skin=skinSource]').selectOption('online_random');await ui.locator('[data-player-skin=skinExcludeSelf]').uncheck();await ui.locator('[data-player-skin=skinFallback]').selectOption('original');assert.match(await ui.locator('.object-card').first().textContent(),/服务器在线玩家随机皮肤/);
await ui.locator('#rf-canvas-stage').click({button:'right',position:{x:500,y:250}});await ui.locator('[data-c-menu="add:effect"]').click();await ui.locator('[data-c-field=effect]').selectOption('appearance');await ui.locator('[data-player-skin=skinSource]').selectOption('online_random');await ui.locator('[data-player-skin=skinAvoidRepeat]').uncheck();await ui.locator('#rf-save').click();await page.waitForFunction(()=>document.body.textContent.includes('已保存到当前世界'));
let board=state.privateContent.studio.canvas.boards.find(b=>b.name==='在线随机换肤');assert.ok(board);assert.equal(board.nodes.find(n=>n.type==='object').props.skinExcludeSelf,false);assert.equal(board.nodes.find(n=>n.type==='effect').skinAvoidRepeat,false);
await page.reload();await ui.locator('.object-card').first().waitFor();await ui.locator('.object-card .rf-c-node-head').first().click();assert.equal(await ui.locator('[data-player-skin=skinSource]').inputValue(),'online_random');assert.equal(await ui.locator('[data-player-skin=skinFallback]').inputValue(),'original');assert.equal(await ui.locator('[data-player-skin=skinExcludeSelf]').isChecked(),false);
await page.screenshot({path:path.join(__dirname,'../evidence/player-skin-options.png')});assert.deepEqual(errors,[]);console.log('PASS player skin UI: player main card and appearance effect, random source, exclusions/fallback, save/reload, no page errors');
}finally{await browser.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
