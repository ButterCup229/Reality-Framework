(()=>{
 const panes=[
  {name:'left',p:[[2.25,2],[5.2,10.9],[4.9,13.1],[1.18,10.5],[1.18,3.2]]},
  {name:'center',p:[[-.1,2.1],[1.12,3.2],[1.12,10.5],[-.5,14.6],[-2.17,10],[-2.17,3.2]]},
  {name:'right',p:[[-2.23,2],[-2.23,10],[-5.8,11.2],[-5.4,5],[-3.7,2.7]]}
 ];
 const texture=Texture.all[0],canvas=document.createElement('canvas');canvas.width=canvas.height=512;
 const ctx=canvas.getContext('2d');ctx.drawImage(texture.img,0,0);
 for(let index=0;index<panes.length;index++){
  const pane=panes[index],group=Group.all.find(g=>g.name==='mirror_'+pane.name);
  const surface=Cube.all.find(c=>c.name===pane.name+'_mirror_surface');
  const oldZ=(surface.from[2]+surface.to[2])/2, dz=1.35-oldZ;
  for(const cube of group.children){if(cube instanceof Cube){cube.from[2]+=dz;cube.to[2]+=dz;cube.origin[2]+=dz;}}
  group.origin[2]+=dz;
  const minX=Math.min(...pane.p.map(p=>p[0])),maxX=Math.max(...pane.p.map(p=>p[0]));
  const minY=Math.min(...pane.p.map(p=>p[1])),maxY=Math.max(...pane.p.map(p=>p[1]));
  surface.from=[minX,minY,1.344];surface.to=[maxX,maxY,1.356];surface.origin=[(minX+maxX)/2,(minY+maxY)/2,1.35];
  const oldEdges=Cube.all.filter(c=>c.name.startsWith(pane.name+'_shard_edge_'));
  const edgeTemplate=oldEdges[0].getSaveCopy();oldEdges.forEach(c=>c.remove());
  for(let i=0;i<pane.p.length;i++){
   const a=pane.p[i],b=pane.p[(i+1)%pane.p.length];
   const mid=[(a[0]+b[0])/2,(a[1]+b[1])/2,1.385],length=Math.hypot(b[0]-a[0],b[1]-a[1]);
   const data={...edgeTemplate,uuid:undefined,name:pane.name+'_shard_edge_'+i,
    from:[mid[0]-.0225,mid[1]-length/2,mid[2]-.0325],to:[mid[0]+.0225,mid[1]+length/2,mid[2]+.0325],
    origin:mid,rotation:[0,0,-Math.atan2(b[0]-a[0],b[1]-a[1])*180/Math.PI]};
   new Cube(data).addTo(group).init();
  }
  const x0=index*128,x1=x0+128,y0=128,y1=512;
  ctx.clearRect(x0,y0,128,384);
  const pts=pane.p.map(([x,y])=>[x0+(maxX-x)/(maxX-minX)*128,y1-(y-minY)/(maxY-minY)*384]);
  ctx.save();ctx.beginPath();pts.forEach((p,i)=>i?ctx.lineTo(...p):ctx.moveTo(...p));ctx.closePath();ctx.clip();
  const glass=ctx.createLinearGradient(x0,y0,x1,y1);
  glass.addColorStop(0,'rgba(204,214,204,.45)');glass.addColorStop(.3,'rgba(152,167,154,.12)');
  glass.addColorStop(.55,'rgba(174,180,160,.07)');glass.addColorStop(1,'rgba(225,220,198,.30)');
  ctx.fillStyle=glass;ctx.fillRect(x0,y0,128,384);
  ctx.strokeStyle='rgba(100,91,67,1)';ctx.lineWidth=3;ctx.beginPath();
  pts.forEach((p,i)=>i?ctx.lineTo(...p):ctx.moveTo(...p));ctx.closePath();ctx.stroke();ctx.restore();
 }
 texture.canvas.getContext('2d').clearRect(0,0,512,512);
 texture.canvas.getContext('2d').drawImage(canvas,0,0);
 texture.updateChangesAfterEdit();Canvas.updateAll();
 return {panes:panes.map(p=>p.name),cubes:Cube.all.length,joinedSeams:[1.15,-2.2],planeZ:1.35};
})()
