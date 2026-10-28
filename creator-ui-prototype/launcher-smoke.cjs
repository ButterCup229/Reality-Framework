const assert=require('node:assert/strict');
const fs=require('node:fs');
const http=require('node:http');
const path=require('node:path');
const {spawn}=require('node:child_process');
const port=14318,url=`http://127.0.0.1:${port}/`;
function launch(port){
  const child=spawn(process.execPath,[path.join(__dirname,'start-ui.cjs'),'--no-browser',`--port=${port}`],{cwd:__dirname,windowsHide:true,stdio:['pipe','pipe','pipe']});
  let output='';child.stdout.on('data',d=>output+=d.toString());child.stderr.on('data',d=>output+=d.toString());
  const exit=new Promise((resolve,reject)=>{child.once('error',reject);child.once('close',code=>resolve(code));});
  return {child,exit,output:()=>output};
}
async function ready(){
  for(let n=0;n<40;n++){try{const r=await fetch(url+'_reality_ui/health',{signal:AbortSignal.timeout(150)});if(r.ok)return await r.json();}catch{}await new Promise(r=>setTimeout(r,100));}
  throw Error('Launcher did not become ready');
}
(async()=>{
  try{const r=await fetch(url,{signal:AbortSignal.timeout(200)});throw Error(`Test port already occupied: ${r.status}`);}catch(e){if(e.message.startsWith('Test port'))throw e;}
  const primary=launch(port);
  try{
    const health=await ready();assert.equal(health.pid,primary.child.pid,'Service must run inside the foreground launcher, not an orphan helper');assert.equal(health.visibleConsole,true);
    const second=launch(port);assert.equal(await second.exit,0);assert.match(second.output(),/复用现有服务/);assert.equal((await ready()).pid,health.pid);
    await (await fetch(url)).text();assert.match(fs.readFileSync(health.logFile,'utf8'),/已加载独立 UI 页面/);
    primary.child.stdin.write('q\n');assert.equal(await primary.exit,0);
    assert.match(fs.readFileSync(health.logFile,'utf8'),/服务已关闭/);
    let reachable=false;try{await fetch(url,{signal:AbortSignal.timeout(300)});reachable=true;}catch{}assert.equal(reachable,false);
    console.log('PASS foreground service ownership, duplicate reuse, durable logs, Q shutdown, no remaining listener');
  }finally{if(primary.child.exitCode===null)primary.child.kill();}
  const fixture=http.createServer((req,res)=>res.end('unrelated fixture'));
  await new Promise(resolve=>fixture.listen(port,'127.0.0.1',resolve));
  try{const other=launch(port);assert.equal(await other.exit,1);assert.match(other.output(),/未关闭任何其他进程/);assert.equal(await (await fetch(url)).text(),'unrelated fixture');console.log('PASS unrelated port occupant preserved');}finally{await new Promise(resolve=>fixture.close(resolve));}
})().catch(error=>{console.error(error);process.exitCode=1;});
