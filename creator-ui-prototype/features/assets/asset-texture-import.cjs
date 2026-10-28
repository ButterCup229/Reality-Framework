// Browser-native WebP normalization. Animated images become bounded PNG sprite sheets.
const RFTextureImport=(()=>{
  const limits=Object.freeze({bytes:1_000_000,dimension:4096,pixels:16_777_216,totalPixels:67_108_864});
  function dimensions(width,height){
    if(!Number.isSafeInteger(width)||!Number.isSafeInteger(height)||width<1||height<1||width>limits.dimension||height>limits.dimension||width*height>limits.pixels)throw Error('贴图最大支持 4096 × 4096（不自动缩小）');
    return {width,height};
  }
  function dataBytes(data,mime){
    const prefix=`data:${mime};base64,`;
    if(typeof data!=='string'||!data.startsWith(prefix))throw Error('贴图格式与编码不一致');
    const encoded=data.slice(prefix.length);
    if(encoded.length>4*Math.ceil(limits.bytes/3)||!encoded.length||encoded.length%4||!/^[A-Za-z0-9+/]+={0,2}$/.test(encoded))throw Error('贴图编码无效或超过 1 MB');
    const raw=atob(encoded);
    if(raw.length>limits.bytes||btoa(raw)!==encoded)throw Error('贴图编码无效或超过 1 MB');
    return Uint8Array.from(raw,c=>c.charCodeAt(0));
  }
  function inputBytes(input){
    const bytes=typeof input==='string'?dataBytes(input,'image/webp'):input instanceof Uint8Array?input:new Uint8Array(input);
    if(!bytes.length||bytes.length>limits.bytes)throw Error('WebP 贴图超过 1 MB 或为空');
    return bytes;
  }
  function inspect(input){
    const bytes=inputBytes(input),view=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);
    const tag=offset=>String.fromCharCode(...bytes.subarray(offset,offset+4));
    const u24=offset=>bytes[offset]|bytes[offset+1]<<8|bytes[offset+2]<<16;
    if(bytes.length<20||tag(0)!=='RIFF'||tag(8)!=='WEBP'||view.getUint32(4,true)+8!==bytes.length)throw Error('WebP 文件头或长度无效');
    let extended=null,picture=null,animated=false,animationHeader=false;const times=[];
    for(let offset=12;offset<bytes.length;){
      if(offset+8>bytes.length)throw Error('WebP 区块被截断');
      const type=tag(offset),size=view.getUint32(offset+4,true),start=offset+8,end=start+size,padded=end+(size%2);
      if(end>bytes.length||padded>bytes.length||size%2&&bytes[end]!==0)throw Error('WebP 区块长度或填充无效');
      if(type==='ANIM'){
        if(!animated||animationHeader||size!==6)throw Error('动画 WebP 头无效');
        if(view.getUint16(start+4,true)!==0)throw Error('动画贴图按循环播放；请导出无限循环 WebP，未忽略原文件的次数限制');animationHeader=true;
      }
      if(type==='ANMF'){
        if(!animationHeader||size<16||times.length>=120)throw Error('动画 WebP 帧无效或超过 120 帧');
        if(u24(start)*2+u24(start+6)+1>extended.width||u24(start+3)*2+u24(start+9)+1>extended.height||bytes[start+15]&0xfc)throw Error('动画 WebP 帧超出画布');
        times.push(Math.max(1,Math.round(u24(start+12)/50)));
      }
      if(type==='VP8X'){
        if(extended||picture||offset!==12||size!==10)throw Error('WebP 扩展头无效');
        animated=!!(bytes[start]&2);
        if(bytes[start]&0xc1||bytes[start+1]||bytes[start+2]||bytes[start+3])throw Error('WebP 扩展头保留位无效');
        extended=dimensions(u24(start+4)+1,u24(start+7)+1);
      }
      if(type==='VP8 '||type==='VP8L'){
        if(picture)throw Error('WebP 只能包含一张静态图片');
        if(type==='VP8 '){
          if(size<10||(bytes[start]&1)!==0||bytes[start+3]!==0x9d||bytes[start+4]!==1||bytes[start+5]!==0x2a)throw Error('WebP VP8 图片头无效');
          picture=dimensions(view.getUint16(start+6,true)&0x3fff,view.getUint16(start+8,true)&0x3fff);
        }else{
          if(size<5||bytes[start]!==0x2f||(bytes[start+4]&0xe0)!==0)throw Error('WebP VP8L 图片头无效');
          const bits=view.getUint32(start+1,true);
          picture=dimensions((bits&0x3fff)+1,((bits>>>14)&0x3fff)+1);
        }
      }
      offset=padded;
    }
    if(animated){if(picture||!animationHeader||times.length<2||times.some(t=>t>12000)||times.reduce((a,b)=>a+b,0)>120000)throw Error('动画 WebP 帧或时长无效');return {...extended,inputBytes:bytes.length,animated:true,ticks:times};}
    if(!picture||extended&&(picture.width!==extended.width||picture.height!==extended.height))throw Error('WebP 图片尺寸缺失或不一致');
    return {...picture,inputBytes:bytes.length};
  }
  async function normalize(input){
    const bytes=inputBytes(input),info=inspect(bytes);
    if(info.animated)return normalizeAnimation(bytes,info);
    const image=new Image(),canvas=document.createElement('canvas');
    let url;
    try{
      url=URL.createObjectURL(new Blob([bytes],{type:'image/webp'}));image.src=url;
      await image.decode();
      if(image.naturalWidth!==info.width||image.naturalHeight!==info.height)throw Error('WebP 解码尺寸与文件头不一致');
      canvas.width=info.width;canvas.height=info.height;
      const context=canvas.getContext('2d');if(!context)throw Error('浏览器无法转换贴图，请自行导出 PNG');
      context.drawImage(image,0,0);
      const data=canvas.toDataURL('image/png'),output=dataBytes(data,'image/png');
      return {data,width:info.width,height:info.height,inputBytes:bytes.length,outputBytes:output.length};
    }finally{
      image.src='';canvas.width=0;canvas.height=0;if(url)URL.revokeObjectURL(url);
    }
  }
  async function normalizeAnimation(bytes,info){
    if(typeof ImageDecoder==='undefined'||!await ImageDecoder.isTypeSupported('image/webp'))throw Error('此浏览器不能逐帧解码 WebP，请用新版 Chrome / Edge；未截取首帧');
    const {width,height}=sheetDimensions(info),columns=width/info.width;
    const canvas=document.createElement('canvas');canvas.width=width;canvas.height=height;
    const context=canvas.getContext('2d');if(!context)throw Error('无法生成动画图集');
    const decoder=new ImageDecoder({data:bytes,type:'image/webp',preferAnimation:true});
    try{
      await decoder.tracks.ready;if(decoder.tracks.selectedTrack.frameCount!==info.ticks.length)throw Error('动画解码帧数与文件头不一致');
      for(let i=0;i<info.ticks.length;i++){
        const {image}=await decoder.decode({frameIndex:i,completeFramesOnly:true});
        try{if(image.displayWidth!==info.width||image.displayHeight!==info.height)throw Error('动画解码尺寸不一致');context.drawImage(image,i%columns*info.width,Math.floor(i/columns)*info.height);}finally{image.close();}
      }
      const data=canvas.toDataURL('image/png'),output=dataBytes(data,'image/png');
      return {data,width,height,animation:{frameWidth:info.width,frameHeight:info.height,ticks:info.ticks},inputBytes:bytes.length,outputBytes:output.length};
    }finally{decoder.close();canvas.width=0;canvas.height=0;}
  }
  function sheetDimensions(info){
    const columns=Math.min(Math.floor(limits.dimension/info.width),Math.max(1,Math.ceil(Math.sqrt(info.ticks.length*info.height/info.width))));
    return dimensions(columns*info.width,Math.ceil(info.ticks.length/columns)*info.height);
  }
  return Object.freeze({limits,dimensions,dataBytes,inspect,normalize,sheetDimensions});
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFTextureImport;
