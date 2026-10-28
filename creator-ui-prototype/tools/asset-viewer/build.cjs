const path=require('node:path'),fs=require('node:fs');
require('esbuild-wasm').buildSync({entryPoints:[path.join(__dirname,'viewer.js')],bundle:true,minify:true,format:'iife',globalName:'RFAssetViewer',target:'es2022',outfile:path.join(__dirname,'../../asset-viewer.bundle.js'),legalComments:'eof'});
fs.copyFileSync(path.join(__dirname,'node_modules/three/LICENSE'),path.join(__dirname,'../../THREE-LICENSE.txt'));
