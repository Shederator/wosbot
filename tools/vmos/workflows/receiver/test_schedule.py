"""All provider calls are simulated. These tests have no access to VMOS credentials."""
from copy import deepcopy
from pathlib import Path
from tempfile import TemporaryDirectory
import json
import unittest
from schedule import as_date, cron, digest, parse_clock, Refused, SLOTS, sync, entries,scheduled_starts

NOW=1796650702
TIMES=[1796661542,1796695515,1796695678]
def build_clock(now=NOW,targets=TIMES):
    return str(now)+''.join('.%s.120'%(x-120) for x in targets)

class Stub:
    def __init__(self):
        self.rows={}
        self.writes=[]
        self.saved={i:{'id':i,'content':{'contents':[{'type':'simulated','id':i}]}} for i in (8,9)}
        self.cfg={'pad':'local-test','live':True,'pins':{
            k:{'id':i,'sha256':digest(self.saved[i]['content'])}
            for i,k in enumerate(('refresh','training'),8)}}
        self.lost=None
        self.mismatch=False
        self.failed=False

    def call(self,route,payload):
        if route=='scripts/get':return deepcopy(self.saved[payload['scriptId']])
        if route=='scheduled-tasks/list':return dict(list=deepcopy(list(self.rows.values())),total=len(self.rows))
        action=route.split('/')[-1]
        self.writes.append((action,deepcopy(payload)))
        if action=='create':
            assert payload['enabled'] is False and payload['oneShot'] is True
            assert payload['padCodes']==['local-test']
            key=len(self.rows)+100
            self.rows[key]=dict(payload,id=key,deviceId=payload['padCodes'][0],lastRunAt=None)
            result=[dict(id=key)]
        elif action=='update':
            key=payload['taskId']
            assert payload['padCode']=='local-test'
            self.rows[key].update(payload)
            result=True
        elif action=='toggle':
            key=payload['taskId']
            self.rows[key]['enabled']=payload['enabled']
            result=True
        else:raise AssertionError('unexpected operation')
        row=self.rows[key]
        s,m,h,d,month,_=row['cronExpr'].split(' ')
        if row['enabled']:
            row['nextRunAt']=f'2026-{int(month):02d}-{int(d):02d}T{int(h):02d}:{int(m):02d}:{int(s):02d}'
            if self.mismatch:row['nextRunAt']='2000-01-01T00:00:00'
        else:row['nextRunAt']=None
        if self.lost==action:
            self.lost=None
            raise TimeoutError()
        return result

    def fired(self,key):
        row=self.rows[key]
        row.update(enabled=False,lastRunAt=row['nextRunAt'],nextRunAt=None)

