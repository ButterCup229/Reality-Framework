import * as THREE from 'three';

// Standard 64x64 player-skin UV layout. Only presentation; no game profile lookup.
export async function buildPlayer(asset){
 if(!asset.playerSkin)throw Error('尚未选择玩家皮肤');
 const texture=await new THREE.TextureLoader().loadAsync(asset.playerSkin);
 if(texture.image.width!==64||texture.image.height!==64){texture.dispose();throw Error('玩家皮肤需要 64 × 64 图片');}
 texture.colorSpace=THREE.SRGBColorSpace;texture.magFilter=THREE.NearestFilter;texture.minFilter=THREE.NearestFilter;texture.generateMipmaps=false;
 const root=new THREE.Group(),slim=asset.skinModel==='slim',arm=slim?3:4;
 const material=new THREE.MeshStandardMaterial({map:texture,roughness:1,alphaTest:.1});
 function box(w,h,d,x,y,z,u,v,grow=0){
  const geometry=new THREE.BoxGeometry((w+grow*2)/16,(h+grow*2)/16,(d+grow*2)/16);
  const uv=geometry.getAttribute('uv'),rects=[[u+d+w,v+d,d,h],[u,v+d,d,h],[u+d,v,w,d],[u+d+w,v,w,d],[u+d,v+d,w,h],[u+2*d+w,v+d,w,h]];
  for(let face=0;face<6;face++){const [a,b,c,e]=rects[face];const points=[[a,b],[a+c,b],[a,b+e],[a+c,b+e]];for(let i=0;i<4;i++)uv.setXY(face*4+i,points[i][0]/64,1-points[i][1]/64);}
  const mesh=new THREE.Mesh(geometry,material);mesh.position.set(x/16,y/16,z/16);root.add(mesh);
 }
 box(8,8,8,0,28,0,0,0);box(8,8,8,0,28,0,32,0,.5);
 box(8,12,4,0,18,0,16,16);box(8,12,4,0,18,0,16,32,.25);
 box(arm,12,4,-4-arm/2,18,0,40,16);box(arm,12,4,-4-arm/2,18,0,40,32,.25);
 box(arm,12,4,4+arm/2,18,0,32,48);box(arm,12,4,4+arm/2,18,0,48,48,.25);
 box(4,12,4,-2,6,0,0,16);box(4,12,4,-2,6,0,0,32,.25);
 box(4,12,4,2,6,0,16,48);box(4,12,4,2,6,0,0,48,.25);
 return root;
}
