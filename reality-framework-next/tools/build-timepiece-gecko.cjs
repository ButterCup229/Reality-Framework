// Integration fixture only: converts the retained draft to Geo bones, NOT final Dishonored artwork.
const fs=require('node:fs'),path=require('node:path');
if(fs.existsSync(path.resolve(__dirname,'../art/timepiece-v2/rift-timepiece.bbmodel')))
 throw Error('Blockbench V2 artwork exists. Refusing to replace it with the old integration fixture.');
const root=path.resolve(__dirname,'../versions/neoforge-1.21.1/src/main/resources/assets/reality');
const archive=path.resolve(__dirname,'../evidence/timepiece/static-draft.model.json');
const modelPath=path.join(root,'models/item/timepiece.json');
if(!fs.existsSync(archive)){
 const source=JSON.parse(fs.readFileSync(modelPath,'utf8'));
 if(!source.elements)throw Error('Static draft missing; refusing to archive custom-renderer entry');
 fs.mkdirSync(path.dirname(archive),{recursive:true});fs.writeFileSync(archive,JSON.stringify(source,null,2));
}
const source=JSON.parse(fs.readFileSync(archive,'utf8'));
const xyz=v=>[v[0]-8,v[1]-8,v[2]-8];
const bones=[{name:'root',pivot:[0,0,0]},{name:'optics',parent:'root',pivot:[0,.6,-1]},{name:'pulse',parent:'root',pivot:[0,-2.9,-2]}];
for(const [i,e] of source.elements.entries()){
 const optics=/lens|optical|upper|folded/.test(e.name),pulse=/hand|pivot jewel/.test(e.name);
 const uv=Object.fromEntries(Object.entries(e.faces).map(([face,f])=>[face,{uv:[f.uv[0]*4,f.uv[1]*4],uv_size:[(f.uv[2]-f.uv[0])*4,(f.uv[3]-f.uv[1])*4]}]));
 const bone={name:'part_'+i,parent:optics?'optics':pulse?'pulse':'root',pivot:e.rotation?xyz(e.rotation.origin):[0,0,0],cubes:[{origin:xyz(e.from),size:e.to.map((v,j)=>v-e.from[j]),uv}]};
 if(e.rotation){bone.rotation=[0,0,0];bone.rotation['xyz'.indexOf(e.rotation.axis)]=e.rotation.angle;}
 bones.push(bone);
}
const geo={format_version:'1.12.0','minecraft:geometry':[{description:{identifier:'geometry.reality.timepiece',texture_width:64,texture_height:64,visible_bounds_width:3,visible_bounds_height:3,visible_bounds_offset:[0,0,0]},bones}]};
const animations={format_version:'1.8.0',animations:{
 'animation.timepiece.idle_closed':{loop:true,animation_length:1,bones:{optics:{rotation:[-80,0,0]}}},
 'animation.timepiece.idle_open':{loop:true,animation_length:1,bones:{optics:{rotation:[0,0,0]}}},
 'animation.timepiece.open':{animation_length:.65,bones:{optics:{rotation:{'0':[-80,0,0],'.5':[4,0,0],'.65':[0,0,0]}}}},
 'animation.timepiece.close':{animation_length:.5,bones:{optics:{rotation:{'0':[0,0,0],'.5':[-80,0,0]}}}},
 'animation.timepiece.activate':{animation_length:.55,bones:{pulse:{rotation:{'0':[0,0,0],'.28':[0,0,180],'.55':[0,0,360]}},root:{position:{'0':[0,0,0],'.12':[0,0,-.6],'.55':[0,0,0]}}}}
}};
for(const [file,data] of [['geo/item/timepiece.geo.json',geo],['animations/item/timepiece.animation.json',animations]]){
 const dest=path.join(root,file);fs.mkdirSync(path.dirname(dest),{recursive:true});fs.writeFileSync(dest,JSON.stringify(data,null,2)+'\n');
}
fs.writeFileSync(modelPath,JSON.stringify({parent:'builtin/entity',textures:{particle:'reality:item/timepiece'},display:source.display},null,2)+'\n');
console.log('Generated GeckoLib integration fixture: '+bones.length+' bones, 5 animation clips. Static draft archived.');
