"""Map the real frame into the small VMOS asynchronous result field.
Only the sidebar anchors, row status controls and clock bands are included.
No other screen data, identity or credentials are returned."""
from templates import ROOT,QUEUES
from itertools import groupby

def points():
    cells=set()
    for key in 'fold cityTab head research infantry lancer marksman arrow completed green idle'.split():
        x,y,w,_,q=QUEUES[key]
        for dy in {'arrow':[-12,0,12],'green':[-12,0,12],'completed':[-12,0,12],'idle':[-24,-12,0]}.get(key,[0]):
            cells.update((y+dy+i//w)*120+x+i%w for i in range(len(q)))
    for i in range(3):
        for yy in range(105+(i-1)*12,108+(i-1)*12):
            cells.update([yy*120+xx for xx in range(64,67)])
    return cells

def runs():
    pairs=[]
    for row,items in groupby(sorted(points()),lambda i:i//120):
        cols=[v%120 for v in items]
        for _,entries in groupby(enumerate(cols),lambda p:p[1]-p[0]):
            span=[j for i,j in entries]
            pairs.append((row,span[0],span[-1]))
    return pairs

def script():
    path=ROOT/'src'/'frame.sh'
    frame=path.read_text()
    spans=';'.join(','.join(map(str,r)) for r in runs())
    frame=frame.replace('BEGIN {','''BEGIN {
  n=split("'''+spans+'''",v,";")
  for(i=1;i<=n;i++) {
    split(v[i],a,",")
    for(j=a[2];j<=a[3];j++)use[120*a[1]+j]=1
  }''')
    # Encode only the measured cells in their deterministic order. All absent
    # positions are reconstructed as zeros and can never be used for taps.
    frame=frame.replace('line=line code($i)','if((row*120+int((i-1)/6)) in use)line=line code($i)')
    frame=frame[:frame.index('clock=NONE')]
    return frame+'''after=$(date +%s)
if [ "$((after-stamp))" -gt 4 ];then echo SLOW;exit 0;fi
printf 'S 720 1280 %s %s %s E\\n' "$stamp" "$pixels" "$after" | gzip -c | base64 | tr -d '\\r\\n'
'''
def unpack(encoded):
    import base64,gzip,re
    text=gzip.decompress(base64.b64decode(encoded,validate=True)).decode('ascii')
    p=text.split()
    if len(p)!=9 or p[:3]!=['S','720','1280'] or p[-1]!='E':raise ValueError('format')
    if not (len(p[3])==len(p[7])==10 and 0<=int(p[7])-int(p[3])<=4):raise ValueError('age')
    if len(p[4])!=len(points()) or not re.fullmatch(r'[A-Za-z0-9_~]+',p[4]):raise ValueError('pixels')
    if not re.fullmatch('[a-f0-9]{1200}',p[5]) or not re.fullmatch(r'\d+(\.\d+){4}',p[6]):raise ValueError('bands')
    image=['0']*25680
    for i,val in zip(sorted(points()),p[4]):image[i]=val
    return ' '.join(['P','720','1280',p[3],''.join(image),p[5],p[6],p[7],'E'])
if __name__=='__main__':print(script())
