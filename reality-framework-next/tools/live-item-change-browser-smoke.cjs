const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke'),pause=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await pause(1000);assert.ok(fs.existsSync(session),'bridge readiness');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin,browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    const log=path.join(directory,'logs/latest.log'),wait=async marker=>{for(let i=0;i<300;i++){if(fs.existsSync(log)&&fs.readFileSync(log,'utf8').includes(marker))return;await pause(100);}throw Error('Missing game marker: '+marker);};
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('物品连锁浏览器测试');await ui.locator('#rf-create-confirm').click();
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const s=structuredClone(window.openai.widgetState),studio=s.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes[0];root.props={appearance:'minecraft:apple',handSkin:'minecraft:apple'};root.values={};root.slots=[];b.values={'itemchangebrowser:x':0};
      for(const [key,domain,initial] of [['san','player',50],['x','item',0]])if(!studio.variables.some(v=>v.id==='itemchangebrowser:'+key))studio.variables.push({id:'itemchangebrowser:'+key,name:'物品连锁 '+key,domain,initial});
      const trigger=(id,source,ref,y)=>({id,type:'trigger',name:id,event:'eat',watchMode:'selected',watches:[{source,ref:'itemchangebrowser:'+ref}],x:330,y});
      const effect=(id,target,ref,value,y)=>({id,type:'effect',name:id,effect:'add',target,ref:'itemchangebrowser:'+ref,value,text:'',enabled:true,color:'#ffffff',x:670,y});
      b.nodes=[root,trigger('监听持有人','actor','san',20),trigger('监听自身','self','x',260),effect('自身加一','self','x',1,20),effect('玩家减一','actor','san',-1,260)];
      b.edges=[['a',root.id,'监听持有人'],['b',root.id,'监听自身'],['c','监听持有人','自身加一'],['d','监听自身','玩家减一']].map(([id,from,to])=>({id,from,to,port:'next'}));await window.openai.setWidgetState(s);
    });await page.reload();
    // Publish definitions before activating watchers, then explicitly bind the player value.
    await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    await wait('EXTERNAL_ITEM_CHANGE_SEED_PREPARED');
    const set=body=>page.evaluate(async body=>{const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};const current=await(await fetch('/api/state',{headers})).json();const r=await fetch('/api/variables',{method:'PUT',headers,body:JSON.stringify({...body,revision:current.revision})});if(!r.ok)throw Error(await r.text());},body);
    await set({variable:'itemchangebrowser:san',operation:'grant'});await set({variable:'itemchangebrowser:san',operation:'set',value:50});
    for(const id of ['监听持有人','监听自身']){await ui.locator('[data-c-action=fit]').click();await ui.locator(`[data-c-select="${id}"]`).click();await ui.locator('[data-c-field=event]').selectOption('change');assert.match(await ui.locator('#rf-c-inspector').innerText(),/实际持有人/);}
    await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    await pause(1000);await set({variable:'itemchangebrowser:san',operation:'set',value:49});await wait('EXTERNAL_ITEM_CHANGE_CLIENT_FIRST');await set({variable:'itemchangebrowser:san',operation:'set',value:48});await pause(1200);await set({variable:'itemchangebrowser:san',operation:'set',value:29});await wait('EXTERNAL_ITEM_CHANGE_BROWSER_GAME_PASS');
    assert.deepEqual(errors,[]);passed=true;console.log('PASS item change live browser: event and watch controls, save/reload, publication, actual hand item and player packets, loop suppression and independent next input');
  }catch(error){if(page)await page.screenshot({path:path.join(__dirname,'../evidence/item-change-browser-failure.png'),fullPage:true}).catch(()=>{});throw error;}
  finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(error=>{console.error(String(error.message).replace(/(https?:\/\/[^\s"'<>]*#)[^\s"'<>]+/g,'$1<redacted>').replace(/Bearer\s+[^\s"'<>]+/gi,'Bearer <redacted>'));process.exitCode=1;});
