const assert=require('node:assert/strict');
const animation=require('./features/media/media-animation-import.cjs');
const media=require('./features/media/media-import.cjs');
const files=['frame10.png','frame2.png','frame1.png'].map(name=>({name,size:100}));
assert.deepEqual(animation.ordered(files).map(f=>f.name),['frame1.png','frame2.png','frame10.png']);
assert.throws(()=>animation.ordered([{name:'same.png',size:1},{name:'same.png',size:1}]));
assert.throws(()=>animation.ordered([{name:'a.png',size:1},{name:'b.webp',size:1}]));
const frame=new Uint8Array([1,2,3]);
for(const fps of [5,10,15,24,30]){
  const result=animation.packageFrames([frame,frame],16,8,fps,Math.floor(2000/fps));
  const info=media.inspect(result.buffer);assert.equal(info.kind,'video');assert.equal(info.width,16);assert.equal(info.height,8);
}
const header=new ArrayBuffer(28),v=new DataView(header);v.setUint32(0,0x89504e47);v.setUint32(4,0x0d0a1a0a);v.setUint32(8,8);v.setUint32(12,0x6163544c);
assert.equal(animation.animatedPng(header),true);
v.setUint32(12,0x49444154);assert.equal(animation.animatedPng(header),false);
assert.throws(()=>animation.packageFrames([frame],16,8,30,1000));
console.log('media-animation-test passed');
