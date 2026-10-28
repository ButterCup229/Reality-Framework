// Private headless context + in-memory world draft, never the user's real browser/profile.
const assert=require('node:assert/strict'),fs=require('node:fs'),http=require('node:http'),path=require('node:path');
const {chromium}=require(process.env.REALITY_PLAYWRIGHT||'C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const model=structuredClone(require('./studio-seed.json'));
const embedded=process.argv.includes('--embedded');
const source=path.join(__dirname,embedded?'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html':'index.html');
const b={id:'inventory-browser',kind:'player',name:'背包测试',enabled:true,values:{},camera:{x:20,y:20,zoom:.8},nodes:[
 {id:'root',name:'玩家',type:'object',kind:'player',entry:true,props:{},values:{},slots:[],x:20,y:40},
 {id:'out',name:'背包切换',type:'effect',effect:'inventory',target:'actor',inventoryProfile:'qa:one',value:0,text:'',enabled:true,color:'#ffffff',x:380,y:40}],edges:[{id:'edge',from:'root',to:'out',port:'next'}]};
model.canvas=require('./features/workspace/project-model.cjs').canvas([b]);model.view='canvas';
let state={privateContent:{studio:model},modelContent:{}},revision=0;
(async()=>{let browser,page;const errors=[];const server=http.createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(source));return;}
 res.setHeader('Content-Type','application/json');if(req.headers.authorization!=='Bearer inventory-browser'||req.url!=='/api/state'){res.writeHead(403);res.end('{}');return;}
 if(req.method==='PUT'){let raw='';for await(const x of req)raw+=x;const v=JSON.parse(raw);if(v.revision!==revision){res.writeHead(409);res.end('{}');return;}state=v.state;revision++;}res.end(JSON.stringify({state,revision,format:1}));
 });await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 try{browser=await chromium.launch({headless:true,channel:'msedge'});const context=await browser.newContext({viewport:{width:1650,height:1050}});page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));page.setDefaultTimeout(10000);
 const url='http://127.0.0.1:'+server.address().port;
 if(!embedded)await context.addInitScript(({initial})=>{if(window!==window.top)return;const key='reality:studio-v4:'+JSON.stringify([location.pathname,location.search]);if(!localStorage.getItem(key))localStorage.setItem(key,JSON.stringify(initial));},{initial:state});
 await context.route(/^https?:\/\//,r=>r.request().url().startsWith(url+'/')?r.continue():r.abort());await page.goto(url+'/#inventory-browser');const ui=page.frameLocator('#codex-visualization');
 await ui.locator('[data-c-node="out"]').click({position:{x:60,y:36}});await ui.locator('[data-c-field="inventoryProfile"]').fill('qa:edited');await ui.locator('[data-c-field="inventoryProfile"]').press('Tab');
 await ui.locator('[data-c-inventory-death="mode"]').selectOption('selected');await ui.locator('[data-c-inventory-death="scope"]').selectOption('list');await ui.locator('[data-c-inventory-death="profiles"]').fill('qa:edited\nqa:stored');await ui.locator('[data-c-inventory-death="profiles"]').press('Tab');
 await ui.locator('[data-c-inventory-group="快捷栏"]').click();await ui.locator('[data-c-inventory-group="背包"]').click();await ui.locator('[data-c-inventory-group="装备"]').click();await ui.locator('[data-c-inventory-death="respectKeepInventory"]').uncheck();
 const frame=page.frames().find(f=>f.parentFrame());await frame.waitForFunction(()=>window.openai.widgetState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='out').inventoryDeath?.respectKeepInventory===false);
 const savedState=embedded?state:await page.evaluate(()=>JSON.parse(localStorage.getItem('reality:studio-v4:'+JSON.stringify([location.pathname,location.search]))));
 let saved=savedState.privateContent.studio.canvas.boards[0].nodes.find(n=>n.id==='out');assert.equal(saved.inventoryProfile,'qa:edited');assert.deepEqual(saved.inventoryDeath.slots,[40]);assert.deepEqual(saved.inventoryDeath.profiles,['qa:edited','qa:stored']);assert.equal(saved.inventoryDeath.respectKeepInventory,false);
 await page.reload();await ui.locator('[data-c-node="out"]').click({position:{x:60,y:36}});assert.equal(await ui.locator('[data-c-field="inventoryProfile"]').inputValue(),'qa:edited');assert.equal(await ui.locator('[data-c-inventory-slot="40"]').isChecked(),true);
 await page.screenshot({path:path.join(__dirname,`../reality-framework-next/evidence/inventory-editor-${embedded?'embedded':'standalone'}-20261012.png`),fullPage:true});assert.deepEqual(errors,[]);console.log('INVENTORY_BROWSER_PASS '+(embedded?'embedded':'standalone')+' inspector, custom banks, exact offhand only, keepInventory override, save/reload; no page errors');
 }catch(error){console.error('INVENTORY_BROWSER_DIAGNOSTIC',errors,await page?.frames().find(f=>f.parentFrame())?.evaluate(()=>({text:document.body.innerText.slice(-4500),state:window.openai?.widgetState?.privateContent?.studio?.canvas?.boardId})));await page?.screenshot({path:path.join(__dirname,'../reality-framework-next/evidence/inventory-editor-failure-20261012.png')});throw error;
 }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(e=>{console.error(e);process.exitCode=1;});
