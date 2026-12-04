'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {once} = require('node:events');
const {run} = require('./archive-audit.cjs');

const [archive, assetRoot, output, engine, overrideFile, limit] = process.argv.slice(2);
const fixtures = new Set([25,27,29,64,65,66,166,202,204,209,212,221,224,228,234,250,255,264,271]);
const supported = ['r504', 'corridor', 'exploration', 'unified'];
assert(archive && assetRoot && output && supported.includes(engine),
  'Usage: node exploration-proof.cjs PRIVATE.zip REFERENCE_NETWORK OUTPUT_DIR r504|corridor|exploration|unified [EDIT.json]');
const root = path.resolve(assetRoot);
fs.mkdirSync(output, {recursive:true,mode:0o700});
const out = fs.createWriteStream(path.join(output,engine+'.ndjson'), {mode:0o600});
const compact = rows => (rows || []).map(s => [s.a,s.b,s.coverageState||null,s.coverageReason||null,s.id,s.corridorId]);

async function checkpoint({metadata,source,coverage,physical,neighbourhoods,attribution,policy}) {
  const j = metadata.archiveOrdinal;
  const selected = fixtures.has(j);
  const display = coverage.railDisplay || coverage;
  const line = {j,mode:metadata.mode,novel:compact([...(display.evidence||[]),...display.novel])};
  if (engine === 'corridor') line.confidenceNovel = compact((physical.railDisplay || physical).novel);
  if (selected) {
    Object.assign(line,{raw:source.recorded,saved:source.savedMatchParts || source.parts,
      provenance:source.provenance,repeat:compact(display.repeat),exploration:coverage.exploration,
      confidence:coverage.confidence,corridor:coverage.corridor,alternate:policy.direct?'replacement':'preservation',
      references:[...new Map([...(source.independentRoadReferences||[]),...neighbourhoods.flatMap(n=>n.refs)]
        .map(r=>[r.id,r])).values()].map(({id,coords,name,kind,layer,service})=>({id,coords,name,kind,layer,service})),
      withheld:attribution?.decisions?.filter(d=>d.exclusion).map(d=>[d.a,d.b])});
    if (engine === 'corridor') line.confidenceRepeat = compact((physical.railDisplay || physical).repeat);
  }
  if (!out.write(JSON.stringify(line)+'\n')) await once(out,'drain');
}

(async()=>{
  const report = await run(archive,undefined,true,{
    confidenceMode:engine==='r504'?'baseline':'competing',
    supplementRoot:engine==='r504'?null:path.join(root,'confidence-v1'),
    corridorCatalogue:engine==='r504'?null:path.join(root,'logical-corridors-v1.json.gz'),
    journeyOverride:overrideFile?JSON.parse(fs.readFileSync(overrideFile)).journey:null,
    exploration:engine==='exploration',
    unified:engine==='unified',
    throughOrdinal:limit?Number(limit):271,
    checkpoint
  });
  assert.equal(report.rows.at(-1).zip,limit?Number(limit):271,'The proof must stop at the designated checkpoint');
  out.end();
  await once(out,'finish');
  fs.writeFileSync(path.join(output,engine+'.json'),JSON.stringify(report),{mode:0o600});
  console.log(engine,report.rows.length+' journeys',report.elapsedSeconds+'s',report.peakRssMiB+' MiB');
})().catch(error=>{out.destroy();console.error(error);process.exitCode=1;});
