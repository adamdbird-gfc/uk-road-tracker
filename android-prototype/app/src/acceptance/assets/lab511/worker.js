'use strict';
// Older bundled WebViews lack the grouping operations used by LAB.
function groups(values,key) {
  const out=new Map();let i=0;
  for(const value of values){
    const k=key(value,i++);
    if(!out.has(k))out.set(k,[]);
    out.get(k).push(value);
  }
  return out;
}
Map.groupBy??=groups;
Array.prototype.toReversed??=function(){return this.slice().reverse();};
Array.prototype.toSorted??=function(cmp){return this.slice().sort(cmp);};
AbortSignal.timeout??=ms=>{
  const controller=new AbortController();
  setTimeout(()=>controller.abort(),ms);
  return controller.signal;
};
const local=async path=>{
  if(!/^\.\/reference-network\/[a-z0-9_./-]+$/i.test(path)||path.includes('..'))throw Error('non-local reference');
  const response=await fetch(path.endsWith(".gz")?path+".bin":path,{credentials:'omit',redirect:'error',cache:'no-store'});
  if(!response.ok)throw Error('missing local asset '+path);
  return response;
};
const engine=local('./reference-network/logical-corridors-v1.json.gz')
  .then(r=>r.json())
  .then(data=>Surface511.create(data,local));
function start(){
  window.count=0;
  window.failure='';
  engine.then(async state=>{
    const bytes=Uint8Array.from(atob(parts.join('')),c=>c.charCodeAt(0));
    window.parts=[];
    const [input,context]=JSON.parse(new TextDecoder().decode(bytes));
    const output=await state.prepare(input,context);
    window.answer=JSON.stringify(output);
    window.count=answer.length;
  }).catch(e=>{window.failure=e.name+' '+String(e.message).slice(0,100);window.count=-1;});
  return true;
}
