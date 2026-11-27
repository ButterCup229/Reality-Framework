// Isolated HTTP fixtures only. Never opens a real world or grants game items.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence=path.resolve(process.env.NATIVE_BINDING_REPORT_DIR||'../deliverables/item-selection-shortcut-20261115/browser');fs.mkdirSync(evidence,{recursive:true});
const seed=structuredClone(require('./studio-seed.json'));seed.view='library';
let state={privateContent:{studio:seed},modelContent:{}},revision=0,calls=[];
const bound={selected:true,id:'a0296187-ac8b-44df-8574-bd65c419fdbe',sourceId:'sbp:12b7f558-4233-4dbb-a2cf-3730c000bd43',itemId:'sophisticatedbackpacks:diamond_backpack',blockId:'sophisticatedbackpacks:diamond_backpack',name:'线索背包',portable:true};
const lease={token:'17d264cf-b031-40ce-ada7-ab19b25fab7c',template:'76db1456-5606-4009-8ce4-c305d16547b0',player:'b8effb32-b431-43b6-8a4d-dcd993339268',slot:2};
let scratch={privateContent:{studio:{variables:[],assets:[],canvas:{boards:[{id:'native-item-minecraft:glass',kind:'item',name:'玻璃',values:{},nodes:[{id:'held',name:'玻璃',kind:'item',type:'object',props:{appearance:'minecraft:glass'},values:{}}],edges:[]}]}}}};
let itemRevision=0;const itemCalls=[];
async function until(check){const deadline=Date.now()+12000;while(!check()){assert.ok(Date.now()<deadline,'fixture state was not persisted');await new Promise(r=>setTimeout(r,30));}}
(async()=>{let browser,page;const errors=[];const server=http.createServer(async(req,res)=>{
 try{res.setHeader('Content-Type',req.url==='/'?'text/html;charset=utf-8':'application/json');if(req.url==='/'){res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
 assert.equal(req.headers.authorization,'Bearer native-binding');let body={};if(req.method==='PUT'){let raw='';for await(const part of req)raw+=part;body=JSON.parse(raw);}
 if(req.url==='/api/state'){if(req.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}res.end(JSON.stringify({state,revision,format:1}));return;}
 if(req.url==='/api/render-preview'){res.end(JSON.stringify({status:'unavailable'}));return;}
 if(req.url==='/api/context'){console.log('CONTEXT',bound);res.end(JSON.stringify({dimension:'minecraft:overworld',nativeSelection:bound}));return;}
 if(req.url==='/api/rules'){res.end(JSON.stringify({revision:0,rules:[]}));return;}
 if(req.url==='/api/instance'&&body.kind==='item'){
   assert.deepEqual(body.locator,lease);itemCalls.push(body.operation);
   if(body.operation==='apply'){assert.equal(body.document.privateContent.studio.canvas.boards[0].id,'native-item-minecraft:glass');scratch=body.document;itemRevision++;}
   if(body.operation==='restore')itemRevision++;
   res.end(JSON.stringify({kind:'item',locator:lease,editable:true,wholeStack:true,count:8,boardId:'native-item-minecraft:glass',name:'玻璃',revision:itemRevision,effectiveHash:'instance-'+itemRevision,mode:body.operation==='apply'?'override':'inherited',document:scratch}));return;
 }
 if(req.url==='/api/instance'){assert.equal(body.kind,'native');assert.equal(body.id,bound.id);assert.equal(body.operation,'read');calls.push(body);res.end(JSON.stringify({...bound,message:'绑定设置已保存'}));return;}
 throw Error('Unexpected game action: '+req.url);
 }catch(error){errors.push(error.stack);console.error('FIXTURE',req.url,error);res.statusCode=500;res.end(String(error));}
});await new Promise(r=>server.listen(0,'127.0.0.1',r));
try{browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1000}});const url='http://127.0.0.1:'+server.address().port;await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());page=await context.newPage();page.setDefaultTimeout(12000);page.on('pageerror',error=>errors.push(error.message));page.on('console',m=>console.log('BROWSER',m.type(),m.text()));await page.goto(url+'/#native-binding');const ui=page.frameLocator('#codex-visualization');await ui.locator('[data-native-id]').waitFor();assert.equal(await ui.locator('[data-c-deliver]').count(),0);assert.equal(await ui.locator('[data-c-publish]').count(),0);
assert.equal(await ui.locator('[data-native-shared]').count(),0);assert.equal(await ui.locator('[data-native-apply]').count(),0);await ui.getByRole('button',{name:'重新读取绑定'}).click();await until(()=>calls.length===1);
await page.screenshot({path:path.join(evidence,'native-bound-object.png'),fullPage:true});
await page.waitForTimeout(350);const boards=state.privateContent.studio.canvas.boards.filter(b=>b.nativeBinding?.id===bound.id);assert.equal(boards.length,1);assert.equal(boards[0].nativeBinding.sourceId,bound.sourceId);assert.equal(Object.hasOwn(boards[0].nativeBinding,'shared'),false);assert.equal(calls.filter(c=>c.operation==='apply').length,0);assert.deepEqual(errors,[]);
await page.reload();await ui.locator('[data-native-id]').waitFor();await page.waitForTimeout(350);assert.equal(state.privateContent.studio.canvas.boards.filter(b=>b.nativeBinding?.id===bound.id).length,1,'reopening the same instance reuses its card');assert.deepEqual(errors,[]);
bound.itemLocator=lease;await page.reload();
const apply=ui.locator('[data-c-instance="apply"]');await apply.waitFor();assert.equal(await apply.textContent(),'仅应用到这一叠');assert.ok(await apply.isEnabled());
assert.equal(await ui.locator('[data-native-id]').count(),0);await apply.click();await until(()=>itemCalls.includes('apply'));
await ui.locator('[data-c-instance="restore"]').click();await until(()=>itemCalls.includes('restore'));
assert.deepEqual(itemCalls,['read','apply','restore']);assert.deepEqual(errors,[]);
fs.writeFileSync(path.join(evidence,'result.json'),JSON.stringify({passed:true,checks:['auto-create real object reference','stable instance ID on reopen','native IDs visible','no give/publish controls','read-only identity round trip','no public inventory control or mutation','F8 locator opens editable held stack and can apply and restore'],calls,itemCalls,errors},null,2));console.log('NATIVE_BINDING_BROWSER_PASS');
}finally{fs.writeFileSync(path.join(evidence,'last-state.json'),JSON.stringify({state,errors},null,2));if(page){await page.screenshot({path:path.join(evidence,'last-page.png'),fullPage:true});fs.writeFileSync(path.join(evidence,'last-page.txt'),await page.frameLocator('#codex-visualization').locator('body').innerText());}if(browser)await browser.close();await new Promise(r=>server.close(r));}})().catch(error=>{console.error(error);process.exitCode=1;});
