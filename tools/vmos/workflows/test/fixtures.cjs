// Only the named UI controls are used. No original screens or phone state.
const assert=require('node:assert/strict')
const base={},abc='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_~'
const load=k=>require('../src/calibration/'+k+'.json')
const common=load('common')
const training={...load('T10Clock'),...load('T10'),...load('CityTimers')}
const blank='0'.repeat(400)
function clock(text) {
 if(!text)return blank
 const samples=load(text.includes('d')?'civic-digits':'training-digits')
 const glyphs=[...text].map(k=>samples[k==='d'?10:Number(k)][0])
 let x=Math.floor((100-glyphs.reduce((a,g)=>a+g[0]+1,-1))/2)
 const out=Buffer.alloc(200)
 for(const [width,...rows] of glyphs){
  rows.forEach((mask,y)=>{
   for(let n=0;n<width;n++)if(mask&(1<<(width-1-n))){
    const i=y*100+x+n;out[i>>3]|=1<<(7-i%8)
   }
  })
  x+=width+1
 }
 return out.toString('hex')
}
function scene(names,group,labels,colors=[],settings={}){
 const pixels='0F'.repeat(12840).split('')
 const refs={...common,...(typeof group==='string'?load(group):group)}
 for(const token of labels.split(' ').filter(Boolean)){
  const [key,dx=0,dy=0]=token.split(':')
  assert(refs[key],key)
  const [x,y,w,,pattern]=refs[key]
  for(let i=0;i<pattern.length;i++){
   pixels[(y+Number(dy)+Math.floor(i/w))*120+x+Number(dx)+i%w]=pattern[i]
  }
 }
 for(const [x,y,c] of colors)for(let dy=-1;dy<=1;dy++)for(let dx=-1;dx<=1;dx++){
  const i=(Math.round(y/6)+dy)*120+Math.round(x/6)+dx
  pixels[i]=abc[c*16+(abc.indexOf(pixels[i])&15)]
 }
 const clocks=(settings.timers||[null,null,null]).map(clock).join('')
 const civic=(settings.civic||[null,null]).map(clock).join('')
 for(const name of names.split(' '))base[name]=[pixels.join(''),clocks,settings.cost||'0.0.0.0.0',settings.nums||'x~x',civic]
}
const town='explore town side ',map='explore glass map ',daily='fold dailyTab '
scene('postDiag petLaunch pawScreen lancerCost lancerTrain scheduled1455',{},'')
scene('afterServer',{},'occupied teleport')
scene('scheduled1426',{},'snow')
scene('scheduled1426b scheduled1455b',{},'greet offline payout offlineOK offlineX',[[253,1026,2],[465,1026,2]])
scene('town rested trekTown restored allCity marksDone',{},town)
scene('start','Daily',town+'missionsIcon')
scene('growth return','Daily','growthTitle growthPair missionsX')
scene('daily','Daily','dailyTitle dailyPair missionsX')
scene('world noMarch postHand closedTundra',{},map)
scene('queues beforeClockPost',{},daily)
scene('city','CityIncome',town+'bubble')
scene('city2','CityIncome',town+'bubble:1')
scene('chest','CityIncome','claim idle max',[[255,924,2],[468,924,2]])
scene('claimed','CityIncome','loot exit')
scene('cooldown','CityIncome','disabled exp')
scene('cleanMap liveWorld gathering gotMeat returnMarch','GatherMeat',map+'march busyBar')
const selected='search centered centerLabel centerWood centerBracket only five slider '
scene('menu2','GatherMeat',selected)
scene('target tile2','GatherMeat',selected+'farm gatherer noneText capacity gather',[[299,629,1]])
scene('search','GatherMeat','search meat meatlabel wood')
scene('meat','GatherMeat','search meat meatlabel wood bracket only min one plus')
scene('squad','GatherMeat','formation ratio meatIcon deploy',[[438,1210,1]])
scene('trekMenu',{...load('Trek'),...load('PetCheck')},daily+'trekTitle freeLabel freeCheck petHeader2 petReady2 petArrow2',[[392,555,2]])
scene('trekResult trekExit','Trek','leftSign rightSign trekBack token')
const supplies='freeHeader freeTimes paidBelow crateX '
scene('trekSupplies trekCheck','Trek',supplies+'greenFree',[[525,597,2],[625,593,2]])
scene('trekClaim','Trek',supplies+'nextSupply blank')
scene('dailyPet','PetCheck',daily+'petHeader petReady petArrow')
scene('petHome','PetCheck','petTitle attempts allyIcon fourLeft chestRim chestCore')
scene('petFirst','PetCheck','levelOne threeHours personal selectPet',[[264,1044,1]])
scene('petChoose petCheck','PetCheck','chooser petList selected startCost costTen',[[257,1003,1],[457,1003,1]])
scene('intelWorld pawBack','Intel',map+'intelBadge paw')
const board='intelTitle refresh max staminaIcon '
const ready=board+'executeEight staminaCost noClaim'
const blue=[[75,1210,1],[312,1212,1]]
scene('intelOpen intelAgain','Intel',ready,blue,{nums:'.11.10.12~.15.14'})
scene('intelEmpty intelStill','Intel',ready,blue,{nums:'.6.10.10~.15.18'})
scene('intelExecute intelEight','Intel',board+'claimEight executeOff',[[406,1212,2],[655,1212,2]])
scene('intelClaimed','Intel','rewardTitle lootExit')
const panel='fold cityTab head research infantry lancer marksman buildHead techHead embassy formation buildArrow techArrow '
const civic={
 sidebar:['2d014548','1d062123'],timers1:['2d011733','1d055308'],timers2:['2d011722','1d055257'],
 timers3:['2d010754','1d054329'],queueCity:['2d013013','1d060548'],cityBefore:['2d012854','1d060429'],
 sidebarNext:['2d012145','1d055720'],bothClaimed:['2d012037','1d055612'],currentPanel:['2d010300','1d053835'],
 cityClockPost:['2d003205','1d050740'],lastPanel:['2d002725','1d050300']
}
for(const [key,durations] of Object.entries(civic)){
 const labels=key==='sidebarNext'?'arrow:0:-12 arrow completed:0:12 green:0:12':
     key==='bothClaimed'?'arrow:0:-12 arrow arrow:0:12 idle':
     key==='cityBefore'?'arrow:0:-12 completed green':'arrow:0:-12 arrow arrow:0:12'
 const colors=key==='sidebarNext'?[[391,705,2]]:key==='cityBefore'?[[391,633,2]]:[]
 const timers=key==='timers1'?['020200','090500','100700']:
  key==='timers2'?['020149','090449','100649']:['010101','010202','010303']
 scene(key,training,panel+labels,colors,{timers,civic:durations})
}
scene('marksBubble marksBubble2',training,town+'campM bubbleM')
scene('marksIdle',training,town+'campM details hand markedButton upgrade')
scene('lancerCamp',training,town+'campL details helmet campButton upgrade')
for(const [letter,keys,busy] of [['L','lancerForm lancerReady','lancerStarted'],['M','marksPreview marksPreview2','marksStarted'],['I','','infantryTab']]){
 const title='fc back title'+letter+' active'+letter+' tier'+letter+' xActive xBadge '
 if(keys)scene(keys,training,title+'coalCost ironCost meatCost woodCost maxBatch number trainLabel trainClock yellowFinish',
  [[402,1116,1],[650,1115,1]],{cost:'0.260.290.300.320'})
 scene(busy,training,title+'speedLabel cancelRed timeLeft')
}
scene('marksTab',training,'activeM back titleM fc')
module.exports=base
