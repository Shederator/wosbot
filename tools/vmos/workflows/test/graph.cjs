// Local interpreter for the exact subset of VMOS cards that these imports use.
// Only explicitly enumerated synthetic results are allowed. ADB is never run.
const {assert,prepare,compile}=require('./util')
const fs=require('fs'),start=1796647924
function run(name,frames,options={}){
 const probe=name==='RuntimeCheck'
 const template=probe?{data:JSON.parse(fs.readFileSync('flows/'+name+'.json'))}:prepare(name)
 const v={},taps=[],logs=[],notices=[],offers=[]
 let n=0,finished=false,now=start,clock=options.clock||'NONE',opened=false,checks=0
 function subst(s){
  return s.replace(/\$\{([A-Za-z0-9_]+)\}/g,(orig,key)=>{
   assert(key in v,'missing '+key)
   return String(v[key])
  })
 }
 function adb(c){
  const script=subst(c.content)
  switch(c.variable){
   case 'result':
    assert(script.includes("case '1234567890.60'"))
    assert(!/input tap|https|openApp|cmd activity/.test(script))
    return 'INTERPOLATION_OK'
   case 'surface':return options.surface||'GAME'
   case 'dueStatus':return options.due?.[checks++]||'DUE'
   case 'offerResult':
    offers.push(c.description)
    return options.offers?.[offers.length-1]||'ABSENT'
   case 'pixels':{
    assert(n<frames.length,'No fresh frame '+n+' for '+name)
    let f=frames[n++]
    return template.ctx(f,v.stage,now,clock).pixels
   }
   case 'foreground':return 'READY '+(now+1)
   case 'sent':{
    assert.deepEqual(['stamp','x','y'].map(s=>script.split('\n').find(line=>line.startsWith(s+'=')).split("'")[1]),[String(now),String(v.x),String(v.y)])
    if(options.noFocus)return 'NOT_FOREGROUND'
    taps.push([v.x,v.y]);return 'SENT'
   }
   case 'clockResult':{
    assert(script.includes("write_clock '"+v.packet+"' '"+clock+"'"))
    assert.equal(v.found,0)
    if(options.busy)return 'CLOCK_BUSY'
    clock=v.packet;return 'SAVED '+clock
   }
   case 'receipt':
    assert(script.includes('-H @receiver.auth')&&script.includes('--data-binary @deadlines'))
    assert.equal(clock,v.packet)
    notices.push(clock);return 'SAVED_ONLY'
   default:throw Error('unknown command variable '+c.variable)
  }
 }
 function play(list){
  for(let node of list){
   const c=node.config
   if(finished)return
   switch(node.type){
    case 'ifElse':{
     let branch=c.conditionV3.some(group=>group.every(k=>k.relation==='equal'&&String(v[k.useVariable])===k.result))
     play(branch?c.children:c.other)
     break
    }
    case 'script':{
     const inputs=Object.fromEntries(c.injectVariables.map(k=>{assert(k in v,'undefined input '+k);return [k,v[k]]}))
     const r=compile(c.script)(options.ctx?{[options.ctx]:inputs}:inputs)
     for(const map of c.variableMap){assert(map.value in r,'missing '+map.value);v[map.variable]=r[map.value]}
     break
    }
    case 'openApp':assert.equal(c.packgename,'com.gof.global');opened=true;break
    case 'executeADB':v[c.variable]=adb(c);break
    case 'log':logs.push(subst(c.message));break
    case 'waitTime':break
    case 'endTask':finished=true;break
    case 'forDuration':
     for(let iteration=0;iteration<30&&!finished;iteration++){
      play(c.children);now+=frames[n-1]==='timers1'?11:6
     }
     assert(finished);break
    default:throw Error('unsupported action '+node.type)
   }
  }
 }
 play(template.data.contents)
 return {v,n,taps,logs,offers,notices,clock,opened}
}
let probe=run('RuntimeCheck',[])
assert.equal(probe.v.passed,'YES')
const timers=['postHand','start','queues','timers1','timers2','timers3','rested']
for(let ctx of [null,'vars','variables']){
 let r=run('T10Clock',timers,{ctx,offers:['OFFER_GONE INFANTRY']})
 assert.equal(r.v.reason,'VERIFIED_DEADLINES')
 assert(r.offers[0].endsWith('Action'))
 assert(r.offers.slice(1).every(x=>x.endsWith('Check')))
 assert.equal(r.notices.length,1)
 assert.deepEqual(r.taps,[[648,1210],[16,548],[73,269],[464,548]])
 assert(!r.opened)
 assert(r.logs.includes('VMOS deadlines SAVED_ONLY'))
}
let started=run('T10Clock',['postDiag'],{surface:'HOME'})
assert(started.opened&&started.taps.length===0)
let other=run('T10Clock',['postDiag'],{surface:'STOP'})
assert(!other.opened&&other.taps.length===0)
assert.throws(()=>run('T10Clock',['start'],{noFocus:true}),/guard/)
assert.throws(()=>run('T10Clock',timers,{busy:true}),/commit/)
assert.throws(()=>run('Daily',['start'],{offers:['STOP_WINDOW']}),/Offer/)
assert.throws(()=>run('Daily',['start','growth'],{offers:['OFFER_GONE INFANTRY','OFFER_GONE INFANTRY']}),/Offer/)
let due=[start-300,start+5600,86,start+7000,122,start-130,120]
let trained=run('T10',['postHand','start','queues','sidebarNext','sidebarNext','marksBubble','marksBubble2','marksDone','bothClaimed','marksIdle','marksPreview','marksPreview2','marksStarted','allCity','timers1','timers2','timers3','rested'],{clock:due.join('.')})
assert.equal(trained.v.reason,'VERIFIED_DEADLINES')
assert.equal(trained.notices.length,1)
assert.equal(trained.taps.filter(([x,y])=>x===455&&y===1107).length,1)
assert(!trained.taps.some(([x,y])=>x<320&&y>1070))
let held=run('T10',[],{due:['WAIT','WAIT','NOT_DUE'],surface:'HOME'})
assert(!held.opened&&held.taps.length===0&&held.logs.includes('T10 preflight NOT_DUE'))
let early=run('T10',['start'],{clock:trained.clock.replace(/^\d+/,String(start))})
assert.equal(early.v.reason,'NOT_DUE')
assert.equal(early.taps.length,0)
const got=run('Intel',['start','intelWorld','intelOpen','intelAgain','intelExecute','intelEight','intelClaimed','intelEmpty','pawBack'])
assert.equal(got.v.reason,'WORLD_VERIFIED')
assert.deepEqual(got.taps,[[648,1210],[664,864],[184,1206],[535,1206],[361,1183],[41,39]])
assert.equal(run('Daily',['afterServer']).taps.length,0)
assert.equal(run('Daily',['growth','daily','town']).v.reason,'CITY_VERIFIED')
const welcome=run('Daily',['scheduled1426','scheduled1426b','scheduled1426b','start','growth','daily','town'],{surface:'HOME',offers:['ABSENT','OFFER_GONE INFANTRY']})
assert.equal(welcome.v.reason,'CITY_VERIFIED')
assert.deepEqual(welcome.taps[0],[360,1025])
assert(welcome.opened)
assert.equal(run('PetCheck',['trekMenu','petHome','petHome','petFirst','petChoose','petCheck']).v.reason,'READY_10_NO_START')
assert.equal(run('Trek',['trekMenu','trekResult','trekSupplies','trekCheck','trekClaim','trekExit','trekTown']).v.reason,'CITY_VERIFIED')
const civic=run('CityTimers',['timers1','timers2','rested'])
assert.equal(civic.v.reason,'CITY_VERIFIED')
assert.deepEqual(civic.taps,[[464,548]])
assert(civic.logs.some(line=>line.includes('UTC_EMBASSY_1796825377_DEFENSIVE_FORMATIONS_V_1796755512')))
assert(!civic.notices.length&&civic.clock==='NONE')
const changed=run('CityTimers',['timers1','timers3','rested'])
assert.equal(changed.v.reason,'NO_TIMER_UPDATE')
assert(!changed.logs.some(line=>line.includes('UTC_EMBASSY_')))
const chest=run('CityIncome',['world','city','city2','chest','chest','claimed','cooldown','town'])
assert.equal(chest.v.reason,'CITY_VERIFIED')
assert.deepEqual(chest.taps,[[650,1215],[408,228],[360,924],[360,1183],[40,40]])
const farm=run('GatherMeat',['town','world','noMarch','menu2','tile2','tile2','squad','squad','gathering','gotMeat'])
assert.equal(farm.v.reason,'MARCH_VERIFIED')
assert.deepEqual(farm.taps,[[652,1210],[44,875],[360,1213],[358,628],[553,1214]])
assert.deepEqual(run('GatherMeat',['world','returnMarch']).taps,[])
assert.deepEqual(run('GatherMeat',['afterServer']).taps,[])
console.log('All ten VMOS card graphs passed local simulation. No device actions or network calls.')
