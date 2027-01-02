import {generateKeyPairSync, createPrivateKey, createPublicKey, createHash, sign, verify} from 'node:crypto'
import {readFileSync,writeFileSync,statSync} from 'node:fs'
import {strict as assert} from 'node:assert'
const read = f => readFileSync(f)
const json = f => {assert(statSync(f).size <= 1048576,'Metadata too large'); return JSON.parse(read(f))}
const save = (f,data) => writeFileSync(f, JSON.stringify(data,null,2)+'\n',{flag:'wx'})
const pub = key => (key.type==='public'?key:createPublicKey(key)).export({format:'der',type:'spki'}).toString('base64')
function decode(str){
  assert(typeof str === 'string')
  const bytes = Buffer.from(str,'base64')
  assert.equal(bytes.toString('base64'),str,'Invalid encoding')
  return bytes
}
function publicKey(str){
  const k = createPublicKey({key:decode(str),format:'der',type:'spki'})
  assert.equal(k.asymmetricKeyType,'ed25519')
  assert.equal(pub(k),str)
  return k
}
function privateKey(f){
  const k = createPrivateKey(read(f))
  assert.equal(k.asymmetricKeyType,'ed25519')
  return k
}
const message = (purpose,...args) => Buffer.from(JSON.stringify(['vesper-v1',purpose,...args]))
const signature = (key,msg) => sign(null,msg,key).toString('base64')
function check(key,msg,sig){
  assert(verify(null,msg,publicKey(key),decode(sig)),'Signature rejected')
}
function handle(id){
  assert(typeof id==='string' && /^[a-z0-9](?:[a-z0-9-]{0,37}[a-z0-9])?$/.test(id)
    && !id.includes('--') && !/^(vesper|official|original|material|admin)/.test(id),'Invalid or reserved GitHub login')
}
function record(r){
  const {id,key,proof}=r
  handle(id)
  check(key,message('register',id,key),proof)
  return {id,key,proof}
}
function registry(f,root){
  const {entries,version,sig}=json(f)
  assert(Number.isSafeInteger(version) && version>0 && Array.isArray(entries))
  check(root,message('registry',version,entries),sig)
  return {entries,version}
}
const digest = f => createHash('sha256').update(read(f)).digest('hex')
const pack = (id,key,f) => message('pack',id,key,digest(f))
function run(cmd,...args){
  const [a,b,c,d,e] = args
  switch(cmd){
    case 'generate': {
      const {privateKey:k}=generateKeyPairSync('ed25519')
      writeFileSync(a,k.export({type:'pkcs8',format:'pem'}),{flag:'wx',mode:0o600})
      console.log(pub(k))
      break
    }
    case 'request': {
      handle(b)
      const k=privateKey(a),key=pub(k)
      save(c,{id:b,key,proof:signature(k,message('register',b,key))})
      break
    }
    case 'init':
      save(b,{entries:[],version:1,sig:signature(privateKey(a),message('registry',1,[]))})
      break
    case 'check-request': {
      const r=record(json(a))
      assert.equal(r.id,b,'GitHub account mismatch')
      console.log('Valid key proof for @'+r.id)
      break
    }
    case 'approve':
    case 'revoke': {
      const k=privateKey(a),root=pub(k)
      const {entries,version}=registry(b,root)
      if(cmd==='approve'){
        const r=record(json(c))
        assert.equal(r.id,e,'GitHub account mismatch')
        assert(r.key!==root && !entries.some(x=>x.id===r.id || x.key===r.key),'Reserved or duplicate account/key')
        entries.push({...r,active:true})
      }else{
        const entry=entries.find(x=>x.id===c && x.active)
        assert(entry,'Unknown active publisher')
        entry.active=false
      }
      save(d,{entries,version:version+1,sig:signature(k,message('registry',version+1,entries))})
      break
    }
    case 'sign': {
      handle(b)
      const k=privateKey(a),key=pub(k)
      save(d,{id:b,key,sha256:digest(c),sig:signature(k,pack(b,key,c))})
      break
    }
    case 'catalog': {
      const {entries,version}=registry(b,a)
      assert(Number.isSafeInteger(Number(c)) && Number(c)>=1 && version>=Number(c),'Stale registry')
      const pins=new Map()
      for(const path of args.slice(3)){
        const {id,key,sha256,sig}=json(path)
        handle(id)
        assert(typeof sha256==='string' && /^[0-9a-f]{64}$/.test(sha256))
        assert(entries.some(x=>x.active && x.id===id && x.key===key),'Unregistered or revoked key')
        check(key,message('pack',id,key,sha256),sig)
        assert(!pins.has(sha256),'Duplicate archive')
        pins.set(sha256,id)
      }
      assert(pins.size<=256,'Too many releases')
      console.log([...pins].map(([hash,id])=>id+'='+hash).join(','))
      break
    }
    case 'verify': {
      const {entries,version}=registry(b,a)
      assert(Number.isSafeInteger(Number(e)) && Number(e)>=1 && version>=Number(e),'Missing minimum version or stale registry')
      const {id,key,sig}=json(d)
      handle(id)
      assert(entries.some(x=>x.active && x.id===id && x.key===key),'Unregistered or revoked key')
      check(key,pack(id,key,c),sig)
      console.log('Registered community publisher @'+id+' | sandbox only | registry '+version)
      break
    }
    default: throw Error('See README.md for supported commands')
  }
}
try {run(...process.argv.slice(2))} catch(err){console.error(err.message);process.exitCode=1}

