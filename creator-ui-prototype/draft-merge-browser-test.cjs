// Two real pages, the production save bridge, and an isolated revision-checked server.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const seed=structuredClone(require('./studio-seed.json')),id='12345678-1234-4234-8234-123456789abc';
seed.buildingScenes=[{id,name:'共同编辑',dimension:'minecraft:overworld',box:{min:{x:0,y:64,z:0},max:{x:4,y:68,z:4}},priority:0,empty:true,phases:[],flow:{checks:[],links:[]}}];
seed.view='buildings';seed.buildingSceneId=id;seed.buildingPhaseId='root';
let state={privateContent:{studio:seed},modelContent:{}},revision=0,conflicts=0,delay=0;
const errors=[];
(async()=>{
 const server=http.createServer(async(req,res)=>{try{
  if(req.url==='/'){res.setHeader('Content-Type','text/html;charset=utf-8');res.end(fs.readFileSync(path.join(__dirname,'../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));return;}
  assert.equal(req.headers.authorization,'Bearer merge-test');let raw='';for await(const part of req)raw+=part;const body=raw?JSON.parse(raw):null;
  let result;
  if(req.url==='/api/state'){
   if(req.method==='PUT'){if(delay)await new Promise(r=>setTimeout(r,delay));if(body.revision!==revision){conflicts++;res.statusCode=409;res.end('草稿已更新');return;}state=body.state;revision++;}result={state,revision,format:1};
  }else if(req.url==='/api/rules')result={revision:0,rules:[]};
  else if(req.url==='/api/instance'){assert.equal(body.operation,'read');result={entries:[],recording:'',recordingCard:'',message:'只读测试'};}
  else throw Error('Unexpected endpoint '+req.url);
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify(result));
 }catch(error){errors.push(error.message);res.statusCode=500;res.end(error.message);}});
 await new Promise(r=>server.listen(0,'127.0.0.1',r));let browser;
 try{
  browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});const context=await browser.newContext({viewport:{width:1600,height:1080}}),url='http://127.0.0.1:'+server.address().port;
  await context.route(/^https?:\/\//,route=>route.request().url().startsWith(url+'/')?route.continue():route.abort());
  const pages=[await context.newPage(),await context.newPage()];for(const p of pages){p.setDefaultTimeout(8000);p.on('pageerror',e=>errors.push(e.message));await p.goto(url+'/#merge-test');await p.frameLocator('#codex-visualization').locator('[data-b-field="name"]').waitFor();}
  const ui=pages.map(p=>p.frameLocator('#codex-visualization'));
  const field=(page,key)=>ui[page].locator('[data-b-field="'+key+'"]');
  const set=async(page,key,value)=>{await field(page,key).fill(String(value));await field(page,key).press('Tab');};
  const settled=async test=>{const end=Date.now()+8000;while(!await test()){if(Date.now()>=end){console.error('state',JSON.stringify(scene()),'errors',errors);for(const page of pages)console.error((await page.locator('body').innerText()).slice(0,600),await page.frameLocator('#codex-visualization').locator('#rf-inspector').count());}assert.ok(Date.now()<end,'save did not settle');await new Promise(r=>setTimeout(r,20));}};
  const scene=()=>state.privateContent.studio.buildingScenes[0];
  await set(0,'name','A-1');await settled(()=>scene().name==='A-1');
  await set(1,'priority',2);await settled(()=>scene().priority===2&&scene().name==='A-1');await settled(async()=>await field(1,'name').inputValue()==='A-1');
  // A and B keep editing after receiving remote changes: no false conflict from an old base.
  await set(0,'name','A-2');await settled(()=>scene().name==='A-2');
  await set(1,'priority',3);await settled(()=>scene().priority===3&&scene().name==='A-2');
  // In-flight local snapshots must not erase a remote merge received between them.
  delay=180;await set(1,'priority',4);await set(1,'priority',5);await settled(()=>scene().priority===5);delay=0;
  assert.equal(scene().name,'A-2');assert.ok(conflicts>=2,'both pages exercised compare-and-swap retry');
  // Genuine conflict is explicit, and the last accepted server edit is untouched.
  await set(0,'name','A-wins');await settled(()=>scene().name==='A-wins');await set(1,'name','B-local');
  await pages[1].getByRole('alert').filter({hasText:'共同编辑冲突'}).waitFor();assert.equal(scene().name,'A-wins');assert.equal(await field(1,'name').inputValue(),'B-local');
  // Resolve by accepting that field, then unrelated edits can save again.
  await set(1,'name','A-wins');await set(1,'priority',6);await settled(()=>scene().priority===6);assert.equal(scene().name,'A-wins');
  assert.deepEqual(errors,[]);console.log('DRAFT_MERGE_BROWSER_PASS two pages, CAS retry, repeated remote edits, queued local saves, explicit same-field conflict, recovery without overwrite');
 }finally{await browser?.close();await new Promise(r=>server.close(r));}
})().catch(error=>{console.error(error);process.exitCode=1;});
