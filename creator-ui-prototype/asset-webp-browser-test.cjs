const assert=require('node:assert/strict'),path=require('node:path');
const {chromium}=require(process.env.REALITY_PLAYWRIGHT||'C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
(async()=>{
  const browser=await chromium.launch({headless:true,channel:'msedge'});
  try{
    const context=await browser.newContext();await context.route(/^https?:\/\//,r=>r.abort());
    const page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));
    await page.setContent('<main id="root"><div id="rf-asset-library"></div></main>');
    await page.addScriptTag({path:path.join(__dirname,'features/assets/asset-texture-import.cjs')});
    await page.evaluate(()=>{
      window.root=document.getElementById('root');window.$=id=>document.getElementById('rf-'+id);window.esc=s=>String(s).replaceAll('&','&amp;').replaceAll('"','&quot;').replaceAll('<','&lt;');
      window.model={assets:[],canvas:{boards:[{name:'Fixture',nodes:[{id:'owner',type:'object',kind:'item',props:{}}]}]}};window.snapshots=0;window.saves=0;window.snapshot=()=>snapshots++;window.persist=()=>saves++;window.uid=()=>Math.random().toString(36).slice(2);
      const canvas=document.createElement('canvas');canvas.width=4;canvas.height=3;const ctx=canvas.getContext('2d');ctx.fillStyle='rgba(100, 150, 200, .5)';ctx.fillRect(0,0,2,3);ctx.fillStyle='red';ctx.fillRect(3,0,1,1);
      window.fixture={webp:canvas.toDataURL('image/webp',1),png:canvas.toDataURL('image/png'),jpeg:canvas.toDataURL('image/jpeg')};
      window.textureFile=(data,name)=>new File([Uint8Array.from(atob(data.split(',')[1]),c=>c.charCodeAt(0))],name,{type:data.slice(5,data.indexOf(';'))});
      window.pixels=async data=>{const image=new Image();image.src=data;await image.decode();const c=document.createElement('canvas');c.width=image.naturalWidth;c.height=image.naturalHeight;const x=c.getContext('2d');x.drawImage(image,0,0);return Array.from(x.getImageData(0,0,c.width,c.height).data);};
    });
    const normalized=await page.evaluate(async()=>{const result=await RFTextureImport.normalize(fixture.webp);return {result,source:await pixels(fixture.webp),converted:await pixels(result.data)};});
    assert.match(normalized.result.data,/^data:image\/png;base64,/);assert.equal(normalized.result.width,4);assert.equal(normalized.result.height,3);assert.deepEqual(normalized.converted,normalized.source,'decoded color and alpha preserved exactly');assert.equal(normalized.converted[11],0);assert.ok(normalized.converted[3]>0&&normalized.converted[3]<255);
    await page.addScriptTag({path:path.join(__dirname,'features/assets/canvas-assets.js')});
    const imports=await page.evaluate(async()=>{await cImportAssetFiles([textureFile(fixture.webp,'transparent.webp'),textureFile(fixture.jpeg,'original.jpg')]);return {assets:model.assets,snapshots,saves,message:cAssetMessage};});
    assert.equal(imports.assets.length,2,imports.message);assert.match(imports.assets[0].data,/^data:image\/png;base64,/);assert.equal(imports.assets[0].name,'transparent.png');assert.match(imports.assets[1].data,/^data:image\/jpeg;base64,/);assert.equal(imports.snapshots,1);assert.match(imports.message,/1 份 WebP 已转为 PNG／帧图集/);
    const noPartial=await page.evaluate(async()=>{const before=JSON.stringify(model.assets),count=snapshots;await cImportAssetFiles([textureFile(fixture.png,'new.png'),new File(['invalid'],'broken.webp')]);return {same:before===JSON.stringify(model.assets),noSnapshot:count===snapshots,message:cAssetMessage};});
    assert.ok(noPartial.same&&noPartial.noSnapshot);assert.match(noPartial.message,/未导入/);
    await page.evaluate(()=>{model.assets.push({id:'legacy',kind:'texture',name:'keep-name.webp',data:fixture.webp,width:4,height:3});model.canvas.boards[0].nodes[0].props.textureAsset='legacy';cRenderAssetLibrary();});
    await page.locator('[data-asset-convert="legacy"]').click();await page.waitForFunction(()=>model.assets.find(a=>a.id==='legacy').data.startsWith('data:image/png;'));
    assert.equal(await page.locator('[data-asset-convert="legacy"]').count(),0);const converted=await page.evaluate(()=>({asset:model.assets.find(a=>a.id==='legacy'),ref:model.canvas.boards[0].nodes[0].props.textureAsset}));assert.equal(converted.asset.name,'keep-name.webp');assert.equal(converted.ref,'legacy');
    const oversize=await page.evaluate(async()=>{const canvas=document.createElement('canvas');canvas.width=640;canvas.height=640;const ctx=canvas.getContext('2d'),data=ctx.createImageData(640,640);let seed=1;for(let i=0;i<data.data.length;i++){seed=(Math.imul(seed,1664525)+1013904223)>>>0;data.data[i]=seed>>>24;}ctx.putImageData(data,0,0);const encoded=canvas.toDataURL('image/webp',.7);let error='';try{await RFTextureImport.normalize(encoded);}catch(e){error=e.message;}return {inputBytes:atob(encoded.split(',')[1]).length,error};});
    assert.ok(oversize.inputBytes<1_000_000);assert.match(oversize.error,/1 MB/,'PNG growth cannot bypass game input limit');assert.deepEqual(errors,[]);
    console.log('PASS real-browser WebP: generated transparent fixture, exact decoded RGBA, native PNG/JPEG imports, all-or-nothing failed batch, explicit legacy conversion button preserving refs, PNG growth limit');
  }finally{await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
