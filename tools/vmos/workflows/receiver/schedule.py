"""VMOS's documented V2 JSON API. No generic HTTP or device command interface."""
import datetime as dt
import hashlib
import http.client
import json
import os
import re
import time

API_TZ=dt.timezone(dt.timedelta(hours=8))
PREFIX='/vcpcloud/api/padApi/automation/'
SLOTS=('infantry','lancer','marksman','refresh')
ACTIONS={'scripts/get','scheduled-tasks/list','scheduled-tasks/create','scheduled-tasks/update','scheduled-tasks/toggle'}
class Refused(Exception): pass

def require(ok):
    if not ok:raise Refused('VMOS confirmation required')

def parse_clock(body,now):
    if not re.fullmatch(r'[0-9]{10}(?:\.[0-9]{10}\.[0-9]{2,3}){3}',body):
        raise ValueError('bad format')
    a=list(map(int,body.split('.')))
    if not -5<=now-a[0]<=180:raise ValueError('stale')
    ends=a[1::2]
    offsets=a[2::2]
    if any(not 60<=s<=240 for s in offsets) or '.0' in body:raise ValueError('invalid margin')
    if any(not a[0]-86400<=x<=a[0]+86400 for x in ends):raise ValueError('invalid end')
    return {'observed':a[0],'ends':ends,'times':[x+y for x,y in zip(ends,offsets)]}

def digest(content):
    if isinstance(content,str):content=json.loads(content)
    if not isinstance(content,dict) or not content.get('contents'):raise Refused('empty script')
    return hashlib.sha256(json.dumps(content,sort_keys=True,separators=(',',':'),ensure_ascii=False).encode()).hexdigest()

def sign(secret,stamp,path,payload):
    return hashlib.sha256((secret+str(stamp)+path).encode('utf-8')+payload).hexdigest()

class VMOS:
    def __init__(self,cred): self.cred=cred
    def call(self,action,body):
        require(action in ACTIONS)
        path=PREFIX+action
        payload=json.dumps(body,separators=(',',':'),ensure_ascii=False).encode('utf-8')
        ts=str(int(time.time()))
        headers={'Content-Type':'application/json','X-Access-Key':self.cred['access_key'],
                 'X-Timestamp':ts,'X-Sign':sign(self.cred['secret_key'],ts,path,payload)}
        c=http.client.HTTPSConnection('api.vmoscloud.com',timeout=6)
        try:
            c.request('POST',path,body=payload,headers=headers)
            r=c.getresponse()
            require(r.status==200)
            response=json.loads(r.read(2_000_000))
            require(isinstance(response,dict) and response.get('code')==200)
            return response['data']
        except http.client.HTTPException:
            raise Refused('provider unavailable') from None
        finally:c.close()

def entries(api):
    rows=[]
    for page in range(1,11):
        data=api.call('scheduled-tasks/list',dict(page=page,size=100))
        require(type(data['list']) is list)
        rows.extend(data['list'])
        if len(rows)>=int(data['total']):
            require(len({x['id'] for x in rows})==len(rows)==int(data['total']))
            return rows
        require(len(data['list'])>0)
    raise Refused('schedule inventory exceeds bound')

def pin(api,pins):
    for k in ('refresh','training'):
        template=pins[k]
        require(type(template['id']) is int and template['id']>0)
        saved=api.call('scripts/get',dict(scriptId=template['id']))
        require(saved['id']==template['id'] and digest(saved['content'])==template['sha256'])
    require(pins['refresh']['id']!=pins['training']['id'])

def as_date(when):
    return dt.datetime.fromtimestamp(when,API_TZ).replace(tzinfo=None)

def cron(when):
    d=as_date(when)
    return f'{d.second} {d.minute} {d.hour} {d.day} {d.month} *'

def persist(path,record):
    tmp=path.with_suffix('.stage')
    with tmp.open('w') as f:
        json.dump(record,f)
        f.flush()
        os.fsync(f.fileno())
    tmp.replace(path)

def fixed_job(cfg,slot,when):
    pin_key='refresh' if slot=='refresh' else 'training'
    return dict(taskName='WOS T10 '+slot,scriptId=cfg['pins'][pin_key]['id'],
                enabled=True,oneShot=True,params='{}',cronExpr=cron(when))

def scheduled_starts(report):
    """Allow for the longest observed VMOS dispatch lag without early gameplay.

    A pinned T10 script waits outside WOS until the exact clock value. Keep
    nearby targets separate when a preflight might overlap the earlier camp.
    """
    requested=report['times']
    dispatch=requested.copy()
    for i,target in enumerate(requested):
        earlier=[x for x in requested if x<target]
        # Preserve a 90-second gap after the preceding requested action.
        left=max(earlier)+90 if earlier else 0
        if target-left>=90:
            dispatch[i]=max(left,min(target,report['ends'][i]+171))
    return dispatch

def owned(row,job,cfg):
    return (row.get('oneShot') is True and row.get('deviceId')==cfg['pad']
            and all(row.get(k)==job[k] for k in ('taskName','scriptId','params')))

def confirmed(row,job,when,cfg):
    return (owned(row,job,cfg) and row.get('enabled') is True
            and row.get('cronExpr')==job['cronExpr']
            and row.get('nextRunAt')==as_date(when).isoformat(timespec='seconds'))

