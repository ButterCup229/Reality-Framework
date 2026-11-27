// Bounded finite-audio preparation. WSOLA preserves local waveform periods while
// changing duration; it does not slow an endless microphone stream into a growing queue.
const RFAudioPreprocess=(()=>{
  async function stretch(input,rate,speed,progress=()=>{}){
    if(!(input instanceof Float32Array)||!Number.isInteger(rate)||rate<8000||rate>48000||!Number.isFinite(speed)||speed<.5||speed>2)throw Error('变速参数无效');
    const length=Math.round(input.length/speed);if(length>rate*180)throw Error('变速后的音频超过 180 秒，请先裁剪');
    if(speed===1)return input;
    const hop=Math.max(64,Math.round(rate*.016)),search=Math.round(rate*.008),out=new Float32Array(length+hop*2),weights=new Float32Array(length+hop*2);
    for(let start=0,frame=0;start<length;start+=hop,frame++){
      const expected=Math.round(start*speed),lower=Math.max(0,expected-search),upper=Math.min(input.length-2*hop,expected+search);let chosen=Math.max(0,Math.min(Math.max(0,input.length-2*hop),expected)),best=-Infinity;
      if(frame>0&&upper>=lower){
        for(let candidate=lower;candidate<=upper;candidate+=4){
          let dot=0,a2=1e-12,b2=1e-12;
          for(let i=0;i<hop;i+=4){const a=weights[start+i]>1e-12?out[start+i]/weights[start+i]:0,b=input[candidate+i];dot+=a*b;a2+=a*a;b2+=b*b;}
          const score=dot/Math.sqrt(a2*b2)-.00001*Math.abs(candidate-expected);
          if(score>best){best=score;chosen=candidate;}
        }
      }
      for(let i=0;i<2*hop&&chosen+i<input.length;i++){
        const w=.5-.5*Math.cos(2*Math.PI*(i+.5)/(2*hop));out[start+i]+=input[chosen+i]*w;weights[start+i]+=w;
      }
      if(frame%100===0){progress('保持音高变速 '+Math.min(100,Math.round(start/length*100))+'%');await new Promise(resolve=>setTimeout(resolve,0));}
    }
    const result=out.slice(0,length);for(let i=0;i<length;i++)result[i]=weights[i]>1e-12?result[i]/weights[i]:0;
    return result;
  }
  function readWave(buffer){
    if(!(buffer instanceof ArrayBuffer)||buffer.byteLength<44||buffer.byteLength>4*1024*1024)throw Error('IR WAV 需小于 4 MiB');
    const v=new DataView(buffer),tag=at=>String.fromCharCode(...new Uint8Array(buffer,at,4));
    if(tag(0)!=='RIFF'||tag(8)!=='WAVE'||v.getUint32(4,true)+8!==buffer.byteLength)throw Error('IR 需要完整 RIFF/WAVE 文件');
    let format=null,data=null;
    for(let at=12;at+8<=buffer.byteLength;){const id=tag(at),size=v.getUint32(at+4,true),end=at+8+size;if(end>buffer.byteLength)throw Error('WAV 数据被截断');
      if(id==='fmt '){if(format||size<16)throw Error('WAV 格式块无效');format={code:v.getUint16(at+8,true),channels:v.getUint16(at+10,true),rate:v.getUint32(at+12,true),align:v.getUint16(at+20,true),bits:v.getUint16(at+22,true)};}
      if(id==='data'){if(data)throw Error('重复 WAV 数据块');data={at:at+8,size};}at=end+(size&1);
    }
    if(!format||!data||![1,2].includes(format.channels)||format.rate<8000||format.rate>192000||!((format.code===1&&format.bits===16)||(format.code===3&&format.bits===32))||format.align!==format.channels*format.bits/8||data.size%format.align)throw Error('IR 支持单声道／双声道 PCM16 或 Float32 WAV');
    const frames=data.size/format.align;if(!frames||frames/format.rate>32768/22050)throw Error('IR 最长约 1.48 秒，请裁剪后导入');
    const mono=new Float32Array(frames);let peak=0;
    for(let i=0;i<frames;i++){let sum=0;for(let c=0;c<format.channels;c++){const at=data.at+i*format.align+c*format.bits/8;const x=format.code===1?v.getInt16(at,true)/32768:v.getFloat32(at,true);if(!Number.isFinite(x))throw Error('IR 包含无效采样');sum+=x;}mono[i]=sum/format.channels;peak=Math.max(peak,Math.abs(mono[i]));}
    // Windowed-sinc resampling is import-only; anti-alias before reducing sample rate.
    const rate=22050,length=Math.max(1,Math.round(frames*rate/format.rate)),samples=new Int16Array(length),cutoff=Math.min(1,rate/format.rate)*.95;
    for(let i=0;i<length;i++){
      const pos=i*format.rate/rate;let sum=0,weight=0;
      for(let j=Math.floor(pos)-24;j<=Math.floor(pos)+24;j++){if(j<0||j>=frames)continue;const d=pos-j,x=Math.PI*d*cutoff,w=(Math.abs(x)<1e-10?cutoff:Math.sin(x)/(Math.PI*d))*(.5+.5*Math.cos(Math.PI*d/25));sum+=mono[j]*w;weight+=w;}
      const x=weight?sum/weight/(peak>1?peak:1):0;samples[i]=Math.max(-32768,Math.min(32767,Math.round(x*32768)));
    }
    const bytes=new Uint8Array(length*2);const dst=new DataView(bytes.buffer);for(let i=0;i<length;i++)dst.setInt16(i*2,samples[i],true);
    let binary='';for(const b of bytes)binary+=String.fromCharCode(b);
    return {sampleRate:rate,pcm16:btoa(binary)};
  }
  return {stretch,readWave};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFAudioPreprocess;
