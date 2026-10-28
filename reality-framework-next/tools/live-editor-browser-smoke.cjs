const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<90;i++)await delay(1000);assert.ok(fs.existsSync(session),'game bridge readiness');
const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin;const browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
try{const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
// Only this isolated harness's previous injected fixture is repaired. A failed test must not
// leave an invalid board that prevents the next run from reaching the actual editor workflow.
await page.evaluate(async()=>{const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'},r=await fetch('/api/state',{headers});if(!r.ok)throw Error(await r.text());const draft=await r.json();let changed=false;for(const b of draft.state?.privateContent?.studio?.canvas?.boards||[])if(b.name==='真实浏览器交付测试 · 背包 / 手持'&&b.nodes.some(n=>n.id.startsWith('e2e-'))){const ids=new Set(b.nodes.filter(n=>n.id.startsWith('e2e-')).map(n=>n.id));b.nodes=b.nodes.filter(n=>!ids.has(n.id));b.edges=b.edges.filter(e=>!ids.has(e.from)&&!ids.has(e.to));changed=true;}if(changed){const saved=await fetch('/api/state',{method:'PUT',headers,body:JSON.stringify({revision:draft.revision,state:draft.state})});if(!saved.ok)throw Error(await saved.text());}});await page.reload();
await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('真实浏览器交付测试');await ui.locator('#rf-create-confirm').click();
// Save a genuine direct-trigger + placement graph through the page bridge. Generation must use
// the server compiler, not the preview's current appearance or an unsupported plain substitute.
const frame=page.frames().find(f=>f.parentFrame());await frame.evaluate(async()=>{
 const state=structuredClone(window.openai.widgetState),studio=state.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes.find(n=>n.type==='object');
 if(!studio.variables.some(v=>v.id==='e2e:placed'))studio.variables.push({id:'e2e:placed',name:'放置次数',domain:'world',initial:0});
 if(!studio.variables.some(v=>v.id==='e2e:itemclock'))studio.variables.push({id:'e2e:itemclock',name:'物品计时',domain:'item',initial:0});b.values={...b.values,'e2e:itemclock':0};
 b.nodes.push({id:'e2e-place',name:'放置',type:'function',ability:'place',enabled:true,parentId:root.id,params:{},x:300,y:70},
 {id:'e2e-block',name:'放置方块',type:'object',kind:'block',entry:false,props:{appearance:'minecraft:chest'},values:{},slots:[],x:600,y:70},
 {id:'e2e-container',name:'个人箱子',type:'function',ability:'container',enabled:true,parentId:'e2e-block',params:{container:true},slots:[{slot:0,item:'minecraft:diamond',count:3}],x:850,y:70},
 {id:'e2e-trigger',name:'成功放置后',type:'trigger',event:'place',mounts:{range:{enabled:true,mode:'inside',region:{subject:'actor',shape:'dimension',origin:'fixed',dimension:'minecraft:overworld',minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0,radius:0}}},x:300,y:300},
 {id:'e2e-effect',name:'增加计数',type:'effect',effect:'add',target:'world',ref:'e2e:placed',value:1,text:'',enabled:true,color:'#ffffff',x:600,y:300},
 {id:'e2e-clock',name:'范围与定时',type:'trigger',event:'tick',mounts:{range:{enabled:true,mode:'inside',region:{subject:'self',shape:'dimension',origin:'fixed',dimension:'minecraft:overworld',minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0,radius:0}},timer:{enabled:true,mode:'interval',unit:'tick',ticks:20,exit:'cancel'}},x:300,y:600},
 {id:'e2e-clock-effect',name:'实际物品计时',type:'effect',effect:'add',target:'self',ref:'e2e:itemclock',value:1,text:'',enabled:true,color:'#ffffff',x:600,y:600},
 {id:'e2e-combination',name:'组合事件浏览器测试',type:'trigger',event:'use_air',x:300,y:850});
 for(const [from,to,mount] of [[root.id,'e2e-place',true],['e2e-place','e2e-block',false],['e2e-block','e2e-container',true],[root.id,'e2e-trigger',false],['e2e-trigger','e2e-effect',false],['e2e-place','e2e-effect',false],[root.id,'e2e-clock',false],['e2e-clock','e2e-clock-effect',false]])b.edges.push({id:from+'-'+to,from,to,port:'next',mount});
 b.edges.push({id:'e2e-combo-in',from:root.id,to:'e2e-combination',port:'next'},{id:'e2e-combo-out',from:'e2e-combination',to:'e2e-clock-effect',port:'next'});
 await window.openai.setWidgetState(state);
});await page.reload();await ui.locator('[data-c-deliver]').waitFor();
// Configure through the actual inspector controls, then verify saved data survives reload.
await ui.locator('[data-c-node="e2e-combination"]').click({force:true});
await ui.locator('[data-c-combination="mode"]').selectOption('all');
await ui.locator('[data-c-combination-add]').click();
await ui.locator('[data-c-combination="event"][data-index="1"]').selectOption('attack');
await ui.locator('[data-c-combination="window"]').fill('100');await ui.locator('[data-c-combination="window"]').press('Tab');
await ui.locator('[data-c-trigger-add="timer"]').click();await ui.locator('[data-c-trigger-param="ticks"]').fill('3');await ui.locator('[data-c-trigger-param="ticks"]').press('Tab');
await page.waitForFunction(async()=>{const response=await fetch('/api/state',{headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session')}});if(!response.ok)return false;const d=await response.json();return d.state?.privateContent?.studio?.canvas?.boards?.some(b=>b.nodes.some(n=>n.id==='e2e-combination'&&n.eventMode==='all'&&n.eventWindow===100&&n.events?.join(',')==='use_air,attack'&&n.mounts?.timer?.mode==='delay'&&n.mounts.timer.ticks===3));});
await page.reload();await ui.locator('[data-c-deliver]').waitFor();
await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
await page.waitForFunction(async()=>{const response=await fetch('/api/variables',{method:'PUT',headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'},body:JSON.stringify({operation:'read',revision:0})});if(!response.ok)return false;const actual=await response.json();return actual.item?.['e2e:itemclock']>=1;},null,{polling:500,timeout:10000});
await page.locator('summary').filter({hasText:'游戏数值'}).click();await page.locator('[data-live-variable]').waitFor();
// Player selector is intentionally hidden when the selected variable belongs to an item.
assert.match(await page.locator('[data-live-player]').textContent(),/CanvasQA/);
// Use the real authenticated gateway to publish a definition, then exercise browser controls against the server.
const result=await page.evaluate(async()=>{const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};const read=await fetch('/api/state',{headers});if(!read.ok)throw Error(await read.text());const draft=await read.json();const variables=draft.state.privateContent.studio.variables;if(!variables.some(v=>v.id==='e2e:score'))variables.push({id:'e2e:score',name:'端到端测试值',domain:'player',initial:10});const saved=await fetch('/api/state',{method:'PUT',headers,body:JSON.stringify({revision:draft.revision,state:draft.state})});return saved.status;});assert.equal(result,200);
await page.reload();await page.locator('summary').filter({hasText:'游戏数值'}).click();await page.locator('[data-live-publish]').click();await page.locator('[data-live-variable] option[value="e2e:score"]').waitFor({state:'attached'});await page.locator('[data-live-variable]').selectOption('e2e:score');
assert.ok(await page.getByRole('button',{name:'设置已有数值',exact:true}).isDisabled());await page.getByRole('button',{name:'给予默认值',exact:true}).click();await page.waitForFunction(()=>!document.querySelector('[aria-label="游戏实际数值"]').disabled);
await page.getByLabel('游戏实际数值').fill('27');await page.getByRole('button',{name:'设置已有数值',exact:true}).click();await page.waitForFunction(()=>document.querySelector('[aria-label="游戏实际数值"]').value==='27'&&!document.querySelector('[data-live-refresh]').disabled);
const live=await page.evaluate(async()=>{const r=await fetch('/api/variables',{method:'PUT',headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'},body:JSON.stringify({operation:'read',revision:0})});if(!r.ok)throw Error(await r.text());return r.json();});assert.equal(live.players.find(p=>p.id===live.self).values['e2e:score'],27);assert.match(live.held,/真实浏览器交付测试/);
await page.getByRole('button',{name:'移除绑定',exact:true}).click();await page.waitForFunction(()=>document.querySelector('[aria-label="游戏实际数值"]').disabled);assert.deepEqual(errors,[]);
await page.screenshot({path:path.resolve(__dirname,'../evidence/external-real-browser.png')});passed=true;console.log('PASS real browser -> authenticated gateway -> game: save direct-trigger/range+interval/placement/container graph, give, real inventory tick output, read inventory, publish, grant, set, remove');
}catch(error){if(page&&!page.isClosed()){await page.screenshot({path:path.resolve(__dirname,'../evidence/external-real-browser-failure.png')}).catch(()=>{});console.error('Editor status:',await page.frameLocator('#codex-visualization').locator('#rf-status').innerText().catch(()=>'(not available)'));}throw error;}
finally{await browser.close();fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');fs.rmSync(session,{force:true});}
})().catch(e=>{console.error(e.message.replace(/http:\/\/127\.0\.0\.1:[0-9]+\/#[^\s]+/g,'[local session]'));process.exitCode=1;});