class TestSync(unittest.TestCase):
    def setUp(self):
        self.temp=TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.folder=Path(self.temp.name)
        self.api=Stub()
        self.cfg=self.api.cfg
        self.ledger=self.folder/'owned.json'

    def post(self,now=NOW,targets=TIMES):
        return sync(self.api,self.cfg,parse_clock(build_clock(now,targets),now),now,self.folder)

    def test_record_mode(self):
        self.cfg['live']=False
        self.assertEqual(sync(None,self.cfg,{},NOW,self.folder),'recorded')
        self.assertFalse(self.ledger.exists())

    def test_day_rollover(self):
        self.assertEqual(cron(TIMES[0]),'2 39 0 8 12 *')
        self.assertEqual(cron(TIMES[1]),'15 5 10 8 12 *')
        self.assertEqual(as_date(TIMES[2]).isoformat(),'2026-12-08T10:07:58')

    def test_observed_provider_lag(self):
        packet='1796650702.1796661306.236.1796695422.93.1796695605.73'
        report=parse_clock(packet,NOW)
        starts=scheduled_starts(report)
        self.assertEqual(starts,[TIMES[0]-65,TIMES[1],TIMES[2]])
        for i,trigger in enumerate(starts):
            for lag in [0,5,8,63,64,69]:
                launch=max(report['times'][i],trigger+lag)
                self.assertTrue(60<=launch-report['ends'][i]<=240)
        self.assertEqual(sync(self.api,self.cfg,report,NOW,self.folder),'verified')
        self.assertEqual(self.api.rows[100]['cronExpr'],cron(starts[0]))
        self.assertEqual(json.loads(self.ledger.read_text())['infantry']['source'],TIMES[0])

    def test_keep_close_slots_unchanged(self):
        self.assertEqual(scheduled_starts({'times':[1060,1150,1240],'ends':[1000]*3}),[1060,1150,1240])

    def test_basic(self):
        self.assertEqual(self.post(),'verified')
        self.assertEqual(len(self.api.rows),4)
        self.assertEqual(set(json.loads(self.ledger.read_text())),set(SLOTS))
        for j,t in enumerate(TIMES+[NOW+3600]):
            row=self.api.rows[100+j]
            self.assertTrue(row['enabled'])
            self.assertEqual(row['scriptId'],8 if j==3 else 9)
            self.assertEqual(row['nextRunAt'],as_date(t).isoformat())
        self.assertEqual(len(self.api.writes),8)
        self.post(NOW+50)
        self.assertEqual(len(self.api.writes),8)

    def test_wrong_hash(self):
        self.api.saved[9]['content']['contents'][0]['type']='changed'
        with self.assertRaises(Refused):self.post()
        self.assertEqual(self.api.writes,[])

    def test_same_pin(self):
        self.cfg['pins']['refresh']=self.cfg['pins']['training']
        with self.assertRaises(Refused):self.post()
        self.assertFalse(self.api.writes)

    def test_lost_create_cannot_adopt(self):
        self.api.lost='create'
        with self.assertRaises(TimeoutError):self.post()
        with self.assertRaises(Refused):self.post(NOW+60)
        self.assertEqual(len(self.api.writes),1)
        self.assertFalse(self.api.rows[100]['enabled'])

    def test_lost_toggle(self):
        self.api.lost='toggle'
        with self.assertRaises(TimeoutError):self.post()
        self.assertEqual(self.post(NOW+60),'verified')
        self.assertEqual(len(self.api.rows),4)
        self.assertEqual(len(self.api.writes),8)

    def test_lost_update_changed_target(self):
        self.post()
        self.api.lost='update'
        with self.assertRaises(TimeoutError):self.post(NOW+30,[TIMES[0]-200,*TIMES[1:]])
        self.post(NOW+60,[TIMES[0]-180,*TIMES[1:]])
        self.assertEqual(len(self.api.rows),4)
        self.assertEqual(self.api.rows[100]['cronExpr'],cron(TIMES[0]-180))

    def test_wrong_next_run_quarantined(self):
        self.api.mismatch=True
        with self.assertRaises(Refused):self.post()
        self.assertFalse(self.api.rows[100]['enabled'])
        with self.assertRaises(Refused):self.post(NOW+120)
        self.assertEqual(len(self.api.rows),1)

    def test_provider_edit(self):
        self.post()
        self.api.rows[101]['deviceId']='different'
        with self.assertRaises(Refused):self.post(NOW+30,[TIMES[0]+45,*TIMES[1:]])
        self.assertEqual(len(self.api.writes),8)

    def test_stopped(self):
        self.post()
        self.api.rows[103]['enabled']=False
        with self.assertRaises(Refused):self.post(NOW+35)
        self.assertEqual(len(self.api.writes),8)

    def test_missing(self):
        self.post()
        del self.api.rows[101]
        with self.assertRaises(Refused):self.post(NOW+45)
        self.assertEqual(len(self.api.writes),8)

    def test_unknown_active(self):
        self.api.rows[4]={'taskName':'WOS T10 marksman','id':4,'enabled':True}
        with self.assertRaises(Refused):self.post()
        self.assertFalse(self.api.writes)

    def test_refresh_replaced_after_fired(self):
        self.post()
        self.api.fired(103)
        self.post(NOW+3650)
        self.assertEqual(self.api.rows[104]['cronExpr'],cron(NOW+7250))
        self.assertEqual(len(self.api.writes),10)

    def test_due_while_hourly(self):
        self.post(targets=[NOW+3602,*TIMES[1:]])
        self.assertEqual(self.api.rows[100]['cronExpr'],cron(NOW+3602))
        self.assertGreaterEqual(as_date(NOW+3707).isoformat(),self.api.rows[103]['nextRunAt'])
        self.assertGreaterEqual(self.api.rows[103]['nextRunAt'],as_date(NOW+3692).isoformat())

    def test_no_repeat(self):
        targets=[NOW-20,*TIMES[1:]]
        self.post(targets=targets)
        self.api.fired(100)
        self.post(NOW+90,targets)
        self.assertEqual(len(self.api.writes),8)
        self.post(NOW+130,[NOW+15000,*TIMES[1:]])
        self.assertEqual(len(self.api.writes),10)
        self.assertTrue(self.api.rows[104]['enabled'])

    def test_conflict_before_writes(self):
        with self.assertRaises(Refused):self.post(targets=[TIMES[0],TIMES[0]+4,TIMES[2]])
        self.assertFalse(self.api.writes)
if __name__=='__main__':unittest.main()
