const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke'),pause=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await pause(1000);assert.ok(fs.existsSync(session),'bridge readiness');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin,browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    const log=path.join(directory,'logs/latest.log'),wait=async marker=>{for(let i=0;i<400;i++){if(fs.existsSync(log)&&fs.readFileSync(log,'utf8').includes(marker))return;await pause(100);}throw Error('Missing game marker: '+marker);};
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('entity');await ui.locator('#rf-new-name').fill('生物流程浏览器测试');await ui.locator('#rf-create-confirm').click();
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const state=structuredClone(window.openai.widgetState),studio=state.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes[0];root.props={appearance:'minecraft:pig'};root.slots=[];root.values={};b.values={'entitybrowser:charge':1};
      for(const [key,domain,initial] of [['san','player',50],['charge','entity',1]])if(!studio.variables.some(v=>v.id==='entitybrowser:'+key))studio.variables.push({id:'entitybrowser:'+key,name:'生物联调 '+key,domain,initial});
      b.nodes=[root,{id:'生命',type:'function',name:'入口生命',ability:'health',enabled:true,parentId:root.id,params:{health:100},x:100,y:200},
        {id:'检查',type:'check',name:'玩家与自身共同检查',mode:'all',priority:4,conditions:[{source:'actor',ref:'entitybrowser:san',op:'<',right:'number',value:20},{source:'self',ref:'entitybrowser:charge',op:'>=',right:'number',value:1}],x:350,y:50},
        {id:'形态',type:'object',name:'条件下的村民',kind:'entity',entry:false,groupId:root.id,props:{appearance:'minecraft:villager'},values:{},slots:[],x:680,y:50},
        {id:'生命二',type:'function',name:'变化后的生命',ability:'health',enabled:true,parentId:'形态',params:{health:200},x:680,y:300}];
      b.edges=[['a',root.id,'生命','next',true],['b',root.id,'检查','next',false],['c','检查','形态','yes',false],['d','形态','生命二','next',true]].map(([id,from,to,port,mount])=>({id,from,to,port,mount}));await window.openai.setWidgetState(state);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select="形态"]').click();
    await ui.locator('[data-entity-look=entityBiome]').selectOption('desert');await ui.locator('[data-entity-look=entityProfession]').selectOption('librarian');await ui.locator('[data-entity-look=entityProfessionLevel]').selectOption('diamond');await ui.locator('[data-entity-scale]').fill('1.5');await ui.locator('[data-entity-scale]').press('Tab');
    await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select="形态"]').click();assert.equal(await ui.locator('[data-entity-look=entityProfession]').inputValue(),'librarian');assert.equal(await ui.locator('[data-entity-scale]').inputValue(),'1.5');
    await page.screenshot({path:path.join(__dirname,'../evidence/entity-content-inspector-browser.png'),fullPage:true});await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    const set=body=>page.evaluate(async body=>{const headers={Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'};const current=await(await fetch('/api/state',{headers})).json();const response=await fetch('/api/variables',{method:'PUT',headers,body:JSON.stringify({...body,revision:current.revision})});if(!response.ok)throw Error(await response.text());},body);
    await set({variable:'entitybrowser:san',operation:'grant'});await set({variable:'entitybrowser:san',operation:'set',value:50});await wait('EXTERNAL_ENTITY_EDITOR_BASE_READY');await set({variable:'entitybrowser:san',operation:'set',value:10});await wait('EXTERNAL_ENTITY_EDITOR_ADULT_READY');
    await ui.locator('[data-entity-look=entityAge]').selectOption('baby');await ui.locator('#rf-save').click();await ui.locator('[data-c-deliver]').click();await wait('EXTERNAL_ENTITY_EDITOR_BABY_READY');
    const picking=async allowed=>{
      await page.frames().find(f=>f.parentFrame()).evaluate(async allowed=>{
        const state=structuredClone(window.openai.widgetState),studio=state.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId);
        let fn=b.nodes.find(n=>n.id==='互动');if(!fn){fn={id:'互动',type:'function',name:'互动能力',ability:'physics',enabled:true,parentId:'形态',params:{},x:680,y:440};b.nodes.push(fn);b.edges.push({id:'互动挂载',from:'形态',to:'互动',port:'next',mount:true});}fn.params={visible:true,interactable:allowed,passable:false};await window.openai.setWidgetState(state);
      },allowed);await page.reload();await ui.locator('[data-c-deliver]').click();
    };
    await picking(false);await wait('EXTERNAL_ENTITY_EDITOR_PICKING_DISABLED');await picking(true);await wait('EXTERNAL_ENTITY_EDITOR_PICKING_RESTORED');
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const state=structuredClone(window.openai.widgetState),studio=state.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId);
      b.nodes.push({id:'事件',type:'trigger',name:'实际互动',event:'interact',x:1000,y:50},{id:'输出',type:'effect',name:'实际使用者数值加一',effect:'add',target:'target',ref:'entitybrowser:san',value:1,text:'',enabled:true,color:'#ed6262',x:1200,y:50});b.edges.push({id:'事件入口',from:'形态',to:'事件',port:'next'},{id:'事件输出',from:'事件',to:'输出',port:'next'});await window.openai.setWidgetState(state);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select="事件"]').click();await ui.locator('[data-c-block-players]').selectOption('user');await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-select="事件"]').click();assert.equal(await ui.locator('[data-c-block-players]').inputValue(),'user');await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();await set({variable:'entitybrowser:san',operation:'set',value:12});
    await wait('EXTERNAL_ENTITY_EDITOR_INTERACTION_READY');
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const state=structuredClone(window.openai.widgetState),studio=state.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId);
      b.nodes.push({id:'变化',type:'trigger',name:'选中玩家数值改变',event:'change',watchMode:'selected',watches:[{source:'target',ref:'entitybrowser:san'}],players:{mode:'none'},x:1000,y:330},
        {id:'变化输出',type:'effect',name:'变化只连锁一次',effect:'add',target:'target',ref:'entitybrowser:san',value:1,text:'',enabled:true,color:'#ed6262',x:1300,y:330},
        {id:'自身变化',type:'effect',name:'实体自身加一',effect:'add',target:'self',ref:'entitybrowser:charge',value:1,text:'',enabled:true,color:'#ed6262',x:1300,y:550});
      b.edges.push({id:'变化入口',from:'形态',to:'变化',port:'next'},{id:'变化输出线',from:'变化',to:'变化输出',port:'next'},{id:'自身变化线',from:'变化',to:'自身变化',port:'next'});await window.openai.setWidgetState(state);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select="变化"]').click();await ui.locator('[data-c-block-players]').selectOption('range');await ui.locator('[data-c-block-region=radius]').fill('16');await ui.locator('[data-c-block-region=radius]').press('Tab');
    assert.match(await ui.locator('#rf-c-inspector').innerText(),/世界／生物改变/);await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-select="变化"]').click();assert.equal(await ui.locator('[data-c-block-players]').inputValue(),'range');assert.equal(await ui.locator('[data-c-watch="0"][data-key=source]').inputValue(),'target');
    await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();await pause(600);await set({variable:'entitybrowser:san',operation:'set',value:14});
    await wait('EXTERNAL_ENTITY_EDITOR_CHANGE_READY');
    await page.frames().find(f=>f.parentFrame()).evaluate(async()=>{
      const state=structuredClone(window.openai.widgetState),studio=state.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),remove=new Set(['变化','变化输出','自身变化']);b.nodes=b.nodes.filter(n=>!remove.has(n.id));b.edges=b.edges.filter(e=>!remove.has(e.from)&&!remove.has(e.to));await window.openai.setWidgetState(state);
    });await page.reload();await ui.locator('[data-c-action=fit]').click();await ui.locator('[data-c-select="事件"]').click();await ui.locator('[data-c-combination=mode]').selectOption('ordered');await ui.locator('[data-c-combination-add]').click();await ui.locator('#rf-save').click();await page.reload();await ui.locator('[data-c-select="事件"]').click();assert.equal(await ui.locator('[data-c-combination=mode]').inputValue(),'ordered');assert.equal(await ui.locator('[data-c-combination=event]').count(),2);
    await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();await set({variable:'entitybrowser:san',operation:'set',value:16});
    await wait('EXTERNAL_ENTITY_EDITOR_BROWSER_GAME_PASS');assert.deepEqual(errors,[]);passed=true;console.log('PASS entity live browser: inspector save/reload, spawn, variable projection, native profession/scale/adult-child, picking restore, actual interaction, selected-player causal change and two-click ordered combination');
  }catch(error){if(page)await page.screenshot({path:path.join(__dirname,'../evidence/entity-content-browser-failure.png'),fullPage:true}).catch(()=>{});throw error;}
  finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(error=>{console.error(String(error.message).replace(/(https?:\/\/[^\s"'<>]*#)[^\s"'<>]+/g,'$1<redacted>').replace(/Bearer\s+[^\s"'<>]+/gi,'Bearer <redacted>'));process.exitCode=1;});
