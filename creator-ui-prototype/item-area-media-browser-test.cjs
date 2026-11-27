// Production editor and upload bridge, isolated API state only.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http'),crypto=require('node:crypto');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence=path.resolve(process.env.REALITY_AREA_BROWSER_EVIDENCE||path.join(__dirname,'../deliverables/item-area-animation-20261105/editor-browser'));
const seed=structuredClone(require('./studio-seed.json'));
const power=seed.variables.find(v=>v.domain==='item');
const node=(id,type,x,y,extra)=>({id,name:id,type,x,y,...extra});
const board={id:'area-ui',name:'物品范围与透明动画',kind:'item',form:'held',enabled:true,values:{[power.id]:8},camera:{x:0,y:0,zoom:1},nodes:[
  node('root','object',20,30,{kind:'item',entry:true,props:{appearance:'minecraft:stone'},values:{},slots:[]}),
  node('timer','trigger',280,30,{event:'tick',ticks:20}),
  node('animation','effect',560,30,{effect:'animation',target:'target',ref:'',value:0,text:'',color:'#ffffff',enabled:true,mediaMode:'replace',mediaChannel:'main',mediaImportFps:10})
],edges:[{id:'a',from:'root',to:'timer',port:'next'},{id:'b',from:'timer',to:'animation',port:'next'}]};
seed.view='canvas';seed.objects=[];seed.canvas=require('./features/workspace/project-model.cjs').canvas([board]);
let state={privateContent:{studio:seed},modelContent:{}},revision=0,uploaded=0;const partials=new Map(),errors=[];
(async()=>{
  fs.mkdirSync(evidence,{recursive:true});let browser,page;
  const server=http.createServer(async(request,response)=>{try{
    if(request.url==='/'){response.setHeader('Content-Type','text/html;charset=utf-8');response.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
    assert.equal(request.headers.authorization,'Bearer area-ui');let text='';for await(const chunk of request)text+=chunk;const body=text?JSON.parse(text):null;let result;
    if(request.url==='/api/state'){if(request.method==='PUT'){assert.equal(body.revision,revision);state=body.state;revision++;}result={state,revision,format:1};}
    else if(request.url==='/api/rules')result={revision:0,rules:[]};
    else if(['/api/skin-preview','/api/render-preview'].includes(request.url))result={ready:false,pending:false,available:false,models:[],players:[]};
    else if(request.url==='/api/media'){
      const chunks=body.part===0?[]:partials.get(body.hash);assert.equal(chunks.length,body.part);chunks.push(Buffer.from(body.data,'base64'));partials.set(body.hash,chunks);
      const complete=body.part+1===body.parts;
      if(complete){const bytes=Buffer.concat(chunks);assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'),body.hash);require('./features/media/media-import.cjs').inspect(bytes.buffer.slice(bytes.byteOffset,bytes.byteOffset+bytes.length));uploaded++;fs.writeFileSync(path.join(evidence,'uploaded.rfmedia'),bytes);}
      result={complete};
    }else throw Error('Unexpected isolated API '+request.url);
    response.setHeader('Content-Type','application/json');response.end(JSON.stringify(result));
  }catch(error){errors.push(error.message);response.statusCode=500;response.end(error.message);}});
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  try{
    browser=await chromium.launch({channel:'msedge',headless:true});const context=await browser.newContext({viewport:{width:1650,height:1100}});
    const url='http://127.0.0.1:'+server.address().port;await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());
    page=await context.newPage();page.setDefaultTimeout(10000);page.on('pageerror',error=>errors.push(error.message));
    await page.goto(url+'/#area-ui');const ui=page.frameLocator('#codex-visualization'),inspector=ui.locator('#rf-c-inspector');
    await ui.locator('[data-c-trigger-event-select="timer"]').click();
    await inspector.locator('[data-c-item-area-mode]').selectOption('area');
    await inspector.locator('[data-c-item-area="radius"]').fill('12.5');await inspector.locator('[data-c-item-area="radius"]').press('Tab');
    await inspector.locator('[data-c-item-area="scope"]').selectOption('view');await page.waitForTimeout(700);
    const current=()=>state.privateContent.studio.canvas.boards[0];assert.equal(current().nodes.find(n=>n.id==='timer').itemArea.radius,12.5);
    await page.reload();await ui.locator('[data-c-trigger-event-select="timer"]').click();assert.equal(await inspector.locator('[data-c-item-area="scope"]').inputValue(),'view');
    const pngs=await page.evaluate(async()=>{
      const canvas=document.createElement('canvas');canvas.width=32;canvas.height=16;const ctx=canvas.getContext('2d'),result=[];
      for(const x of [2,22]){ctx.clearRect(0,0,32,16);ctx.fillStyle='red';ctx.fillRect(x,4,4,4);result.push(canvas.toDataURL('image/png').split(',')[1]);}return result;
    });
    await ui.locator('[data-c-effect-select="animation"]').click();const chooser=page.waitForEvent('filechooser');await inspector.locator('[data-c-media-import="animation"]').click();
    await(await chooser).setFiles(pngs.map((data,i)=>({name:`frame${i+1}.png`,mimeType:'image/png',buffer:Buffer.from(data,'base64')})));
    for(let attempt=0;attempt<60&&!current().nodes.find(n=>n.id==='animation').mediaHash;attempt++)await page.waitForTimeout(200);
    assert.equal(uploaded,1);assert.ok(current().nodes.find(n=>n.id==='animation').mediaHash);assert.equal(current().nodes.find(n=>n.id==='animation').mediaFit,'contain');
    assert.ok(await inspector.locator('[data-c-media-import="animation"]').isEnabled());assert.ok(await inspector.locator('[data-c-media-import="animation"]').isEnabled());
    await inspector.locator('[data-c-field="animationX"]').fill('12');await inspector.locator('[data-c-field="animationX"]').press('Tab');
    await page.waitForTimeout(700);assert.equal(current().nodes.find(n=>n.id==='animation').animationX,12);
    assert.equal(current().nodes.find(n=>n.id==='animation').effect,'animation');assert.equal(current().nodes.find(n=>n.id==='animation').animationWidth,32);assert.equal(current().nodes.find(n=>n.id==='animation').animationHeight,16);assert.equal(current().nodes.find(n=>n.id==='animation').target,'target');
    await inspector.locator('[data-c-field="animationAnchor"]').selectOption('top_left');
    await inspector.locator('[data-c-field="animationWidth"]').fill('400');await inspector.locator('[data-c-field="animationWidth"]').press('Tab');await page.waitForTimeout(700);
    await page.reload();await ui.locator('[data-c-effect-select="animation"]').click();assert.equal(await inspector.locator('[data-c-field="animationWidth"]').inputValue(),'400');assert.equal(await inspector.locator('[data-c-field="animationAnchor"]').inputValue(),'top_left');
    await page.screenshot({path:path.join(evidence,'editor.png'),fullPage:true});assert.deepEqual(errors,[]);
    await inspector.locator('[data-c-media-type="animation"]').selectOption('scene_entry');
    await inspector.locator('[data-c-field="sceneAnimation"]').fill('clip/lantern-house-native');await inspector.locator('[data-c-field="sceneAnimation"]').press('Tab');await page.waitForTimeout(700);
    assert.equal(await inspector.locator('[data-c-field="animationWidth"]').count(),0);
    await page.reload();await ui.locator('[data-c-effect-select="animation"]').click();
    assert.equal(await inspector.locator('[data-c-media-type="animation"]').inputValue(),'scene_entry');
    assert.equal(await inspector.locator('[data-c-field="sceneAnimation"]').inputValue(),'clip/lantern-house-native');
    assert.equal(current().nodes.find(n=>n.id==='animation').target,'target');
    await inspector.locator('[data-c-field="sceneMode"]').selectOption('stop');
    assert.equal(await inspector.locator('[data-c-field="sceneAnimation"]').count(),0);
    await inspector.locator('[data-c-field="sceneMode"]').selectOption('replace');await page.waitForTimeout(700);
    await page.screenshot({path:path.join(evidence,'scene-entry.png'),fullPage:true});assert.deepEqual(errors,[]);
    fs.writeFileSync(path.join(evidence,'saved-board.json'),JSON.stringify(current(),null,2));
    console.log('item-area-media-browser-test passed: radius/scope autosave and reload, real PNG sequence picker/upload, independent animation type, pixel size/anchor/offset persisted, target preserved; SceneEntry ID/action saved and reloaded');
  }catch(error){
    if(page){await page.screenshot({path:path.join(evidence,'failure.png'),fullPage:true});fs.writeFileSync(path.join(evidence,'failure.txt'),JSON.stringify({errors,frames:await Promise.all(page.frames().map(async frame=>({url:frame.url(),body:await frame.locator('body').innerText()})))},null,2));}
    throw error;
  }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
