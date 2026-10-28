const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const assets=[
  {id:'png',kind:'texture',name:'PNG',data:'data:image/png;base64,AAAA',width:16,height:16},
  {id:'jpg',kind:'texture',name:'JPEG',data:'data:image/jpeg;base64,AAAA',width:16,height:16},
  {id:'webp',kind:'texture',name:'WebP',data:'data:image/webp;base64,AAAA',width:16,height:16},
  {id:'mesh',kind:'model',name:'GLB',data:'data:application/octet-stream;base64,AAAA'}
];
const n={id:'item',type:'object',kind:'item',name:'Test',props:{textureAsset:'png'}},dialog={innerHTML:''};
const model={assets,canvas:{boards:[{id:'held',nodes:[n]}]}};
const context={cAbilities:{},cPassiveAbilities:[],cMountPresets:[],model,n,asset:null,document:{addEventListener(){}},window:{addEventListener(){}},root:{addEventListener(){}},
  MutationObserver:class{observe(){}},IntersectionObserver:class{observe(){} unobserve(){} disconnect(){}},esc:String,$:()=>dialog,cVanillaEditor:()=>'',cVanillaPreview:()=>'',
  // Exercise offline publication notices; native preview transport has separate lifecycle tests.
  cGameObjectPreview:()=>'',
  opts:rows=>rows.map(([id,label])=>`<option value="${id}">${label}</option>`).join('')};
