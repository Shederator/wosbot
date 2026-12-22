// All planning dates use UTC. A day is exactly 86,400 seconds.
function model(plan){
 const day=86400000,start=Date.parse(plan.first+'T00:00:00Z')
 const names=['Infantry','Lancer','Marksman']
 const iso=n=>new Date(start+day*n).toISOString().slice(0,10)
 const number=k=>Math.round((Date.parse(k+'T00:00:00Z')-start)/day)
 const validDate=d=>typeof d==='string'&&/^\d{4}-\d\d-\d\d$/.test(d)&&Number.isFinite(number(d))&&iso(number(d))===d
 const checkDate=d=>validDate(d)&&number(d)>=0&&number(d)<=89
 const events=[]
 const dates=[
  [0,'Mobilization','Check the live mission rules. Do not buy anything automatically.'],
  [5,'Canyon Clash','Confirm legion and time. Aim for 120,000 merit.'],
  [6,'Foundry 1','Confirm legion and time. Aim for 180,000 points.'],
  [7,'SvS preparation','Read all five live chest targets. Log each reward once.'],
  [12,'SvS battle','Review the hospital, healing budget and permanent losses after recovery.'],
  [14,'Alliance Showdown','Check personal and alliance requirements in game.'],
  [20,'Foundry 2','Aim for 180,000 points. Claim the earned currency.'],
  [21,'King of Icefield','Check today’s rules. Keep speedups and stored items off.'],
  [26,'Sunfire','Claim earned charm materials. Deduct drops before reviewing future needs.']
 ]
 for(let cycle=0;cycle<3;cycle++)for(const [offset,name,tip] of dates){
  events.push({date:iso(cycle*28+offset),day:cycle*28+offset,name,tip,cycle:cycle+1})
 }
 function eventStatus(d) {
  const n=number(d),idx=n%28,cycle=Math.floor(n/28)+1
  const current=events.find(e=>e.day===n), next=events.find(e=>e.day>n)
  if(n>=84)return {name:'Final six days',tip:'Include only payouts received by 20 March.',cycle:0}
  if(idx>=14&&idx<=19){
   let points=idx<18?125000:187500
   return {name:'Alliance Showdown',tip:'Day '+(idx-13)+' target is '+points.toLocaleString('en-US')+' points. Confirm eligibility in game.',points,cycle,next}
  }
  if(idx>=7&&idx<=11)return {name:'SvS preparation',tip:'Read the live panel. The example for day '+(idx-6)+' is '+[200,270,300,300,250][idx-7]+'k points.',cycle,next}
  return {name:current?.name||'Routine claims',tip:current?.tip||'Check the live calendar for Bear Hunt and Officer Project.',cycle,next}
 }
 function period(date){const n=number(date);return n>89?-1:Math.max(0,Math.floor(n/30))}
 function budget(entries,d){
  const p=period(d),month=d.slice(0,7)
  const spending=entries.filter(r=>r.kind==='Spend')
  const periods=[0,1,2].map(i=>spending.filter(r=>period(r.date)===i).reduce((a,b)=>a+b.cents,0))
  const calendar=spending.filter(r=>r.date.startsWith(month)).reduce((a,b)=>a+b.cents,0)
  return {periods,p,calendar,remaining:30000-Math.max(calendar,periods[p])}
 }
 function totals(entries,d) {
  const rows=entries.filter(r=>checkDate(r.date)&&r.date<=d)
  const sum=(k,a=rows)=>a.reduce((s,r)=>s+(r[k]||0),0)
  const troops=names.map((name,i)=>sum('troops',rows.filter(r=>r.camp===i)))
  const power=rows.filter(x=>x.kind==='Power').sort((a,b)=>a.date.localeCompare(b.date)).at(-1)
  const bears=rows.filter(r=>r.kind==='Bear Hunt')
  const grossRows=rows.filter(r=>['Bear Hunt','Showdown','SvS','Foundry','Canyon','Officer'].includes(r.kind))
  const metrics=a=>Object.fromEntries(['fc','minutes','gems','stones','shards','missions','supply'].map(k=>[k,sum(k,a)]))
  return {troops,net:troops.reduce((a,b)=>a+b,0),power,bears:bears.length,bearStones:sum('stones',bears),rewards:metrics(rows),events:metrics(grossRows),
    recent:sum('troops',rows.filter(r=>number(d)-number(r.date)<7))}
 }
 function pace(uptime,net,elapsed){
  const goal=plan.goals.reduce((a,b)=>a+b,0)
  const full=3*plan.observedBatch*604800/plan.batchSeconds
  const weekly=full*uptime/100
  const need=(goal-net)*7/Math.max(1,90-elapsed)
  return {full,weekly,need:Math.max(0,need),goal,total:plan.startingTroops+net+weekly*(90-elapsed)/7}
 }
 const kinds=['Intel','Tundra Trek','Daily','Paid track','Bear Hunt','Showdown','SvS','Foundry','Canyon','Officer','Troops collected','Permanent loss','Power','Spend','Queue start','Other']
 const numeric=['fc','minutes','gems','stones','shards','missions','supply','troops','cents','camp','power']
 function validate(r){
  if(!r||typeof r!=='object'||typeof r.id!=='string'||!/^[A-Za-z0-9_:-]{1,90}$/.test(r.id)||typeof r.note!=='string'||r.note.length>160||!kinds.includes(r.kind)||!validDate(r.date))return false
  if(!checkDate(r.date)&&!(r.kind==='Spend'&&number(r.date)<0&&number(r.date)>=-20))return false
  for(let k of Object.keys(r)){
   if(['id','note','kind','date'].includes(k))continue
   if(!numeric.includes(k)||!Number.isFinite(r[k])||Math.abs(r[k])>1e9||k!=='power'&&!Number.isInteger(r[k])||k!=='troops'&&r[k]<0)return false
  }
  if(r.kind==='Power')return r.power>0&&Object.keys(r).length===5
  if(r.kind==='Spend')return r.cents>0&&Object.keys(r).length===5
  if(['Troops collected','Permanent loss'].includes(r.kind))return [0,1,2].includes(r.camp)&&Object.keys(r).length===6&&(r.kind==='Permanent loss'?r.troops<0:r.troops>0)
  return ['troops','power','cents','camp'].every(k=>!(k in r))&&(r.note.trim().length>0||numeric.some(k=>r[k]>0)||r.kind==='Bear Hunt')
 }
 function signature(r){return JSON.stringify([r.date,r.kind,r.note.trim().toLowerCase(),...numeric.map(k=>r[k]??0)])}
 function merge(list,rows){
  if(!Array.isArray(rows)||rows.length>5000||!rows.every(validate))throw Error('Invalid entries. No changes saved.')
  const ids=new Set(list.map(r=>r.id)),values=new Set(list.map(signature))
  const result=[...list]
  for(const r of rows){
   if(ids.has(r.id)||values.has(signature(r)))continue
   result.push(r);ids.add(r.id);values.add(signature(r))
  }
  return result
 }
 return {iso,number,names,checkDate,period,events,eventStatus,budget,totals,pace,kinds,validate,signature,merge}
}
if(typeof module!=='undefined')module.exports=model
