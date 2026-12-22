"""Use the known launch card only for the Android launcher, never over another app."""
from copy import deepcopy
from pathlib import Path
import json
def prepend(template):
    source=Path(__file__).parent
    launch=json.loads((source/'launch.json').read_text())['contents']
    init,loop=template['contents']
    current=loop['config']['children']
    probe=deepcopy(current[3])
    probe['config'].update(content=(source/'surface.sh').read_text(),variable='surface',description='Allow WOS or the device launcher only')
    gate=deepcopy(current[0])
    gate['config'].update(conditionV3=[[dict(relation='equal',useVariable='surface',result='HOME')]],children=launch[:2],other=[])
    for i,n in enumerate([probe,gate,init,loop]):
        n['position']={'x':250+i*300,'y':20}
    for i,n in enumerate(gate['config']['children']):
        n['position']={'x':560+i*280,'y':265}
    template['contents']=[probe,gate,init,loop]

def check_due(template,refs):
    """A delayed task can wait up to 69 seconds outside the game."""
    surface,gate=template['contents'][:2]
    loop=template['contents'][-1]['config']['children']
    enabled=''.join('1' if ('camp'+k) in refs and ('bubble'+k) in refs else '0' for k in 'ILM')
    body=Path(__file__).with_name('check_due.sh').read_text().replace('SUPPORTED',enabled)
    read=deepcopy(surface)
    read['config'].update(description='Wait for a verified camp deadline',variable='dueStatus',content=body)
    again=deepcopy(gate)
    again['config'].update(conditionV3=[[dict(relation='equal',useVariable='dueStatus',result='WAIT')]],
                           children=[deepcopy(read)],other=[])
    last=deepcopy(gate)
    stop=next(n for n in loop if n['type']=='ifElse' and n['config']['children'][0]['type']=='endTask')
    message=deepcopy(loop[1])
    message['config']['message']='T10 preflight ${dueStatus}'
    last['config'].update(conditionV3=[[dict(relation='equal',useVariable='dueStatus',result='DUE')]],
                          children=[deepcopy(message)],other=[deepcopy(message),deepcopy(stop['config']['children'][0])])
    template['contents'][:0]=[read,again,deepcopy(again),last]
