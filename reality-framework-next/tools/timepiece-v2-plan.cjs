// Blockbench MCP construction plan. All geometry is native editable cubes/bones.
const fs=require('node:fs'),path=require('node:path');
const out=path.resolve(__dirname,'../art/timepiece-v2');fs.mkdirSync(out,{recursive:true});
const groups=[
 ['root',[0,-1,0]],['chassis',[0,-1,0],'root'],['cage',[0,-1,0],'chassis'],
 ['clock',[0,.1,0],'root'],['pulse',[0,1.35,-.69],'clock'],['minute_hand',[0,1.35,-.76],'clock'],
 ['optics',[0,.15,.45],'root'],['lens_left',[-2.65,.15,.45],'optics'],['lens_right',[2.65,.15,.65],'optics'],
 ['lens_front',[0,-.8,-3.7],'root'],['winder',[4.4,-.75,0],'root'],['escapement',[-1,-1.75,0],'chassis']
].map(([name,origin,parent])=>({name,origin,...parent?{parent}:{}}));
const batches=new Map();let count=0;
function cube(group,mat,name,from,to,origin=[0,0,0],rotation=[0,0,0]){
 const key=group+'|'+mat;if(!batches.has(key))batches.set(key,{group,mat,elements:[]});
 const round=v=>v.map(n=>Math.round(n*10000)/10000);
 batches.get(key).elements.push({name,from:round(from),to:round(to),origin:round(origin),rotation});count++;
}
function box(g,m,n,c,s,rot=[0,0,0]){cube(g,m,n,c.map((v,i)=>v-s[i]/2),c.map((v,i)=>v+s[i]/2),c,rot);}
function ring(g,m,n,c,r,t,depth,plane='z',segments=32){
 const w=2*(r+t/2)*Math.tan(Math.PI/segments)*1.025;
 for(let i=0;i<segments;i++){
  const rot=plane==='z'?[0,0,i*360/segments]:[0,i*360/segments,0];
  const from=plane==='z'?[c[0]-w/2,c[1]+r-t/2,c[2]-depth/2]:[c[0]-w/2,c[1]-depth/2,c[2]+r-t/2];
  const to=plane==='z'?[c[0]+w/2,c[1]+r+t/2,c[2]+depth/2]:[c[0]+w/2,c[1]+depth/2,c[2]+r+t/2];
  cube(g,m,n+'_'+i,from,to,c,rot);
 }
}
function strut(g,m,n,a,b,width=.13,depth=.2){
 const mid=a.map((v,i)=>(v+b[i])/2),dx=b[0]-a[0],dy=b[1]-a[1];
 box(g,m,n,mid,[width,Math.hypot(dx,dy),depth],[0,0,-Math.atan2(dx,dy)*180/Math.PI]);
}
// Horizontal dark steel annulus with machined lips, gold seam and exposed lower cage.
ring('chassis',2,'blackened_steel_drum',[0,-.85,0],4.15,.4,1.15,'y');
ring('chassis',3,'upper_silver_lip',[0,-.22,0],4.18,.19,.18,'y');
ring('chassis',3,'lower_silver_lip',[0,-1.5,0],4.22,.22,.16,'y');
ring('chassis',0,'brass_midline',[0,-.94,0],4.38,.055,.07,'y');
ring('cage',0,'lower_brass_ring',[0,-2.8,0],3.38,.17,.18,'y');
ring('cage',3,'bottom_steel_ring',[0,-3.5,0],2.25,.16,.17,'y');
for(let i=0;i<8;i++){
 let a=i*Math.PI/4;box('cage',0,'cage_rib_'+i,[3.25*Math.sin(a),-2.6,3.25*Math.cos(a)],[.17,2.4,.25],[16*Math.cos(a),i*45,-16*Math.sin(a)]);
 box('chassis',1,'upper_fastener_'+i,[4.19*Math.sin(a),-.05,4.19*Math.cos(a)],[.16,.11,.16]);
}
box('chassis',2,'rear_grip',[0,-2.3,2.5],[4.4,.65,.75]);
for(let i=0;i<8;i++)box('chassis',5,'leather_wrap_'+i,[-1.8+i*.5,-2.28,2.5],[.07,.72,.8]);
box('chassis',0,'inner_crossbeam',[0,-1.75,0],[6.4,.19,.24]);
box('chassis',3,'inner_crossbeam_2',[0,-2.05,0],[.24,.2,6.2]);
ring('escapement',0,'visible_gear',[-1,-1.75,0],.8,.16,.16,'y',16);
for(let i=0;i<12;i++)box('escapement',1,'gear_tooth_'+i,[-1+Math.sin(i*Math.PI/6)*.95,-1.75,Math.cos(i*Math.PI/6)*.95],[.17,.2,.2],[0,i*30,0]);
// Bronze clock, raised bezel and enamel face.
ring('clock',2,'clock_case',[0,1.35,-.05],1.7,.32,.95,'z');
ring('clock',0,'bronze_bezel',[0,1.35,-.57],1.64,.17,.16,'z');
ring('clock',1,'bezel_highlight',[0,1.35,-.68],1.51,.06,.055,'z');
box('clock',8,'engraved_clock_face',[0,1.35,-.64],[3.02,3.02,.025]);
strut('clock',0,'clock_mount_left',[-1.25,-.3,.08],[-1.25,.65,.08],.23,.3);
strut('clock',0,'clock_mount_right',[1.25,-.3,.08],[1.25,.65,.08],.23,.3);
box('pulse',2,'hour_hand',[0,1.78,-.73],[.10,1.12,.06],[0,0,-42]);
box('minute_hand',1,'minute_hand',[0,1.93,-.80],[.065,1.36,.05],[0,0,30]);
box('clock',1,'central_pin',[0,1.35,-.86],[.17,.17,.12],[0,0,45]);
ring('clock',0,'clock_top_crown',[0,3.17,.02],.28,.12,.22,'z',12);
// Staggered lenses: deliberately different radii and heights, on jointed brass stems.
for(const [g,c,r,foot] of [
 ['lens_left',[-2.65,5.2,.42],2.48,[-2.65,.15,.45]],
 ['lens_right',[2.7,6.27,.65],3.16,[2.65,.15,.65]],
 ['lens_front',[0,-1.8,-4.48],2.03,[0,-.8,-3.7]]]){
 ring(g,0,g+'_outer_brass',c,r,.105,.16);
 ring(g,3,g+'_silver_inner',[c[0],c[1],c[2]-.05],r-.095,.05,.075);
 box(g,9,g+'_glass',[c[0],c[1],c[2]-.015],[2*(r-.135),2*(r-.135),.008]);
 if(g!=='lens_front'){
   strut(g,0,g+'_support',[foot[0],foot[1],foot[2]],[c[0]-.38,c[1]-r+.1,c[2]],.22,.26);
   strut(g,1,g+'_support_edge',[foot[0]-.075,foot[1],foot[2]-.14],[c[0]-.455,c[1]-r+.1,c[2]-.14],.035,.035);
   ring(g,3,g+'_hinge',[foot[0],foot[1]+.25,foot[2]-.15],.24,.12,.36,'z',12);
   box(g,2,g+'_hinge_slot',[foot[0],foot[1]+.25,foot[2]-.35],[.19,.035,.03],[0,0,25]);
 }else{
   box(g,0,'front_lens_hinge',[0,-.4,-3.82],[.62,.22,.85],[40,0,0]);
 }
}
for(const side of [-1,1]){
 strut('chassis',0,'side_prong_'+side,[side*4.2,-.35,0],[side*4.65,1.65,0],.19,.34);
 box('chassis',1,'side_prong_tip_'+side,[side*4.65,1.65,-.05],[.24,.35,.34],[0,0,side*-12]);
 box('chassis',2,'prong_slot_'+side,[side*4.65,1.65,-.24],[.10,.15,.04]);
 box('chassis',0,'side_foot_'+side,[side*4.45,-1.25,0],[1.1,.18,.8]);
}
box('winder',0,'winding_axle',[4.65,-.75,0],[1,.26,.26]);
box('winder',3,'winding_key',[5.16,-.75,0],[.17,.7,.75]);
for(let i=0;i<4;i++)box('winder',2,'key_ridge_'+i,[5.26,-1.05+i*.2,0],[.045,.05,.8]);
// Keyframes use mechanical settle, staggered unfolding, and conservative root recoil.
const k=(time,rotation,position)=>({time,...rotation?{rotation}:{},...position?{position}:{}});
const restClosed={optics:[k(0,[-76,0,0])],lens_left:[k(0,[0,0,18])],lens_right:[k(0,[0,0,-16])],lens_front:[k(0,[76,0,0])]};
const restOpen={optics:[k(0,[0,0,0])],lens_left:[k(0,[0,0,0])],lens_right:[k(0,[0,0,0])],lens_front:[k(0,[0,0,0])]};
const anims=[
 {name:'animation.timepiece.idle_closed',loop:true,animation_length:4,bones:{...restClosed}},
 {name:'animation.timepiece.idle_open',loop:true,animation_length:4,bones:{...restOpen}},
 {name:'animation.timepiece.open',animation_length:.9,bones:{
 optics:[k(0,[-76,0,0]),k(.08,[-76,0,0]),k(.52,[3,0,0]),k(.68,[-1.5,0,0]),k(.9,[0,0,0])],
 lens_left:[k(0,[0,0,18]),k(.14,[0,0,18]),k(.5,[0,0,-3]),k(.72,[0,0,0])],
 lens_right:[k(0,[0,0,-16]),k(.25,[0,0,-16]),k(.68,[0,0,2]),k(.9,[0,0,0])],
 lens_front:[k(0,[76,0,0]),k(.1,[76,0,0]),k(.45,[-4,0,0]),k(.7,[0,0,0])],
 root:[k(0,null,[0,0,0]),k(.18,null,[0,-.12,.18]),k(.55,null,[0,.06,-.08]),k(.9,null,[0,0,0])]}},
 {name:'animation.timepiece.close',animation_length:.75,bones:{
 optics:[k(0,[0,0,0]),k(.12,[2,0,0]),k(.6,[-77,0,0]),k(.75,[-76,0,0])],
 lens_left:[k(0,[0,0,0]),k(.52,[0,0,18]),k(.75,[0,0,18])],
 lens_right:[k(0,[0,0,0]),k(.42,[0,0,-16]),k(.75,[0,0,-16])],
 lens_front:[k(0,[0,0,0]),k(.18,[0,0,0]),k(.65,[78,0,0]),k(.75,[76,0,0])]}},
 {name:'animation.timepiece.activate',animation_length:.8,bones:{
 pulse:[k(0,[0,0,0]),k(.08,[0,0,-12]),k(.38,[0,0,230]),k(.62,[0,0,365]),k(.8,[0,0,360])],
 minute_hand:[k(0,[0,0,0]),k(.4,[0,0,-180]),k(.8,[0,0,-360])],
 escapement:[k(0,[0,0,0]),k(.4,[0,180,0]),k(.8,[0,360,0])],
 winder:[k(0,[0,0,0]),k(.16,[30,0,0]),k(.6,[0,0,0])],
 root:[k(0,[0,0,0],[0,0,0]),k(.12,[-3,0,1],[0,-.08,.3]),k(.3,[2,0,-.5],[0,.05,-.12]),k(.65,[0,0,0],[0,0,0]),k(.8,[0,0,0],[0,0,0])]}}
];
const uv={0:[1,1,31,31],1:[33,1,63,31],2:[65,1,95,31],3:[97,1,127,31],4:[129,1,159,31],5:[161,1,191,31],8:[0,64,64,128],9:[64,64,128,128]};
for(const a of anims)for(const name of ['lens_left','lens_right'])
 for(const frame of a.bones[name]||[])if(frame.rotation)frame.rotation[2]*=-1;
fs.writeFileSync(path.join(out,'mcp-construction-plan.json'),JSON.stringify({groups,batches:[...batches.values()],uv,animations:anims,cubeCount:count},null,2));
console.log(`Plan: ${count} cubes, ${groups.length} bones, ${anims.length} animations.`);
