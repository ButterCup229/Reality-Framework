const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
(async()=>{
  const root=path.resolve(__dirname,'../..');
  const html=fs.readFileSync(path.join(root,'versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html'));
  const standalone=fs.readFileSync(path.join(root,'../creator-ui-prototype/index.html'));
  let state=null,revision=0,ruleRevision=0,enabled=true,deny=false,writes=0;
  const server=http.createServer(async(req,res)=>{
    if(req.url==='/'||req.url==='/standalone'){res.setHeader('Content-Type','text/html; charset=utf-8');res.end(req.url==='/'?html:standalone);return;}
    if(req.headers.authorization!=='Bearer database-qa'){res.writeHead(403);res.end('Forbidden');return;}
    let raw='';for await(const part of req)raw+=part;
    res.setHeader('Content-Type','application/json');
    if(req.url==='/api/state'){
      if(req.method==='PUT'){const body=JSON.parse(raw);state=body.state;revision++;}
      res.end(JSON.stringify({state,revision,format:1}));return;
    }
    if(req.url==='/api/rules'){
      if(req.method==='PUT'){
        writes++;const body=JSON.parse(raw);
        if(deny||body.revision!==ruleRevision){res.writeHead(409);res.end('规则版本已变化');return;}
        assert.equal(body.id,'qa-rule');enabled=body.enabled;ruleRevision++;
      }
      res.end(JSON.stringify({revision:ruleRevision,rules:[{id:'qa-rule',name:'数值条件规则',enabled}]}));return;
    }
    res.writeHead(404);res.end('Not found');
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const origin='http://127.0.0.1:'+server.address().port;
  const browser=await chromium.launch({headless:true,channel:'msedge'});
  try{
    const context=await browser.newContext({viewport:{width:1600,height:1100}});
    await context.route(/^https?:\/\//,route=>route.request().url().startsWith(origin)?route.continue():route.abort());
    const page=await context.newPage(),errors=[];page.on('pageerror',error=>errors.push(error.message));
    await page.goto(origin+'/#database-qa');const ui=page.frameLocator('#codex-visualization');
    await ui.locator('#rf-database').click();const toggle=ui.locator('[data-db-rule="qa-rule"]');
    await toggle.filter({hasText:'停用'}).waitFor();
    assert.equal(await page.locator('summary').filter({hasText:'游戏中已生效'}).count(),0);
    await toggle.click();await toggle.filter({hasText:'启用'}).waitFor();assert.equal(enabled,false);
    await toggle.click();await toggle.filter({hasText:'停用'}).waitFor();assert.equal(enabled,true);
    deny=true;await toggle.click();await ui.locator('#rf-database-rules [role=status]').filter({hasText:'规则版本已变化'}).waitFor();
    assert.equal(enabled,true);assert.equal(writes,3);assert.equal(await toggle.textContent(),'停用');
    await ui.locator('[data-db-rules-refresh]').click();await ui.locator('#rf-database-rules [role=status]').filter({hasText:'已读取'}).waitFor();
    await page.goto(origin+'/standalone');await ui.locator('#rf-database').click();
    await ui.locator('#rf-database-rules [role=status]').filter({hasText:'独立样稿'}).waitFor();
    assert.equal(await ui.locator('[data-db-rule]').count(),0);assert.deepEqual(errors,[]);
    console.log('PASS database rule control: authorized read/toggle, revision conflict without retry, refresh, removed outer panel, standalone boundary.');
  }finally{await browser.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
