const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const {spawn}=require('node:child_process');
const {startServer}=require('./server-runtime.cjs');
const args=process.argv.slice(2),noBrowser=args.includes('--no-browser');
const port=Number(args.find(arg=>arg.startsWith('--port='))?.slice(7)||4318);
const directory=path.resolve(__dirname),url=`http://127.0.0.1:${port}/`;
const digest=bytes=>crypto.createHash('sha256').update(bytes).digest('hex');
let service,stopping=false;

async function probe(){
  try{
    const response=await fetch(url+'_reality_ui/health',{signal:AbortSignal.timeout(800)});
    if(response.ok){const h=await response.json();if(h.service==='reality-creator-ui-prototype'&&typeof h.directory==='string'&&h.directory.toLowerCase()===directory.toLowerCase())return {status:'ready',health:h};}
  }catch{}
  try{
    const response=await fetch(url,{signal:AbortSignal.timeout(800)});
    if(!response.ok)return {status:'occupied'};
    const local=digest(fs.readFileSync(path.join(directory,'index.html'))),remote=digest(Buffer.from(await response.arrayBuffer()));
    return {status:local===remote?'ready':'occupied',health:null};
  }catch{return {status:'unavailable'};}
}
async function openBrowser(){
  if(noBrowser)return;
  await new Promise((resolve,reject)=>{
    const child=spawn('explorer.exe',[url],{windowsHide:true,detached:true,stdio:'ignore'});
    child.once('error',reject);child.once('spawn',()=>{child.unref();resolve();});
  });
}
async function stop(code=0){
  if(stopping)return;stopping=true;
  if(service)await service.stop();
  process.exit(code);
}
async function main(){
  if(!Number.isInteger(port)||port<1024||port>65535)throw Error('预览端口无效。');
  const found=await probe();
  if(found.status==='occupied')throw Error(`端口 ${port} 被其他程序占用，未关闭任何其他进程。`);
  if(found.status==='ready'){
    console.log('界面后台已经运行；复用现有服务，不重复开启。');
    if(found.health?.logFile)console.log('日志文件：'+found.health.logFile);
    if(!found.health?.visibleConsole)console.log('检测到旧版无窗口服务。请先关闭旧服务，再重新双击启动，即可使用新版日志窗口。');
    await openBrowser();console.log(`READY ${url}`);return;
  }
  try{service=await startServer({port,visibleConsole:true});}
  catch(error){if(error.code==='EADDRINUSE'&&(await probe()).status==='ready'){console.log('另一个启动窗口已先启动服务，已复用。');await openBrowser();return;}throw error;}
  process.title='Reality UI - 后台日志';
  console.log('\n========================================');
  console.log('Reality UI 后台日志窗口（只运行界面，不启动游戏）');
  console.log('保留此窗口：服务保持运行；关闭此窗口：结束服务。');
  console.log('Q + 回车：关闭服务    O + 回车：打开界面');
  console.log('出错时可复制窗口文字，或把下面的日志文件发给我：');
  console.log(service.logFile);
  console.log('页面脚本报错在 UI 最下方的“诊断 / 报错”中查看。');
  console.log('========================================\n');
  process.on('SIGINT',()=>stop());process.on('SIGTERM',()=>stop());
  process.on('uncaughtException',error=>{service.log('ERROR',error.stack||String(error));stop(1);});
  process.on('unhandledRejection',error=>{service.log('ERROR',error?.stack||String(error));stop(1);});
  process.stdin.setEncoding('utf8');let pending='';
  process.stdin.on('data',data=>{pending+=data;let at;while((at=pending.indexOf('\n'))>=0){const command=pending.slice(0,at).trim().toLowerCase();pending=pending.slice(at+1);if(command==='q')stop();else if(command==='o')openBrowser().catch(error=>service.log('ERROR',error.message));}});
  await openBrowser();console.log(`READY ${url}`);
}
main().catch(error=>{console.error('Reality UI: '+(error.stack||error.message));if(service)stop(1);else process.exitCode=1;});
