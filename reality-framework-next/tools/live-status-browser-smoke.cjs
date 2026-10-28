const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke'),pause=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await pause(1000);assert.ok(fs.existsSync(session),'bridge readiness');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin,browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
    page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('临时状态浏览器测试');await ui.locator('#rf-create-confirm').click();
    const frame=page.frames().find(f=>f.parentFrame());await frame.evaluate(async()=>{
      const s=structuredClone(window.openai.widgetState),studio=s.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes.find(n=>n.type==='object');root.props.appearance='minecraft:apple';root.props.handSkin='minecraft:apple';
      for(const [id,domain] of [['statusbrowser:p','player'],['statusbrowser:w','world'],['statusbrowser:i','item']])if(!studio.variables.some(v=>v.id===id))studio.variables.push({id,name:id,domain,initial:50});
      b.values={'statusbrowser:i':50};const bread={...structuredClone(root),id:'status-bread',name:'临时面包',x:660,y:350,entry:false,props:{...root.props,appearance:'minecraft:bread',handSkin:'minecraft:bread'}};
      b.nodes=[root,bread,{id:'status-use',name:'空中使用',type:'function',ability:'use_air',parentId:root.id,enabled:true,params:{},x:330,y:80},
        {id:'status-check',name:'有效数值检查',type:'check',mode:'all',priority:1,x:330,y:350,conditions:[['actor','statusbrowser:p'],['world','statusbrowser:w'],['self','statusbrowser:i']].map(([source,ref])=>({source,ref,op:'>=',right:'number',value:55}))},
        ...['actor','world','self'].map((target,i)=>({id:'status-'+target,name:target+' 临时状态',type:'effect',effect:'buff',target,ref:['statusbrowser:p','statusbrowser:w','statusbrowser:i'][i],value:10,text:'statusbrowser:'+target,enabled:true,color:'#ffffff',duration:200,x:660,y:i*170}))];
      b.edges=[{id:'status-mount',from:root.id,to:'status-use',port:'next',mount:true},{id:'status-form',from:root.id,to:'status-check',port:'next'},{id:'status-bread-edge',from:'status-check',to:bread.id,port:'yes'},...['actor','world','self'].map(target=>({id:'status-output-'+target,from:'status-use',to:'status-'+target,port:'next'}))];await window.openai.setWidgetState(s);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();
    for(const target of ['actor','world','self']){await ui.locator('[data-c-select=status-'+target+']').click();assert.equal(await ui.locator('[data-c-status-kind]').inputValue(),'buff');await ui.locator('[data-c-field=duration]').fill('200');await ui.locator('[data-c-field=duration]').press('Tab');assert.match(await ui.locator('#rf-c-inspector').innerText(),/基础数值不变/);}
    await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    const values=body=>page.evaluate(async body=>{const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};const current=await (await fetch('/api/state',{headers})).json();const r=await fetch('/api/variables',{method:'PUT',headers,body:JSON.stringify({...body,revision:current.revision})});if(!r.ok)throw Error(await r.text());return r.json();},body);
    for(const variable of ['statusbrowser:p','statusbrowser:w']){await values({operation:'grant',variable});await values({operation:'set',variable,value:50});}
    const log=path.join(directory,'logs/latest.log');const waitMarker=async marker=>{for(let i=0;i<250;i++){if(fs.existsSync(log)&&fs.readFileSync(log,'utf8').includes(marker))return;await pause(100);}throw Error('Missing game marker: '+marker);};
    await waitMarker('EXTERNAL_STATUS_CLIENT_ACTIVE');let state=await values({operation:'read'});assert.equal(state.players.find(p=>p.id===state.self).values['statusbrowser:p'],50);assert.equal(state.players.find(p=>p.id===state.self).effectiveValues['statusbrowser:p'],60);
    await page.locator('summary').filter({hasText:'游戏数值'}).click();await page.locator('[data-live-variable]').selectOption('statusbrowser:p');await page.getByRole('spinbutton',{name:'游戏实际数值',exact:true}).fill('20');await page.getByRole('button',{name:'设置已有数值',exact:true}).click();await page.getByText('基础 20 · 当前生效 30（设置只改基础）',{exact:false}).waitFor();
    for(const variable of ['statusbrowser:w','statusbrowser:i'])await values({operation:'set',variable,value:20});
    await waitMarker('EXTERNAL_STATUS_CLIENT_BASE_EDIT');await waitMarker('EXTERNAL_STATUS_BROWSER_GAME_PASS');state=await values({operation:'read'});assert.equal(state.effectiveWorld['statusbrowser:w'],20);assert.equal(state.effectiveItem['statusbrowser:i'],20);assert.deepEqual(errors,[]);passed=true;
    console.log('PASS real status UI: inspector, save/reload, authenticated generation/binding, native use, base/effective readout and real synchronized expiry');
  }catch(error){if(page)await page.screenshot({path:path.join(__dirname,'../evidence/status-browser-failure.png'),fullPage:true}).catch(()=>{});throw error;}
  finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
