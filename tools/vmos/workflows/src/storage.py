"""Use the template's existing ADB and control-node schema for an atomic update."""
from pathlib import Path
from copy import deepcopy
from ipaddress import IPv4Address
import os


def notification():
    host = os.environ.get("VMOS_RECEIVER_IP")
    address = str(IPv4Address(host)) if host else "disabled"
    return Path(__file__).with_name("notify.sh").read_text().replace("@RECEIVER_IP@", address)


def install(nodes):
    vars=nodes[5]['config']['variableMap']
    vars.extend(dict(variable=k,value=k) for k in ['write','packet','previous'])
    commit=deepcopy(nodes[3])
    store=Path(__file__).with_name('store.sh').read_text()
    commit['config'].update(content=store+"\nwrite_clock '${packet}' '${previous}'\n",variable='clockResult',description='Write verified queue deadlines on this phone only')
    check=deepcopy(nodes[2])
    check['config'].update(script="""function main(ctx) {
 function get(k){return ctx[k]!=null?ctx[k]:(ctx.vars||{})[k]!=null?ctx.vars[k]:(ctx.variables||{})[k];}
 if(String(get('clockResult')||'').trim()!=='SAVED '+get('packet')) throw new Error('Clock commit not confirmed');
 return {saved:1};
}""",injectVariables=['clockResult','packet'],variableMap=[dict(variable='saved',value='saved')],description='Require matching receipt')
    gate=deepcopy(nodes[-1])
    gate['config'].update(conditionV3=[[dict(relation='equal',useVariable='write',result='1')]],children=[commit,check],other=[])
    for n,x,y in [(gate,3150,265),(commit,3430,465),(check,3710,465),(nodes[-2],3440,265),(nodes[-1],3740,265)]:
        n['position']={'x':x,'y':y}
    nodes.insert(6,gate)
    # A slow request must never separate a visual match from its click.
    # The write stage has no tap. Acquire a new frame before closing the sidebar.
    notify=deepcopy(nodes[3])
    notify['config'].update(content=notification(),
                            variable='receipt',description='Post the phone clock to the receiver over HTTPS')
    notice=deepcopy(nodes[-2])
    notice['config'].update(message='VMOS deadlines ${receipt}')
    post=deepcopy(gate)
    post['config']['children']=[notify,notice]
    for n,x,y in [(post,4030,265),(notify,4310,465),(notice,4600,465)]:
        n['position']={'x':x,'y':y}
    nodes.append(post)
