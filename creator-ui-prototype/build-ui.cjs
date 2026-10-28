const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');

const directory=__dirname;
const fragment=path.join(directory,'studio-generated.html');
const read=file=>fs.readFileSync(path.join(directory,file),'utf8');
const join=files=>files.map(read).join('\n');
// Explicit dependency order; missing/duplicated insertion points fail the build.
const manifest=require('./ui-modules.json');
const {engines,authoring}=manifest;
const sources=[manifest.entry,...engines,...authoring,...Object.values(manifest.sections),...manifest.styles,...manifest.support];
if(new Set(sources).size!==sources.length)throw Error('Duplicate source in UI module manifest');
for(const file of sources)if(path.isAbsolute(file)||file.includes('..')||!fs.existsSync(path.join(directory,file)))throw Error('Invalid UI source: '+file);
const sections={
  ...Object.fromEntries(Object.entries(manifest.sections).map(([key,file])=>[key,read(file)])),
  CANVAS_ENGINE:'const RFVanillaData='+read('vanilla-resources.json')+';RFVanillaData.entityResources='+read('entity-resources.json')+';\n'+join(engines),
  CANVAS_APP:join(authoring)
};
let code=read(manifest.entry);
for(const [name,source] of Object.entries(sections)){
  const marker='  // '+name;if(code.split(marker).length!==2)throw Error('Missing or duplicate module slot: '+name);
  code=code.replace(marker,()=>source);
}
const fullCode=read('features/workspace/project-model.cjs')+'\nconst RFStudioSeed='+read('studio-seed.json')+';\n'+read('features/assets/asset-texture-import.cjs')+'\n'+code;
new vm.Script(fullCode);
const css=join(manifest.styles);
const html=fs.readFileSync(path.join(directory,'studio-shell.html'),'utf8').replace('<!-- RF_EXTRA_STYLE -->',()=>'<style>\n'+css+'\n</style>').replace('<!-- RF_SCRIPT -->',()=>'<script>\n'+fullCode+'\n</script>');
if(Buffer.byteLength(html)>8000000)throw Error('Fragment exceeds preview limit');
fs.writeFileSync(fragment,html);
const out=path.join(directory,'index.html');
const escape=s=>s.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;').replaceAll("'",'&#x27;');
const template=fs.readFileSync(path.join(directory,'editor-host-template.html'),'utf8');
if(template.split('__RF_EDITOR_FRAGMENT__').length!==2)throw Error('Invalid host template');
fs.writeFileSync(out,template.replace('__RF_EDITOR_FRAGMENT__',()=>escape(html)).replace('</body>',()=>'<script>\n'+read('features/media/media-import.cjs')+'\n'+read('features/media/host-media.js')+'\n</script>\n</body>'));
console.log('Built standalone UI only; no browser opened and no Mod files touched.');
