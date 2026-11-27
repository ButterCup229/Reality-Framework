#!/usr/bin/env node
// Offline CLI using exactly the browser converter. Does not publish or access MC.
const fs=require('node:fs'),path=require('node:path');
const importer=require('../../creator-ui-prototype/features/media/prfpset-import.cjs');
const args=process.argv.slice(2),file=args[0];
function option(name){const at=args.indexOf(name);if(at<0)return null;if(!args[at+1]||args[at+1].startsWith('--'))throw Error(name+' 缺少参数');return args[at+1];}
function write(file,value){fs.writeFileSync(path.resolve(file),JSON.stringify(value,null,2)+'\n',{encoding:'utf8',flag:'wx'});}
try{
 if(!file||file.startsWith('--'))throw Error('用法：node tools/convert-prfpset.cjs 输入.prfpset --report 报告.json [--preset ID --resolutions 手动设置.json --output 音效.json]');
 if(fs.statSync(file).size>importer.maxBytes)throw Error('输入不能超过 2 MiB');
 const report=importer.inspect(fs.readFileSync(file,'utf8')),reportFile=option('--report'),output=option('--output');
 const id=option('--preset'),preset=id?report.presets.find(p=>p.id===id):report.presets.length===1?report.presets[0]:null;
 const resolutionsFile=option('--resolutions');let resolutions={};
 if(resolutionsFile){if(fs.statSync(resolutionsFile).size>16384)throw Error('手动设置不能超过 16 KiB');resolutions=JSON.parse(fs.readFileSync(resolutionsFile,'utf8'));if(!resolutions||Array.isArray(resolutions)||typeof resolutions!=='object')throw Error('手动设置须为对象');}
 const result=preset?importer.convert(preset,resolutions):null;
 if(reportFile)write(reportFile,{...report,selection:id,conversion:result});
 console.log(JSON.stringify({presets:report.presets.map(p=>({id:p.id,name:p.name,channel:p.channel})),conversion:result},null,2));
 if(output){if(!result?.preset)throw Error(preset?'仍有未解决的效果，请查看报告':'请用 --preset 选择预设／声道版本');write(output,result.preset);}
}catch(error){console.error(error.message);process.exitCode=2;}
