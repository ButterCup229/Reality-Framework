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
await ui.locator('#rf-studio-preview').waitFor();await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('窥视配置回归');await ui.locator('#rf-create-confirm').click();await ui.locator('.object-card .rf-c-node-head').first().click();
await ui.locator('[data-c-attach=peek]').click();await ui.locator('[data-peek-add]').click();
await ui.locator('[data-peek-row="0"][data-peek-key=value]').fill('20');await ui.locator('[data-peek-row="0"][data-peek-key=value]').dispatchEvent('change');
await ui.locator('[data-peek-add]').click();
await ui.locator('[data-peek-row="1"][data-peek-key=source]').selectOption('world');
await ui.locator('[data-peek-row="1"][data-peek-key=value]').fill('-100');await ui.locator('[data-peek-row="1"][data-peek-key=value]').dispatchEvent('change');
assert.equal(await ui.locator('.ability-peek [data-c-out]').count(),0);
await ui.locator('#rf-save').click();await page.waitForFunction(()=>document.body.textContent.includes('已保存到当前世界'));
const board=state.privateContent.studio.canvas.boards.find(b=>b.name.startsWith('窥视配置回归')),peek=board.nodes.find(n=>n.ability==='peek');
assert.equal(peek.peekOverrides.length,2);assert.equal(peek.peekOverrides[0].value,20);assert.equal(peek.peekOverrides[1].source,'world');assert.equal(peek.peekOverrides[1].value,-100);
await page.screenshot({path:path.join(__dirname,'../evidence/peek-editor.png')});await page.reload();await ui.locator('.ability-peek .rf-c-node-head').first().click();assert.equal(await ui.locator('[data-peek-row="1"][data-peek-key=value]').inputValue(),'-100');
await ui.locator('[data-peek-remove="0"]').click();assert.equal(await ui.locator('[data-peek-row][data-peek-key=value]').count(),1);
assert.deepEqual(errors,[]);console.log('PASS peek editor: mounted capability, database references, multiple scopes, unrestricted finite values, no event output, authenticated save/reload, remove override');
}finally{await browser.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
