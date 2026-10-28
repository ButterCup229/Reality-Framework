(()=>{
 Project.texture_width=256;Project.texture_height=256;Project.box_uv=false;Project.geometry_name='reality.timepiece';
 const canvas=document.createElement('canvas');canvas.width=canvas.height=256;const c=canvas.getContext('2d');
 const colors=[[145,112,55],[214,185,116],[39,44,48],[124,133,138],[94,64,40],[53,43,36],[89,141,150],[197,226,220]];
 for(let tile=0;tile<8;tile++)for(let y=0;y<32;y++)for(let x=0;x<32;x++){
  const n=((x*17+y*13+x*y*3)%13-6)*.8;
  const shade=(Math.cos((y-10)/32*Math.PI)*.2+.86);
  const edge=x<2||y<2?-22:x>29||y>29?12:0;
  const rgb=colors[tile].map(v=>Math.max(0,Math.min(255,v*shade+n+edge)));
  c.fillStyle=`rgb(${rgb.join(',')})`;c.fillRect(tile*32+x,y,1,1);
 }
 // Engraved copper face: concentric turned-metal rings, Roman hours and minute ticks.
 const grad=c.createRadialGradient(24,84,2,32,96,32);grad.addColorStop(0,'#cfaa77');grad.addColorStop(.48,'#9e673f');grad.addColorStop(.88,'#583928');grad.addColorStop(1,'#271e19');
 c.fillStyle=grad;c.beginPath();c.arc(32,96,31.8,0,Math.PI*2);c.fill();
 for(let r=12;r<30;r+=2){c.strokeStyle='rgba(228,182,121,.18)';c.lineWidth=.4;c.beginPath();c.arc(32,96,r,0,Math.PI*2);c.stroke();}
 for(let i=0;i<60;i++){let a=i*Math.PI/30;c.strokeStyle=i%5===0?'#e9c691':'#382820';c.lineWidth=i%5===0?1:.5;c.beginPath();c.moveTo(32+Math.sin(a)*29,96-Math.cos(a)*29);c.lineTo(32+Math.sin(a)*(i%5===0?25:27),96-Math.cos(a)*(i%5===0?25:27));c.stroke();}
 c.fillStyle='#211c18';c.font='bold 7px Georgia';c.textAlign='center';c.textBaseline='middle';
 for(let i=0;i<12;i++){const a=i*Math.PI/6;const labels=['XII','I','II','III','IV','V','VI','VII','VIII','IX','X','XI'];c.fillText(labels[i],32+Math.sin(a)*21,96-Math.cos(a)*21);}
 c.font='3px Georgia';c.fillText('RESONANCE',32,90);c.fillText('No. 02',32,104);
 // Almost clear optical glass, with sparse reflection and fine scratches.
 c.save();c.beginPath();c.arc(96,96,31.8,0,Math.PI*2);c.clip();
 const glass=c.createLinearGradient(64,64,128,128);glass.addColorStop(0,'rgba(188,218,218,.24)');glass.addColorStop(.36,'rgba(129,165,165,.035)');glass.addColorStop(.73,'rgba(171,199,201,.07)');glass.addColorStop(1,'rgba(205,225,223,.18)');c.fillStyle=glass;c.fillRect(64,64,64,64);
 c.strokeStyle='rgba(222,239,230,.36)';c.lineWidth=.7;c.beginPath();c.arc(96,96,28,3.6,4.9);c.stroke();
 c.strokeStyle='rgba(224,234,224,.11)';c.lineWidth=.35;for(let i=0;i<9;i++){let x=82+i*3.5,y=74+(i*17%37);c.beginPath();c.moveTo(x,y);c.lineTo(x+2,y+6);c.stroke();}c.restore();
 const texture=new Texture({name:'timepiece.png',render_mode:'default'}).fromDataURL(canvas.toDataURL());texture.add(false);texture.select();Canvas.updateAll();
 return {texture:texture.uuid,width:256,height:256};
})()
