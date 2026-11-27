// Import-time conversion only. Minecraft receives a bounded, decoder-independent RFM1 package.
const RFMediaImport=(()=>{
  const limit=10*1024*1024,rate=22050,maxSeconds=180;
  function inspect(buffer){const v=new DataView(buffer);if(buffer.byteLength<32||buffer.byteLength>limit||![0x52464d31,0x52464931].includes(v.getUint32(0)))throw Error('无效媒体包');const image=v.getUint32(0)===0x52464931,width=v.getUint32(4),height=v.getUint32(8),fps=v.getUint32(12),ms=v.getUint32(16),count=v.getUint32(20),sampleRate=v.getUint32(24),audio=v.getUint32(28);if(!ms||ms>180000||fps<1||fps>30||sampleRate!==rate||audio%2||audio>rate*2*180||audio+32>buffer.byteLength||audio&&Math.abs(audio/(rate*2)-ms/1000)>.12||(image?(width<1||height<1||width>1920||height>1080||count!==1||fps!==1||ms!==1000||audio!==0):count?(count!==Math.ceil(ms*fps/1000)||width<1||width>1280||height<1||height>720):(!audio||width||height)))throw Error('媒体包参数无效');let offset=32+audio;for(let i=0;i<count;i++){if(offset+4>buffer.byteLength)throw Error('媒体帧被截断');const size=v.getUint32(offset);if(!size||size>(image?8:1)*1024*1024||offset+4+size>buffer.byteLength)throw Error('媒体帧无效');offset+=4+size;}if(offset!==buffer.byteLength)throw Error('媒体包尾部无效');return {kind:image?'image':count?'video':'audio',width,height,fps,seconds:ms/1000};}
  function waitEvent(el,name,action){return new Promise((resolve,reject)=>{const timer=setTimeout(()=>done(Error('媒体读取超时：'+name)),15000);const ok=()=>done(),bad=()=>done(Error('浏览器无法解码此媒体，请换用 MP4(H.264)/WebM 或 WAV/MP3/OGG'));function done(error){clearTimeout(timer);el.removeEventListener(name,ok);el.removeEventListener('error',bad);error?reject(error):resolve();}el.addEventListener(name,ok,{once:true});el.addEventListener('error',bad,{once:true});try{action?.();}catch(e){done(e);}});}
  async function encode(file,kind,{width=640,fps=15,sound=true,alpha=false,speed=1,progress=()=>{}}={}){
    if(!Number.isFinite(speed)||speed<.5||speed>2||kind!=='audio'&&speed!==1)throw Error('独立变速只用于音频／BGM，范围 0.5–2 倍');
    if(!['audio','video','image'].includes(kind)||![320,640,960,1280].includes(width)||![5,10,15,24,30].includes(fps))throw Error('媒体导入类型或质量参数无效');
    if(/\.rfmedia$/i.test(file.name)){const buffer=await file.arrayBuffer();const info=inspect(buffer);if(info.kind!==kind)throw Error('素材类型与效果类别不符');
      if(kind==='audio'&&speed!==1){
        const view=new DataView(buffer),input=new Float32Array(view.getUint32(28)/2);for(let i=0;i<input.length;i++)input[i]=view.getInt16(32+i*2,true)/32768;
        const stretched=await RFAudioPreprocess.stretch(input,rate,speed,progress),result=new ArrayBuffer(32+stretched.length*2),out=new DataView(result);new Uint8Array(result).set(new Uint8Array(buffer,0,32));out.setUint32(16,Math.round(stretched.length/rate*1000));out.setUint32(28,stretched.length*2);for(let i=0;i<stretched.length;i++)out.setInt16(32+i*2,Math.max(-32768,Math.min(32767,Math.round(stretched[i]*32768))),true);return {buffer:result,...inspect(result)};
      }return {buffer,...info};}
    if(file.size>64*1024*1024)throw Error('源文件超过 64 MiB，请先裁剪');
    if(kind==='image'){
      if(!/\.(png|jpe?g|webp)$/i.test(file.name))throw Error('图片请使用 PNG、JPG 或 WebP');
      progress('正在转换图片…');const source=await createImageBitmap(file);
      try{
        const scale=Math.min(1,1920/source.width,1080/source.height),w=Math.max(1,Math.round(source.width*scale)),h=Math.max(1,Math.round(source.height*scale));
        const canvas=document.createElement('canvas');canvas.width=w;canvas.height=h;canvas.getContext('2d').drawImage(source,0,0,w,h);
        const blob=await new Promise(resolve=>canvas.toBlob(resolve,'image/png'));if(!blob||blob.size>8*1024*1024)throw Error('图片转换后超过 8 MiB，请降低尺寸');
        const frame=new Uint8Array(await blob.arrayBuffer()),buffer=new ArrayBuffer(36+frame.length),v=new DataView(buffer);
        [0x52464931,w,h,1,1000,1,rate,0,frame.length].forEach((n,i)=>v.setUint32(i*4,n));new Uint8Array(buffer).set(frame,36);
        return {buffer,kind,width:w,height:h,fps:1,seconds:1};
      }finally{source.close();}
    }
    const el=document.createElement(kind==='video'?'video':'audio'),url=URL.createObjectURL(file);el.preload='auto';el.muted=true;el.playsInline=true;
    try{
      await waitEvent(el,'loadedmetadata',()=>el.src=url);if(!Number.isFinite(el.duration)||el.duration<=0||el.duration>maxSeconds)throw Error('单段媒体需在 0–180 秒内；长内容请剪成多个排队片段');
      const ms=Math.ceil(el.duration/speed*1000),samples=Math.round(ms*rate/1000),sourceSamples=Math.round(el.duration*rate);if(ms>180000)throw Error('变速后超过 180 秒，请先裁剪');let pcm=new Uint8Array(0);
      if(kind==='audio'||sound){progress('正在转换音轨…');const context=new AudioContext();let decoded;try{decoded=await context.decodeAudioData(await file.arrayBuffer());}catch{throw Error(kind==='video'?'没有可解码音轨。静音视频请关闭“导入视频音轨”后重试。':'音频解码失败，请尝试 WAV/MP3/OGG。');}finally{await context.close();}
        const offline=new OfflineAudioContext(1,sourceSamples,rate),source=offline.createBufferSource();source.buffer=decoded;source.connect(offline.destination);source.start();let audio=(await offline.startRendering()).getChannelData(0);if(speed!==1)audio=await RFAudioPreprocess.stretch(audio,rate,speed,progress);pcm=new Uint8Array(samples*2);const pv=new DataView(pcm.buffer);for(let i=0;i<Math.min(samples,audio.length);i++){const value=Math.max(-1,Math.min(1,audio[i]));pv.setInt16(i*2,Math.round(value*(value<0?32768:32767)),true);}}
      let w=0,h=0,count=0,total=32+pcm.length;const frames=[];
      if(kind==='video'){
        if(!el.videoWidth||!el.videoHeight)throw Error('缺少视频画面');const scale=Math.min(1,width/el.videoWidth,720/el.videoHeight);w=Math.max(1,Math.round(el.videoWidth*scale));h=Math.max(1,Math.round(el.videoHeight*scale));count=Math.ceil(ms*fps/1000);
        const canvas=document.createElement('canvas');canvas.width=w;canvas.height=h;const ctx=canvas.getContext('2d',{alpha});
        if(el.readyState<2)await waitEvent(el,'loadeddata');
        for(let i=0;i<count;i++){const time=Math.min(i/fps+.0001,Math.max(0,el.duration-.001));if(Math.abs(el.currentTime-time)>.00001)await waitEvent(el,'seeked',()=>el.currentTime=time);ctx.clearRect(0,0,w,h);ctx.drawImage(el,0,0,w,h);const blob=await new Promise(resolve=>canvas.toBlob(resolve,alpha?'image/png':'image/jpeg',.72));if(!blob)throw Error('视频帧转换失败');const frame=new Uint8Array(await blob.arrayBuffer());total+=4+frame.length;if(total>limit)throw Error('转换结果超过 10 MiB；请降低分辨率／帧率，或将视频剪成几段排队播放');frames.push(frame);if(i%10===0)progress('转换画面 '+Math.round((i+1)/count*100)+'%');}
      }
      if(total>limit)throw Error('媒体超过 10 MiB，请缩短素材');const buffer=new ArrayBuffer(total),v=new DataView(buffer),out=new Uint8Array(buffer);[0x52464d31,w,h,fps,ms,count,rate,pcm.length].forEach((n,i)=>v.setUint32(i*4,n));out.set(pcm,32);let offset=32+pcm.length;for(const f of frames){v.setUint32(offset,f.length);out.set(f,offset+4);offset+=4+f.length;}return {buffer,kind,width:w,height:h,fps,seconds:ms/1000};
    }finally{el.pause();el.removeAttribute('src');el.load();URL.revokeObjectURL(url);}
  }
  return {encode,inspect,limit};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFMediaImport;
