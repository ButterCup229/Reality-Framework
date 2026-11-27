// Transparent animation import keeps every frame on the same complete canvas.
// The output uses the existing bounded RFM1 playback and resource authorization.
const RFMediaAnimationImport=(()=>{
  const limit=10*1024*1024,maxFrames=5400,maxSeconds=180;
  function ordered(files){
    const list=Array.from(files);
    if(!list.length||list.length>maxFrames)throw Error('请选择 1–5400 张 PNG 帧，或一个 GIF／动态 WebP／APNG');
    if(list.length>1&&list.some(file=>!/\.png$/i.test(file.name)))throw Error('多选时请全部使用 PNG 帧');
    if(list.some(file=>file.size>64*1024*1024)||list.reduce((sum,file)=>sum+file.size,0)>256*1024*1024)throw Error('动画源文件超过导入容量');
    if(new Set(list.map(file=>file.name)).size!==list.length)throw Error('动画帧文件名重复，请先编号');
    return list.sort((a,b)=>a.name.localeCompare(b.name,'en',{numeric:true}));
  }
  function packageFrames(frames,width,height,fps,milliseconds){
    const count=Math.ceil(milliseconds*fps/1000);
    if(count<1||count!==frames.length||milliseconds>maxSeconds*1000)throw Error('动画帧数与时长不一致');
    const size=32+frames.reduce((sum,frame)=>sum+4+frame.length,0);
    if(size>limit)throw Error('动画转换后超过 10 MiB，请降低尺寸／帧率或缩短动画');
    const buffer=new ArrayBuffer(size),view=new DataView(buffer),bytes=new Uint8Array(buffer);
    [0x52464d31,width,height,fps,milliseconds,count,22050,0].forEach((value,index)=>view.setUint32(index*4,value));
    let offset=32;
    for(const frame of frames){view.setUint32(offset,frame.length);bytes.set(frame,offset+4);offset+=frame.length+4;}
    return {buffer,kind:'video',width,height,fps,seconds:milliseconds/1000};
  }
  function animatedPng(buffer){
    const view=new DataView(buffer);
    if(view.byteLength<8||view.getUint32(0)!==0x89504e47||view.getUint32(4)!==0x0d0a1a0a)return false;
    for(let offset=8;offset+12<=view.byteLength;){
      const length=view.getUint32(offset);if(length>view.byteLength-offset-12)throw Error('PNG 数据截断');
      const type=view.getUint32(offset+4);if(type===0x6163544c)return true;if(type===0x49444154)return false;
      offset+=length+12;
    }
    return false;
  }
  async function encode(files,{width=640,fps=15,progress=()=>{}}={}){
    const list=ordered(files);
    if(![320,640,960,1280].includes(width)||![5,10,15,24,30].includes(fps))throw Error('动画导入尺寸或帧率无效');
    const png=list.length===1&&/\.png$/i.test(list[0].name);
    const pngBytes=png?await list[0].arrayBuffer():null;
    const sequence=list.length>1||png&&!animatedPng(pngBytes);
    const canvas=document.createElement('canvas'),context=canvas.getContext('2d',{alpha:true});
    let sourceWidth=0,sourceHeight=0,total=32,elapsed=0,lastFrame;
    const frames=[];
    function append(frame){
      total+=4+frame.length;
      if(total>limit||frames.length>=maxFrames)throw Error('动画转换后超过容量，请降低尺寸／帧率或缩短动画');
      frames.push(frame);
    }
    async function draw(image,w,h){
      if(!sourceWidth){
        sourceWidth=w;sourceHeight=h;
        if(w<1||h<1||w*h>16_777_216)throw Error('动画原始画布尺寸过大');
        const scale=Math.min(1,width/w,720/h);
        canvas.width=Math.max(1,Math.round(w*scale));canvas.height=Math.max(1,Math.round(h*scale));
      }
      if(w!==sourceWidth||h!==sourceHeight)throw Error('动画每帧必须使用相同画布尺寸，请保留透明留白');
      context.clearRect(0,0,canvas.width,canvas.height);
      context.drawImage(image,0,0,canvas.width,canvas.height);
      const blob=await new Promise(resolve=>canvas.toBlob(resolve,'image/png'));
      if(!blob||blob.size>1024*1024)throw Error('单帧超过 1 MiB，请降低导入尺寸');
      return new Uint8Array(await blob.arrayBuffer());
    }
    let decoder;
    try{
      if(sequence){
        for(const file of list){
          const image=await createImageBitmap(file);
          try{lastFrame=await draw(image,image.width,image.height);append(lastFrame);}finally{image.close();}
          progress('转换动画 '+frames.length+' / '+list.length);
        }
        // Floor avoids a rounding-added duplicate frame for 24/30 fps sequences.
        elapsed=Math.floor(list.length*1000/fps);
      }else{
        const extension=list[0].name.split('.').pop().toLowerCase();
        const type={gif:'image/gif',webp:'image/webp',apng:'image/png',png:'image/png'}[extension];
        if(!type)throw Error('动画请使用 PNG 序列、GIF、动态 WebP 或 APNG');
        if(typeof ImageDecoder==='undefined'||!await ImageDecoder.isTypeSupported(type))throw Error('当前浏览器不支持此动画解码，请使用新版 Chrome／Edge 或 PNG 序列');
        decoder=new ImageDecoder({data:pngBytes||await list[0].arrayBuffer(),type,preferAnimation:true});
        await decoder.tracks.ready;await decoder.completed;
        const count=decoder.tracks.selectedTrack?.frameCount;
        if(!count||count>maxFrames)throw Error('动画源帧数超过容量');
        for(let index=0;index<count;index++){
          const {image}=await decoder.decode({frameIndex:index,completeFramesOnly:true});
          try{
            const duration=image.duration/1000;
            if(!Number.isFinite(duration)||duration<=0)throw Error('动画缺少有效的逐帧时长，请导出 PNG 序列');
            elapsed+=duration;
            if(elapsed>maxSeconds*1000)throw Error('动画超过 180 秒');
            lastFrame=await draw(image,image.displayWidth,image.displayHeight);
            while(frames.length*1000/fps<elapsed)append(lastFrame);
          }finally{image.close();}
          progress('转换动画 '+(index+1)+' / '+count);
        }
        elapsed=Math.ceil(elapsed);
        while(frames.length<Math.ceil(elapsed*fps/1000))append(lastFrame);
      }
      return packageFrames(frames,canvas.width,canvas.height,fps,elapsed);
    }finally{decoder?.close();canvas.width=0;canvas.height=0;}
  }
  return {encode,ordered,packageFrames,animatedPng};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFMediaAnimationImport;
