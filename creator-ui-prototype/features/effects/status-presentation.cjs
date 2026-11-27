const RFStatusPresentation = (() => {
  function validateStatusPresentation(p){
    if(p==null)return;
    if(typeof p!=='object'||Array.isArray(p)||Object.keys(p).some(k=>!['visible','name','description','icon'].includes(k)))throw Error('未知状态展示设置');
    if(Object.hasOwn(p,'visible')&&typeof p.visible!=='boolean')throw Error('状态显示开关必须为布尔值');
    // Match Java String.strip, not JavaScript trim (which additionally strips NBSP).
    const strip=s=>s.replace(/^[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+|[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+$/g,'');
    const text=k=>{if(!Object.hasOwn(p,k))return '';if(typeof p[k]!=='string')throw Error('状态展示文本格式无效');return strip(p[k]);};
    const name=text('name'),description=text('description'),icon=text('icon');
    if(name.length>128||description.length>1024||icon.length>256||name.includes('\0')||description.includes('\0'))throw Error('状态名称最多128字，描述最多1024字');
    if(icon&&!/^(?:item|texture):[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(icon))throw Error('状态图标使用注册物品或资源包纹理，不接受网址或本地路径');
    if(icon.includes('..')||icon.startsWith('texture:')&&(!icon.slice(icon.indexOf(':',8)+1).startsWith('textures/')||!icon.endsWith('.png')))throw Error('状态纹理必须是资源包 textures/ 下的 PNG');
  }
  return {validateStatusPresentation};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFStatusPresentation;