vm.createContext(context);for(const file of ['features/assets/canvas-assets.js','features/assets/canvas-appearance-cards.js','features/content/canvas-game-coverage.js','features/content/canvas-delivery.js'])vm.runInContext(fs.readFileSync(path.join(__dirname,file),'utf8'),context);
const run=s=>vm.runInContext(s,context),notice=()=>run('cAssetGameNotice(n)');
assert.match(notice(),/PNG \/ JPEG 普通物品贴图已接入游戏/);assert.match(notice(),/背包、手持/);assert.match(notice(),/地面表现/);
assert.match(notice(),/优先于原版手持外观/);assert.match(notice(),/尚未下载或加载错误/);assert.match(notice(),/放置后的方块/);
assert.match(run('cAssetEditor(n)'),/data-asset-game-notice/);
n.kind='block';context.asset=assets[0];
assert.match(notice(),/PNG \/ JPEG 普通方块贴图已接入游戏/);assert.match(notice(),/同一张图替换目标模型的各面贴图/);
assert.match(notice(),/几何、UV、光照和透明类型/);assert.match(notice(),/不额外叠加草 \/ 树叶的生物群系染色/);
assert.match(notice(),/手持物品与放置方块各自选择贴图，不自动继承/);assert.match(notice(),/载体使用此方块贴图/);
assert.match(notice(),/箱子、潜影盒、床、告示牌／悬挂告示牌和钟支持按各自原生 UV 换肤/);assert.match(notice(),/尚未下载或加载错误/);
assert.match(run('cAssetGameLabel(asset,n)'),/方块贴图（含已支持的原生特殊类别）/);
assert.match(run('cAssetGameLabel(asset,null)'),/物品 \/ 普通方块 \/ 生物主体贴图/);
n.props.textureAsset='jpg';assert.match(notice(),/普通方块贴图已接入游戏/);
n.props.textureAsset='webp';assert.match(notice(),/WebP/);assert.match(notice(),/发布到游戏会拒绝/);
n.props.textureAsset='png';n.props.modelAsset='mesh';assert.match(notice(),/GLB \/ glTF/);assert.match(notice(),/整份拒绝/);delete n.props.modelAsset;
n.kind='entity';assert.match(notice(),/PNG \/ JPEG 生物主体贴图已接入游戏/);
assert.match(notice(),/原生模型的 UV 与动作/);assert.match(notice(),/装备、村民职业服装、羊毛等独立渲染层保留/);
assert.match(notice(),/尚未下载或加载错误/);assert.match(notice(),/不替换刷怪蛋图标/);
assert.match(notice(),/其他目标只显示平面贴图/);assert.match(notice(),/第三方特殊渲染器需另行确认兼容/);
assert.match(run('cAssetGameLabel(asset,n)'),/可发布生物主体贴图/);
n.props.textureAsset='jpg';assert.match(notice(),/生物主体贴图已接入游戏/);
n.props.textureAsset='webp';assert.match(notice(),/发布到游戏会拒绝/);
n.props.textureAsset='png';n.props.modelAsset='mesh';assert.match(notice(),/GLB \/ glTF/);assert.match(notice(),/整份拒绝/);delete n.props.modelAsset;
for(const kind of ['world']){n.kind=kind;assert.match(notice(),/仅用于草稿 \/ 预览/);assert.match(notice(),/整份拒绝/);assert.match(run('cAssetGameLabel(asset,n)'),/当前对象不支持/);}
n.kind='item';n.props.textureAsset='jpg';assert.match(notice(),/已接入游戏/);
n.props.textureAsset='webp';assert.match(notice(),/WebP/);assert.match(notice(),/发布到游戏会拒绝/);
n.props.textureAsset='png';n.props.modelAsset='mesh';assert.match(notice(),/GLB \/ glTF/);assert.match(notice(),/整份拒绝/);
delete n.props.modelAsset;n.props.textureAsset='missing';assert.match(notice(),/贴图已缺失/);
delete n.props.textureAsset;assert.match(notice(),/普通物品和普通方块可发布 PNG \/ JPEG/);assert.match(notice(),/原生 UV 换肤/);
for(const a of assets){context.asset=a;assert.doesNotThrow(()=>run('cValidateAssets({assets:[asset]})'),'unsupported game formats remain valid drafts');}
run('cAssetTarget="item";cRenderAssetLibrary()');assert.match(dialog.innerHTML,/accept="\.png,\.jpg,\.jpeg,\.webp,\.glb,\.gltf,\.bin"/);
assert.equal((dialog.innerHTML.match(/data-asset-use=/g)||[]).length,4,'all imported draft formats remain selectable');
assert.doesNotMatch(dialog.innerHTML,/完整游戏素材分发尚未接通/);assert.match(dialog.innerHTML,/最多 48 份/);assert.match(dialog.innerHTML,/透明边界复杂度/);
assert.match(dialog.innerHTML,/普通物品和普通方块贴图/);assert.match(dialog.innerHTML,/手持与放置贴图不自动继承/);
assert.match(dialog.innerHTML,/箱子、潜影盒、床、告示牌和钟可换肤/);assert.match(dialog.innerHTML,/不代表实际游戏画面已验收/);
const coverage=run('cGameCoverage()');assert.match(coverage,/PNG \/ JPEG 已接入发布与客户端下载/);assert.match(coverage,/未下载或加载错误/);
assert.match(coverage,/世界自定义贴图仍仅草稿/);assert.match(coverage,/新导入静态 WebP 自动转 PNG/);
assert.match(coverage,/自定义方块贴图：普通方块对象可独立选择 PNG \/ JPEG/);
assert.match(coverage,/原生 UV/);
assert.match(coverage,/不代表实际画面、所有光影或第三方渲染已验收/);
assert.match(coverage,/自定义生物贴图：生物对象可选择 PNG \/ JPEG/);assert.match(coverage,/包括已转为 PNG 的静态 WebP/);
assert.match(coverage,/沿用目标原生模型的 UV 与动作，装备、职业服装、羊毛等独立层可分别绑定贴图，不互相覆盖/);
assert.doesNotMatch(coverage,/生物／玩家／世界自定义贴图/);assert.match(dialog.innerHTML,/以及生物主体贴图/);
assert.equal((dialog.innerHTML.match(/data-asset-convert=/g)||[]).length,1,'old WebP has explicit conversion only');
n.kind='player';n.props.textureAsset='png';assert.match(notice(),/64 × 64 自定义玩家皮肤已接通/);
console.log('PASS asset publication UI: item, ordinary block and entity body textures, independent layers/placement and fallback boundaries, special-render/model restrictions, draft formats and coverage notices');
