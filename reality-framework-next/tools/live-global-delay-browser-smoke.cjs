const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke');
const pause=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await pause(1000);assert.ok(fs.existsSync(session),'game bridge readiness');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin;const browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
    page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    // Repair only the two fixture nodes from attempt a, whose exact draft is backed up
    // in evidence. Do not relax production validation or rewrite any user-authored board.
    const repaired=await page.evaluate(async()=>{
      const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};
      const saved=await (await fetch('/api/state',{headers})).json();let changed=false;
      for(const b of saved.state?.privateContent?.studio?.canvas?.boards||[])if(b.name==='全局延迟浏览器测试')
        for(const n of b.nodes)if(['player-result','world-result'].includes(n.id)&&n.type==='effect'&&n.text===undefined&&n.enabled===undefined&&n.color===undefined){Object.assign(n,{text:'',enabled:true,color:'#ffffff'});changed=true;}
      if(changed){const r=await fetch('/api/state',{method:'PUT',headers,body:JSON.stringify({revision:saved.revision,state:saved.state})});if(!r.ok)throw Error('QA fixture repair rejected');}return changed;
    });if(repaired)await page.reload();
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('world');await ui.locator('#rf-new-name').fill('全局延迟浏览器测试');await ui.locator('#rf-create-confirm').click();
    const frame=page.frames().find(f=>f.parentFrame());await frame.evaluate(async()=>{
      const s=structuredClone(window.openai.widgetState),studio=s.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes.find(n=>n.type==='object');
      for(const [id,domain] of [['globaldelaybrowser:p','player'],['globaldelaybrowser:w','world']])if(!studio.variables.some(v=>v.id===id))studio.variables.push({id,name:id,domain,initial:0});
      b.scope='event';b.nodes=[root,{id:'live-global-trigger',name:'组合延迟',type:'trigger',event:'day',x:330,y:100},
        {id:'player-result',name:'玩家输出',type:'effect',effect:'add',target:'actor',ref:'globaldelaybrowser:p',value:1,text:'',enabled:true,color:'#ffffff',x:620,y:20},
        {id:'world-result',name:'世界输出',type:'effect',effect:'add',target:'world',ref:'globaldelaybrowser:w',value:1,text:'',enabled:true,color:'#ffffff',x:620,y:240}];
      b.edges=[{id:'root-event',from:root.id,to:'live-global-trigger',port:'next'},{id:'event-player',from:'live-global-trigger',to:'player-result',port:'next'},{id:'event-world',from:'live-global-trigger',to:'world-result',port:'next'}];await window.openai.setWidgetState(s);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select=live-global-trigger]').click();
    await ui.locator('[data-c-combination=mode]').selectOption('ordered');await ui.locator('[data-c-combination-add]').click();
    await ui.locator('[data-c-trigger-add=timer]').click();await ui.locator('[data-c-trigger-param=ticks]').fill('20');await ui.locator('[data-c-trigger-param=ticks]').press('Tab');
    assert.match(await ui.locator('#rf-c-inspector').innerText(),/离线时等原玩家回来/);
    await page.waitForFunction(async()=>{const r=await fetch('/api/state',{headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session')}});if(!r.ok)return false;const d=await r.json(),s=d.state?.privateContent?.studio,b=s?.canvas.boards.find(x=>x.id===s.canvas.boardId),t=b?.nodes.find(n=>n.id==='live-global-trigger');return t?.events?.join(',')==='day,day'&&t.eventMode==='ordered'&&t.mounts?.timer?.mode==='delay'&&t.mounts.timer.ticks===20;});
    await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'规则已发布并启用'}).waitFor();
    // Bind through the authenticated server API; publishing a definition alone never grants it.
    await page.evaluate(async()=>{
      const auth={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};
      const state=await (await fetch('/api/state',{headers:auth})).json();
      const read=await (await fetch('/api/variables',{method:'PUT',headers:auth,body:JSON.stringify({operation:'read',revision:state.revision})})).json();
      for(const id of ['globaldelaybrowser:p','globaldelaybrowser:w']){
        const response=await fetch('/api/variables',{method:'PUT',headers:auth,body:JSON.stringify({operation:'grant',revision:state.revision,variable:id,player:read.self})});if(!response.ok)throw Error('explicit variable grant rejected: '+await response.text());
      }
    });
    await page.waitForFunction(async()=>{const r=await fetch('/api/variables',{method:'PUT',headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'},body:JSON.stringify({operation:'read',revision:0})});if(!r.ok)return false;const d=await r.json();return d.players?.find(p=>p.id===d.self)?.values?.['globaldelaybrowser:p']===1&&d.world?.['globaldelaybrowser:w']===1;},null,{polling:400,timeout:20000});
    const log=path.join(directory,'logs/latest.log');let fixtureFinished=false;
    for(let i=0;i<150;i++){if(fs.existsSync(log)&&fs.readFileSync(log,'utf8').includes('EXTERNAL_GLOBAL_DELAY_BROWSER_GAME_PASS')){fixtureFinished=true;break;}await pause(200);}
    assert.ok(fixtureFinished,'game-side late assertion proves no repeated completion');assert.deepEqual(errors,[]);passed=true;console.log('PASS real global delay editor: ordered day events, timer inspector, save/reload, authenticated publication and binding, actual player/world outputs and late no-repeat assertion');
  }catch(error){if(page)await page.screenshot({path:path.join(__dirname,'../evidence/global-delay-browser-failure.png'),fullPage:true}).catch(()=>{});throw error;}
  finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
