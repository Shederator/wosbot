'use strict';
const m=model(plan),$=id=>document.getElementById(id),key='wos-2026-v1-'+(plan.sample?'sample':'local')
const fmt=x=>Math.round(x).toLocaleString('en-US'),pct=x=>(x*100).toFixed(1)+'%',euro=x=>'€'+(x/100).toFixed(2)
const safe=x=>String(x).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]))
const displayDate=k=>new Date(k+'T00:00:00Z').toLocaleDateString('en-GB',{month:'short',day:'numeric',timeZone:'UTC'})
const asHours=x=>Math.floor(x/60)+'h '+String(x%60).padStart(2,'0')+'m'
const today=()=>new Date().toISOString().slice(0,10)
const clamp=d=>d<plan.first?plan.first:d>plan.last?plan.last:d
const moment=stamp=>new Date(stamp*1000).toLocaleString('en-GB',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit',second:'2-digit',timeZone:prefs.zone,hourCycle:'h23'})
const pick=(items,value)=>items.map(k=>'<option '+(k===value?'selected':'')+'>'+safe(k)+'</option>').join('')
const badge=(text,warning=false)=>'<span class="badge'+(warning?' warn':'')+'">'+safe(text)+'</span>'
const meter=(v,hot=false)=>'<div class="meter" aria-label="'+pct(v)+'"><i class="'+(hot?'hot':'')+'" style="width:'+Math.min(100,Math.max(0,v*100))+'%"></i></div>'
const title=(name,right='')=>'<div class="flex"><h2>'+name+'</h2>'+right+'</div>'
const card=(html,c='')=>'<section class="card '+c+'">'+html+'</section>'
const row=(main,sub,right,under='')=>'<div class="row flex"><div><b>'+main+'</b><small>'+sub+'</small></div><div class="right"><b>'+right+'</b>'+(under?'<small>'+under+'</small>':'')+'</div></div>'
const stat=(label,value,context='')=>'<div class="metric"><span>'+label+'</span><b>'+value+'</b><small>'+context+'</small></div>'
const grid=(left,right)=>'<div class="grid"><div class="stack">'+left+'</div><div class="stack">'+right+'</div></div>'
const link=(tab,title)=>'<button class="textlink" data-page="'+tab+'">'+title+' ↗</button>'
let d=clamp(today()),tab='day',toastHandle,uptime=90,filter='All',deleting=null
let prefs={entries:m.merge([],plan.entries),checked:{},zone:'Asia/Dubai',hidden:[]}
const seed=new Set(plan.entries.map(x=>x.id))
function validCheck(s){return /^[dc]:\d{1,2}:[0-6]$/.test(s)}
function parseData(raw){
 const obj=JSON.parse(raw)
 if(obj.version!==1||!Array.isArray(obj.entries)||!obj.checked||typeof obj.checked!=='object'||Array.isArray(obj.checked))throw Error('Wrong file type.')
 const entries=m.merge([],obj.entries)
 const checked=Object.fromEntries(Object.entries(obj.checked).filter(([k,v])=>validCheck(k)&&v===true))
 const hidden=Array.isArray(obj.hidden)?obj.hidden.filter(x=>seed.has(x)):[]
 return {entries,checked,hidden,zone:obj.zone==='UTC'?'UTC':'Asia/Dubai'}
}
function warning(msg){$('persistence').hidden=false;$('persistence').textContent=msg}
function save(){
 try{localStorage.setItem(key,JSON.stringify({...prefs,version:1}));return true}
 catch{warning('Local saving is unavailable. Use Save backup before closing this page.');return false}
}
try{
 const raw=localStorage.getItem(key)
 if(raw){
  const old=parseData(raw)
  prefs={...old,entries:m.merge(old.entries,plan.entries.filter(r=>!old.hidden.includes(r.id)))}
 }
}catch{warning('The saved log could not be loaded. Keep a backup before making changes.')}
function toast(msg){$('toast').textContent=msg;$('toast').hidden=false;clearTimeout(toastHandle);toastHandle=setTimeout(()=>$('toast').hidden=true,3400)}
function checkPanel(titleText,labels,prefix){
 const done=labels.filter((x,i)=>prefs.checked[prefix+i]).length
 return card(title(titleText,badge(done+' of '+labels.length))+meter(done/labels.length)+labels.map((x,i)=>
 '<label class="todo"><input data-tick="'+prefix+i+'" type="checkbox" '+(prefs.checked[prefix+i]?'checked':'')+'><span>'+x+'</span></label>').join(''))
}
function training(){
 const fields=clock.packet.split('.').map(Number),now=Date.now()/1000
 const indicator=now>fields[0]+5400?'Stale · verify in game':now>=clock.refresh?'Refresh due':'Snapshot'
 const extra=(plan.otherQueues||[]).map(q=>row(safe(q.label),safe(q.kind),moment(q.finish),
  q.finish<now?'Past estimate · check in game':'Estimated finish')).join('')
 const rows=m.names.map((name,i)=>{
  const end=fields[1+i*2],delay=fields[2+i*2],due=end+delay
  const delta=Math.floor(delay/60)+'m '+delay%60+'s'
  return row(name,'Finishes '+moment(end),moment(due),due<now?'Past target · verify in game':'Delay '+delta)
 }).join('')
 return card(title('Training queues','<select id="zone" aria-label="Clock display"><option value="Asia/Dubai" '+(prefs.zone==='Asia/Dubai'?'selected':'')+'>Dubai · UTC+4</option><option value="UTC" '+(prefs.zone==='UTC'?'selected':'')+'>UTC</option></select>')+
 '<p class="mini">'+indicator+' · Read '+moment(fields[0])+'</p>'+
 '<div class="flex" style="margin-top:19px"><div class="eyebrow">Camp &amp; finish</div><div class="eyebrow">Requested start</div></div>'+rows+
 '<div class="note">'+(plan.active?'Read back the latest schedule before relying on this snapshot.':'<b>Automatic dispatch is off.</b> These times are a snapshot. Check current jobs in VMOS.')+'</div>'+
 (extra?'<details class="other-queues"><summary>Research &amp; construction</summary>'+
 '<p class="mini">Alliance help or boosts can move these times. No follow-up is scheduled.</p>'+extra+'</details>':''))
}
function day(){
 const status=m.eventStatus(d),n=m.number(d),t=m.totals(prefs.entries,d),budget=m.budget(prefs.entries,d)
 const hero=card((plan.sample?'<p><b>Example data</b></p>':'')+'<div class="eyebrow">Projected event · '+displayDate(d)+' UTC</div><div class="big">'+status.name+'</div><p>'+status.tip+'</p>'+
   (status.next?'<p class="mini">Next · '+displayDate(status.next.date)+' · '+status.next.name+'</p>':''),'hero')
 const checks=checkPanel('Reset checklist',['Check active tracks for free or earned claims.','Check all three training queues.','Collect idle income and inspect gathering marches.','Review Intel, Pet Adventure and stamina.','Record claims, losses and spend once.'],'d:'+n+':')
 const quick=card(title('Recorded so far',link('ledger','Full log'))+'<div class="metrics">'+
    stat('Fire crystals',fmt(t.rewards.fc),'All logged sources')+stat('Training & general',asHours(t.rewards.minutes),'Earned time only')+
    stat('Intel missions',fmt(t.rewards.missions),'Across all logged dates')+stat('Bear hunts',fmt(t.bears)+' / 42',fmt(t.bearStones)+' stones recorded')+'</div>')
 const power=t.power?t.power.power.toFixed(2)+'M':'No reading'
 const actual=card(title('Power & troop pace',link('goals','Targets'))+row('Last power',t.power?displayDate(t.power.date)+' · observed':'Add a reading',power,fmt(plan.targetPower)+'M goal')+
    row('Net T10 added','Logged in the last 7 days',fmt(t.recent),'After permanent losses')+
    '<p class="mini">At full uptime the three queues could train '+fmt(m.pace(100,0,0).weekly)+' troops per week before losses.</p>')
 const b=card(title('Spend check',link('ledger','Receipts'))+row('P'+(budget.p+1)+' logged','Period and calendar caps apply',euro(budget.periods[budget.p]),euro(budget.calendar)+' in this month')+'<p class="mini">Only entered receipts count. Missing receipts make the available amount look higher.</p>')
 return grid(hero+training()+actual,checks+quick+b)
}
function paceContent(){
 const t=m.totals(prefs.entries,d),p=m.pace(uptime,t.net,m.number(d))
 return '<div class="flex"><b>Queue uptime</b><b class="positive">'+uptime+'%</b></div>'+
 '<div class="metrics">'+stat('Weekly capacity',fmt(p.weekly),'Before losses')+stat('Weekly net required',fmt(p.need),'To reach the inventory goal')+'</div>'+
 '<div class="note"><b>'+fmt(Math.max(0,p.need-p.weekly))+' per week short</b><br>With the logged gains and this uptime, the 90-day estimate is '+fmt(p.total)+' troops before future losses.</div>'
}
function goals(){
 const t=m.totals(prefs.entries,d)
 const hero=card('<div class="eyebrow">Power · 90-day target</div><div class="big">'+(t.power?t.power.power.toFixed(2)+'M':'No reading')+' <span class="unit">of '+fmt(plan.targetPower)+'M</span></div>'+
 meter((t.power?.power||0)/plan.targetPower)+'<p class="mini">Last observation '+(t.power?displayDate(t.power.date):'unavailable')+'</p>','hero')
 const batches=card(title('Training capacity')+'<p class="mini">Three queues at '+fmt(plan.observedBatch)+' troops per '+asHours(Math.round(plan.batchSeconds/60))+'. No accelerations or new buffs assumed.</p>'+
 '<input type="range" aria-label="Assumed queue uptime" min="50" max="100" value="'+uptime+'" id="uptime">'+
 '<div id="pace">'+paceContent()+'</div><p class="mini">The projection treats the selected day as the first remaining day. It assumes all three queues keep the observed rate.</p>')
 const net=card(title('Net troop additions')+'<p class="mini">Starting inventory was '+fmt(plan.startingTroops)+'. Only collected troops and permanent losses change this total.</p>'+m.names.map((name,i)=>
 row(name,'Net gain · goal '+fmt(plan.goals[i]),fmt(t.troops[i]),pct(t.troops[i]/plan.goals[i]))+meter(t.troops[i]/plan.goals[i])).join('')+
 row('Logged inventory','Includes the starting balance',fmt(plan.startingTroops+t.net),'Target '+fmt(plan.startingTroops+plan.goals.reduce((a,b)=>a+b,0))))
 const targets=[['Fire crystals','fc',409],['Training & general','minutes',17610],['Gems','gems',249250],['Shards','shards',100],['Stones','stones',508]]
 const loot=card(title('Six-event rewards')+'<p class="mini">Only Showdown, SvS, Foundry, Canyon, Officer and Bear entries count toward these gross targets.</p>'+
 targets.map(([label,k,goal])=>row(label,'Gross target '+(k==='minutes'?asHours(goal):fmt(goal)),k==='minutes'?asHours(t.events[k]):fmt(t.events[k]))+meter(t.events[k]/goal)).join('')+
 '<p class="mini">Do not add gross rewards to routine allowances twice.</p>')
 const bear=card(title('Bear Hunt')+row('Hunts logged','Target 42',String(t.bears))+row('Essence Stones','Target 420',fmt(t.bearStones),t.bears?(t.bearStones/t.bears).toFixed(1)+' per hunt':'No recorded hunts'))
 return grid(hero+batches+net,loot+bear)
}
function events(){
 const n=m.number(d),c=Math.floor(n/28),active=m.eventStatus(d)
 let spans=c<3?28:6,slice=m.events.filter(x=>x.cycle===c+1)
 let days=['Mon','Tue','Wed','Thu','Fri','Sat','Sun'].map(k=>'<span>'+k+'</span>').join('')
 for(let i=0;i<spans;i++){
  let date=m.iso(c*28+i),e=m.events.find(x=>x.date===date)
  days+='<button data-date="'+date+'" aria-label="'+displayDate(date)+' '+(e?.name||'')+'" aria-pressed="'+(d===date)+'" class="'+(e?'event':'')+'">'+Number(date.slice(-2))+'</button>'
 }
 const choice=card(title('Event calendar',badge('Projected · UTC'))+'<p>'+[0,1,2,3].map(i=>'<button data-date="'+m.iso(i*28)+'" class="'+(i===c?'dark':'')+'" style="margin:0 4px 6px 0">'+(i===3?'Close':'C'+(i+1))+'</button>').join('')+'</p>'+
 '<p class="mini">'+displayDate(m.iso(c*28))+' to '+displayDate(m.iso(c*28+spans-1))+' · Highlighted days mark event starts.</p>'+
 '<div class="days">'+days+'</div><div class="detail"><b>'+displayDate(d)+' · '+active.name+'</b><p>'+active.tip+'</p></div>'+
 '<p class="mini">Dates follow the projected 28-day rotation. Bear Hunt and Officer Project depend on the game calendar.</p>')
 const eventList=card(title('Cycle dates')+(slice.map(x=>'<div class="row flex"><button class="textlink" data-date="'+x.date+'">'+x.name+'</button><b>'+displayDate(x.date)+'</b></div>').join('')||'<p>Collect earned rewards through 20 March. Leave later payouts out.</p>'))
 const review=c===3?checkPanel('Final review',['Check active tracks for unclaimed rewards.','Record power and permanent losses.','Reconcile all receipts through 20 March.'],'c:3:'):checkPanel('Cycle '+(c+1)+' review',[
 'Confirm event dates, legion and eligibility in game.','Read all live SvS chest targets and the first scoring change.','Compare both beast counters after one eligible hunt.','Check the training timer with the intended buffs active.','Log actual Bear drops and final losses after recovery.','Reconcile mail, paid tracks and remaining inventory.'],'c:'+c+':')
 const limits=card(title('Actions kept manual')+'<p>Event registration, purchases, gear changes, healing decisions and alliance messages stay manual.</p><p>Keep choice chests, gems, saved speedups and stored supplies untouched.</p>')
 return grid(choice+eventList,review+limits)
}
function describe(r){
 const data=[]
 if(r.kind==='Power')data.push(r.power.toFixed(3)+'M power')
 if(r.kind==='Spend')data.push(euro(r.cents))
 if(r.troops)data.push((r.troops>0?'+':'')+fmt(r.troops)+' '+m.names[r.camp])
 for(let [k,name] of [['missions','missions'],['supply','supply'],['fc','FC'],['stones','stones'],['gems','gems'],['shards','shards']])if(r[k])data.push(fmt(r[k])+' '+name)
 if(r.minutes)data.push(asHours(r.minutes))
 return data.join(' · ')
}
function ledger(){
 const entries=prefs.entries,b=m.budget(entries,d),p=b.p
 const list=entries.filter(r=>filter==='All'||r.kind===filter).reverse().sort((a,b)=>b.date.localeCompare(a.date))
 const ledger=card(title('All results','<select id="filter" aria-label="Filter entries">'+pick(['All',...m.kinds],filter)+'</select>')+
  '<p class="mini">Totals elsewhere run through the selected day. This log includes all dates.</p>'+
  (list.map(r=>'<div class="row entry"><small>'+displayDate(r.date)+'</small><div><b>'+safe(r.kind)+'</b><div>'+safe(describe(r))+'</div><small>'+safe(r.note)+'</small></div><button data-remove="'+safe(r.id)+'">Remove</button></div>').join('')||'<p>No entries yet.</p>'))
 const selected=card(title('Both €300 caps',badge('P'+(p+1)))+
   row('Calendar month',d.slice(0,7),euro(b.calendar))+meter(b.calendar/30000,b.calendar>30000)+
   row('Plan period',displayDate(m.iso(p*30))+' to '+displayDate(m.iso(p*30+29)),euro(b.periods[p]))+meter(b.periods[p]/30000,b.periods[p]>30000)+
   '<div class="note"><b>'+euro(Math.abs(b.remaining))+(b.remaining<0?' over a cap':' left on logged receipts')+'</b><br>Reconcile missing receipts before making decisions. No purchases happen here.</div>')
 const periods=card(title('Logged vs planned')+[0,1,2].map(i=>row('P'+(i+1),displayDate(m.iso(i*30))+' to '+displayDate(m.iso(i*30+29)),euro(b.periods[i]),'Plan '+euro(30000))).join('')+
   '<p class="mini">Early December purchases belong to P1. Planned amounts are never added as receipts.</p>')
 return grid(ledger,selected+periods)
}
function render(){
 $('date').value=d;$('prev').disabled=d===plan.first;$('next').disabled=d===plan.last
 const n=m.number(d)
 $('heading').textContent={day:'Daily review',goals:'Targets & pace',events:'Event windows',ledger:'Results & spend'}[tab]
 $('when').textContent='Day '+(n+1)+' of 90 · '+(n<84?'Cycle '+(1+Math.floor(n/28)):'Closing days')+' · '+displayDate(d)+' UTC'
 for(const btn of document.querySelectorAll('[data-tab]')){
   if(btn.dataset.tab===tab)btn.setAttribute('aria-current','page')
   else btn.removeAttribute('aria-current')
 }
 $('root').innerHTML=({day,goals,events,ledger}[tab])()
}
function dateChange(proposed){if(m.checkDate(proposed))d=proposed;render()}
$('prev').onclick=()=>dateChange(m.iso(m.number(d)-1))
$('next').onclick=()=>dateChange(m.iso(m.number(d)+1))
$('resetdate').onclick=()=>dateChange(clamp(today()))
$('date').onchange=e=>dateChange(e.target.value)
document.addEventListener('click',e=>{
 const b=e.target.closest('button')
 if(!b)return
 const data=b.dataset
 if(data.date)dateChange(data.date)
 if(data.page||data.tab){tab=data.page||data.tab;render();window.scrollTo(0,0)}
 if(data.remove){
   deleting=prefs.entries.find(x=>x.id===data.remove)
   if(!deleting)return
   $('deleting').textContent=[deleting.date,deleting.kind,describe(deleting),deleting.note].filter(Boolean).join(' · ')
   $('confirm').returnValue='cancel';$('confirm').showModal()
 }
})
$('confirm').onclose=()=>{
 if(deleting&&$('confirm').returnValue==='ok'){
  if(seed.has(deleting.id))prefs.hidden.push(deleting.id)
  prefs.entries=prefs.entries.filter(x=>x.id!==deleting.id);save();render();toast('Result removed')
 }
 deleting=null
}
$('root').addEventListener('change',e=>{
 const el=e.target
 if(el.id==='zone'){prefs.zone=el.value;save();render()}
 if(el.id==='filter'){filter=el.value;render()}
 if(el.dataset.tick){
  if(el.checked)prefs.checked[el.dataset.tick]=true
  else delete prefs.checked[el.dataset.tick]
  save();render();document.querySelector('[data-tick="'+el.dataset.tick+'"]')?.focus({preventScroll:true})
 }
})
$('root').addEventListener('input',e=>{
 if(e.target.id==='uptime'){uptime=Number(e.target.value);$('pace').innerHTML=paceContent()}
})
function field(k,label,step='1',required=false,max='1000000'){
 return '<label>'+label+'<input type="number" min="'+(required?step:0)+'" step="'+step+'" id="val_'+k+'" max="'+max+'" '+(required?'required':'')+' inputmode="decimal" placeholder="0"></label>'
}
function entryFields(){
 const k=$('kind').value
 let h='',hint='Log only confirmed amounts. Exclude stored items used, and skip unconfirmed or unopened rewards.'
 if(k==='Spend'){
  h=field('euros','Receipt in euros','0.01',true)
  hint='Record an existing receipt. Enter early December purchases against their original dates.'
 }else if(k==='Power'){
  h=field('power','Power in millions','0.000001',true,'100000')
  hint='Use the power shown in the game, in millions. For example, enter 80.125.'
 }else if(['Troops collected','Permanent loss'].includes(k)){
  h='<label>Camp<select id="camp">'+pick(m.names)+'</select></label>'+field('troops','Troop count','1',true)
  hint=k==='Permanent loss'?'Enter a positive count after all recoveries. The log subtracts it once.':'Record fresh T10 when collected. Include a batch time in the reference for repeated amounts.'
 }else{
  if(k==='Intel')h+=field('missions','Missions')
  if(k==='Tundra Trek')h+=field('supply','Free supply')
  h+=field('fc','Fire crystals')+field('minutes','General + training min')+field('stones','Essence Stones')+field('gems','Gems earned')+field('shards','Mythic shards')
  if(k==='Bear Hunt')hint='One entry per hunt. Record the actual stone count, even if zero.'
  if(k==='Queue start')hint='Use the reference to record the camp and count. This does not increase your inventory.'
 }
 $('inputs').innerHTML=h;$('prompt').textContent=hint;$('formError').textContent=''
}
$('kind').innerHTML=pick(m.kinds,'Daily')
$('kind').onchange=entryFields
$('add').onclick=()=>{$('record').reset();$('logday').value=d;entryFields();$('entry').showModal()}
$('dismiss').onclick=$('cancel').onclick=()=>$('entry').close()
$('record').onsubmit=e=>{
 e.preventDefault()
 const r={id:Date.now().toString(36)+'_'+Math.random().toString(36).slice(2),date:$('logday').value,kind:$('kind').value,note:$('memo').value.trim()}
 if($('camp'))r.camp=$('camp').selectedIndex
 for(const el of $('inputs').querySelectorAll('input')){
  const n=el.id.slice(4),num=Number(el.value)
  if(!num)continue
  if(n==='euros')r.cents=Math.round(num*100)
  else if(n==='troops'&&r.kind==='Permanent loss')r.troops=-num
  else r[n]=num
 }
 if(!m.validate(r)){$('formError').textContent='Enter a valid result or reference in the plan period.';return}
 if(r.date>today()){$('formError').textContent='Log completed results only. Pick today or an earlier date.';return}
 const merged=m.merge(prefs.entries,[r])
 if(merged.length===prefs.entries.length){$('formError').textContent='This result is already logged. Add a unique reference for a different receipt.';return}
 prefs.entries=merged;filter='All';d=clamp(r.date)
 save();$('entry').close();render()
 const b=m.budget(prefs.entries,d)
 toast(r.kind==='Spend'&&b.remaining<0?'Recorded. A spending cap is exceeded.':'Result added')
}
$('backup').onclick=()=>{
 const blob=new Blob([JSON.stringify({...prefs,version:1},null,2)],{type:'application/json'})
 const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='WOS-'+today()+'.json'
 a.click();setTimeout(()=>URL.revokeObjectURL(a.href),10000)
}
$('restore').onclick=()=>$('reader').click()
$('reader').onchange=async e=>{
 try{
  const file=e.target.files[0];if(!file)return
  if(file.size>5000000)throw Error('Backup too large')
  const other=parseData(await file.text())
  const added=m.merge(prefs.entries,other.entries.filter(r=>!prefs.hidden.includes(r.id)))
  const count=added.length-prefs.entries.length
  prefs.entries=added;prefs.checked={...prefs.checked,...other.checked}
  save();render();toast(count+' new entries. Checks merged.')
 }catch{toast('Invalid backup. Use a WOS JSON log.')}
 finally{e.target.value=''}
}
render()
