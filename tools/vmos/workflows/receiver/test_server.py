from hashlib import sha256
from http.client import HTTPConnection
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Thread
import json
import secrets
import time
import unittest
from server import Handler,Server,Receiver,PHONE,PUBLIC
from test_schedule import build_clock,NOW,TIMES

class TestReceiver(unittest.TestCase):
    def setUp(self):
        self.d=TemporaryDirectory()
        self.addCleanup(self.d.cleanup)
        self.path=Path(self.d.name)
        self.token=secrets.token_hex(32)
        self.cfg={'live':False,'pad':'local-test','device_digest':sha256(self.token.encode()).hexdigest()}
        self.app=Receiver(self.cfg,None,self.path)
        self.packet=build_clock().encode()

    def test_aggregate(self):
        for obj in [b'not JSON',b'{}',b'{"padCode":"somewhere-else"}',b'{"padCode":"local-test","taskBusinessType":1002,"raw":"sensitive result"}']:
            self.app.last_write=0
            self.assertEqual(self.app.notify(obj)[0],200)
        target=self.path/'notifications.json'
        self.assertNotIn('sensitive',target.read_text())
        self.assertNotIn('local-test',target.read_text())
        self.assertEqual(json.loads(target.read_text())['total'],{'other':3,'device_adb':1})
        self.assertFalse((self.path/'latest.json').exists())
        self.assertFalse((self.path/'owned.json').exists())
        after=Receiver(self.cfg,None,self.path)
        self.assertEqual(after.counts,self.app.counts)

    def test_auth(self):
        for value in ['','Bearer','Bearer '+self.token+'\n','Basic '+self.token,'Bearer '+'0'*64,'Bearer '+self.token*2]:
            self.assertFalse(self.app.valid(value))
        self.assertTrue(self.app.valid('Bearer '+self.token))

    def test_duplicate(self):
        self.assertEqual(self.app.clock(self.packet,NOW)[1]['status'],'recorded')
        other=Receiver(self.cfg,None,self.path)
        self.assertEqual(other.clock(self.packet,NOW+1),(200,{'status':'duplicate','result':'recorded'}))
        self.assertEqual(other.latest['times'],TIMES)
        self.assertNotIn(self.token,(self.path/'latest.json').read_text())

    def test_replay_and_conflict(self):
        self.app.clock(self.packet,NOW)
        for when,targets,status in [(NOW-1,TIMES,409),(NOW,[x+1 for x in TIMES],409),(NOW+1,TIMES,429),(NOW+15,TIMES,200)]:
            self.assertEqual(self.app.clock(build_clock(when,targets).encode(),max(NOW,when))[0],status)
        with self.app.lock:self.assertEqual(self.app.clock(self.packet,NOW)[0],409)

    def test_invalid(self):
        for bad in [b'',b'[]',b'{}',b'999',self.packet+b';',self.packet+b'\x00',
                    self.packet.replace(b'.120',b'.241'),self.packet.replace(b'.120',b'.59'),
                    self.packet.replace(b'.120',b'.099'),b'\xff',build_clock(NOW-181).encode(),
                    build_clock(NOW+6).encode(),build_clock(NOW,[NOW+86550]*3).encode()]:
            self.assertEqual(self.app.clock(bad,NOW)[0],422)
        self.assertIsNone(self.app.latest)

    def test_invalid_live_config(self):
        self.cfg['live']=True
        self.assertEqual(self.app.clock(self.packet,NOW)[0],503)
        self.assertFalse((self.path/'latest.json').exists())

    def test_endpoints(self):
        with Server(('127.0.0.1',0),Handler) as srv:
            srv.app=self.app
            t=Thread(target=srv.serve_forever,kwargs={'poll_interval':0.03},daemon=True)
            t.start()
            try:
                def http(method,url,body=None,auth=None):
                    conn=HTTPConnection(*srv.server_address,timeout=2)
                    try:
                        conn.request(method,url,body,headers={'Authorization':auth} if auth else {})
                        res=conn.getresponse()
                        return res.status,res.read()
                    finally:conn.close()
                self.assertEqual(http('GET',PUBLIC)[0],200)
                self.assertEqual(http('HEAD',PUBLIC),(200,b''))
                for uri in ['/','/status',PHONE,PUBLIC+'?q=1']:
                    self.assertEqual(http('GET',uri)[0],404)
                now=int(time.time())
                data=build_clock(now,[now+300,now+900,now+1800]).encode()
                self.assertEqual(http('POST',PUBLIC,data)[0],200)
                self.assertIsNone(self.app.latest)
                self.assertEqual(http('POST',PHONE,data)[0],401)
                self.assertEqual(http('POST',PHONE,data,'Bearer '+'a'*64)[0],401)
                auth='Bearer '+self.token
                self.assertEqual(http('POST',PHONE,b'0'*161,auth)[0],413)
                self.assertEqual(http('POST',PHONE,b'unknown',auth)[0],422)
                code,body=http('POST',PHONE,data,auth)
                self.assertEqual((code,json.loads(body)['status']),(200,'recorded'))
                self.assertNotIn(self.token.encode(),body)
                self.assertFalse((self.path/'owned.json').exists())
            finally:
                srv.shutdown()
                t.join(timeout=2)
if __name__=='__main__':unittest.main()
