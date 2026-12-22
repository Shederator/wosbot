const fs=require('fs')
const glyph=fs.readFileSync('src/calibration/training-digits.json','utf8')
const decode=new Function(fs.readFileSync('src/clock.js','utf8').replace('DIGITS',glyph)+';return decodeTime;')()
const plan=new Function(fs.readFileSync('src/deadlines.js','utf8')+';return plan;')()
module.exports={plan,decode}
