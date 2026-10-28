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
await ui.locator('#rf-studio-preview').waitFor();await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('原版资源测试');await ui.locator('#rf-create-confirm').click();await ui.locator('.object-card .rf-c-node-head').first().click();
const preview=ui.locator('#rf-c-inspector canvas[data-preview-ready=true]');await preview.waitFor();
async function choose(id){await ui.locator('[data-vanilla-pick]').fill(id);await ui.locator('[data-vanilla-pick]').dispatchEvent('change');}
await choose('minecraft:apple');await preview.waitFor();assert.ok(await preview.evaluate(c=>{let count=0,p=c.getContext('2d').getImageData(0,0,c.width,c.height).data;for(let i=0;i<p.length;i+=4)if(p[i]>p[i+1]*1.5&&p[i]>80&&p[i+3]>0)count++;return count>1000;}),'apple must have visible red pixels');
await ui.locator('[data-c-prop=previewPlace]').selectOption('hand');await choose('minecraft:diamond_sword');await preview.waitFor();await ui.locator('[data-c-prop=previewPlace]').selectOption('inventory');assert.equal(await ui.locator('[data-vanilla-pick]').inputValue(),'minecraft:apple');await preview.waitFor();
// The default apple plane faces slightly left of the camera. Dragging right brings
// it toward frontal view, increasing its projected width (the old reversed orbit shrank it).
const opaqueWidth=c=>{const p=c.getContext('2d').getImageData(0,0,c.width,c.height).data;let min=c.width,max=-1;for(let y=0;y<c.height;y++)for(let x=0;x<c.width;x++)if(p[(y*c.width+x)*4+3]>128){min=Math.min(min,x);max=Math.max(max,x);}return max-min;};
const widthBefore=await preview.evaluate(opaqueWidth),imageBefore=await preview.evaluate(c=>c.toDataURL()),cameraBefore=await ui.locator('#rf-c-transform').getAttribute('style');const bounds=await preview.boundingBox();await page.mouse.move(bounds.x+bounds.width/2,bounds.y+bounds.height/2);await page.mouse.down();await page.mouse.move(bounds.x+bounds.width/2+40,bounds.y+bounds.height/2);await page.mouse.up();
await page.frames().find(f=>f.parentFrame()).waitForFunction(image=>document.querySelector('#rf-c-inspector canvas')?.toDataURL()!==image,imageBefore);assert.ok(await preview.evaluate(opaqueWidth)>widthBefore+5,'Dragging right must turn the visible model right, not orbit it left');assert.equal(await ui.locator('#rf-c-transform').getAttribute('style'),cameraBefore,'Preview drag must not pan the board');
await page.screenshot({path:path.join(__dirname,'../evidence/vanilla-apple.png')});
await ui.locator('[data-c-field=kind]').selectOption('block');await choose('minecraft:oak_stairs');await preview.waitFor();const variant=ui.locator('[data-c-prop=previewVariant]');assert.ok(await variant.locator('option').count()>1);await variant.selectOption('facing=east,half=bottom,shape=straight');await preview.waitFor();const first=await preview.evaluate(c=>c.toDataURL());await preview.hover();await page.mouse.wheel(0,-100);const inner=page.frames().find(f=>f.parentFrame());await inner.waitForFunction(first=>document.querySelector('#rf-c-inspector canvas')?.toDataURL()!==first,first);
await page.screenshot({path:path.join(__dirname,'../evidence/vanilla-stairs.png')});
const thumbnail=ui.locator('.object-card img[data-preview-static]').first();await thumbnail.waitFor();const stairsImage=await thumbnail.getAttribute('src');assert.equal(await ui.locator('.object-card canvas').count(),0);assert.doesNotMatch(await ui.locator('.object-card').first().textContent(),/拖动旋转/);
const card=ui.locator('.object-card').first(),positionBefore=await card.getAttribute('style'),box=await thumbnail.boundingBox();await page.mouse.move(box.x+box.width/2,box.y+box.height/2);await page.mouse.down();await page.mouse.move(box.x+box.width/2+30,box.y+box.height/2+20);await page.mouse.up();assert.notEqual(await card.getAttribute('style'),positionBefore,'Dragging thumbnail moves the card');assert.equal(await thumbnail.getAttribute('src'),stairsImage,'Thumbnail must not rotate');
const boardCamera=await ui.locator('#rf-c-transform').getAttribute('style');await thumbnail.locator('..').hover();await page.mouse.wheel(0,-100);await page.frames().find(f=>f.parentFrame()).waitForFunction(old=>document.querySelector('#rf-c-transform').getAttribute('style')!==old,boardCamera);assert.equal(await thumbnail.getAttribute('src'),stairsImage,'Wheel over thumbnail zooms board only');
await choose('minecraft:oak_slab');await ui.locator('.object-card img[data-preview-ready=true]').first().waitFor();assert.notEqual(await ui.locator('.object-card img[data-preview-ready=true]').first().getAttribute('src'),stairsImage,'Slab and stairs have different thumbnails');

await choose('minecraft:chest');await ui.locator('#rf-c-inspector .rf-asset-error').filter({hasText:'特殊渲染器'}).waitFor();await choose('minecraft:not_a_real_block');await ui.locator('#rf-c-inspector .rf-asset-error').filter({hasText:'没有找到'}).waitFor();await choose('minecraft:stone');await preview.waitFor();
await ui.locator('#rf-save').click();await page.waitForFunction(()=>document.body.textContent.includes('已保存到当前世界'));const board=state.privateContent.studio.canvas.boards.find(b=>b.name.startsWith('原版资源测试'));assert.equal(board.nodes.find(n=>n.type==='object').props.appearance,'minecraft:stone');assert.ok(!state.privateContent.studio.assets?.length);assert.ok(Buffer.byteLength(JSON.stringify(state))<500000,'vanilla library must not be serialized into user draft');
await page.reload();await ui.locator('.object-card img[data-preview-ready=true]').first().waitFor();assert.deepEqual(errors,[]);console.log('PASS vanilla: offline original apple pixels, separate hand appearance, stairs and blockstate, drag direction/board isolation/static thumbnails and distinct block shapes, zoom, unsupported/missing notices, save/reload, no vanilla data in draft');
}finally{await browser.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
