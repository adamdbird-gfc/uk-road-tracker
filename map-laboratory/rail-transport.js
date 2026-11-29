/* Rail journey classification and coverage aggregation. */
const RailTransport = (() => {
 const labels = {
  rail: 'Rail · subtype unknown',
  heavy_rail: 'Heavy rail',
  metro: 'Underground and metro',
  tram: 'Tram',
  light_rail: 'Light rail',
  heritage: 'Heritage rail',
 };
 const aliases = new Map(Object.entries({
  rail:'rail', railway:'rail', train:'rail',
  heavy_rail:'heavy_rail', national_rail:'heavy_rail',
  subway:'metro', underground:'metro', metro:'metro',
  tram:'tram', streetcar:'tram', light_rail:'light_rail',
  heritage:'heritage', heritage_rail:'heritage', heritage_tram:'heritage',
 }));
 function normalize(value) {
  return typeof value==='string' ? value.trim().toLowerCase().replace(/[\s-]+/g,'_') : '';
 }
 function subtype(value) {
  const key=normalize(value);
  if(key==='in_train')return 'heavy_rail';
  return aliases.get(key.replace(/^in_/,'')) || null;
 }
 function classify(journey) {
  const originalMode=journey.mode;
  const stored=subtype(originalMode);
  if(!stored)return null;
  const source=journey.timeline_source_evidence;
  const originalActivity=source?.original_activity_type;
  const timeline=subtype(originalActivity);
  const subtypeHint=subtype(journey.rail_subtype ?? source?.rail_subtype);
  // A specific stored mode can be a user correction and takes precedence.
  const chosen=stored!=='rail'?stored:subtypeHint||timeline||'rail';
  return {subtype:chosen,originalMode,originalActivity,
   basis:stored!=='rail'?'stored-mode':chosen!=='rail'?'timeline-label':'unspecified',
   networks:[],serviceCandidates:[],infrastructureTypes:[]};
 }

 function statistics(entries) {
  const groups = new Map();
  const radians=Math.PI/180;
  for(const entry of entries){
   const type=entry?.transport?.subtype;
   if(!type)continue;
   if(!groups.has(type))groups.set(type,{journeys:0,aligned:0,partial:0,unresolved:0,edges:new Map()});
   const group=groups.get(type);
   group.journeys++;
   if(!entry.novel.length&&!entry.repeat.length)group.unresolved++;
   else if(entry.reconciliation?.unresolvedSections||entry.reconciliation?.excludedSections||
           entry.reconciliation?.ambiguousTrackMetres)group.partial++;
   else group.aligned++;
   for(const parts of [entry.novel,entry.repeat])for(const {networkId,a,b,from,to} of parts){
    if(!networkId || !(to>from))continue;
    let edge=group.edges.get(networkId);
    if(!edge){
     const length=Math.hypot((b[0]-a[0])*Math.cos((a[1]+b[1])*radians/2),b[1]-a[1])*111320/(to-from);
     edge={length,intervals:[]};
     group.edges.set(networkId,edge);
    }
    edge.intervals.push([from,to]);
   }
  }
  return Object.fromEntries([...groups].map(([type,{edges,...totals}])=>{
   let metres=0;
   for(const {length,intervals} of edges.values()){
    let end=0;
    for(const [lo,hi] of intervals.sort((a,b)=>a[0]-b[0])){
     if(hi>end)metres+=(hi-Math.max(lo,end))*length;
     end=Math.max(end,hi);
    }
   }
   return [type,{...totals,metres:Math.round(metres)}];
  }));
 }
 return {labels,subtype,classify,statistics};
})();
if(typeof module!=='undefined')module.exports=RailTransport;
