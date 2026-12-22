// Replays the actual generated cards. No VMOS API, real input, or network.
const fs=require('node:fs'),{prepare,base,assert,compile}=require('./util')
const {decode,plan}=require('../src/clock-test.cjs')
const target=1796647924
function packet(i){
 const a=[target-300,target+5600,86,target+7000,122,target+7200,188]
 if(i!==undefined){a[2*i+1]=target-130;a[2*i+2]=120}
 return a.join('.')
}
const tests=[]
function test(name,fn){tests.push([name,fn])}
const all=Object.fromEntries(fs.readdirSync('flows').filter(n=>/^(T10|T10Clock|Trek|Intel|PetCheck|Daily|Pet|CityTimers|CityIncome|GatherMeat)\.json$/.test(n)).map(n=>[n.slice(0,-5),prepare(n.slice(0,-5))]))
function play(name,steps,raw='NONE',stage='start',n=target){
 const seq=[]
 for(const [key,want,x,y] of steps){
  let r=all[name].run(key,stage,n,raw)
  const why=[name,key,stage,r.reason].join(' ')
  assert.equal(r.reason,want,why)
  if(x!=null)assert.deepEqual([r.x,r.y],[x,y],why)
  else assert.equal(r.found,0,why)
  if(r.write)raw=r.packet
  stage=r.stage;n+=key==='timers1'?11:6
  seq.push(r)
 }
 return {seq,raw,stage}
}
function flatten(nodes){return nodes.flatMap(n=>[n,...flatten(n.config.children||[]),...flatten(n.config.other||[])])}
const train=all.T10,clock=all.T10Clock
for(const [name,cards] of Object.entries(all)){
 test(name+' graph checks',()=>{
  const nodes=flatten(cards.data.contents)
  assert.equal(new Set(nodes.map(node=>node.position.x+','+node.position.y)).size,nodes.length)
  for (const n of nodes){
   if(n.type==='script'){
    assert(Buffer.byteLength(n.config.script)<=10000)
    compile(n.config.script)
    assert(!/new Function|eval\s*\(/.test(n.config.script))
   }
   if(n.type==='openApp')assert.equal(n.config.packgename,'com.gof.global')
   assert.notEqual(n.type,'clickXY')
  }
  const adbs=nodes.filter(n=>n.type==='executeADB').map(n=>n.config)
  assert(adbs.some(n=>n.description==='DismissOffer v3 Check'))
  assert(adbs.some(n=>n.description==='DismissOffer v3 Action'))
  assert.equal(adbs.filter(n=>/input tap/.test(n.content)&&n.variable==='sent').length,1)
  assert(adbs.find(n=>n.variable==='sent').content.includes('mCurrentFocus'))
  assert.equal(adbs.filter(n=>n.variable==='receipt').length,name.startsWith('T10')?1:0)
  assert(!/Bearer [a-f0-9]{64}|secret_key|access_key|BEGIN PRIVATE KEY/.test(JSON.stringify(cards.data)))
 })
 test(name+' stale, foreground, offer, other app, tile and malformed negatives',()=>{
  const raw=packet(2)
  for(const key of ['afterServer','petLaunch','postDiag','pawScreen','lancerCost','lancerTrain']){
    let r=cards.run(key,'start',target,raw)
    assert.equal(r.found,0,key);assert.equal(r.write,0,key)
  }
  const ctx=cards.ctx('start','start',target,raw)
  for(let foreground of ['BACKGROUND','READY','READY N/A','READY '+(target-1),'READY '+(target+5)]){
   let r=cards.main({...ctx,foreground})
   assert.equal(r.reason,'INVALID_FRAME')
   assert.equal(r.found,0)
  }
  for(let pixels of ['INVALID','SIZE','BACKGROUND','',ctx.pixels.slice(0,-2),ctx.pixels.replace('720','900'),ctx.pixels.replace('1280','1600')]){
   const r=cards.main({...ctx,pixels})
   assert.equal(r.found,0);assert.equal(r.write,0)
  }
 })
 test(name+' input bounds across all saved frames',()=>{
  for(const key of Object.keys(base)){
   let r=cards.run(key,'start',target,packet(2))
   if(r.found){
    assert(Number.isInteger(r.x)&&r.x>=5&&r.x<=715,key)
    assert(Number.isInteger(r.y)&&r.y>=5&&r.y<=1275,key)
    assert.equal(r.frameAt,String(target))
    assert(!/EXECUTE_EIGHT_ONCE|CLAIM_EIGHT|TRAIN_857|CLAIM_FREE_10|COLLECT$|CLAIM_EARNED|START_10/.test(r.reason),key)
   }
  }
 })
 test(name+' earned offline income requires two matches and is not repeated',()=>{
   play(name,[['scheduled1426','WAIT_STARTUP'],['scheduled1426b','VERIFY_OFFLINE'],['scheduled1426b','CLAIM_OFFLINE',360,1025],['scheduled1426b','STOP_WELCOME']],packet(2))
   play(name,[['scheduled1426b','VERIFY_OFFLINE'],['petLaunch','WELCOME_CHANGED']],packet(2))
   let matches=Object.keys(base).filter(k=>cards.run(k,'start',target,packet(2)).reason==='VERIFY_OFFLINE')
   assert(matches.includes('scheduled1426b')&&matches.includes('scheduled1455b'))
   assert(matches.every(k=>/^scheduled[0-9]{4}b$/.test(k)))
   assert.equal(cards.run('scheduled1455','start',target,packet(2)).found,0)
   play(name,[['scheduled1455b','VERIFY_OFFLINE'],['scheduled1455b','CLAIM_OFFLINE',360,1025]],packet(2))
   play(name,[['scheduled1455b','VERIFY_OFFLINE'],['scheduled1455','WELCOME_CHANGED']],packet(2))
 })
}
test('CityTimers reads both verified rows, including the days',()=>{
 const samples={sidebar:[2014548,1062123],timers1:[2011733,1055308],timers2:[2011722,1055257],timers3:[2010754,1054329],
 queueCity:[2013013,1060548],cityBefore:[2012854,1060429],sidebarNext:[2012145,1055720],bothClaimed:[2012037,1055612],
 currentPanel:[2010300,1053835],cityClockPost:[2003205,1050740],lastPanel:[2002725,1050300]}
 const sec=k=>Math.floor(k/1000000)*86400+Math.floor(k/10000)%100*3600+Math.floor(k/100)%100*60+k%100
 for(let [name,values] of Object.entries(samples)){
   let r=all.CityTimers.run(name)
   assert.equal(r.stage,['again',target,...values.map(v=>target+sec(v))].join('/'),name)
   assert.equal(r.write+r.found,0)
 }
})
test('CityTimers checks independent fresh reads and only closes the panel',()=>{
 const c=all.CityTimers,stage=c.run('timers1').stage
 const r=c.run('timers2',stage,target+11)
 assert.deepEqual([r.reason,r.x,r.y,r.write],['UTC_EMBASSY_1796825377_DEFENSIVE_FORMATIONS_V_1796755512',464,548,0])
 for(let [k,n,s] of [['timers3',11],['timers1',0],['timers2',46],['timers2',11,'again/X/0/bad']]){
  const bad=c.run(k,s||stage,target+n)
  assert.deepEqual([bad.reason,bad.x,bad.y,bad.write],['DURATION_CHANGED',464,548,0])
 }
 assert.equal(c.run('timers2','exit').reason,'PANEL_NOT_CLOSED')
 assert.equal(c.run('scheduled1426b',stage,target+11).found,0)
 const blank=c.ctx('timers1','start',target,'NONE')
 blank.pixels=blank.pixels.replace(base.timers1[4],'0'.repeat(800))
 assert.equal(c.main(blank).reason,'UNREADABLE_DURATIONS')
})
test('City income checks a stable bubble and full nine-hour chest',()=>{
 play('CityIncome',[['world','ENTER_CITY',650,1215],['city','VERIFY_IDLE_CHEST'],['city2','OPEN_IDLE',408,228],
   ['chest','VERIFY_FREE_CLAIM'],['chest','CLAIM_IDLE',360,924],['claimed','COLLECTED',360,1183],
   ['cooldown','RETURN_CITY',40,40],['town','CITY_VERIFIED']])
 play('CityIncome',[['city','VERIFY_IDLE_CHEST'],['restored','NO_READY_CHEST_VISIBLE']])
 play('CityIncome',[['cooldown','COOLDOWN',40,40],['town','CITY_VERIFIED']])
 const a=all.CityIncome
 assert.equal(a.run('city2','bubble:56:32').reason,'CHEST_MOVED')
 assert(!a.run('cooldown','confirm').found)
 assert(!a.run('chest','rewards').found)
 assert.deepEqual(Object.keys(base).filter(k=>a.run(k).reason==='VERIFY_IDLE_CHEST'),['city','city2'])
})
test('Gather meat accepts only a full free farm and matching formation',()=>{
 const sequence=[['town','OPEN_WILDERNESS',652,1210],['world','RECHECK_MARCHES'],['noMarch','OPEN_SEARCH',44,875],
 ['menu2','SEARCH_LEVEL_5',360,1213],['tile2','VERIFY_FREE_TILE'],['tile2','GATHER_MEAT',358,628],
 ['squad','CHECK_MEAT_FORMATION'],['squad','SEND_ONE_MARCH',553,1214],['gathering','RECHECK_MARCH_INDICATOR'],['gotMeat','MARCH_VERIFIED']]
 play('GatherMeat',sequence)
 play('GatherMeat',sequence.slice(0,2).concat([['returnMarch','MARCH_BUSY']]))
 play('GatherMeat',sequence.slice(0,5).concat([['afterServer','UNSAFE_TILE_MENU']]))
 play('GatherMeat',sequence.slice(0,7).concat([['world','NO_SAFE_DEPLOY']]))
 play('GatherMeat',sequence.slice(0,8).concat([['squad','DEPLOY_UNCONFIRMED']]))
 play('GatherMeat',sequence.slice(0,9).concat([['world','DEPLOY_UNCONFIRMED']]))
 play('GatherMeat',sequence.slice(0,3).concat([['search','SELECT_MEAT',402,904],['meat','LEVEL_UP',486,1054]]))
 for(let k of ['cleanMap','liveWorld','gotMeat','gathering','returnMarch'])assert.equal(all.GatherMeat.run(k).reason,'MARCH_BUSY')
 const a=all.GatherMeat
 for(let k of Object.keys(base)){
   if(a.run(k,'verifyTile').found)assert(['tile2','target'].includes(k),k)
   if(a.run(k,'verifySquad').found)assert.equal(k,'squad',k)
 }
})
test('A changed unoccupied label is refused even if Gather still matches',()=>{
 const a=all.GatherMeat,ctx=a.ctx('tile2','verifyTile',target,'NONE')
 const [x,y,w,t,q]=a.inspect(ctx).m.noneText
 const pixels=base.tile2[0].split('')
 for(let i=0;i<q.length;i++)pixels[(y+Math.floor(i/w))*120+x+(i%w)]='0'
 const bad=a.main({...ctx,pixels:ctx.pixels.replace(base.tile2[0],pixels.join(''))})
 assert.equal(bad.reason,'NO_SAFE_FARM')
 assert.equal(bad.found,0)
})
test('Growth first, no ring or exploration',()=>play('Daily',[
 ['closedTundra','ENTER_CITY',648,1210],['start','OPEN_MISSIONS',43,1049],['growth','OPEN_DAILY',476,1134],
 ['daily','CLOSE_MISSIONS',687,122],['rested','CITY_VERIFIED']]))
test('Synthetic green claim and unchanged reward button stop',()=>{
 const d=all.Daily,ctx=d.ctx('daily','start',target,'NONE')
 const [x,y,w,t,mask]=d.inspect(ctx).m.claimText
 const grid=base.daily[0].split(''),abc='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_~'
 for(let i=0;i<mask.length;i++)grid[(y+Math.floor(i/w))*120+x+i%w]=abc[32+abc.indexOf(mask[i])]
 for(let col of [90,108])for(let j=95;j<=97;j++)for(let i=col-1;i<=col+1;i++)grid[j*120+i]=abc[32+(abc.indexOf(grid[j*120+i])&15)]
 base.simulatedClaim=[grid.join(''),...base.daily.slice(1)]
 try{
  play('Daily',[['simulatedClaim','VERIFY_EARNED'],['simulatedClaim','CLAIM_EARNED',596,578],['simulatedClaim','NO_REPEAT_CLAIM']])
  play('Daily',[['simulatedClaim','VERIFY_EARNED'],['daily','CLAIM_CHANGED']])
 }finally{delete base.simulatedClaim}
})
test('Daily first and stuck guard',()=>{
 play('Daily',[['daily','OPEN_GROWTH',243,1134],['return','CLOSE_MISSIONS',687,122],['town','CITY_VERIFIED']])
 play('Daily',[['growth','OPEN_DAILY',476,1134],['growth','TAB_UNCHANGED']])
 assert(!/HAND|RING|BOMB|OCCUPY/.test(all.Daily.src))
})
test('Trek verified free action and cooldown',()=>{
 play('Trek',[['postHand','ENTER_CITY',648,1213],['start','OPEN_SIDEBAR',15,549],['queueCity','OPEN_DAILY',364,270],
 ['trekMenu','OPEN_FREE_TREK',405,558],['trekResult','INSPECT_TREK',536,39],['trekSupplies','VERIFY_FREE_10'],
 ['trekCheck','CLAIM_FREE_10',574,594],['trekClaim','NEXT_SUPPLY_CONFIRMED',692,435],
 ['trekExit','BACK_TO_CITY',41,39],['trekTown','CITY_VERIFIED']])
 play('Trek',[['beforeClockPost','NO_FREE_ROW',464,550],['trekTown','CITY_VERIFIED']])
 play('Trek',[['trekClaim','COOLDOWN',692,435]],'NONE','supply')
 play('Trek',[['trekCheck','NO_RECEIPT_NO_REPEAT']],'NONE','claimed')
})
test('Intel one batch only, positive receipt and exit',()=>play('Intel',[
 ['start','ENTER_WILDERNESS',648,1210],['intelWorld','OPEN_INTEL',664,864],
 ['intelOpen','VERIFY_EIGHT_STAMINA_ONLY'],['intelAgain','EXECUTE_EIGHT_ONCE',184,1206],
 ['intelExecute','RECHECK_EIGHT_EARNED'],['intelEight','CLAIM_EIGHT',535,1206],
 ['intelClaimed','INTEL_REWARDS_VERIFIED',361,1183],['intelEmpty','EXIT_INTEL',41,39],['pawBack','WORLD_VERIFIED']]))
test('Intel price, duplicate and balance guards',()=>{
 play('Intel',[['intelEmpty','VERIFY_EIGHT_STAMINA_ONLY'],['intelStill','EXECUTE_EIGHT_ONCE',184,1206],
 ['intelOpen','BATCH_UNCONFIRMED_NO_REPEAT']])
 play('Intel',[['intelOpen','VERIFY_EIGHT_STAMINA_ONLY'],['intelStill','PRICE_OR_BALANCE_CHANGED']])
 const x=all.Intel.ctx('intelOpen','start',target,'NONE')
 for(let r of ['.6.12~.12.12','.10.11.12~.12.12.12','x~x','..~..']){
  let p=x.pixels.replace(base.intelOpen[3],r)
  const z=all.Intel.main({...x,pixels:p})
  assert.equal(z.reason,'SKIP_UNVERIFIED_STAMINA_OR_COUNT')
  assert.deepEqual([z.x,z.y],[41,39])
 }
})
test('Pet scout checks two sidebar positions, stops before cost',()=>{
 play('PetCheck',[['start','OPEN_SIDEBAR',14,548],['queueCity','OPEN_DAILY',364,270],['dailyPet','OPEN_PET_ADVENTURE',405,601],
 ['petHome','VERIFY_SPOT'],['petHome','INSPECT_TREASURE',552,246],['petFirst','VIEW_SELECTED_PET',357,1046],
 ['petChoose','VERIFY_TEN_STAMINA'],['petCheck','READY_10_NO_START']])
 play('PetCheck',[['trekMenu','OPEN_PET_ADVENTURE',405,674]])
 play('PetCheck',[['petHome','SPOT_MOVED']],'NONE','spot:12:12')
})
test('T10 confirmed marksman sequence, one fresh batch and receipt',()=>{
 let result=play('T10',[['postHand','ENTER_CITY',648,1210],['start','OPEN_SIDEBAR',16,548],['queues','CITY_TAB',73,269],
 ['sidebarNext','MARKSMAN_CHECK_READY_2'],['sidebarNext','MARKSMAN_LOCATE_COMPLETION',404,706],
 ['marksBubble','MARKSMAN_VERIFY_COMPLETION'],['marksBubble2','MARKSMAN_COLLECT',359,574],
 ['marksDone','MARKSMAN_RECHECK_COLLECTION',16,548],['bothClaimed','MARKSMAN_IDLE_CONFIRMED',404,706],
 ['marksIdle','MARKSMAN_INSPECT_TRAINING',482,852],['marksPreview','MARKSMAN_VERIFY_ORDINARY_COST'],
 ['marksPreview2','MARKSMAN_TRAIN_857_T10',455,1107],['marksStarted','MARKSMAN_RUNNING_VERIFIED',40,40],
 ['allCity','MARKSMAN_READ_NEW_TIMER',16,548],['timers1','CHECK_CLOCK']],packet(2))
 let r=train.run('timers2',result.stage,target+95,result.raw)
 assert.equal(r.write,1);assert.equal(r.previous,packet(2))
 assert.equal(r.found,0)
 const close=train.run('timers2',r.stage,target+101,r.packet)
 assert.equal(close.reason,'CLOSE_AFTER_RECEIPT')
 assert.equal(train.run('rested',close.stage,target+107,r.packet).reason,'VERIFIED_DEADLINES')
 assert.equal(train.run('timers2',r.stage,target+101,packet(2)).reason,'SAVE_OR_VIEW_UNCONFIRMED')
})
test('T10 Lancer form and detached form refusal',()=>{
 const tag=':1:'+(target-10)
 play('T10',[['lancerCamp','LANCER_INSPECT_TRAINING',482,852],['lancerForm','LANCER_VERIFY_ORDINARY_COST'],
 ['lancerReady','LANCER_TRAIN_857_T10',455,1107],['lancerStarted','LANCER_RUNNING_VERIFIED',40,40]],packet(1),'camp'+tag)
 for(let k of ['lancerForm','lancerReady','marksPreview','marksTab','marksStarted','infantryTab']){
  assert.equal(train.run(k,'start',target,packet(1)).found,0)
 }
 play('T10',[['lancerReady','START_UNCONFIRMED_NEVER_RETRY']],packet(1),'receipt'+tag)
 play('T10',[['lancerStarted','LANCER_ALREADY_TRAINING',40,40]],packet(1),'form'+tag)
 play('T10',[['marksPreview','T10_NOT_SELECTED']],packet(1),'form'+tag)
})
test('A missing camp reference never blocks an independently due camp',()=>{
 const {m}=train.inspect(train.ctx('cityBefore','start',target,packet(0)))
 if(m.campI&&m.bubbleI)return
 assert.equal(train.run('cityBefore','start',target,packet(0)).reason,'CAMP_REFERENCE_REQUIRED')
 const v=packet(1).split('.');v[1]=target-520
 assert.equal(train.run('cityBefore','start',target,v.join('.')).reason,'LANCER_CHECK_READY_2')
})
test('T10 no cost on red funds, changed form or untrusted queue',()=>{
 const x=train.ctx('marksPreview','confirm:2:'+(target-10),target,packet(2))
 for(let price of ['1.250.250.250.250','0.0.400.400.400','BAD','0.400.400.400.1']){
  let r=train.main({...x,pixels:x.pixels.replace(base.marksPreview[2]+'_',price+'_')})
  assert.equal(r.reason,'MARKSMAN_COST_OR_LAYOUT_UNVERIFIED')
  assert.deepEqual([r.x,r.y],[40,40])
 }
 for(let value of ['NONE','invalid',packet(2).replace('.120','.299'),packet(2).replace(String(target-300),String(target-5401)),packet(2).replace(String(target-300),String(target+3)),packet()]){
  let r=train.run('marksPreview','confirm:2:'+(target-10),target,value)
  assert.equal(r.found,0);assert.equal(r.write,0)
 }
 assert.equal(train.run('marksPreview','confirm:1:'+(target-10),target,packet(2)).reason,'CLOCK_CHANGED')
})
test('Empty or corrupt time bands are refused',()=>{
 assert.equal(decode('f'.repeat(400)),-1)
 assert.equal(decode('0'.repeat(400)),-1)
})
test('No clock update on malformed or inconsistent timing samples',()=>{
 const first=clock.run('timers1','start',target,'NONE')
 assert.equal(first.write,0)
 assert.equal(clock.run('timers1',first.stage,target,'NONE').reason,'STALE_TIMER_SAMPLE')
 assert.equal(clock.run('timers2',first.stage,target+50,'NONE').reason,'STALE_TIMER_SAMPLE')
 assert.equal(clock.run('timers3',first.stage,target+10,'NONE').write,0)
 const second=clock.run('timers2',first.stage,target+11,'NONE')
 assert.equal(second.write,1)
 assert.equal(clock.run('timers2',first.stage,target+11,'11.not.an.entry').write,0)
 const x=clock.ctx('timers2',first.stage,target+11,'NONE')
 assert.equal(clock.main({...x,pixels:x.pixels.replace(base.timers2[1],'0'.repeat(1200))}).write,0)
})
test('After a long shutdown a freshly confirmed completed or idle row gets a full delay',()=>{
 const now=target+172800
 for(let ready of [-2,-3]){
   const rows=[ready,now+3600,now+5100]
   const result=plan(packet(),rows,rows,now,()=>.5)
   assert.equal(result.due[0],now+150)
   assert.deepEqual(plan(result.packet,rows,rows,now+25,()=>.2).due,result.due)
   assert.equal(plan(packet(),rows,[-1,...rows.slice(1)],now,()=>.4),null)
 }
})
test('All 3 timers stable and spaced within 1 to 4 minutes',()=>{
 const input=[target+1800,target+1800,target+1800]
 for(let j=0;j<150;j++){
  const end=j===0?input:[0,1,2].map(i=>target+1800+(j*(i+5)*19)%333)
  const p=plan('NONE',end,end,target,()=>j/150)
  const starts=[...p.due].sort((a,b)=>a-b)
  assert(starts[1]-starts[0]>=90&&starts[2]-starts[1]>=90)
  p.due.forEach((x,i)=>assert(x-end[i]>=60&&x-end[i]<=240))
  const again=plan(p.packet,end,end,target+10,()=>.95)
  assert.deepEqual(p.due,again.due)
 }
 assert.equal(plan('NONE',input,[input[0],-1,input[2]],target,Math.random),null)
 assert.equal(plan('NONE',input,[input[0],input[1],input[2]+4],target,Math.random),null)
})
let count=0
for(const [k,fn] of tests){try{fn();count++}catch(e){console.error(k,e.message.slice(0,300),e.stack.split('\n').find(x=>x.includes('replay.cjs')));process.exitCode=1}}
console.log(count+'/'+tests.length+' tests,'+Object.keys(base).length+' test layouts, '+Object.keys(all).length+' game workflows.')
