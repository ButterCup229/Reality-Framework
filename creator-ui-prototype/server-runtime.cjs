const http=require('node:http');
const fs=require('node:fs');
const path=require('node:path');

function startServer({port=4318,visibleConsole=false}={}){
  const directory=path.resolve(__dirname);
  const logDirectory=path.join(directory,'logs');
  fs.mkdirSync(logDirectory,{recursive:true});
  const stamp=new Date().toISOString().replace(/[:.]/g,'-');
  const logFile=path.join(logDirectory,`ui-server-${stamp}-${process.pid}.log`);
  function log(level,message){
    const line=`[${new Date().toLocaleString('zh-CN',{hour12:false})}] [${level}] ${message}`;
    (level==='ERROR'?console.error:console.log)(line);
    try{fs.appendFileSync(logFile,line+'\n');}catch(error){console.error('无法写入日志文件：'+error.message);}
  }
  const server=http.createServer((req,res)=>{
    if(req.method==='GET'&&req.url==='/_reality_ui/health'){
      res.writeHead(200,{'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store'});
      res.end(JSON.stringify({service:'reality-creator-ui-prototype',version:2,directory,pid:process.pid,visibleConsole,logFile}));return;
    }
    if(!['GET','HEAD'].includes(req.method)||!['/','/index.html'].includes(req.url)){
      res.writeHead(404);res.end('Not found');return;
    }
    fs.readFile(path.join(directory,'index.html'),(error,data)=>{
      if(error){log('ERROR',`读取界面失败：${error.stack||error}`);res.writeHead(500,{'Content-Type':'text/plain; charset=utf-8'});res.end('UI load failed. Please send the server log.');return;}
      res.writeHead(200,{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store'});res.end(req.method==='HEAD'?undefined:data);log('INFO','已加载独立 UI 页面');
    });
  });
  return new Promise((resolve,reject)=>{
    const failed=error=>{log('ERROR',`服务无法启动：${error.message}`);reject(error);};
    server.once('error',failed);
    server.listen(port,'127.0.0.1',()=>{
      server.removeListener('error',failed);server.on('error',error=>log('ERROR',error.stack||String(error)));
      log('INFO',`服务已启动 http://127.0.0.1:${port}/ · PID ${process.pid}`);
      resolve({server,log,logFile,stop:()=>new Promise(done=>{server.close(()=>{log('INFO','服务已关闭');done();});server.closeAllConnections?.();})});
    });
  });
}
module.exports={startServer};
