"""Emit one self-contained local HTML file and a calendar with no alarms."""
from pathlib import Path
from datetime import date,timedelta
import subprocess
import json

SRC=Path(__file__).resolve().parent
ROOT=SRC.parent
OUT=ROOT/'dist'
def inputs():
    facts=ROOT/'records/facts.json'
    clock=ROOT/'records/clock.json'
    if not facts.exists() and not clock.exists():
        example=json.loads((SRC/'example.json').read_text())
        return dict(example['facts'],sample=True),example['clock']
    return json.loads(facts.read_text()),json.loads(clock.read_text())
def js(data):return json.dumps(data,ensure_ascii=False,separators=(',',':')).replace('<','\\u003c')
def build():
    plan,clock=inputs()
    OUT.mkdir(exist_ok=True)
    raw=(SRC/'page.html').read_text()
    for k,filename in [('CSS_HERE','style.css'),('MODEL_HERE','model.js'),('APP_HERE','app.js')]:
        raw=raw.replace(k,(SRC/filename).read_text())
    raw=raw.replace('PLAN_DATA',js(plan)).replace('CLOCK_DATA',js(clock))
    assert 'http://' not in raw and 'https://' not in raw and 'Bearer ' not in raw
    (OUT/'WOS.html').write_text(raw)
    events=json.loads(subprocess.check_output(['node','-e',
        "console.log(JSON.stringify(require('./model')(JSON.parse(require('fs').readFileSync(0,'utf8'))).events))"],cwd=SRC,input=json.dumps(plan).encode()))
    assert len(events)==27
    lines=['BEGIN:VCALENDAR','VERSION:2.0','PRODID:-//WOS//WOS 90 days//EN','CALSCALE:GREGORIAN','X-WR-CALNAME:WOS projected events']
    for e in events:
        d=date.fromisoformat(e['date'])
        s=d.strftime('%Y%m%d')
        duration={'Alliance Showdown':6,'SvS preparation':5}.get(e['name'],1)
        tip=e['tip'].replace(',','\\,')
        lines+=['BEGIN:VEVENT','UID:wos-'+s+'@wos.local','DTSTAMP:20261221T000000Z',
                'DTSTART;VALUE=DATE:'+s,'DTEND;VALUE=DATE:'+(d+timedelta(days=duration)).strftime('%Y%m%d'),
                'SUMMARY:Projected C'+str(e['cycle'])+' '+e['name'],'STATUS:TENTATIVE','TRANSP:TRANSPARENT',
                'DESCRIPTION:Projected UTC date. Verify the live game calendar. '+tip,'END:VEVENT']
    lines.append('END:VCALENDAR')
    def fold(s):
        out=['']
        for ch in s:
            if len((out[-1]+ch).encode())>74:out.append(' ')
            out[-1]+=ch
        return '\r\n'.join(out)
    (OUT/'WOS-projected.ics').write_bytes((''.join(fold(a)+'\r\n' for a in lines)).encode())
    print('Built self-contained HTML and',len(events),'tentative calendar entries')
if __name__=='__main__':build()
