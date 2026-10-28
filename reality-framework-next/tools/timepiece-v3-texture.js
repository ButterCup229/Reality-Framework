(()=>{
 Project.texture_width=512;Project.texture_height=512;Project.box_uv=false;Project.geometry_name='reality.timepiece';
 const canvas=document.createElement('canvas');canvas.width=canvas.height=512;const c=canvas.getContext('2d');
 const colors=[[179,164,121],[219,209,173],[34,34,31],[168,170,161],[98,90,66],[46,39,28],[74,78,67],[197,208,198]];
 for(let tile=0;tile<8;tile++)for(let y=0;y<32;y++)for(let x=0;x<32;x++){
 const n=((x*17+y*13+x*y*3)%13-6)*.5,shade=(Math.cos((y-10)/32*Math.PI)*.17+.9),edge=x<2||y<2?-22:x>29||y>29?12:0;
 c.fillStyle=`rgb(${colors[tile].map(v=>Math.max(0,Math.min(255,v*shade+n+edge))).join(',')})`;c.fillRect(tile*32+x,y,1,1);
 }
 const grad=c.createRadialGradient(26,70,1,32,80,32);grad.addColorStop(0,'#43443b');grad.addColorStop(.7,'#252720');grad.addColorStop(1,'#141813');
 c.fillStyle=grad;c.beginPath();c.arc(32,80,31.8,0,Math.PI*2);c.fill();
 for(let r of [29,26,23,17,14,5]){c.strokeStyle='#867e5f';c.lineWidth=.45;c.beginPath();c.arc(32,80,r,0,Math.PI*2);c.stroke();}
 for(let i=0;i<100;i++){let a=i*Math.PI/50;c.strokeStyle=i%5===0?'#c2b68a':'#8e896b';c.lineWidth=i%5===0?.6:.35;c.beginPath();c.moveTo(32+Math.sin(a)*28,80-Math.cos(a)*28);c.lineTo(32+Math.sin(a)*(i%5===0?23:26),80-Math.cos(a)*(i%5===0?23:26));c.stroke();}
 c.fillStyle='#a6a184';c.font='4px Georgia';c.textAlign='center';c.textBaseline='middle';
 for(let i=0;i<12;i++){let a=i*Math.PI/6;c.fillText(String(i*5),32+Math.sin(a)*20,80-Math.cos(a)*20);}
 for(let i=0;i<18;i++){let a=i*Math.PI/9;c.fillStyle=i%2?'#6e6e54':'#414334';c.fillRect(32+Math.sin(a)*10,80-Math.cos(a)*10,1.2,1.2);}
 const shards=SHARDS;
 for(const s of shards){
 const [x0,y0,x1,y1]=s.uv,[minX,minY,maxX,maxY]=s.bounds;
 const pts=s.p.map(([x,y])=>[x0+(x-minX)/(maxX-minX)*(x1-x0),y1-(y-minY)/(maxY-minY)*(y1-y0)]);
 c.save();c.beginPath();pts.forEach((p,i)=>i?c.lineTo(...p):c.moveTo(...p));c.closePath();c.clip();
 const glass=c.createLinearGradient(x0,y0,x1,y1);glass.addColorStop(0,'rgba(204,214,204,.52)');glass.addColorStop(.22,'rgba(152,167,154,.15)');glass.addColorStop(.53,'rgba(174,180,160,.06)');glass.addColorStop(.77,'rgba(154,171,165,.18)');glass.addColorStop(1,'rgba(225,220,198,.38)');
 c.fillStyle=glass;c.fillRect(x0,y0,x1-x0,y1-y0);
 c.fillStyle='rgba(228,231,208,.10)';c.beginPath();c.moveTo(x0+10,y0);c.lineTo(x0+42,y0);c.lineTo(x1-12,y1);c.lineTo(x1-45,y1);c.fill();
 c.strokeStyle='rgba(236,238,217,.5)';c.lineWidth=1.3;c.beginPath();pts.forEach((p,i)=>i?c.lineTo(...p):c.moveTo(...p));c.closePath();c.stroke();
 c.strokeStyle='rgba(227,232,217,.15)';c.lineWidth=.55;for(let i=0;i<15;i++){const x=x0+15+(i*23%95),y=y0+20+(i*37%330);c.beginPath();c.moveTo(x,y);c.lineTo(x+2,y+13);c.stroke();}
 c.restore();
 }
 const texture=new Texture({name:'timepiece.png',render_mode:'default'}).fromDataURL(canvas.toDataURL());texture.add(false);texture.select();Canvas.updateAll();return {texture:texture.uuid};
})()
