// Render the shipped cuboids + texture and export the same mesh for the creator asset library.
const fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require(path.join(process.env.USERPROFILE,'.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));
const root=path.resolve(__dirname,'..'),assets=path.join(root,'versions/neoforge-1.21.1/src/main/resources/assets/reality');
const three=path.resolve(root,'../creator-ui-prototype/tools/asset-viewer/node_modules/three');
const out=path.join(root,'evidence/timepiece');fs.mkdirSync(out,{recursive:true});
const html=`<!doctype html><meta charset="utf-8"><style>
*{box-sizing:border-box}body{margin:0;background:#101a21;color:#eee8d9;font-family:'Segoe UI','Microsoft YaHei',sans-serif}header{padding:38px 52px 0}small{color:#b9a16b;letter-spacing:3px}h1{font-size:32px;margin:10px 0}p{color:#9eaeb8;font-size:15px}main{display:flex;padding:0 26px}section{width:50%;text-align:center}canvas{display:block;width:100%;height:530px}.label{letter-spacing:2px;color:#cbb787;font-size:13px}footer{padding:28px 52px;font-size:13px;color:#8b9aa2}</style>
<script type="importmap">{"imports":{"three":"/three/build/three.module.js","three/addons/":"/three/examples/jsm/"}}</script>
<header><small>REALITY / OBJECT 001</small><h1>裂隙怀表 · Rift Timepiece</h1><p>黄铜机械表壳 / 三片展开镜框 / 立体表盘与旋钮</p></header><main><section><canvas id="front"></canvas><span class="label">正面 / FRONT</span></section><section><canvas id="angle"></canvas><span class="label">侧向结构 / THREE-QUARTER</span></section></main><footer>实际 JSON 几何与贴图的离线预览 · 非游戏截图 · 玩法由 Reality 配置</footer>
<script type="module">
import * as T from 'three';import {GLTFExporter} from 'three/addons/exporters/GLTFExporter.js';
const model=await (await fetch('/model')).json(),texture=await new T.TextureLoader().loadAsync('/texture');
texture.magFilter=T.NearestFilter;texture.minFilter=T.NearestFilter;texture.colorSpace=T.SRGBColorSpace;
const material=new T.MeshStandardMaterial({map:texture,roughness:.78,metalness:.12}),group=new T.Group();
for(const e of model.elements){
 const a=e.from,b=e.to,g=new T.BoxGeometry(...b.map((v,i)=>(v-a[i])/16));
 const uv=e.faces.north.uv,attr=g.attributes.uv;
 for(let i=0;i<attr.count;i++){const u=attr.getX(i),v=attr.getY(i);attr.setXY(i,(uv[0]+u*(uv[2]-uv[0]))/16,1-(uv[1]+(1-v)*(uv[3]-uv[1]))/16);}
 const mesh=new T.Mesh(g,material);mesh.name=e.name;
 const center=b.map((v,i)=>(v+a[i])/32-.5);mesh.position.set(...center);
 if(e.rotation){const pivot=new T.Group(),o=e.rotation.origin.map(v=>v/16-.5);pivot.position.set(...o);mesh.position.sub(pivot.position);pivot.rotation[e.rotation.axis]=T.MathUtils.degToRad(e.rotation.angle);pivot.add(mesh);group.add(pivot);}else group.add(mesh);
}
function render(id,pos){const canvas=document.getElementById(id),renderer=new T.WebGLRenderer({canvas,antialias:true,alpha:true,preserveDrawingBuffer:true});renderer.setPixelRatio(2);renderer.setSize(574,530,false);renderer.outputColorSpace=T.SRGBColorSpace;
 const scene=new T.Scene();scene.add(group.clone(true));scene.add(new T.HemisphereLight(0xd8eeff,0x817354,2.5));const key=new T.DirectionalLight(0xffe0ab,3);key.position.set(-2,3,-4);scene.add(key);const fill=new T.DirectionalLight(0x8bcfe7,1.5);fill.position.set(3,1,2);scene.add(fill);
 const camera=new T.OrthographicCamera(-.65,.65,.6,-.6,.01,100);camera.position.set(...pos);camera.lookAt(0,.025,0);renderer.render(scene,camera);}
render('front',[0,.1,-4]);render('angle',[-2,1.2,-3.5]);
const binary=await new GLTFExporter().parseAsync(group,{binary:true});window.glb=Array.from(new Uint8Array(binary));window.ready=true;
</script>`;
(async()=>{const server=http.createServer((req,res)=>{const u=decodeURIComponent(req.url);let f;
if(u==='/'){res.setHeader('Content-Type','text/html; charset=utf-8');res.end(html);return;}
if(u==='/model')f=path.join(assets,'models/item/timepiece.json');else if(u==='/texture')f=path.join(assets,'textures/item/timepiece.png');else if(u.startsWith('/three/')){f=path.resolve(three,u.slice(7));if(!f.startsWith(three+path.sep)){res.writeHead(403).end();return;}}
if(!f||!fs.existsSync(f)){res.writeHead(404).end();return;}res.setHeader('Content-Type',f.endsWith('.js')?'text/javascript':f.endsWith('.png')?'image/png':'application/json');res.end(fs.readFileSync(f));});
await new Promise(r=>server.listen(0,'127.0.0.1',r));let browser;
try{browser=await chromium.launch({headless:true,channel:'msedge'});const page=await browser.newPage({viewport:{width:1200,height:820},deviceScaleFactor:1});const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.goto('http://127.0.0.1:'+server.address().port);await page.waitForFunction(()=>window.ready);if(errors.length)throw Error(errors.join('\n'));await page.screenshot({path:path.join(out,'timepiece-preview.png')});fs.writeFileSync(path.join(out,'timepiece.glb'),Buffer.from(await page.evaluate(()=>window.glb)));console.log('Preview rendered and GLB exported from shipped model.');}
finally{if(browser)await browser.close();await new Promise(r=>server.close(r));}})().catch(e=>{console.error(e);process.exitCode=1;});
