/** Author-defined optional bounds; omitted/null sides are unbounded. */
const RFVariableBounds=(()=>{
  function range(v){
    for(const key of ['min','max'])if(v?.[key]!=null&&!Number.isFinite(v[key]))throw Error('上下限必须是有效数字，或留空不限制');
    if(v?.min!=null&&v?.max!=null&&v.min>=v.max)throw Error('下限必须小于上限');
  }
  function validate(v){
    range(v);
    if(!Number.isFinite(v.initial))throw Error('默认值必须是有效数字');
    if(v.min!=null&&v.initial<v.min||v.max!=null&&v.initial>v.max)throw Error('默认值必须在上下限范围内');
  }
  function clamp(v,value){
    range(v);
    if(Number.isNaN(value)&&Number.isFinite(v?.initial))return v.initial;
    if(v?.min!=null&&value<v.min)return v.min;
    if(v?.max!=null&&value>v.max)return v.max;
    if(!Number.isFinite(value))throw Error('数值超出存储能力');
    return value;
  }
  return {validate,clamp};
})();
if(typeof module!=='undefined')module.exports=RFVariableBounds;
