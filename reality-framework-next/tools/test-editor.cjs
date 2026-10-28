// One bounded pass over current source-level tests; browser and legacy migrations are separate.
const fs=require('node:fs'),path=require('node:path'),{spawnSync}=require('node:child_process');
const ui=path.resolve(__dirname,'../../creator-ui-prototype');
const files=fs.readdirSync(ui).filter(f=>f.endsWith('-test.cjs')&&!/playwright|puppeteer|chromium/.test(fs.readFileSync(path.join(ui,f),'utf8'))).sort();
const failed=[];
for(const file of files){const result=spawnSync(process.execPath,[file],{cwd:ui,env:{...process.env,REALITY_PROJECT_ROOT:path.resolve(__dirname,'..')},encoding:'utf8',timeout:120_000});
  console.log(`\n[${result.status===0?'PASS':'FAIL'}] ${file}`);
  if(result.status!==0){failed.push(file);console.log(result.stdout,result.stderr,result.error?.message||'');}
}
const report={scripts:files.length,failed};console.log(JSON.stringify(report,null,2));
const reportAt=process.argv.indexOf('--report');if(reportAt>=0){const file=path.resolve(process.argv[reportAt+1]);fs.mkdirSync(path.dirname(file),{recursive:true});fs.writeFileSync(file,JSON.stringify(report,null,2)+'\n');}
process.exitCode=failed.length?1:0;
