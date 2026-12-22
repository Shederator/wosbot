// Construct exactly spaced synthetic timers. This checks the recorded glyph
// vocabulary and time arithmetic. It is not an independent screen accuracy test.
const fs=require('fs'),assert=require('assert/strict')
const {decode,plan}=require('../src/clock-test.cjs')
const glyphs=require('../src/calibration/training-digits.json')
const set=glyphs.map(g=>g.map(row=>row.slice(1).map(v=>v.toString(2).padStart(row[0],'0'))))
function band(n){
 const text=new Date(1000*n).toISOString().slice(11,19).replace(/:/g,'')
 const rows=Array.from(text,(d,i)=>set[d][(i+Math.floor(n/(1+i)))%set[d].length])
 const size=rows.reduce((total,a)=>total+a[0].length,0)+18
 const shift=Math.floor((100-size)/2)
 const b=Buffer.alloc(200)
 for(let r=0;r<16;r++){
  let pos=r*100+shift
  for(let c=0;c<6;c++){
    let row=rows[c][r]
    for(let i=0;i<row.length;i++,pos++)if(row[i]==='1')b[pos>>3]|=1<<(7-(pos%8))
    pos+=2
    if(c===1||c===3){if(r===6||r===11)b[pos>>3]|=1<<(7-(pos%8));pos+=4}
  }
 }
 return b.toString('hex')
}
let ok=0,refused=0,wrong=0
for(let i=0;i<86400;i++){
 const observed=decode(band(i))
 if(i===observed)ok++
 else if(observed===-1)refused++
 else wrong++
}
console.log('Synthetic times',ok,'exact',refused,'refused',wrong,'incorrect')
assert.equal(wrong,0)
assert(ok>80000)
const now=1796650702
let seed=10
const uniform=()=>((seed=Math.imul(1664525,seed)+1013904223>>>0)/4294967296)
for(let i=0;i<20000;i++){
 const a=[0,1,2].map(()=>now+500+Math.floor(uniform()*500))
 const target=plan('NONE',a,a,now,uniform)
 assert(target)
 const times=target.due.slice().sort((a,b)=>a-b)
 assert(times[1]-times[0]>=90&&times[2]-times[1]>=90)
 assert(target.due.every((t,i)=>t-a[i]>=60&&t-a[i]<=240))
 const redo=plan(target.packet,a,a,now+300,uniform)
 assert.deepEqual(target.due,redo.due)
}
console.log('20,000 randomized three-camp deadlines passed margin, spacing and stable retry checks.')
