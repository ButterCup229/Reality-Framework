// Accurate-shape revision based on the user's two gameplay screenshots.
const fs=require('node:fs'),path=require('node:path');
const dir=path.resolve(__dirname,'../art/timepiece-v3');fs.mkdirSync(dir,{recursive:true});
const groups=[
 ['root',[0,0,0]],['body',[0,-1,0],'root',[0,0,0]],
 ['housing',[0,0,0],'body',[-42,0,0]],['cage',[0,-1,0],'housing'],
 ['core_outer',[0,0,0],'housing'],['core_inner',[0,0,0],'core_outer',[0,0,62]],
 ['pulse',[0,0,0],'core_inner'],['rotor',[0,0,0],'pulse'],
 ['clock',[-3.5,.2,-1.6],'root',[4,-24,14]],['clock_hand',[-3.5,.2,-2.28],'clock'],
 ['optics',[0,1.5,1.1],'root'],['mirror_left',[-2.25,1.5,1.1],'optics'],
 ['mirror_center',[.1,1.5,1.4],'optics'],['mirror_right',[2.2,1.5,1.7],'optics'],
 ['latch',[3.85,-.9,0],'body']
].map(([name,origin,parent,rotation])=>({name,origin,...parent?{parent}:{},...rotation?{rotation}:{}}));
const batches=new Map();let count=0;
function cube(g,m,name,from,to,origin=[0,0,0],rotation=[0,0,0]){
 let key=g+'|'+m;if(!batches.has(key))batches.set(key,{group:g,mat:m,elements:[]});const round=v=>v.map(n=>+n.toFixed(5));
 batches.get(key).elements.push({name,from:round(from),to:round(to),origin:round(origin),rotation:round(rotation)});count++;
}
function box(g,m,n,c,s,rotation=[0,0,0]){cube(g,m,n,c.map((v,i)=>v-s[i]/2),c.map((v,i)=>v+s[i]/2),c,rotation);}
function ring(g,m,n,c,r,t,depth,plane='y',segments=36,skip=()=>false){
 const w=2*(r+t/2)*Math.tan(Math.PI/segments)*1.01;
 for(let i=0;i<segments;i++){if(skip(i))continue;
 const rot=plane==='z'?[0,0,i*360/segments]:plane==='x'?[i*360/segments,0,0]:[0,i*360/segments,0];
 const s=plane==='z'?[w,t,depth]:plane==='x'?[depth,w,t]:[w,depth,t];
 const p=plane==='z'?[c[0],c[1]+r,c[2]]:[c[0],c[1],c[2]+r];
 cube(g,m,n+'_'+i,p.map((v,j)=>v-s[j]/2),p.map((v,j)=>v+s[j]/2),c,rot);
 }}
