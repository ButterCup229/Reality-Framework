const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke'),pause=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await pause(1000);assert.ok(fs.existsSync(session),'bridge readiness');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin,browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
    page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('原版状态浏览器测试');await ui.locator('#rf-create-confirm').click();
    const frame=page.frames().find(f=>f.parentFrame());await frame.evaluate(async()=>{
      const s=structuredClone(window.openai.widgetState),studio=s.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes.find(n=>n.type==='object');root.props.appearance='minecraft:apple';root.props.handSkin='minecraft:apple';
      b.values={};b.nodes=[root,{id:'native-use',name:'空中使用',type:'function',ability:'use_air',parentId:root.id,enabled:true,params:{},x:330,y:80},...['weak','strong','speed'].map((key,i)=>({id:'native-'+key,name:'原版状态 '+key,type:'effect',effect:'status',target:'actor',ref:'',value:key==='strong'?3:1,text:key==='speed'?'minecraft:speed':'minecraft:strength',enabled:true,color:'#ffffff',duration:key==='strong'?80:1000,x:660,y:i*190}))];
      b.edges=[{id:'native-mount',from:root.id,to:'native-use',port:'next',mount:true},...['weak','strong','speed'].map(key=>({id:'native-out-'+key,from:'native-use',to:'native-'+key,port:'next'}))];await window.openai.setWidgetState(s);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();
    for(const [key,level,ticks] of [['weak',1,1000],['strong',3,80],['speed',1,1000]]){
      await ui.locator('[data-c-select=native-'+key+']').click();assert.equal(await ui.locator('[data-c-status-kind]').inputValue(),'status');await ui.locator('[data-c-field=value]').fill(String(level));await ui.locator('[data-c-field=duration]').fill(String(ticks));await ui.locator('[data-c-field=duration]').press('Tab');assert.match(await ui.locator('#rf-c-inspector').innerText(),/全部来源及隐藏效果/);
    }
    await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    const log=path.join(directory,'logs/latest.log');const wait=async marker=>{for(let i=0;i<350;i++){if(fs.existsSync(log)&&fs.readFileSync(log,'utf8').includes(marker))return;await pause(100);}throw Error('Missing game marker: '+marker);};
    await wait('EXTERNAL_NATIVE_STATUS_CLIENT_HIGH');await wait('EXTERNAL_NATIVE_STATUS_CLIENT_WEAK');
    for(const key of ['weak','strong']){await ui.locator('[data-c-select=native-'+key+']').click();await ui.locator('[data-c-field=enabled]').uncheck();}
    await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    await wait('EXTERNAL_NATIVE_STATUS_BROWSER_GAME_PASS');
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('player');await ui.locator('#rf-new-name').fill('持续状态浏览器测试');await ui.locator('#rf-create-confirm').click();
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const s=structuredClone(window.openai.widgetState),studio=s.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes.find(n=>n.type==='object');root.props={};root.values={};root.slots=[];b.scope='all';b.values={};
      if(!studio.variables.some(v=>v.id==='sustainbrowser:san'))studio.variables.push({id:'sustainbrowser:san',name:'持续状态测试数值',domain:'player',initial:50});
      b.nodes=[root,{id:'sustain-trigger',type:'trigger',name:'持续条件',event:'tick',x:300,y:0},
        {id:'sustain-check',type:'check',name:'低数值时',mode:'all',priority:1,x:580,y:0,conditions:[{source:'actor',ref:'sustainbrowser:san',op:'<',right:'number',value:20}]},
        {id:'sustain-effect',type:'effect',name:'维持力量',effect:'status',target:'actor',text:'minecraft:strength',value:2,duration:80,enabled:true,color:'#ffffff',ref:'',x:860,y:0}];
      b.edges=[{id:'s1',from:root.id,to:'sustain-trigger',port:'next'},{id:'s2',from:'sustain-trigger',to:'sustain-check',port:'next'},{id:'s3',from:'sustain-check',to:'sustain-effect',port:'yes'}];await window.openai.setWidgetState(s);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select=sustain-trigger]').click();await ui.locator('[data-c-field=event]').selectOption('sustain');assert.match(await ui.locator('#rf-c-inspector').innerText(),/只停止续加/);
    // An unfinished configuration must remain editable across save/reload, not poison the whole draft.
    await ui.locator('[data-c-select=sustain-effect]').click();await ui.locator('[data-c-field=enabled]').uncheck();await ui.locator('#rf-save').click();await page.reload();
    assert.match(await ui.locator('#rf-c-conflicts').innerText(),/草稿仍可保存和修改/);await ui.locator('[data-c-select=sustain-effect]').click();assert.equal(await ui.locator('[data-c-field=enabled]').isChecked(),false);
    await ui.locator('[data-c-field=enabled]').check();await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'规则已发布并启用'}).waitFor();
    const set=body=>page.evaluate(async body=>{const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};const current=await(await fetch('/api/state',{headers})).json();const r=await fetch('/api/variables',{method:'PUT',headers,body:JSON.stringify({...body,variable:'sustainbrowser:san',revision:current.revision})});if(!r.ok)throw Error(await r.text());},body);
    await set({operation:'grant'});await set({operation:'set',value:10});await wait('EXTERNAL_SUSTAINED_CLIENT_ACTIVE');await set({operation:'set',value:50});await wait('EXTERNAL_SUSTAINED_CLIENT_STOPPED');await wait('EXTERNAL_SUSTAINED_BROWSER_GAME_PASS');
    assert.deepEqual(errors,[]);passed=true;
    console.log('PASS real native-status browser: fields, save/reload, authenticated generation, native use/status packets, high-to-weak expiry and full same-type clearing');
    console.log('PASS real sustained-status browser: actual event selector, rule publication, explicit variable binding, native renewal and condition failure followed by natural expiry');
  }catch(error){if(page)await page.screenshot({path:path.join(__dirname,'../evidence/native-status-browser-failure.png'),fullPage:true}).catch(()=>{});throw error;}
  finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(error=>{console.error(String(error.message).replace(/(https?:\/\/[^\s"'<>]*#)[^\s"'<>]+/g,'$1<redacted>').replace(/Bearer\s+[^\s"'<>]+/gi,'Bearer <redacted>'));process.exitCode=1;});
