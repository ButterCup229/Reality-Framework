const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../versions/neoforge-1.21.1/run-external-canvas-smoke');
const delay=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
  const session=path.join(directory,'browser-session.local');for(let i=0;!fs.existsSync(session)&&i<120;i++)await delay(1000);assert.ok(fs.existsSync(session),'game bridge readiness');
  const uri=fs.readFileSync(session,'utf8'),origin=new URL(uri).origin;const browser=await chromium.launch({headless:true,channel:'msedge'});let passed=false,page;
  try{
    const context=await browser.newContext({viewport:{width:1650,height:1150}});await context.route(/^https?:\/\//,r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
    page=await context.newPage();page.setDefaultTimeout(25000);const errors=[];page.on('pageerror',e=>{errors.push(e.message);console.error('PAGE ERROR',e.message);});await page.goto(uri);const ui=page.frameLocator('#codex-visualization');
    await ui.locator('[data-c-nav=library]').last().click();await ui.locator('[data-c-new-content=library]').click();await ui.locator('#rf-new-kind').selectOption('item');await ui.locator('#rf-new-name').fill('范围浏览器测试');await ui.locator('#rf-create-confirm').click();
    const frame=page.frames().find(f=>f.parentFrame());await frame.evaluate(async()=>{
      const state=structuredClone(window.openai.widgetState),studio=state.privateContent.studio,b=studio.canvas.boards.find(x=>x.id===studio.canvas.boardId),root=b.nodes.find(n=>n.type==='object');
      b.nodes=[root];b.edges=[];b.values={};
      for(const [index,key] of ['enter','leave','food'].entries()){
        const ref='rangebrowser:'+key;if(!studio.variables.some(v=>v.id===ref))studio.variables.push({id:ref,name:'范围测试 '+key,domain:'item',initial:0});b.values[ref]=0;
        const region={subject:'actor',shape:'sphere',origin:'fixed',dimension:'minecraft:overworld',minX:0,minY:0,minZ:0,maxX:16,maxY:256,maxZ:16,centerX:500,centerY:64,centerZ:500,radius:3};
        b.nodes.push({id:'live-range-'+key,type:'trigger',event:'eat',name:'范围 '+key,x:310,y:100+360*index,mounts:{range:{enabled:true,mode:'inside',region}}},
          {id:'live-output-'+key,type:'effect',name:'输出 '+key,effect:'add',target:'self',ref,value:1,text:'',enabled:true,color:'#ffffff',x:610,y:100+360*index});
        b.edges.push({id:'in-'+key,from:root.id,to:'live-range-'+key,port:'next'},{id:'out-'+key,from:'live-range-'+key,to:'live-output-'+key,port:'next'});
      }
      await window.openai.setWidgetState(state);
    });await page.reload();await ui.locator('[data-c-deliver]').waitFor();
    // Actual inspector interaction owns the event/mount normalization. No test-side mode edit.
    await ui.locator('[data-c-action="fit"]').click();
    for(const key of ['enter','leave']){
      await ui.locator('[data-c-select="live-range-'+key+'"]').click();await ui.locator('[data-c-field="event"]').selectOption(key+'_range');
      await ui.locator('[data-c-trigger-add="range"]').click();assert.equal(await ui.locator('[data-c-trigger-param="mode"]').count(),0,'range does not replace the event with its own selector');
    }
    await page.waitForFunction(async()=>{const r=await fetch('/api/state',{headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session')}});if(!r.ok)return false;const d=await r.json();const s=d.state?.privateContent?.studio,b=s?.canvas.boards.find(b=>b.id===s.canvas.boardId);return ['enter','leave'].every(k=>b?.nodes.some(n=>n.id==='live-range-'+k&&n.event===k+'_range'&&n.mounts?.range?.mode===k&&n.mounts.range.enabled));});
    await page.reload();await ui.locator('[data-c-deliver]').waitFor();await ui.locator('[data-c-deliver]').click();await ui.locator('#rf-status').filter({hasText:'已生成到手上'}).waitFor();
    // The isolated client fixture moves the actual server player across this saved sphere.
    await page.waitForFunction(async()=>{const r=await fetch('/api/variables',{method:'PUT',headers:{Authorization:'Bearer '+sessionStorage.getItem('reality-editor-session'),'Content-Type':'application/json'},body:JSON.stringify({operation:'read',revision:0})});if(!r.ok)return false;const d=await r.json();return d.item?.['rangebrowser:enter']===1&&d.item?.['rangebrowser:leave']===1&&d.item?.['rangebrowser:food']===0;},null,{polling:500,timeout:20000});
    await delay(2500);assert.deepEqual(errors,[]);passed=true;console.log('PASS real range editor: independent events, inspector normalization, save/reload, authenticated publication, exact game item counters, no synthetic eating');
  }catch(error){if(page){await page.screenshot({path:path.join(__dirname,'../evidence/range-browser-failure.png'),fullPage:true}).catch(()=>{});console.error('INSPECTOR',await page.frameLocator('#codex-visualization').locator('#rf-c-inspector').innerText().catch(()=>''));}throw error;
  }finally{fs.writeFileSync(path.join(directory,'browser-smoke.done'),passed?'PASS':'FAIL');await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
