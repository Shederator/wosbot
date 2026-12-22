"""Build small, independent VMOS imports from an audited VMOS template."""
from templates import ROOT,calibration,scripts
import offers
from start import prepend,check_due
import re, json, copy
SRC=ROOT/'src'
def load(file): return json.loads(file.read_text())
def compact(obj):return json.dumps(obj,sort_keys=True,separators=(',',':'))
def arrange(nodes,x=200,y=20):
    # Every branch has its own row. Reserve its width before the next card.
    height=y+220
    for node in nodes:
        node['position']=dict(x=x,y=y)
        x+=310
        width=x
        level=y+220
        for key in ('children','other'):
            cards=node['config'].get(key)
            if cards:
                edge,level=arrange(cards,x,level)
                width=max(width,edge)
        height=max(height,level)
        x=width
    return x,height
GET="""function get(k){return ctx[k]!=null?ctx[k]:(ctx.vars||{})[k]!=null?ctx.vars[k]:(ctx.variables||{})[k];}"""
def helper(nodes,description,src,inputs,output):
    h=copy.deepcopy(nodes[2])
    h['config'].update(script='function main(ctx){\n'+GET+'\n'+src+'\n}',description=description,
        injectVariables=inputs,variableMap=[dict(variable=output,value=output)])
    return h

def make_masks(nodes,masks,js):
    data=compact(masks)
    if len(js)+len(data)<9950:return [],js.replace('MASKS',data)
    refs=[];cards=[]
    # Reassemble string constants only. No code from a VMOS variable is evaluated.
    for i,start in enumerate(range(0,len(data),7800)):
        key='visualPart'+str(i)
        refs.append("get('"+key+"')")
        literal="'"+data[start:start+7800]+"'"
        assert not any(x in literal[1:-1] for x in ("\\","'","\n"))
        cards.append(helper(nodes,'Visual references '+str(i+1),'return {'+key+':'+literal+'};',[],key))
        nodes[5]['config']['injectVariables'].append(key)
    return cards,js.replace('MASKS',"JSON.parse("+('+'.join(refs))+")")

def clock_node(nodes,civic=False):
    glyphs=calibration('civic-digits' if civic else 'training-digits')
    source=(SRC/'clock.js').read_text().replace('DIGITS',compact(glyphs))
    source+=r"""
 var p=String(get('pixels')||'').trim().split(/\s+/),b=p[5]||'';
 if(!/^[0-9a-f]{1200}$/.test(b))return {countdowns:'INVALID'};
 return {countdowns:[p[3],decodeTime(b.slice(0,400)),decodeTime(b.slice(400,800)),decodeTime(b.slice(800))].join('.')};
"""
    if civic:
        source=source.replace('{1200}','{800}').replace('decodeTime(b.slice(0,400)),decodeTime(b.slice(400,800)),decodeTime(b.slice(800))','decodeTime(b.slice(0,400),true),decodeTime(b.slice(400,800),true)')
    nodes[5]['config']['injectVariables'].append('countdowns')
    return helper(nodes,'Read construction and research countdowns' if civic else 'Read three training countdowns',source,['pixels'],'countdowns')

def use_checked_input(nodes):
    action=nodes[-1]['config']['other'][0]['config']['children']
    guard=copy.deepcopy(nodes[3])
    guard['config'].update(variable='sent',content=(SRC/'action.sh').read_text(),description='Recheck game and frame age before one tap')
    receipt=helper(nodes,'Stop on unconfirmed input',"""if(String(get('sent')||'').trim()!=='SENT')throw new Error('Input guard declined');
 return {accepted:1};""",['sent'],'accepted')
    action[:1]=[guard,receipt]
    for i,n in enumerate(action):n['position']=dict(x=860+300*i,y=855)
    nodes[5]['config']['variableMap'].append(dict(variable='frameAt',value='frameAt'))

def build(name,refs,seconds=215,common=''):
    template=load(SRC/'base.json')
    loop=template['contents'][1]['config']
    nodes=loop['children']
    guard=nodes[0]['config']
    guard['children'][0]['config']['content']=offers.body(True)
    guard['other'][0]['config']['content']=offers.body(False)
    nodes[3]['config']['content']=(SRC/'frame.sh').read_text()
    if name=='CityTimers':
        cfg=nodes[3]['config']
        cfg['content']=cfg['content'].replace('(NR>=566 && NR<582)||(NR>=639 && NR<655)||(NR>=712 && NR<728)','(NR>=453 && NR<469)||(NR>=824 && NR<840)')
    if name=='Intel':
        shell=nodes[3]['config']['content']
        shell=shell.replace('NF!=720',(SRC/'intel.awk').read_text()+'\nNF!=720')
        shell=shell.replace('lights[2],lights[3]}','lights[2],lights[3];printf "~%s~%s",groups(avail,589,664,5,15,36,154),groups(cost,194,255,8,20,68,256)}')
        nodes[3]['config']['content']=shell
    nodes[4]['config']['content']=(SRC/'focus.sh').read_text().rstrip()
    route=common+(SRC/(name+'.js')).read_text()
    js=(SRC/'frame.js').read_text().replace('ROUTE',route)
    masks=refs
    for k in re.findall("match\\('([a-zA-Z0-9_]+)'\\)",js):
        assert k in masks,k
    cards,js=make_masks(nodes,masks,js)
    if len(js)>9900:
        js='\n'.join(line.strip() for line in js.splitlines() if line.strip() and not line.strip().startswith('//'))
    nodes[5]['config'].update(script=js,description=name+' readiness and verification')
    nodes[6]['config']['message']=name+' ${reason} stage=${stage}'
    use_checked_input(nodes)
    if name.startswith('T10'):
        from storage import install
        clock=clock_node(nodes)
        install(nodes)
        nodes.insert(4,clock)
    elif name=='CityTimers':
        nodes.insert(4,clock_node(nodes,True))
    loop.update(durationMin=seconds,durationMax=str(seconds+10),duration=str(seconds+10),description=name)
    prepend(template)
    if name=='T10':check_due(template,masks)
    template['contents'][-1:-1]=cards
    arrange(template['contents'])
    def walk(items):
        for item in items:
            cfg=item['config']
            if 'script' in cfg:yield len(cfg['script'].encode())
            for t in ['children','other']:yield from walk(cfg.get(t,[]))
    maxsize=max(walk(template['contents']))
    assert maxsize<=10000,(name,maxsize)
    output=ROOT/'flows'/(name+'.json')
    output.write_text(json.dumps(template,ensure_ascii=False,indent=2)+'\n')
    print(name,len(masks),'references, largest JS',maxsize,'bytes, import',output.stat().st_size,'bytes')


if __name__=='__main__':
    from probe import build as probe
    out=ROOT/'flows'
    out.mkdir(exist_ok=True)
    probe(load,helper,arrange)
    for action,label in [(True,'DismissOffer'),(False,'DismissOfferCheck')]:
        (out/(label+'.json')).write_text(json.dumps(offers.standalone(action),ensure_ascii=False,indent=2)+'\n')
    for name,args in scripts.items():
        build(name,*args)
