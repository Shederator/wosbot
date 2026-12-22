"""Read-only verification for a new VMOS Task Center import.

Pass the local flow name and its saved script ID.
A cloud receipt is import evidence only. No device, schedule or dispatch is used.
"""
from pathlib import Path
import argparse
from datetime import timezone, datetime
import hashlib
import json
import os
import subprocess
import sys
from tempfile import NamedTemporaryFile

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'receiver'))
from schedule import digest

def comparable(x):
    # Only visual metadata on VMOS cards can vary. Never skip a config name.
    if type(x) is dict:
        is_card='type' in x and type(x.get('config')) is dict
        return {key:comparable(value) for key,value in x.items()
                if not (is_card and key in ('position','name'))}
    if type(x) is list:return [comparable(v) for v in x]
    return x

def fetch(template_id):
    cmd=[os.environ.get('VMOS_CLI','vmos'),
         'api','automation','scripts','get','--params',json.dumps({'scriptId':template_id}),'--json']
    result=subprocess.run(cmd,capture_output=True,text=True,timeout=40)
    if result.returncode:raise ValueError('VMOS read failed')
    response=json.loads(result.stdout)
    data=response['data']
    if data['id']!=template_id or data['category']!='user':raise ValueError('Wrong script or category')
    return data

def verify(local,remote):
    if type(remote) is str:remote=json.loads(remote)
    if digest(comparable(local))!=digest(comparable(remote)):
        raise ValueError('Content differs from the import. Stop before dispatch.')
    return {'sha256':digest(remote),'source_sha256':digest(local),
            'execution_sha256':digest(comparable(remote))}

def store_record(path,data):
    with NamedTemporaryFile(mode='w',dir=path.parent,delete=False) as f:
        json.dump(data,f,ensure_ascii=False,indent=2)
        f.flush()
        os.fsync(f.fileno())
    Path(f.name).replace(path)

def check(flow,key):
    if not flow.isalnum():raise ValueError('Unknown file')
    src=ROOT/'flows'/(flow+'.json')
    local=json.loads(src.read_text())
    data=fetch(key)
    remote=json.loads(data['content']) if isinstance(data['content'],str) else data['content']
    hashes=verify(local,remote)
    record=dict(flow=flow,id=key,read_at=datetime.now(timezone.utc).isoformat(),
                saved_at=data.get('updatedAt'),**hashes)
    target=ROOT/'readback'/(flow+'.'+str(key))
    target.mkdir(parents=True,mode=0o700,exist_ok=True)
    store_record(target/'content.json',remote)
    store_record(target/'verification.json',record)
    return record

def pins():
    # Only fresh readbacks, using the account's expected script IDs. Caller
    # still needs runtime evidence before scheduling can be armed.
    parser=argparse.ArgumentParser()
    parser.add_argument('flow')
    parser.add_argument('scriptId',type=int)
    parser.add_argument('trainingId',nargs='?',type=int)
    args=parser.parse_args()
    if args.flow=='pins':
        if not args.trainingId or args.trainingId==args.scriptId:
            raise ValueError('Use distinct timer and training IDs')
        result={}
        for name,key,target in [('refresh',args.scriptId,'T10Clock'),('training',args.trainingId,'T10')]:
            rec=check(target,key)
            result[name]={'id':rec['id'],'sha256':rec['sha256']}
        store_record(ROOT/'readback'/'candidate-pins.json',result)
        print('Both saved templates match. No schedules or credentials changed.')
    else:
        r=check(args.flow,args.scriptId)
        print(args.flow,r['id'],'verified',r['execution_sha256'][:16])
if __name__=='__main__':
    try:pins()
    except (ValueError,KeyError,TimeoutError,OSError,subprocess.TimeoutExpired) as exc:
        print('Readback failed safely',type(exc).__name__)
        sys.exit(1)
