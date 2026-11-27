// Real Chromium canvas/decoder test, isolated from game/editor data.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence=path.resolve(process.env.REALITY_ANIMATION_EVIDENCE||path.join(__dirname,'../deliverables/item-area-animation-20261105/animation-browser'));
(async()=>{
  fs.mkdirSync(evidence,{recursive:true});
  // Small generated test fixtures exercise real animated-image decoders.
  require('node:child_process').execFileSync('python',['-c',[
    'from PIL import Image, ImageDraw','import pathlib, sys','root=pathlib.Path(sys.argv[1])',
    'frames=[]',
    'for x in (1,11):',
    ' image=Image.new("RGBA",(16,8),(0,0,0,0)); ImageDraw.Draw(image).rectangle((x,2,x+1,3),fill=(255,0,0,255)); frames.append(image)',
    'for name in ("test.gif","test.webp","test.png"):',
    ' frames[0].save(root/name,save_all=True,append_images=frames[1:],duration=100,loop=0,lossless=True,disposal=2)'
  ].join('\n'),evidence]);
  const server=http.createServer((request,response)=>response.end('<!doctype html><canvas id="result" width="16" height="8"></canvas>'));
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));let browser;
  try{
    browser=await chromium.launch({channel:'msedge',headless:true});const page=await browser.newPage();
    await page.goto('http://127.0.0.1:'+server.address().port);
    for(const file of ['media-import.cjs','media-animation-import.cjs'])await page.addScriptTag({content:fs.readFileSync(path.join(__dirname,'features/media',file),'utf8')});
    const result=await page.evaluate(async()=>{
      const canvas=document.createElement('canvas');canvas.width=16;canvas.height=8;const context=canvas.getContext('2d');
      async function file(name,x){context.clearRect(0,0,16,8);context.fillStyle='rgba(255,0,0,0.5)';context.fillRect(x,2,2,2);return new File([await new Promise(resolve=>canvas.toBlob(resolve,'image/png'))],name,{type:'image/png'});}
      const first=await file('frame1.png',1),second=await file('frame2.png',11);
      const packageData=await RFMediaAnimationImport.encode([second,first],{width:640,fps:24});
      const info=RFMediaImport.inspect(packageData.buffer),view=new DataView(packageData.buffer),bytes=new Uint8Array(packageData.buffer);let offset=32;const pixels=[];
      for(let index=0;index<2;index++){
        const size=view.getUint32(offset);offset+=4;const image=await createImageBitmap(new Blob([bytes.slice(offset,offset+size)],{type:'image/png'}));offset+=size;
        context.clearRect(0,0,16,8);context.drawImage(image,0,0);image.close();pixels.push([...context.getImageData(0,0,16,8).data]);
      }
      const mismatch=new File([await new Promise(resolve=>{canvas.width=12;canvas.toBlob(resolve,'image/png');})],'frame3.png',{type:'image/png'});
      let rejected=false;try{await RFMediaAnimationImport.encode([first,mismatch]);}catch(error){rejected=error.message.includes('相同画布');}
      return {info,pixels,rejected,bytes:[...bytes]};
    });
    assert.equal(result.info.width,16);assert.equal(result.info.height,8);assert.equal(result.info.fps,24);assert.ok(result.rejected);
    const alpha=(frame,x,y)=>result.pixels[frame][(y*16+x)*4+3];
    assert.equal(alpha(0,0,0),0);assert.ok(alpha(0,1,2)>=127&&alpha(0,1,2)<=128);assert.equal(alpha(0,11,2),0);
    assert.equal(alpha(1,1,2),0);assert.ok(alpha(1,11,2)>=127&&alpha(1,11,2)<=128);
    fs.writeFileSync(path.join(evidence,'transparent-sequence.rfmedia'),Buffer.from(result.bytes));
    const animated=[];
    for(const name of ['test.gif','test.webp','test.png']){
      const sample=await page.evaluate(async({name,bytes})=>{
        const media=await RFMediaAnimationImport.encode([new File([new Uint8Array(bytes)],name)],{fps:10,width:640});
        return RFMediaImport.inspect(media.buffer);
      },{name,bytes:[...fs.readFileSync(path.join(evidence,name))]});
      assert.equal(sample.kind,'video');assert.equal(sample.width,16);assert.equal(sample.height,8);assert.equal(sample.seconds,.2);animated.push({name,...sample});
    }
    delete result.bytes;delete result.pixels;fs.writeFileSync(path.join(evidence,'result.json'),JSON.stringify({...result,passed:true},null,2));
    fs.writeFileSync(path.join(evidence,'animated-formats.json'),JSON.stringify(animated,null,2));
    console.log('media-animation-browser-test passed: PNG order/alpha/fixed canvas, GIF/WebP/APNG timings, mismatched canvas rejection');
  }finally{await browser?.close();await new Promise(resolve=>server.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
