const {startServer}=require('./server-runtime.cjs');
startServer({port:Number(process.env.REALITY_UI_PORT||4318),visibleConsole:!!process.stdout.isTTY}).catch(()=>{process.exitCode=1;});
