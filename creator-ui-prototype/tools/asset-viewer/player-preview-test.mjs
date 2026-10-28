import assert from 'node:assert/strict';
import * as THREE from 'three';
import { buildPlayer } from './player.js';
const original=THREE.TextureLoader.prototype.loadAsync;
THREE.TextureLoader.prototype.loadAsync=async()=>new THREE.Texture({width:64,height:64});
try{
 const wide=await buildPlayer({playerSkin:'fixture',skinModel:'wide'}),slim=await buildPlayer({playerSkin:'fixture',skinModel:'slim'});
 assert.equal(wide.children.length,12);assert.equal(slim.children.length,12);
 assert.equal(wide.children[4].geometry.parameters.width,4/16);assert.equal(slim.children[4].geometry.parameters.width,3/16);
 for(const mesh of [...wide.children,...slim.children])for(const uv of mesh.geometry.attributes.uv.array)assert.ok(uv>=0&&uv<=1);
 const head=wide.children[0].geometry.attributes.uv;assert.equal(head.getX(16),8/64);assert.equal(head.getY(16),1-8/64);
 THREE.TextureLoader.prototype.loadAsync=async()=>new THREE.Texture({width:64,height:32});
 await assert.rejects(()=>buildPlayer({playerSkin:'legacy'}),/64 × 64/);
 console.log('PASS player preview geometry: wide/slim arms, 12 base/overlay pieces, bounded UV and correct head front');
}finally{THREE.TextureLoader.prototype.loadAsync=original;}
