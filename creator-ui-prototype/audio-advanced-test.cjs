const assert=require('node:assert/strict'),audio=require('./features/media/audio-effects.cjs'),prep=require('./features/media/audio-preprocess.cjs');
function wave(){const a=new ArrayBuffer(44+4800*2),v=new DataView(a),str=(at,s)=>{for(let i=0;i<s.length;i++)v.setUint8(at+i,s.charCodeAt(i));};str(0,'RIFF');v.setUint32(4,a.byteLength-8,true);str(8,'WAVE');str(12,'fmt ');v.setUint32(16,16,true);v.setUint16(20,1,true);v.setUint16(22,1,true);v.setUint32(24,48000,true);v.setUint32(28,96000,true);v.setUint16(32,2,true);v.setUint16(34,16,true);str(36,'data');v.setUint32(40,9600,true);v.setInt16(44,30000,true);return a;}
function power(input,rate,hz){let r=0,im=0;for(let i=Math.round(rate*.1);i<input.length-Math.round(rate*.1);i++){r+=input[i]*Math.cos(2*Math.PI*hz*i/rate);im+=input[i]*Math.sin(2*Math.PI*hz*i/rate);}return r*r+im*im;}
(async()=>{
 assert.equal(Object.keys(audio.specs).length,27);
 for(const type of ['spectral_voice','spectral_denoise','dereverb','deesser','multiband_compressor','sidechain_compressor','convolution']){const effect=audio.effect({type,parameters:{}});assert.equal(audio.makeChain([effect]).version,3);assert.throws(()=>audio.chain({version:2,effects:[effect]}));}
 const automated=audio.effect({type:'gain_db',parameters:{},automation:{gainDb:[{seconds:0,value:-12},{seconds:1,value:0}]}});assert.equal(audio.makeChain([automated]).version,3);assert.deepEqual(audio.parse(JSON.stringify({format:'reality.audio-preset',version:3,effects:[automated]})).effects[0],automated);
 for(const points of [[{seconds:1,value:0},{seconds:0,value:0}],[{seconds:0,value:100}],[{seconds:0,value:0},{seconds:0,value:1}],Array.from({length:17},(_,i)=>({seconds:i,value:0}))])assert.throws(()=>audio.effect({type:'gain_db',parameters:{},automation:{gainDb:points}}));
 assert.throws(()=>audio.effect({type:'reverb',parameters:{},automation:{mix:[{seconds:0,value:0}]}}));assert.throws(()=>audio.effect({type:'deesser',parameters:{},impulse:{sampleRate:22050,pcm16:'/38='}}));
 const impulse=audio.impulse(prep.readWave(wave()));assert.equal(impulse.sampleRate,22050);assert.equal(atob(impulse.pcm16).length,4410);assert.throws(()=>prep.readWave(new ArrayBuffer(12)));
 assert.throws(()=>audio.impulse({sampleRate:8000,pcm16:btoa('x'.repeat(30000))}));assert.throws(()=>audio.impulse({sampleRate:22050,pcm16:'!'}));
 for(const rate of [22050,48000]){const input=new Float32Array(rate*2);for(let i=0;i<input.length;i++)input[i]=.3*Math.sin(2*Math.PI*440*i/rate);const original=input.slice();
  for(const speed of [.5,.75,1.5,2]){const output=await prep.stretch(input,rate,speed);assert.equal(output.length,Math.round(input.length/speed));assert(power(output,rate,440)>power(output,rate,440*speed)*10,'pitch preserved at '+rate+'/'+speed);assert(output.every(Number.isFinite));}assert.deepEqual(input,original);
 }
 await assert.rejects(prep.stretch(new Float32Array(22050*100),22050,.5),/180/);
 console.log('AUDIO_ADVANCED_PASS 27 types, v3 gating, IR WAV bounds, automation contract, WSOLA duration and frequency');
})().catch(e=>{console.error(e);process.exitCode=1;});
module.exports={wave};
