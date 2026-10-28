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
await ui.locator('#rf-studio-preview').waitFor();await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('entity');await ui.locator('#rf-new-name').fill('大小与碰撞测试');await ui.locator('#rf-create-confirm').click();await ui.locator('.object-card .rf-c-node-head').first().click();
const thumb=ui.locator('.object-card img[data-preview-static]').first(),preview=ui.locator('#rf-c-inspector canvas[data-preview-ready=true]');await thumb.waitFor();const before=await thumb.getAttribute('src');await ui.locator('[data-entity-scale]').fill('0.5');await ui.locator('[data-entity-scale]').dispatchEvent('change');await thumb.waitFor();assert.notEqual(await thumb.getAttribute('src'),before);
await ui.locator('[data-c-attach=physics]').click();await ui.locator('[data-entity-body=mode]').selectOption('custom');await ui.locator('[data-entity-body=width]').fill('1.25');await ui.locator('[data-entity-body=width]').dispatchEvent('change');await ui.locator('[data-entity-body=height]').fill('2.5');await ui.locator('[data-entity-body=height]').dispatchEvent('change');await ui.locator('[data-entity-return]').click();await preview.waitFor();await thumb.waitFor();const thumbWithoutBox=await thumb.getAttribute('src');assert.ok(await preview.evaluate(c=>{let total=0;const pixels=c.getContext('2d').getImageData(0,0,c.width,c.height).data;for(let i=0;i<pixels.length;i+=4)if(pixels[i]>240&&pixels[i+1]>110&&pixels[i+1]<190&&pixels[i+2]<70)total++;return total>100;}),'Right preview must show orange collider');
await ui.locator('[data-entity-body-visible]').uncheck();await preview.waitFor();assert.equal(await thumb.getAttribute('src'),thumbWithoutBox,'Wireframe toggle must not alter thumbnail');await ui.locator('[data-entity-body-visible]').check();await preview.waitFor();await ui.locator('#rf-save').click();await page.waitForFunction(()=>document.body.textContent.includes('已保存到当前世界'));
const board=state.privateContent.studio.canvas.boards.find(b=>b.name.startsWith('大小与碰撞测试')),entity=board.nodes.find(n=>n.type==='object');assert.equal(entity.props.visualScale,.5);assert.deepEqual(entity.sharedBody,{mode:'custom',width:1.25,height:2.5});assert.equal(entity.props.speed,undefined);assert.equal(board.nodes.find(n=>n.ability==='physics').params.speed,undefined);
assert.equal(await ui.locator('[data-entity-look=entityAge]').count(),1,'Bare vanilla IDs retain appearance detail controls');await preview.scrollIntoViewIfNeeded();await page.screenshot({path:path.join(__dirname,'../evidence/entity-size-collision.png')});await page.reload();await thumb.waitFor();await ui.locator('.object-card .rf-c-node-head').first().click();assert.equal(await ui.locator('[data-entity-scale]').inputValue(),'0.5');await ui.locator('[data-c-attach=physics]').click();assert.equal(await ui.locator('[data-entity-body=width]').inputValue(),'1.25');assert.deepEqual(errors,[]);console.log('PASS size/collider: independent scale and shared dimensions, orange wireframe only in inspector, no speed field mutation, save/reload');
}finally{await browser.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
