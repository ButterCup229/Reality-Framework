// Outside the opaque editor iframe: durable local blobs and authenticated game transport.
(()=>{
  const frame=document.getElementById('codex-visualization');let busy=false,closePreview=null;
  async function database(){return new Promise((resolve,reject)=>{const r=indexedDB.open('reality-media-v1',1);r.onupgradeneeded=()=>r.result.createObjectStore('media');r.onsuccess=()=>resolve(r.result);r.onerror=()=>reject(r.error);});}
  async function stored(hash,buffer){const db=await database();try{return await new Promise((resolve,reject)=>{const tx=db.transaction('media',buffer?'readwrite':'readonly'),store=tx.objectStore('media'),r=buffer?store.put(buffer,hash):store.get(hash);let result;r.onsuccess=()=>result=r.result;tx.oncomplete=()=>resolve(result);tx.onerror=()=>reject(tx.error);});}finally{db.close();}}
  async function hashOf(buffer){return [...new Uint8Array(await crypto.subtle.digest('SHA-256',buffer))].map(x=>x.toString(16).padStart(2,'0')).join('');}
  async function read(hash){if(!/^[a-f0-9]{64}$/.test(hash))throw Error('媒体身份无效');let buffer=await stored(hash);if(buffer&&await hashOf(buffer)===hash)return buffer;
    if(typeof window.realityMediaGateway!=='function')throw Error('本地未找到素材，请重新导入原文件或 .rfmedia 包');
    const first=await window.realityMediaGateway({operation:'read',hash,part:0});if(first.parts<1||first.parts>20)throw Error('媒体分片数无效');const chunks=[];let length=0;
    for(let part=0;part<first.parts;part++){const item=part?await window.realityMediaGateway({operation:'read',hash,part}):first,bytes=Uint8Array.from(atob(item.data),c=>c.charCodeAt(0));length+=bytes.length;if(length>10*1024*1024)throw Error('媒体过大');chunks.push(bytes);}
    const joined=new Uint8Array(length);let at=0;for(const bytes of chunks){joined.set(bytes,at);at+=bytes.length;}buffer=joined.buffer;if(await hashOf(buffer)!==hash)throw Error('媒体校验不符');await stored(hash,buffer);return buffer;
  }
  function download(buffer,name){const url=URL.createObjectURL(new Blob([buffer],{type:'application/octet-stream'})),a=document.createElement('a');a.href=url;a.download=(name||'media').replace(/\.[^.]+$/,'')+'.rfmedia';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);}
  async function preview(buffer){
    RFMediaImport.inspect(buffer);closePreview?.();const v=new DataView(buffer),w=v.getUint32(4),h=v.getUint32(8),fps=v.getUint32(12),seconds=v.getUint32(16)/1000,count=v.getUint32(20),rate=v.getUint32(24),audio=v.getUint32(28);let offset=32+audio;const frames=[];for(let i=0;i<count;i++){const len=v.getUint32(offset);frames.push(new Blob([buffer.slice(offset+4,offset+4+len)]));offset+=4+len;}
    const dialog=document.createElement('dialog');dialog.style.cssText='max-width:90vw;background:#17242c;color:white;border:1px solid #5a7180;border-radius:10px;padding:16px';const close=document.createElement('button');close.textContent='关闭预览';const label=document.createElement('p');label.textContent='单段素材预览；实际位置、透明度和播放队列由游戏效果控制。';const canvas=document.createElement('canvas');canvas.width=w||320;canvas.height=h||80;canvas.style.cssText='max-width:80vw;max-height:70vh;display:block;background:repeating-conic-gradient(#555 0% 25%,#333 0% 50%) 0/24px 24px';dialog.append(close,label,canvas);document.body.append(dialog);dialog.showModal();const context=new AudioContext();let sound=null,closed=false,finished=false,timer=null,decoding=false,last=-1;const start=context.currentTime;
    if(audio){const decoded=context.createBuffer(1,audio/2,rate),samples=decoded.getChannelData(0);for(let i=0;i<samples.length;i++)samples[i]=v.getInt16(32+i*2,true)/32768;sound=context.createBufferSource();sound.buffer=decoded;sound.connect(context.destination);sound.start();}
    let visibilityVersion=0;
    function cleanup(){if(closed)return;closed=true;visibilityVersion++;clearInterval(timer);document.removeEventListener('visibilitychange',visibility);window.removeEventListener('pagehide',cleanup);sound?.stop();context.close();dialog.remove();if(closePreview===cleanup)closePreview=null;}
    async function draw(){
      if(closed||document.hidden||finished)return;const t=context.currentTime-start;
      if(t>=seconds){finished=true;clearInterval(timer);context.suspend();label.textContent='播放完毕';return;}
      const index=Math.min(count-1,Math.floor(t*fps));if(count&&last!==index&&!decoding){decoding=true;try{const image=await createImageBitmap(frames[index]);try{if(!closed&&!document.hidden){canvas.getContext('2d').clearRect(0,0,w,h);canvas.getContext('2d').drawImage(image,0,0);last=index;}}finally{image.close();}}catch(error){finished=true;clearInterval(timer);context.suspend();label.textContent='素材预览失败：'+error.message;sound?.stop();}finally{decoding=false;}}
    }
    async function visibility(){
      const mine=++visibilityVersion;clearInterval(timer);timer=null;if(closed||finished)return;
      if(document.hidden){await context.suspend();return;}
      await draw();if(closed||finished||mine!==visibilityVersion)return;await context.resume();if(mine!==visibilityVersion)return;
      if(closed||document.hidden){if(!closed)await context.suspend();return;}
      timer=setInterval(draw,count?Math.max(20,Math.floor(1000/fps)):250);
    }
    closePreview=cleanup;close.onclick=cleanup;dialog.oncancel=cleanup;document.addEventListener('visibilitychange',visibility);window.addEventListener('pagehide',cleanup);await visibility();
  }
  window.addEventListener('message',async event=>{
    const d=event.data;if(event.source!==frame?.contentWindow||d?.type!=='reality-media-request'||typeof d.id!=='string')return;
    const reply=(ok,receipt,message)=>frame.contentWindow.postMessage({type:'reality-media-result',id:d.id,ok,receipt,message},'*');if(busy){reply(false,null,'正在处理媒体，请稍后');return;}busy=true;
    try{
      if(d.operation==='store'){
        const buffer=d.body?.buffer;if(!(buffer instanceof ArrayBuffer)||buffer.byteLength<32||buffer.byteLength>10*1024*1024||![0x52464d31,0x52464931].includes(new DataView(buffer).getUint32(0)))throw Error('媒体包无效');
        const info=RFMediaImport.inspect(buffer);if(info.kind!==d.body.kind)throw Error('媒体类型与子卡不符');const hash=await hashOf(buffer);await stored(hash,buffer);
        if(typeof window.realityMediaGateway==='function'){
          const all=new Uint8Array(buffer),size=512*1024,parts=Math.ceil(all.length/size);let result;
          for(let part=0;part<parts;part++){const bytes=all.subarray(part*size,(part+1)*size);let raw='';for(let i=0;i<bytes.length;i+=8192)raw+=String.fromCharCode(...bytes.subarray(i,i+8192));result=await window.realityMediaGateway({hash,part,parts,data:btoa(raw)});}if(!result?.complete)throw Error('媒体尚未完整保存到世界');
        }
        reply(true,{hash,resource:'reality:media/'+hash+'.rfm'});
      }else if(d.operation==='export'||d.operation==='preview'){const buffer=await read(d.body.hash);if(d.operation==='export')download(buffer,d.body.name);else await preview(buffer);reply(true,{});}else throw Error('未知媒体操作');
    }catch(error){reply(false,null,error.message);}finally{busy=false;}
  });
})();
