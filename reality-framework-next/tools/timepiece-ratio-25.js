(()=>{
 const panes=Cube.all.filter(c=>c.name.endsWith('_mirror_surface'));
 const height=Math.max(...panes.map(c=>c.to[1]))-Math.min(...panes.map(c=>c.from[1]));
 const rim=Cube.all.find(c=>c.name==='bezel_outer_edge_0');
 const diameter=2*(rim.to[2]-rim.origin[2]);
 const factor=height/(2.5*diameter);
 const parts=Group.all.filter(g=>!['root','optics','mirror_left','mirror_center','mirror_right'].includes(g.name));
 const ids=new Set(parts.map(g=>g.uuid));
 for(const c of Cube.all)if(ids.has(c.parent?.uuid)){
  for(const key of ['from','to','origin'])c[key]=c[key].map(v=>v*factor);
 }
 for(const g of parts)g.origin=g.origin.map(v=>v*factor);
 for(const animation of Animation.all)for(const [id,animator] of Object.entries(animation.animators)){
  if(!ids.has(id))continue;
  for(const key of animator.keyframes??[])if(key.channel==='position')for(const p of key.data_points)
   for(const axis of ['x','y','z'])if(Number.isFinite(Number(p[axis])))p[axis]=String(Number(p[axis])*factor);
 }
 Canvas.updateAll();
 return {mirrorHeight:height,previousDiameter:diameter,wheelDiameter:diameter*factor,ratio:2.5,mechanismScale:factor};
})()
