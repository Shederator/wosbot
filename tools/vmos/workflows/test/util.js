const fs=require('fs'),assert=require('assert/strict')
const base=process.env.VMOS_TEST_SCREENS?JSON.parse(fs.readFileSync(process.env.VMOS_TEST_SCREENS)):require('./fixtures.cjs')
const compile=src=>new Function(src+'\nreturn main;')()
function prepare(name){
 const data=JSON.parse(fs.readFileSync('flows/'+name+'.json'))
 const top=data.contents, nodes=top.at(-1).config.children;
 const inputs=top.filter(x=>x.config.description?.startsWith('Visual references')).map(x=>compile(x.config.script))
 const cards=nodes.filter(n=>n.type==='script'&&n.config.description!=='Stop on unsafe offer result')
 const src=cards.at(-1).config.script
 const run=compile(src),aux=cards.slice(0,-1).map(x=>compile(x.config.script))
 const inspectCode=compile(src.replace("var town=match('town')&&match('explore'), map=match('map')&&match('glass')&&match('explore');","$&\nreturn {match,shade,town,map,m};"))
 function load(ctx){
   const obj={...ctx}
   for(const fun of inputs.concat(aux))Object.assign(obj,fun(obj));
   return obj
 }
 const main=ctx=>run(load(ctx))
 const inspect=ctx=>inspectCode(load(ctx))
 function ctx(k,stage,now,raw){const [g,b,c,nums,city]=base[k];return {stage,pixels:'P 720 1280 '+now+' '+g+' '+(name==='CityTimers'?city:b)+' '+c+(name==='Intel'?'~'+nums:'')+'_'+raw+' E',foreground:'READY '+(now+1)}}
 return {data,nodes,src,main,inspect,run:(k,stage='start',now=1796647924,raw='NONE')=>main(ctx(k,stage,now,raw)),ctx,load}
}
module.exports={prepare,base,assert,compile}
