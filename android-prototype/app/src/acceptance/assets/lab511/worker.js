'use strict';
const local=async path=>{
  if(!/^\.\/reference-network\/[a-z0-9_./-]+$/i.test(path)||path.includes('..'))throw Error('non-local reference');
  const response=await fetch(path,{credentials:'omit',redirect:'error',cache:'no-store'});
  if(!response.ok)throw Error('missing local asset');
  return response;
};
const engine=local('./reference-network/logical-corridors-v1.json.gz')
  .then(r=>new Response(r.body.pipeThrough(new DecompressionStream('gzip'))).json())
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
  }).catch(e=>{window.failure=e.name;window.count=-1;});
  return true;
}