function beam(g,m,n,a,b,w=.12,depth=.16){let d=b.map((v,i)=>v-a[i]),len=Math.hypot(...d),yaw=Math.atan2(d[0],d[2])*180/Math.PI,pitch=Math.acos(d[1]/len)*180/Math.PI;
 // All ornamental frame beams used below lie in XY; separate XZ members use boxes.
 box(g,m,n,a.map((v,i)=>(v+b[i])/2),[w,len,depth],[0,0,-Math.atan2(d[0],d[1])*180/Math.PI]);
}
// The wide tilted rim of the spherical mechanism, rather than a horizontal wrist basket.
ring('housing',0,'broad_pale_brass_bezel',[0,.45,0],3.23,.45,.15);
ring('housing',3,'polished_inner_rim',[0,.5,0],2.97,.12,.10);
ring('housing',2,'dark_bezel_recess',[0,.27,0],3.23,.5,.19);
ring('housing',4,'bezel_outer_edge',[0,.39,0],3.5,.065,.19);
ring('housing',2,'black_outer_collar',[0,-.27,0],3.35,.23,.74);
ring('housing',0,'collar_gold_line',[0,-.68,0],3.38,.07,.055);
ring('housing',0,'lower_support_band',[0,-1.82,0],2.7,.17,.18);
// Three beveled square mounting plates, projecting outside the round collar.
for(let level=0;level<3;level++){
 const y=-.6-level*.67,r=3.32-level*.15;
 for(let side=0;side<4;side++){
  cube('housing',level===1?2:3,'square_mount_'+level+'_'+side,[-r,y-.075,-r-.08],[r,y+.075,-r+.08],[0,y,0],[0,45+side*90,0]);
 }
}
for(let i=0;i<8;i++){
 const a=i*Math.PI/4;box('housing',0,'rim_screw_'+i,[3.4*Math.sin(a),.55,3.4*Math.cos(a)],[.21,.08,.21],[0,i*45,0]);
 box('housing',2,'screw_slot_'+i,[3.4*Math.sin(a),.598,3.4*Math.cos(a)],[.15,.015,.035],[0,i*45+25,0]);
}
// Open cage, visible shafts and concentric moving rings form the spherical core.
ring('core_outer',2,'outer_gyro_band',[0,0,0],2.53,.22,.48,'z',36,i=>i>=8&&i<=12||i>=26&&i<=28);
ring('core_outer',3,'outer_gyro_edge',[0,0,-.255],2.53,.065,.06,'z',36,i=>i>=8&&i<=12||i>=26&&i<=28);
ring('core_inner',3,'inner_silver_gyro',[0,0,0],1.99,.16,.28,'x',32);
ring('core_inner',2,'inner_black_band',[0,0,0],2.02,.21,.3,'y',32,i=>i>=0&&i<5||i>=16&&i<19);
ring('pulse',0,'core_gold_race',[0,0,0],1.28,.13,.24,'z',24);
ring('pulse',3,'core_secondary_race',[0,0,0],1.13,.1,.19,'y',24);
box('rotor',3,'central_spindle',[0,0,0],[.38,3.8,.38]);
for(const s of [-1,1]){
 box('rotor',2,'spindle_end_'+s,[0,s*1.92,0],[.55,.43,.55]);
 box('rotor',0,'spindle_collar_'+s,[0,s*1.5,0],[.6,.15,.6]);
 box('rotor',3,'cross_fork_'+s,[s*.67,s*.52,0],[1.2,.16,.2]);
 box('rotor',2,'fork_tip_'+s,[s*1.2,s*.78,0],[.16,.65,.2]);
}
ring('rotor',3,'rotor_hub',[0,0,0],.52,.13,.48,'y',16);
for(let i=0;i<8;i++)box('pulse',1,'balance_weight_'+i,[1.43*Math.sin(i*Math.PI/4),1.43*Math.cos(i*Math.PI/4),0],[.18,.27,.27],[0,0,-i*45]);
// Narrow asymmetrical lower frame and metal straps around the grip.
for(const side of [-1,1]){
 beam('body',2,'lower_spar_'+side,[side*3,-1.7,1],[side*1.2,-5.15,1],.32,.6);
 beam('body',3,'spar_highlight_'+side,[side*3.1,-1.7,.66],[side*1.3,-5.15,.66],.07,.10);
 beam('body',0,'outer_guard_'+side,[side*3.8,-1.1,-.4],[side*2.3,-4.3,-.4],.12,.22);
 box('body',4,'grip_bracket_'+side,[side*1.9,-4.45,.2],[.24,1.1,1.8],[0,0,side*17]);
}
box('body',5,'hand_grip',[0,-4.5,1.1],[2.5,1.4,2]);
for(let i=0;i<5;i++)box('body',2,'grip_wrap_'+i,[-1.05+i*.5,-4.5,1.1],[.14,1.46,2.05]);
box('body',3,'bottom_latch',[0,-5.3,.8],[3.25,.15,1.2],[0,0,-7]);
box('body',2,'right_trigger_plate',[3.7,-2.3,-.6],[1.5,.18,1.3],[0,0,-28]);
box('latch',0,'side_lever',[4.0,-.9,0],[1.1,.22,.65],[0,0,-15]);
box('latch',2,'side_lever_inset',[4.03,-.76,0],[.65,.045,.37],[0,0,-15]);
// Independent small side clock: dark face and fine engraved rings.
ring('clock',4,'side_clock_case',[-3.5,.2,-1.6],1.32,.27,.9,'z',32);
ring('clock',0,'side_clock_bezel',[-3.5,.2,-2.1],1.29,.16,.13,'z',32);
ring('clock',3,'clock_bezel_lip',[-3.5,.2,-2.19],1.18,.055,.055,'z',32);
box('clock',8,'side_clock_face',[-3.5,.2,-2.21],[2.32,2.32,.02]);
box('clock_hand',0,'clock_needle',[-3.5,.56,-2.29],[.045,.91,.04],[0,0,-40]);
box('clock',0,'clock_needle_pin',[-3.5,.2,-2.32],[.10,.10,.08]);
box('clock',2,'clock_mount',[-3.35,-1.19,-1.3],[.43,.8,.4]);
// Three shard-like optical panes, each with a dedicated hinge and mirror surface.
const shards=[
 {g:'mirror_left',name:'left',z:1.0,p:[[-2.25,2],[-4.35,10.9],[-4.25,13.1],[-1.85,10.4],[-1.15,3.9]],uv:[0,128,128,512]},
 {g:'mirror_center',name:'center',z:1.35,p:[[.1,2.1],[-1.15,10.8],[1.35,14.6],[3.0,10.6],[1.7,3.6]],uv:[128,128,256,512]},
 {g:'mirror_right',name:'right',z:1.75,p:[[2.2,2.0],[2.85,7.9],[5.15,10.4],[4.3,5.0],[3.0,2.7]],uv:[256,128,384,512]}
];
for(let index=0;index<shards.length;index++){
 let s=shards[index],minX=Math.min(...s.p.map(p=>p[0])),maxX=Math.max(...s.p.map(p=>p[0])),minY=Math.min(...s.p.map(p=>p[1])),maxY=Math.max(...s.p.map(p=>p[1]));
 s.bounds=[minX,minY,maxX,maxY];box(s.g,9+index,s.name+'_mirror_surface',[(minX+maxX)/2,(minY+maxY)/2,s.z],[maxX-minX,maxY-minY,.012]);
 for(let i=0;i<s.p.length;i++){let a=s.p[i],b=s.p[(i+1)%s.p.length];beam(s.g,3,s.name+'_shard_edge_'+i,[...a,s.z+.035],[...b,s.z+.035],.045,.065);}
 const x=s.p[0][0];box(s.g,2,s.name+'_hinge_shoe',[x,2.14,s.z+.06],[.58,.86,.27],[0,0,index===0?12:-9]);
 ring(s.g,4,s.name+'_hinge_disc',[x,1.66,s.z-.16],.32,.15,.28,'z',16);
 box(s.g,0,s.name+'_hinge_pin',[x,1.66,s.z-.325],[.14,.14,.07],[0,0,45]);
 beam(s.g,4,s.name+'_support_link',[x,1.5,s.z+.1],[x,2.5,s.z+.1],.2,.18);
}
const k=(time,rotation,position)=>({time,...rotation?{rotation}:{},...position?{position}:{}});
const closed={optics:[k(0,[-94,0,0])],mirror_left:[k(0,[0,0,-21])],mirror_center:[k(0,[0,0,4])],mirror_right:[k(0,[0,0,24])]};
const opened={optics:[k(0,[0,0,0])],mirror_left:[k(0,[0,0,0])],mirror_center:[k(0,[0,0,0])],mirror_right:[k(0,[0,0,0])]};
const animations=[
 {name:'timepiece.idle_closed',loop:true,animation_length:4,bones:closed},
 {name:'timepiece.idle_open',loop:true,animation_length:4,bones:opened},
 {name:'timepiece.core_spin',loop:true,animation_length:6,bones:{
 core_outer:[k(0,[0,0,0]),k(3,[0,180,0]),k(6,[0,360,0])],
 core_inner:[k(0,[0,0,0]),k(3,[180,0,0]),k(6,[360,0,0])],
 rotor:[k(0,[0,0,0]),k(1.5,[0,0,180]),k(3,[0,0,360]),k(4.5,[0,0,540]),k(6,[0,0,720])],
 clock_hand:[k(0,[0,0,0]),k(3,[0,0,180]),k(6,[0,0,360])]}},
 {name:'timepiece.open',animation_length:.7,bones:{
 optics:[k(0,[-94,0,0]),k(.06,[-94,0,0]),k(.44,[2,0,0]),k(.57,[-1,0,0]),k(.7,[0,0,0])],
 mirror_left:[k(0,[0,0,-21]),k(.08,[0,0,-21]),k(.4,[0,0,2]),k(.62,[0,0,0])],
 mirror_center:[k(0,[0,0,4]),k(.15,[0,0,4]),k(.5,[0,0,-1]),k(.7,[0,0,0])],
 mirror_right:[k(0,[0,0,24]),k(.19,[0,0,24]),k(.55,[0,0,-2]),k(.7,[0,0,0])],
 root:[k(0,[0,0,0],[0,0,0]),k(.13,[-2,0,0],[0,-.1,.1]),k(.48,[1,0,0],[0,.03,-.05]),k(.7,[0,0,0],[0,0,0])]}},
 {name:'timepiece.close',animation_length:.6,bones:{
 optics:[k(0,[0,0,0]),k(.08,[1,0,0]),k(.52,[-95,0,0]),k(.6,[-94,0,0])],
 mirror_left:[k(0,[0,0,0]),k(.5,[0,0,-21]),k(.6,[0,0,-21])],
 mirror_center:[k(0,[0,0,0]),k(.45,[0,0,4]),k(.6,[0,0,4])],
 mirror_right:[k(0,[0,0,0]),k(.4,[0,0,24]),k(.6,[0,0,24])]}},
 {name:'timepiece.activate',animation_length:.55,bones:{
 pulse:[k(0,[0,0,0]),k(.08,[0,0,-14]),k(.3,[0,0,220]),k(.47,[0,0,364]),k(.55,[0,0,360])],
 latch:[k(0,[0,0,0]),k(.07,[0,0,18]),k(.27,[0,0,0])],
 root:[k(0,[0,0,0],[0,0,0]),k(.08,[-4,0,1],[0,-.13,.28]),k(.24,[1.5,0,-.5],[0,.05,-.13]),k(.55,[0,0,0],[0,0,0])]}}
];
const uv={0:[1,1,31,31],1:[33,1,63,31],2:[65,1,95,31],3:[97,1,127,31],4:[129,1,159,31],5:[161,1,191,31],8:[0,48,64,112],9:shards[0].uv,10:shards[1].uv,11:shards[2].uv};
fs.writeFileSync(path.join(dir,'mcp-construction-plan.json'),JSON.stringify({groups,batches:[...batches.values()],uv,shards,animations,cubeCount:count},null,2));console.log({cubeCount:count,bones:groups.length,clips:animations.length});
