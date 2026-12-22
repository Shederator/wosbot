const {prepare,assert}=require('./util')
const fs=require('fs')
const nodes=prepare("T10Clock"),cfg=fs.existsSync("records/clock.json")?JSON.parse(fs.readFileSync("records/clock.json")):{packet:"NONE"}
let stage="start",out
for(let item of process.argv.slice(2)){
 assert(/^[A-Za-z0-9_-]+$/.test(item))
 const data=fs.readFileSync("captures/"+item+".frame","utf8").trim().split(" ")
 const t=Number(data[3])
 assert(data.length===9 && data[4].length===25680 && data[8]==='E','A fresh captured sidebar is required')
 out=nodes.main({stage,pixels:"P 720 1280 "+t+" "+data[4]+" "+data[5]+" "+data[6]+"_"+cfg.packet+" E",foreground:"READY "+data[7]})
 if(out.write===1)break;
 assert.equal(out.reason,'CHECK_CLOCK')
 stage=out.stage
}
assert(out.write===1,out.reason)
assert.equal(out.previous,cfg.packet)
const marks=out.packet.split('.').map(Number)
const due=[1,3,5].map(i=>marks[i]+marks[i+1])
const kinds=stage.split('/')[3].split(',').map(Number)
const p={packet:out.packet,due,states:kinds.map((x,i)=>x===-2?'COMPLETED':x===-3?'IDLE':marks[2*i+1]>marks[0]?'ACTIVE':'READY'),refresh:marks[0]+3600}
console.log(JSON.stringify(p))
