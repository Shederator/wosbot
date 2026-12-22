"""HTTPS is terminated at Caddy. No callback payload, API credential, or token is logged."""
from __future__ import annotations
from collections import Counter
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Lock, BoundedSemaphore
import json
import os
import re
import secrets
import time

from schedule import parse_clock, sync, VMOS, Refused

PUBLIC = '/v1/vmos/callback'
PHONE = '/v1/wos/t10'

def store_file(path, value):
    tmp = path.with_suffix('.new')
    with tmp.open('w') as f:
        json.dump(value, f, separators=(',', ':'))
        f.flush()
        os.fsync(f.fileno())
    tmp.replace(path)

class Receiver:
    def __init__(self, cfg, api, state):
        self.cfg,self.api,self.state=cfg,api,Path(state)
        self.lock=Lock()
        self.events_lock=Lock()
        prior=self.state/'notifications.json'
        self.counts=Counter()
        if prior.is_file():
            data=json.loads(prior.read_text())
            self.counts.update(data.get('total',data.get('since_start',{})))
        self.last_write=0
        self.latest=None
        path=self.state/'latest.json'
        if path.is_file():
            self.latest=json.loads(path.read_text())

    def valid(self, header):
        if not re.fullmatch(r'Bearer [0-9a-f]{64}',header):
            return False
        return secrets.compare_digest(sha256(header[7:].encode('ascii')).hexdigest(),self.cfg['device_digest'])

    def notify(self,body):
        # Unauthenticated VMOS events are evidence only. Keep no raw payloads,
        # device codes, task IDs, commands, SMS, or caller-selected labels.
        kind='other'
        try:
            obj=json.loads(body) if body else None
            if type(obj) is dict and obj.get('padCode')==self.cfg['pad']:
                kind='device_adb' if str(obj.get('taskBusinessType'))=='1002' else 'device_other'
        except (ValueError,UnicodeError,RecursionError):
            pass
        with self.events_lock:
            self.counts[kind]+=1
            if time.monotonic()-self.last_write>=5:
                store_file(self.state/'notifications.json',{'total':dict(self.counts),'last_at':int(time.time())})
                self.last_write=time.monotonic()
        return 200,{'code':200,'msg':'success'}

    def clock(self, body, now):
        try:
            packet=body.decode('ascii').strip()
            report=parse_clock(packet,now)
        except (ValueError,UnicodeError):
            return 422,{'status':'invalid_clock'}
        if not self.lock.acquire(blocking=False):
            return 409,{'status':'busy'}
        try:
            if self.latest:
                if report['observed']<self.latest['observed']:
                    return 409,{'status':'older_clock'}
                if report['observed']==self.latest['observed']:
                    if report['times']!=self.latest['times']:
                        return 409,{'status':'conflict'}
                    return 200,{'status':'duplicate','result':self.latest['result']}
                if now-self.latest['received']<15:
                    return 429,{'status':'too_frequent'}
            try:
                result=sync(self.api,self.cfg,report,now,self.state)
            except (Refused,TimeoutError,ValueError,OSError,KeyError,TypeError,AttributeError,IndexError):
                return 503,{'status':'check_schedule'}
            report.update(received=now,result=result)
            store_file(self.state/'latest.json',report)
            self.latest=report
            return 200,{'status':result,'next':min(report['times']),'refresh':report['observed']+3600}
        finally:
            self.lock.release()

class Handler(BaseHTTPRequestHandler):
    protocol_version='HTTP/1.0'
    def log_message(self,*a): pass
    def log_error(self,*a): pass
    def do_HEAD(self): self.do_GET()
    def do_GET(self):
        if self.path==PUBLIC:
            self.respond(200,{'code':200,'msg':'success'})
        else:
            self.respond(404,{'status':'unavailable'})

    def do_POST(self):
        app=self.server.app
        if self.path not in (PUBLIC,PHONE):
            self.respond(404,{'status':'unavailable'});return
        phone=self.path==PHONE
        headers=self.headers.get_all('Authorization') or []
        if phone and (len(headers)!=1 or not app.valid(headers[0])):
            self.respond(401,{'status':'unauthorized'});return
        lengths=self.headers.get_all('Content-Length') or []
        if len(lengths)!=1 or not re.fullmatch(r'[0-9]{1,7}',lengths[0]) or self.headers.get('Transfer-Encoding'):
            self.respond(411,{'status':'length_required'});return
        count=int(lengths[0])
        if count>(160 if phone else 1048576):
            self.respond(413,{'status':'too_large'});return
        data=self.rfile.read(count)
        if len(data)!=count:
            self.respond(400,{'status':'incomplete'});return
        self.respond(*(app.clock(data,int(time.time())) if phone else app.notify(data)))

    def respond(self,code,obj):
        data=json.dumps(obj,separators=(',',':')).encode('ascii')
        self.send_response_only(code)
        self.send_header('Content-Type','application/json')
        self.send_header('Content-Length',str(len(data)))
        self.send_header('Connection','close')
        self.end_headers()
        if self.command!='HEAD':self.wfile.write(data)
        self.close_connection=True

class Server(ThreadingHTTPServer):
    limit=BoundedSemaphore(12)
    def process_request(self,request,addr):
        request.settimeout(8)
        if not self.limit.acquire(blocking=False):
            self.shutdown_request(request);return
        try:super().process_request(request,addr)
        except BaseException:
            self.limit.release();raise
    def process_request_thread(self,request,addr):
        try:super().process_request_thread(request,addr)
        finally:self.limit.release()
    def handle_error(self,*args):pass

def run():
    os.umask(0o077)
    creds=Path(os.environ['CREDENTIALS_DIRECTORY'])
    cfg=json.loads((creds/'receiver.json').read_text())
    api=VMOS(json.loads((creds/'vmos.json').read_text())) if cfg.get('live') is True else None
    with Server(('127.0.0.1',18743),Handler) as server:
        server.app=Receiver(cfg,api,os.environ['STATE_DIRECTORY'])
        server.serve_forever()
if __name__=='__main__':run()