def by_id(rows,key):
    return next((x for x in rows if x.get('id')==key),None)

def disabled(row,job,cfg):
    return (row and owned(row,job,cfg) and row.get('enabled') is False
            and row.get('cronExpr')==job['cronExpr'])

def read_owned(rows,known,slot,cfg,now):
    old=known.get(slot)
    if not old:return None
    # A lost create response has no trusted task ID. Never adopt a matching
    # name, assume a failed create, or issue a second write for that slot.
    require(type(old.get('id')) is int)
    row=by_id(rows,old['id'])
    job=fixed_job(cfg,slot,old['time'])
    require(row and owned(row,job,cfg))
    require(not any(x['id']!=old['id'] and x.get('taskName')==job['taskName']
                    and x.get('enabled') for x in rows))
    if confirmed(row,job,old['time'],cfg):
        old.pop('uncertain',None)
        return row
    # A disabled job must have actually fired. Manual suspension or editing
    # must persist, even when a later phone reading is perfectly valid.
    require(disabled(row,job,cfg) and not old.get('uncertain') and old['time']<=now
            and row.get('lastRunAt') and row['lastRunAt']>=as_date(old['time']-5).isoformat())
    return row

def commit(api,cfg,slot,ts,source,row,ledger,known):
    job=fixed_job(cfg,slot,ts)
    pending={'time':ts,'source':source,'uncertain':True}
    updating=row and row.get('enabled')
    if updating:pending['id']=row['id']
    known[slot]=pending
    persist(ledger,known)
    if updating:
        key=row['id']
        api.call('scheduled-tasks/update',dict(job,taskId=key,padCode=cfg['pad']))
    else:
        # Only enable a new one-shot after observing its exact disabled config.
        created=api.call('scheduled-tasks/create',dict(job,enabled=False,padCodes=[cfg['pad']]))
        require(type(created) is list and len(created)==1)
        key=created[0]['id']
        require(type(key) is int and key>0)
        pending['id']=key
        persist(ledger,known)
        check=by_id(entries(api),key)
        require(disabled(check,job,cfg) and not check.get('lastRunAt'))
        api.call('scheduled-tasks/toggle',dict(taskId=key,enabled=True))
    rows=entries(api)
    check=by_id(rows,key)
    if not check or not confirmed(check,job,ts,cfg):
        if check and owned(check,job,cfg) and check.get('enabled'):
            api.call('scheduled-tasks/toggle',{'taskId':key,'enabled':False})
        raise Refused('one-shot not verified')
    known[slot]={'time':ts,'id':key,'source':source}
    persist(ledger,known)
    return rows

def sync(api,cfg,report,now,state):
    if cfg.get('live') is not True:return 'recorded'
    require(set(cfg['pins'])=={'training','refresh'} and cfg.get('pad'))
    pin(api,cfg['pins'])
    rows=entries(api)
    ledger=state/'owned.json'
    known=json.loads(ledger.read_text()) if ledger.is_file() else {}
    require(set(known)<=set(SLOTS))
    # Validate every prior job before writing even the first slot.
    prior={k:read_owned(rows,known,k,cfg,now) for k in SLOTS}
    for slot in SLOTS:
        name=fixed_job(cfg,slot,now)['taskName']
        require(not any(x.get('taskName')==name and x.get('enabled')
                        and (not prior[slot] or prior[slot]['id']!=x['id']) for x in rows))
    actions=[]
    reserved=[]
    # Keep the hourly reader anchored when a training receipt arrives early.
    triggers=scheduled_starts(report)
    for slot,source in zip(SLOTS,report['times']+[report['observed']+3600]):
        old=known.get(slot,{})
        row=prior[slot]
        ts=source if slot=='refresh' else triggers[SLOTS.index(slot)]
        active=row and row['enabled']
        if active and slot=='refresh':
            require(old['time']>=now)
            if all(abs(old['time']-x)>=105 for x in reserved+[a[1] for a in actions]):continue
            ts=old['time']
        elif active and abs(old['source']-source)<=4:
            require(old['time']>=now)
            reserved.append(old['time'])
            continue
        if active:require(old['time']>now+30)
        if not active and old and abs(old['source']-source)<=4:
            # Do not repeat a fired job for the same training cycle.
            continue
        if ts<now+30:
            require(slot!='refresh')
            ts=now+50+SLOTS.index(slot)*105
        actions.append((slot,ts,source))
    # Navigation on a single phone must remain serial. Never change an actual
    # queue deadline to make room for a passive clock read.
    planned=[]
    for slot,ts,source in actions:
        if slot=='refresh':
            for busy in sorted(reserved):
                if abs(ts-busy)<105:ts=busy+105
        else:
            require(all(abs(ts-x)>=90 for x in reserved))
        planned.append((slot,ts,source))
        reserved.append(ts)
    for slot,ts,source in planned:
        row=prior[slot]
        if row:
            check=by_id(rows,row['id'])
            require(check==row)
        rows=commit(api,cfg,slot,ts,source,row,ledger,known)
    if known:persist(ledger,known)
    return 'verified'
