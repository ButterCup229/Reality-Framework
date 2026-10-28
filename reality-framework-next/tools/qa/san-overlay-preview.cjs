// Read-only, offline playback check. Does not start Minecraft or modify the animation.
const assert=require('node:assert/strict'),path=require('node:path'),{pathToFileURL}=require('node:url');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const directory=path.resolve(__dirname,'../../../deliverables/san-organic-3stage');
(async()=>{
  const browser=await chromium.launch({channel:'msedge',headless:true});
  try{
    const page=await browser.newPage({viewport:{width:1440,height:1100}}),errors=[];page.on('pageerror',e=>errors.push(e.message));
    await page.route(/^https?:\/\//,r=>r.abort());await page.goto(pathToFileURL(path.join(directory,'preview.html')).href);
    for(const stage of [1,2,3]){
      await page.locator(`[data-stage="${stage}"]`).click();
      await page.waitForFunction(()=>{const v=document.querySelector('video');return v.readyState>=2&&v.currentTime>.2;});
      const info=await page.locator('video').evaluate(v=>({width:v.videoWidth,height:v.videoHeight,duration:v.duration,error:v.error}));
      assert.deepEqual(info,{width:1280,height:720,duration:8,error:null});
      assert.match(await page.locator('#download').getAttribute('href'),new RegExp('san-stage-'+stage+'\\.rfmedia$'));
    }
    await page.locator('#pause').click();assert.ok(await page.locator('video').evaluate(v=>v.paused));
    await page.locator('#guides').click();assert.equal(await page.locator('#guides').getAttribute('aria-pressed'),'true');
    await page.screenshot({path:path.join(directory,'checks/offline-preview.png')});
    assert.deepEqual(errors,[]);console.log('SAN_OFFLINE_PREVIEW_PASS: three videos, decoded dimensions, duration, playback, pause, guides and download targets');
  }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
