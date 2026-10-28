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
await ui.locator('#rf-studio-preview').waitFor();await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('entity');await ui.locator('#rf-new-name').fill('生物预览测试');await ui.locator('#rf-create-confirm').click();await ui.locator('.object-card .rf-c-node-head').first().click();
const preview=ui.locator('#rf-c-inspector canvas[data-preview-ready=true]'),thumbnail=ui.locator('.object-card img[data-preview-static]').first();async function choose(id){await ui.locator('[data-vanilla-pick]').fill(id);await ui.locator('[data-vanilla-pick]').dispatchEvent('change');await preview.waitFor();await thumbnail.waitFor();}
await choose('minecraft:pig');const pig=await thumbnail.getAttribute('src');assert.ok(await preview.evaluate(c=>{const p=c.getContext('2d').getImageData(0,0,c.width,c.height).data;let pixels=0;for(let i=3;i<p.length;i+=4)if(p[i]>100)pixels++;return pixels>1000;}));
await choose('minecraft:sheep');assert.notEqual(await thumbnail.getAttribute('src'),pig);const sheep=await thumbnail.getAttribute('src');await page.screenshot({path:path.join(__dirname,'../evidence/entity-sheep.png')});
await choose('minecraft:creeper');const creeper=await thumbnail.getAttribute('src');assert.notEqual(creeper,sheep);await page.screenshot({path:path.join(__dirname,'../evidence/entity-creeper.png')});
const image=await preview.evaluate(c=>c.toDataURL()),box=await preview.boundingBox();await page.mouse.move(box.x+box.width/2,box.y+box.height/2);await page.mouse.down();await page.mouse.move(box.x+box.width/2+35,box.y+box.height/2+20);await page.mouse.up();await page.frames().find(f=>f.parentFrame()).waitForFunction(old=>document.querySelector('#rf-c-inspector canvas')?.toDataURL()!==old,image);assert.equal(await thumbnail.getAttribute('src'),creeper,'Inspector rotation must not change main card thumbnail');assert.equal(await ui.locator('.object-card canvas').count(),0);
await choose('minecraft:zombie');await page.screenshot({path:path.join(__dirname,'../evidence/entity-zombie.png')});

async function look(key,value){await ui.locator('[data-entity-look='+key+']').selectOption(value);await preview.waitFor();await thumbnail.waitFor();}
await choose('minecraft:sheep');const adult=await thumbnail.getAttribute('src');await look('entityAge','baby');assert.notEqual(await thumbnail.getAttribute('src'),adult);await page.screenshot({path:path.join(__dirname,'../evidence/entity-baby.png')});
await choose('minecraft:villager');await look('entityAge','adult');await look('entityBiome','desert');const villager=await thumbnail.getAttribute('src');await look('entityProfession','farmer');await look('entityProfessionLevel','diamond');assert.notEqual(await thumbnail.getAttribute('src'),villager);await page.screenshot({path:path.join(__dirname,'../evidence/entity-profession.png')});await look('entityAge','baby');await look('entityAge','adult');
await choose('minecraft:zombie');await look('entityGear_head','diamond');await look('entityGear_chest','iron');await look('entityGear_legs','gold');await look('entityGear_feet','netherite');await ui.locator('[data-entity-look=entityGear_mainhand]').fill('minecraft:diamond_sword');await ui.locator('[data-entity-look=entityGear_mainhand]').dispatchEvent('change');await preview.waitFor();await thumbnail.waitFor();await page.screenshot({path:path.join(__dirname,'../evidence/entity-equipment.png')});await look('entityAge','baby');await preview.waitFor();await look('entityAge','adult');
const supported=JSON.parse(fs.readFileSync(path.join(__dirname,'../../creator-ui-prototype/entity-resources.json'),'utf8'));for(const [id,config] of Object.entries(supported.entities)){await choose(id);if(config.baby){await look('entityAge','baby');await look('entityAge','adult');}}
await choose('minecraft:zombie_villager');await look('entityBiome','taiga');await look('entityProfession','librarian');await look('entityProfessionLevel','emerald');await look('entityGear_chest','leather');await look('entityAge','baby');await look('entityAge','adult');
await choose('minecraft:villager');await look('entityProfession','farmer');
await ui.locator('[data-vanilla-pick]').fill('minecraft:ender_dragon');await ui.locator('[data-vanilla-pick]').dispatchEvent('change');await ui.locator('#rf-c-inspector .rf-asset-error').filter({hasText:'尚未接入'}).waitFor();await choose('minecraft:cow');
await ui.locator('#rf-save').click();await page.waitForFunction(()=>document.body.textContent.includes('已保存到当前世界'));const authored=state.privateContent.studio.canvas.boards.flatMap(b=>b.nodes).find(n=>n.name==='生物预览测试');assert.equal(authored.props.entityProfession,'farmer');assert.equal(authored.props.entityGear_head,'diamond');assert.equal(authored.props.entityGear_mainhand,'minecraft:diamond_sword');assert.ok(!state.privateContent.studio.entityResources);assert.ok(Buffer.byteLength(JSON.stringify(state))<500000);await page.reload();await thumbnail.waitFor();assert.deepEqual(errors,[]);console.log('PASS entities: '+Object.keys(supported.entities).length+' species render offline, distinct pig/sheep/creeper images, sidebar rotation isolates static card, unsupported notice, save/reload');
}finally{await browser.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
