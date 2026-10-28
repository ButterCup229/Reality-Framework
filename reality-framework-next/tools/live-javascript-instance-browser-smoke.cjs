const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke');
const pause=ms=>new Promise(r=>setTimeout(r,ms));
async function marker(text){const file=path.join(directory,'logs/latest.log');for(let i=0;i<150;i++){if(fs.existsSync(file)&&fs.readFileSync(file,'utf8').includes(text))return;await pause(200);}throw Error('Missing game evidence: '+text);}
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await pause(1000);assert.ok(fs.existsSync(session),'game bridge readiness');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin;const browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
    page=await context.newPage();page.setDefaultTimeout(30000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    const create=async(kind,name)=>{await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption(kind);await ui.locator('#rf-new-name').fill(name);await ui.locator('#rf-create-confirm').click();};
    await create('world','高级卡浏览器联调');
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const state=structuredClone(window.openai.widgetState),s=state.privateContent.studio,b=s.canvas.boards.find(x=>x.id===s.canvas.boardId),root=b.nodes.find(n=>n.type==='object');
      for(const [id,domain,initial] of [['jsbrowser:score','player',10],['jsbrowser:world','world',20]])if(!s.variables.some(v=>v.id===id))s.variables.push({id,name:id,domain,initial});
      b.scope='event';b.event='pickup';
      b.nodes=[root,{id:'js-browser-trigger',name:'实际拾取',type:'trigger',event:'pickup',x:320,y:40},
        {id:'js-browser-static',name:'同批普通效果',type:'effect',effect:'add',target:'actor',ref:'jsbrowser:score',value:1,text:'',enabled:true,color:'#ffffff',x:610,y:20},
        {id:'js-browser-code',name:'高级代码',type:'script',language:'javascript',source:'',published:'',enabled:true,permissions:{},x:610,y:280}];
      b.edges=[{id:'js-in',from:root.id,to:'js-browser-trigger',port:'next'},{id:'js-static',from:'js-browser-trigger',to:'js-browser-static',port:'next'},{id:'js-code',from:'js-browser-trigger',to:'js-browser-code',port:'next'}];
      await window.openai.setWidgetState(state);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select=js-browser-code]').click();
    const source="actor.add('jsbrowser:score', 2); world.add('jsbrowser:world', 3);";
    await ui.locator('[data-c-script-source]').fill(source);await ui.locator('[data-c-script-source]').press('Tab');
    for(const [role,id] of [['actor','jsbrowser:score'],['world','jsbrowser:world']])await ui.locator(`[data-c-script-permission=write][data-c-script-role=${role}][data-c-script-ref="${id}"]`).check();
    await ui.locator('[data-c-action=script-publish]').click();await ui.locator('#rf-c-inspector').getByRole('status').filter({hasText:'已选用'}).waitFor();
    await ui.locator('[data-c-publish]').click();await ui.locator('#rf-status').filter({hasText:'规则已发布并启用'}).waitFor();
    await page.evaluate(async()=>{
      const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};
      const state=await (await fetch('/api/state',{headers})).json();const read=await (await fetch('/api/variables',{method:'PUT',headers,body:JSON.stringify({operation:'read',revision:0})})).json();
      for(const id of ['jsbrowser:score','jsbrowser:world']){const r=await fetch('/api/variables',{method:'PUT',headers,body:JSON.stringify({operation:'grant',revision:state.revision,variable:id,player:read.self})});if(!r.ok)throw Error(await r.text());}
    });
    await marker('EXTERNAL_JAVASCRIPT_BROWSER_GAME_PASS');
    const actual=await page.evaluate(async()=>{const r=await fetch('/api/variables',{method:'PUT',headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'},body:JSON.stringify({operation:'read',revision:0})});if(!r.ok)throw Error(await r.text());return r.json();});
    assert.equal(actual.players.find(p=>p.id===actual.self).values['jsbrowser:score'],13);assert.equal(actual.world['jsbrowser:world'],23);
    await create('block','实例浏览器联调');
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const state=structuredClone(window.openai.widgetState),s=state.privateContent.studio,b=s.canvas.boards.find(x=>x.id===s.canvas.boardId),root=b.nodes.find(n=>n.type==='object');
      if(!s.variables.some(v=>v.id==='instancebrowser:own'))s.variables.push({id:'instancebrowser:own',name:'实例保留值',domain:'block',initial:7});
      b.nodes=[root];b.edges=[];root.props.appearance='minecraft:stone';root.values={'instancebrowser:own':7};
      await window.openai.setWidgetState(state);
    });await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();await marker('EXTERNAL_INSTANCE_BROWSER_READY');
    await ui.locator('[data-c-instance=read]').first().click();await ui.locator('[data-c-instance=apply]').waitFor();
    // Read after the instance opener's draft-save barrier, not while its prior autosave is pending.
    const draftBefore=await page.evaluate(async()=>{const r=await fetch('/api/state',{headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session')}});return (await r.json()).state;});
    await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select]').first().click();
    await ui.locator('[data-vanilla-pick]').fill('minecraft:diamond_block');await ui.locator('[data-vanilla-pick]').press('Tab');
    await ui.locator('[data-c-instance=apply]').click();await ui.locator('#rf-status').filter({hasText:'已仅应用到此实例'}).waitFor();await marker('EXTERNAL_INSTANCE_BROWSER_OVERRIDE_PASS');
    await ui.locator('[data-c-instance=restore]').click();await ui.locator('#rf-status').filter({hasText:'已恢复继承'}).waitFor();await marker('EXTERNAL_INSTANCE_BROWSER_RESTORE_PASS');
    await ui.locator('[data-c-instance=close]').click();
    const draftAfter=await page.evaluate(async()=>{const r=await fetch('/api/state',{headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session')}});return (await r.json()).state;});
    assert.deepEqual(draftAfter.privateContent.studio.canvas.boards,draftBefore.privateContent.studio.canvas.boards,'instance work does not overwrite template boards');
    assert.deepEqual(errors,[]);await page.screenshot({path:path.join(__dirname,'../evidence/javascript-instance-browser.png')});passed=true;
    console.log('PASS real browser/game: script inspector permission, selected source, server syntax publication, real pickup combined outputs; ray-selected block source, independent working copy, apply, client sibling isolation, restore, template preservation');
  }catch(error){if(page&&!page.isClosed()){await page.screenshot({path:path.join(__dirname,'../evidence/javascript-instance-browser-failure.png')}).catch(()=>{});console.error('Editor:',await page.frameLocator('#codex-visualization').locator('#rf-status').innerText().catch(()=>'(unavailable)'));}throw error;}
  finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(error=>{console.error(error.message.replace(/http:\/\/127\.0\.0\.1:[0-9]+\/#[^\s]+/g,'[local session]'));process.exitCode=1;});
