import {spawnSync} from 'node:child_process'
import {mkdtempSync,rmSync,writeFileSync,readFileSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const cwd=mkdtempSync(join(tmpdir(),'vesper-'))
function call(s,ok=true){
 const r=spawnSync(process.execPath,[fileURLToPath(new URL('./keys.mjs',import.meta.url)),...s.split(' ')],{cwd,encoding:'utf8'})
 assert.equal(r.status,ok?0:1,s+' '+r.stderr)
 return r.stdout.trim()
}
try{
 const root=call('generate root')
 call('generate dev')
 call('generate dev',false)
 call('init root v1')
 call('request dev original req',false)
 call('request dev alice req')
 call('check-request req alice')
 call('check-request req bob',false)
 call('approve root v1 req v2 bob',false)
 const req=JSON.parse(readFileSync(join(cwd,'req')))
 writeFileSync(join(cwd,'fake'),JSON.stringify({...req,id:'bob'}))
 call('approve root v1 fake v2 bob',false)
 call('approve root v1 req v2 alice')
 call('approve root v2 req dup alice',false)
 writeFileSync(join(cwd,'pack'),'sample')
 call('sign dev alice pack sig')
 const verify='verify '+root+' '
 call(verify+'v1 pack sig 1',false)
 call(verify+'v2 pack sig 2')
 assert.match(call('catalog '+root+' v2 2 sig'),/^alice=[a-f0-9]{64}$/)
 call('catalog '+root+' v2 2 sig sig',false)
 const sig=JSON.parse(readFileSync(join(cwd,'sig')))
 writeFileSync(join(cwd,'forged'),JSON.stringify({...sig,sha256:'0'.repeat(64)}))
 call('catalog '+root+' v2 2 forged',false)
 call('revoke root v2 alice v3')
 call('catalog '+root+' v3 3 sig',false)
 call(verify+'v3 pack sig 3',false)
 call(verify+'v2 pack sig 3',false)
 writeFileSync(join(cwd,'bad'),readFileSync(join(cwd,'v3'),'utf8').replace('false','true'))
 call(verify+'bad pack sig 3',false)
 writeFileSync(join(cwd,'pack'),'changed')
 call(verify+'v2 pack sig 2',false)
 console.log('All publisher checks passed')
}finally{rmSync(cwd,{recursive:true,force:true})}

