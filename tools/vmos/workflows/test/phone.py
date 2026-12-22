"""Run generated shell cards with fake Android boundaries. No network or device."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'src'))
from templates import ROOT
from offers import body
from storage import notification
from unittest.mock import patch

TIME=1796650702
GOOD='1796650702.1796661306.236.1796695422.93.1796695605.73'
FAKE='''date(){ echo "$NOW"; }
dumpsys(){ echo "mCurrentFocus=Window{56 u0 $OWNER/com.app.test}"; }
wm(){ echo "Physical size: $SIZE"; }
input(){ printf "fake:%s\\n" "$*"; }
screencap(){ :; }
od(){ cat "$FRAME"; }
curl(){ echo "$REPLY";return "$RC"; }
cmd(){ echo "com.launcher/home"; }
'''
if not shutil.which('flock'):FAKE+='flock(){ return "$STATUS"; }\n'

def run(script,folder,**params):
    env=dict(NOW=str(TIME),OWNER='com.gof.global',SIZE='720x1280',STATUS='0',RC='0',LC_ALL='C',PATH=os.environ['PATH'])
    env.update(params)
    assert '/data/local/tmp/' not in str(folder)
    shell=FAKE+script.replace('/data/local/tmp/wos-t10-v1',str(folder/'phone'))
    r=subprocess.run(['bash','-c',shell],cwd=folder,env=env,text=True,capture_output=True,timeout=20)
    if r.stderr:raise RuntimeError(r.stderr[:90])
    return r.stdout.strip()

def nodes(contents):
    for n in contents:
        yield n
        for k in ('other','children'):yield from nodes(n['config'].get(k,[]))
def get(name,key):
    d=json.loads((ROOT/'flows'/(name+'.json')).read_text())
    return next(n['config']['content'] for n in nodes(d['contents']) if n['type']=='executeADB' and n['config'].get('variable')==key)

def timer_screen(name, path):
    """Build a synthetic 720 x 1280 od stream for the actual AWK reader."""
    data = subprocess.check_output(
        ['node', '-e', 'console.log(JSON.stringify(require("./test/fixtures.cjs")[process.argv[1]]))', name],
        cwd=ROOT, text=True)
    grid, training, _, _, civic = json.loads(data)
    abc = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_~'
    levels = ['ff' + (c + '0') * 3 for c in '0123456789abcdef']
    bands = {}
    for tops, packed in [([565,638,711], training), ([452,823], civic)]:
        bits = ''.join(format(n, '08b') for n in bytes.fromhex(packed))
        for index, top in enumerate(tops):
            for row in range(16):
                at = index * 1600 + 100 * row
                bands[top+row] = bits[at:at+100]
    sampled = []
    with path.open('w') as f:
        for y in range(1280):
            row = [levels[0]] * 720
            if y % 6 == 0:
                start = y//6*120
                row[::6] = [levels[abc.index(v)&15] for v in grid[start:start+120]]
            if y in bands:
                row[174:274] = [levels[15 if bit=='1' else 0] for bit in bands[y]]
            if y % 6 == 0:
                sampled.extend(abc[int(p[2],16)] for p in row[::6])
            f.write(' '.join(row)+'\n')
    return ''.join(sampled),training,civic


def offer_words(pattern, center):
    """Render the two sparse offer signatures with a translated synthetic X."""
    refs = json.loads((ROOT/'src/offer/patterns.json').read_text())
    blocks = iter(refs[pattern])
    lines = []
    for y in range(460):
        row = ['ff000000']*720
        if y==0:
            row[:4] = ['000002d0','00000500','00000001','00000000']
        if 115<=y<455 and (y-115)%20==0:
            for x in range(100,530,50):
                row[x+4] = 'ff'+''.join(next(blocks)+'8' for _ in range(3))
        if center and abs(y-center[1])<=24:
            for x in range(center[0]-24,center[0]+25):
                dx,dy = x-center[0],y-center[1]
                bright = abs(abs(dx)-abs(dy))<=4 and max(abs(dx),abs(dy))<=19
                if dx%4==dy%4==0:
                    bright = refs['mask'][(dy//4+6)*13+dx//4+6]=='1'
                if bright:
                    row[x+4] = 'ffffffff'
        lines.append(' '.join(row))
    return '\n'.join(lines)+'\n2361616\n'


class Phone(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.dir=Path(self.temp.name)
        self.phone=self.dir/'phone'

    def test_generated_scripts_syntax(self):
        for f in (ROOT/'flows').glob('*.json'):
            for n in nodes(json.loads(f.read_text())['contents']):
                if n['type']=='executeADB':
                    subprocess.run(['bash','-n','-c',n['config']['content']],check=True,timeout=2)

    def test_shared_offer_gate(self):
        for path in sorted((ROOT/'flows').glob('*.json')):
            if path.stem in ['RuntimeCheck','DismissOffer','DismissOfferCheck']:
                continue
            gate=json.loads(path.read_text())['contents'][-1]['config']['children'][0]['config']
            for branch,action in [('children',True),('other',False)]:
                self.assertEqual(gate[branch][0]['config']['content'],body(action),path.name)
        scan=body(False).split('scan(){',1)[1].split("| awk '\n",1)[1].split("\n'\n}",1)[0]
        for pattern,point,expected in [('ref',(609,129),'LEGEND 609 129'),
                                       ('blue',(627,143),'INFANTRY 627 143'),
                                       ('blue',None,'STOP_TARGET')]:
            output=subprocess.check_output(['awk',scan],input=offer_words(pattern,point),text=True,timeout=5)
            self.assertEqual(' '.join(output.split()[:3]),expected)

    def test_focus(self):
        for kind,status in [('com.gof.global','GAME'),('com.launcher','HOME'),('com.other','STOP'),('com.gof.global.wrong','STOP')]:
            self.assertEqual(run(get('T10','surface'),self.dir,OWNER=kind),status)

    def test_deadline_before_foreground(self):
        command=get('T10','dueStatus')
        self.assertEqual(run(command,self.dir),'NO_CLOCK')
        self.phone.mkdir()
        path=self.phone/'deadlines'
        def evaluate(delta,age=300):
            path.write_text(str(TIME-age)+('.'+str(TIME+delta-180)+'.180')*3+'\n')
            return run('sleep(){ NOW=$((NOW+$1)); }\n'+command,self.dir)
        self.assertEqual(evaluate(70),'NOT_DUE')
        self.assertEqual(evaluate(69),'WAIT')
        self.assertEqual(evaluate(24),'WAIT')
        self.assertEqual(evaluate(23),'DUE')
        self.assertEqual(evaluate(2),'DUE')
        self.assertEqual(evaluate(-1),'DUE')
        self.assertEqual(evaluate(0,5401),'STALE_OR_BAD_CLOCK')
        path.write_text('123456\n')
        self.assertEqual(run(command,self.dir),'STALE_OR_BAD_CLOCK')

    def test_guard(self):
        def go(age,x='455',y='1107',**kw):
            s=get('T10','sent').replace('$'+'{x}',x).replace('$'+'{y}',y).replace('$'+'{frameAt}',str(TIME-age))
            return run(s,self.dir,**kw)
        self.assertEqual(go(1),'fake:tap 455 1107\nSENT')
        self.assertEqual(go(2,OWNER='com.launcher'),'NOT_FOREGROUND')
        self.assertEqual(go(2,OWNER='com.gof.global.web'),'NOT_FOREGROUND')
        self.assertEqual(go(2,SIZE='900x1600'),'DIMENSIONS')
        self.assertEqual(go(6),'STALE')
        self.assertEqual(go(-1),'STALE')
        self.assertEqual(go(0,x='999'),'BOUNDS')
        self.assertEqual(go(0,y='1276'),'BOUNDS')
        for invalid in ('','x','..0','-50','0;','2222'):
            self.assertEqual(go(0,x=invalid),'INVALID')

    def test_capture(self):
        path=self.dir/'source.txt'
        grid,training,civic=timer_screen('timers2',path)
        for flow in ('CityTimers','T10Clock','T10','Intel'):
            result=run(get(flow,'pixels'),self.dir,FRAME=str(path)).split()
            self.assertEqual(result[:4],['P','720','1280',str(TIME)])
            self.assertEqual(len(result),8)
            self.assertTrue(result[4]==grid,flow)
            self.assertEqual(result[5],civic if flow=='CityTimers' else training)
            self.assertTrue(result[6].endswith('_NONE'))
            self.assertEqual(result[7],'E')
        self.assertEqual(run(get('T10','pixels'),self.dir,OWNER='com.launcher'),'BACKGROUND')
        self.assertEqual(run(get('T10','pixels'),self.dir,SIZE='540x960'),'SIZE')

    def test_compare_and_swap(self):
        def put(packet=GOOD,old='NONE',**kw):
            s=get('T10','clockResult').replace('$'+'{packet}',packet).replace('$'+'{previous}',old)
            return run(s,self.dir,**kw)
        self.assertEqual(put(),'SAVED '+GOOD)
        self.assertEqual((self.phone/'deadlines').stat().st_mode&0o777,0o600)
        self.assertEqual(put(),'CLOCK_CHANGED')
        for packet in [GOOD.replace('.236','.241'),GOOD.replace('.93','.09'),'0.0.0',GOOD+'..',
                       GOOD.replace('.93','.093'),GOOD.replace('1796661306',str(TIME-86401)),
                       GOOD.replace('1796661306.236','0.0'),GOOD.replace('1796661306.236','.')]:
            self.assertEqual(put(packet,GOOD),'BAD_CLOCK')
        self.assertEqual(put(GOOD,GOOD,NOW=str(TIME+91)),'BAD_CLOCK')
        self.assertEqual((self.phone/'deadlines').read_text().strip(),GOOD)
        self.assertEqual(put(GOOD.replace('.236','.145'),GOOD),'SAVED '+GOOD.replace('.236','.145'))

    def test_sparse_sample(self):
        from clock_probe import script,unpack,points
        pair=[]
        for name in ['timers1','timers2','queueCity','bothClaimed','postDiag']:
            path=self.dir/'source.txt'
            ref,timer,_=timer_screen(name,path)
            encoded=run(script(),self.dir,FRAME=str(path))
            self.assertLess(len(encoded),2000)
            parts=unpack(encoded).split()
            self.assertTrue(all(parts[4][i]==ref[i] for i in points()))
            self.assertEqual(parts[5],timer)
            if name in ('timers1','timers2'):pair.append(parts)
        test_code="""const {prepare,assert}=require('./test/util'),t=prepare('T10Clock');
