const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const helper=require('./features/assets/asset-texture-import.cjs');
const chunk=(name,data)=>{const b=Buffer.alloc(8+data.length+(data.length%2));b.write(name);b.writeUInt32LE(data.length,4);data.copy(b,8);return b;};
const riff=(...chunks)=>{const b=Buffer.concat([Buffer.from('RIFF0000WEBP'),...chunks]);b.writeUInt32LE(b.length-8,4);return b;};
const lossy=(w=2,h=3)=>{const b=Buffer.alloc(10);b.set([0,0,0,0x9d,1,0x2a]);b.writeUInt16LE(w,6);b.writeUInt16LE(h,8);return chunk('VP8 ',b);};
const lossless=(w=2,h=3)=>{const b=Buffer.alloc(5);b[0]=0x2f;b.writeUInt32LE((w-1)|((h-1)<<14),1);return chunk('VP8L',b);};
const extended=(flags=0,w=2,h=3)=>{const b=Buffer.alloc(10);b[0]=flags;b.writeUIntLE(w-1,4,3);b.writeUIntLE(h-1,7,3);return chunk('VP8X',b);};
const valid=riff(lossy()),asData=b=>'data:image/webp;base64,'+b.toString('base64');
const animFrame=()=>{const frame=Buffer.alloc(16);frame.writeUIntLE(1,6,3);frame.writeUIntLE(2,9,3);frame.writeUIntLE(100,12,3);return chunk('ANMF',frame);};
const animation=helper.inspect(riff(extended(2),chunk('ANIM',Buffer.alloc(6)),animFrame(),animFrame()));
assert.deepEqual(animation.ticks,[2,2]);assert.deepEqual(helper.sheetDimensions(animation),{width:4,height:3});
assert.deepEqual(helper.inspect(valid),{width:2,height:3,inputBytes:30});
assert.equal(helper.inspect(asData(valid)).height,3);
assert.equal(helper.inspect(riff(lossless())).width,2);
assert.equal(helper.inspect(riff(extended(),lossy())).width,2);
for(const malformed of [Buffer.from('not webp'),valid.subarray(0,valid.length-1),riff(extended(2),lossy()),riff(chunk('ANIM',Buffer.alloc(6)),lossy()),riff(chunk('ANMF',Buffer.alloc(16)),lossy()),riff(lossy(),lossy()),riff(extended(0,3),lossy()),riff(lossy(4097)),riff(extended(0,0x1000000),lossy()),riff(extended(0x80),lossy()),riff(chunk('VP8L',Buffer.from([0x2f,0,0,0,0xe0])))])assert.throws(()=>helper.inspect(malformed));
const truncated=Buffer.from(valid);truncated.writeUInt32LE(0xffffffff,16);assert.throws(()=>helper.inspect(truncated),/区块/);
assert.throws(()=>helper.inspect(Buffer.alloc(1_000_001)),/1 MB/);
for(const invalid of ['data:image/png;base64,AAAA','data:image/webp;base64,AB==','data:image/webp;base64,AAAA=','data:image/webp;base64,'+'A'.repeat(1_333_336)])assert.throws(()=>helper.inspect(invalid));
const max=Buffer.alloc(1_000_000);assert.equal(helper.dataBytes('data:image/png;base64,'+max.toString('base64'),'image/png').length,max.length);
const source=fs.readFileSync(path.join(__dirname,'features/assets/canvas-assets.js'),'utf8');
function harness(normalize,dimensions={width:2,height:3}){
  const context={model:{assets:[],canvas:{boards:[]}},snapshots:0,saves:0,TextEncoder,
    document:{addEventListener(){}},window:{addEventListener(){}},root:{addEventListener(){}},MutationObserver:class{observe(){}},IntersectionObserver:class{observe(){} unobserve(){} disconnect(){}},$:()=>null,
    snapshot(){context.snapshots++;},persist(){context.saves++;},uid:()=>Math.random().toString(),
    RFTextureImport:{...helper,inspect:()=>dimensions,normalize}};
  vm.createContext(context);vm.runInContext(source,context);context.run=s=>vm.runInContext(s,context);return context;
}
const file={name:'transparent.webp',size:30,arrayBuffer:async()=>valid};
const png={data:'data:image/png;base64,AAAA',width:2,height:3};
(async()=>{
  let calls=0;const many=harness(async()=>{calls++;return png;},{width:4096,height:4096});many.files=Array(5).fill(file);
  await many.run('cImportAssetFiles(files)');assert.equal(calls,4,'total pixel cap checked before decoding the fifth texture');assert.equal(many.model.assets.length,0);assert.equal(many.snapshots,0);
  const secondFails=harness(async()=>{if(++calls===2)throw Error('broken second image');return png;});calls=0;secondFails.files=[file,file];
  await secondFails.run('cImportAssetFiles(files)');assert.equal(secondFails.model.assets.length,0);assert.equal(secondFails.snapshots,0);
  const old={id:'original',kind:'texture',name:'original.webp',data:asData(valid),width:2,height:3};
  const convert=harness(async()=>png);convert.model.assets=[old];convert.model.canvas.boards=[{nodes:[{type:'object',props:{textureAsset:old.id}},{type:'object',props:{textureAsset:old.id}}]}];
  await convert.run('cConvertWebpAsset("original")');assert.equal(convert.model.assets[0].id,old.id);assert.equal(convert.model.assets[0].name,old.name);assert.equal(convert.model.assets[0].data,png.data);assert.equal(convert.snapshots,1);assert.equal(convert.saves,1);assert.ok(convert.model.canvas.boards[0].nodes.every(n=>n.props.textureAsset==='original'));
  let release;const stale=harness(()=>new Promise(r=>release=r));stale.model.assets=[old];const pending=stale.run('cConvertWebpAsset("original")');stale.model.assets=[{...old,data:'data:image/webp;base64,CHANGED='}];release(png);await pending;assert.equal(stale.snapshots,0);assert.match(stale.run('cAssetMessage'),/未覆盖现有内容/);
  const switched=harness(()=>new Promise(r=>release=r));switched.model.assets=[old];const before=switched.run('cConvertWebpAsset("original")');switched.model={assets:[old]};release(png);await before;assert.equal(switched.snapshots,0);
  const capacity=harness(async()=>png);capacity.model.assets=[old];capacity.model.padding='X'.repeat(1_850_000);await capacity.run('cConvertWebpAsset("original")');assert.equal(capacity.snapshots,0);assert.equal(capacity.model.assets[0].data,old.data);
  console.log('PASS WebP preflight, animation/malformed/byte/dimension rejection, cumulative pixel budget, batch atomicity, draft race checks, ID/reference retention and capacity rollback');
})().catch(error=>{console.error(error);process.exitCode=1;});