let frames=JSON.parse(require('fs').readFileSync(0,'utf8')),stage='start',out;
for(let [i,p] of frames.entries()){
 const now=Number(p[3])+11*i;
 out=t.main({stage,pixels:'P 720 1280 '+now+' '+p[4]+' '+p[5]+' '+p[6]+'_NONE E',foreground:'READY '+(now+1)});
 if(i===0)assert.equal(out.reason,'CHECK_CLOCK')
 stage=out.stage;
}
assert.equal(out.write,1)
"""
        subprocess.run(['node','-e',test_code],cwd=ROOT,text=True,input=json.dumps(pair),check=True)

    def test_report(self):
        self.phone.mkdir()
        with patch.dict(os.environ,VMOS_RECEIVER_IP=''):
            self.assertEqual(run(notification(),self.dir),'LOCAL_ONLY')
        with patch.dict(os.environ,VMOS_RECEIVER_IP='192.0.2.1'):
            s=notification()
        with patch.dict(os.environ,VMOS_RECEIVER_IP="bad'input"):
            with self.assertRaises(ValueError):
                notification()
        self.assertEqual(run(s,self.dir),'NO_AUTH')
        (self.phone/'deadlines').write_text(GOOD)
        (self.phone/'receiver.auth').write_text('dummy')
        for reply,want in [('{"status":"recorded"}:200','SAVED_ONLY'),('{"status":"verified"}:200','VERIFIED_SCHEDULE'),('{"status":"duplicate","result":"verified"}:200','VERIFIED_SCHEDULE'),('{"status":"verified"}:503','UNVERIFIED'),('{}:401','BAD_AUTH'),('{}:422','STALE_OR_INVALID'),('garbage:200','UNVERIFIED')]:
            self.assertEqual(run(s,self.dir,REPLY=reply),want)
        self.assertEqual(run(s,self.dir,REPLY='',RC='60'),'HTTPS_ERROR_60')
if __name__=='__main__':unittest.main()
