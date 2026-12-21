"""Integration tests: real Java HTTP process + SQLite, no live services."""
import concurrent.futures
import http.cookiejar
import json
import os
import pathlib
import socket
import sqlite3
import subprocess
import sys
import tempfile
import time
import urllib.request
import urllib.error
import urllib.parse
import unittest

ROOT=pathlib.Path(__file__).resolve().parents[1]
def free_port():
    with socket.socket() as s:s.bind(("127.0.0.1",0));return s.getsockname()[1]

class Integration(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        subprocess.run(["java","Compile.java"],cwd=ROOT,check=True)
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory(prefix="stockpilot-http-")
        self.path=pathlib.Path(self.temp.name)
        self.process=None
        self.addCleanup(self.cleanup_temp)
        self.addCleanup(self.stop)
        self.port=free_port();self.base=f"http://127.0.0.1:{self.port}"
        self.env={**os.environ,"STOCKPILOT_ADMIN_PASSWORD":"test-admin-password",
                  "STOCKPILOT_STAFF_PASSWORD":"test-staff-password","STOCKPILOT_PYTHON":sys.executable,
                  "STOCKPILOT_DATA_DIR":str(self.path/"data")}
        self.start()
    def start(self):
        # Windows locks a process's working directory. Use the stable project root
        # for the JVM and its SQLite helper; only the database lives in temp.
        self.process=subprocess.Popen(["java","-cp",str(ROOT/"out"),"Main",str(self.port)],
                                      cwd=ROOT,env=self.env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        deadline=time.monotonic()+15
        while time.monotonic()<deadline:
            if self.process.poll() is not None:
                self.fail(f"Java HTTP service exited with code {self.process.returncode}.")
            try:
                if self.call(self.client(),"session")[0]==200:return
            except OSError:time.sleep(.1)
        self.fail("Java HTTP service did not start.")
    def stop(self):
        process=self.process
        if process is None:return
        if process.poll() is None:
            process.terminate()
            try:process.wait(timeout=8)
            except subprocess.TimeoutExpired:
                process.kill();process.wait(timeout=8)
        self.process=None
    def cleanup_temp(self):
        # Allow a brief Windows handle-release delay; persistent problems still
        # fail verification instead of being silently ignored.
        deadline=time.monotonic()+5
        while True:
            try:
                self.temp.cleanup()
                return
            except FileNotFoundError:
                if not self.path.exists():return
                raise
            except PermissionError:
                if time.monotonic()>=deadline:raise
                time.sleep(.2)
    def client(self):return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def call(self,client,path,payload=None,headers=None):
        request=urllib.request.Request(self.base+"/api/"+path,
             data=urllib.parse.urlencode(payload).encode() if payload is not None else None,headers=headers or {})
        try:
            with client.open(request,timeout=15) as r:return r.status,json.loads(r.read())
        except urllib.error.HTTPError as e:
            with e:return e.code,json.loads(e.read())
    def login(self,role):
        client=self.client();status,data=self.call(client,"login",{"username":role,"password":"test-"+role+"-password"})
        self.assertEqual(status,200);self.assertEqual(data["role"],role);return client
    def test_sessions_and_roles(self):
        noauth=self.client()
        self.assertEqual(self.call(noauth,"state")[0],401)
        self.assertEqual(self.call(noauth,"login",{"username":"admin","password":"wrong"})[0],401)
        staff=self.login("staff")
        self.assertEqual(self.call(staff,"restock",{"id":1,"qty":1})[0],403)
        self.assertEqual(self.call(staff,"products",{"name":"test","price":10,"stock":1})[0],403)
        self.assertEqual(self.call(staff,"orders",{"1":1})[0],200)
        self.assertEqual(self.call(staff,"logout",{})[0],200)
        self.assertEqual(self.call(staff,"state")[0],401)
    def test_admin_order_lifecycle_and_sql(self):
        c=self.login("admin")
        status,d=self.call(c,"products",{"name":"Notebook ✨","price":"12.50","stock":"2"});self.assertEqual(status,200);pid=d["products"][-1]["id"]
        self.assertEqual(self.call(c,"products",{"name":"negative","price":"-1","stock":"1"})[0],400)
        self.assertEqual(self.call(c,"restock",{"id":pid,"qty":3})[0],200)
        self.assertEqual(self.call(c,"edit",{"id":pid,"name":"Notebook updated","price":"15.00"})[0],200)
        status,d=self.call(c,"orders",{str(pid):2});self.assertEqual(status,200)
        order=d["orders"][0];self.assertEqual(order["totalPaise"],3000)
        self.assertEqual(self.call(c,"orders",{str(pid):999})[0],400)
        status,d=self.call(c,"status",{"id":order["id"],"status":"CANCELLED"});self.assertEqual(status,200);self.assertEqual(d["products"][-1]["stock"],5)
        self.assertEqual(self.call(c,"status",{"id":order["id"],"status":"CANCELLED"})[0],400)
        db=sqlite3.connect(self.path/"data/inventory.db")
        try:
            self.assertEqual(db.execute("SELECT stock FROM products WHERE id=?",(pid,)).fetchone()[0],5)
            self.assertEqual(db.execute("SELECT status FROM orders").fetchone()[0],"CANCELLED")
            self.assertEqual(db.execute("PRAGMA integrity_check").fetchone()[0],"ok")
            self.assertEqual(db.execute("PRAGMA foreign_key_check").fetchall(),[])
        finally:db.close()
        self.stop();self.start();c=self.login("admin");status,d=self.call(c,"state");self.assertEqual(status,200);self.assertEqual(d["orders"][0]["status"],"CANCELLED")
    def test_concurrent_last_item_and_origin(self):
        admin=self.login("admin")
        self.assertEqual(self.call(admin,"restock",{"id":1,"qty":1},{"Origin":"https://foreign.example"})[0],403)
        status,d=self.call(admin,"products",{"name":"Last item","price":10,"stock":1});self.assertEqual(status,200);pid=d["products"][-1]["id"]
        clients=[self.login("staff"),self.login("staff")]
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            statuses=list(pool.map(lambda client:self.call(client,"orders",{str(pid):1})[0],clients))
        self.assertEqual(sorted(statuses),[200,400])
        self.assertEqual(self.call(admin,"state")[1]["products"][-1]["stock"],0)
    def test_lock(self):
        p=subprocess.run(["java","-cp",str(ROOT/"out"),"Main",str(free_port())],cwd=ROOT,env=self.env,capture_output=True,text=True,encoding="utf-8",timeout=15)
        self.assertNotEqual(p.returncode,0);self.assertIn("already using this database",p.stderr)
    def test_catalog_and_movements(self):
        admin=self.login("admin")
        staff=self.login("staff")
        payload={"id":1,"category":"Electronics","supplier":"Sample supplier","reorderPoint":20}
        self.assertEqual(self.call(staff,"catalog",payload)[0],403)
        self.assertEqual(self.call(staff,"movements")[0],403)
        self.assertEqual(self.call(admin,"movements")[0],200)
        status,state=self.call(admin,"catalog",payload);self.assertEqual(status,200)
        p=state["products"][0];self.assertEqual(p["category"],"Electronics");self.assertEqual(p["reorderPoint"],20)
        self.assertEqual(self.call(admin,"catalog",{**payload,"reorderPoint":-1})[0],400)
        self.assertEqual(self.call(admin,"restock",{"id":1,"qty":3})[0],200)
        status,state=self.call(staff,"orders",{"1":2});self.assertEqual(status,200)
        order=state["orders"][0]["id"];self.assertEqual(self.call(admin,"status",{"id":order,"status":"CANCELLED"})[0],200)
        status,movements=self.call(admin,"movements");self.assertEqual(status,200)
        self.assertEqual([m["reason"] for m in movements[:3]],["Order cancelled","Order placed","Restock"])
        self.assertEqual([m["delta"] for m in movements[:3]],[2,-2,3])
        self.assertEqual(movements[0]["stockAfter"],21)
        self.stop();self.start();admin=self.login("admin");status,state=self.call(admin,"state")
        self.assertEqual(state["products"][0]["supplier"],"Sample supplier")
        self.assertEqual(self.call(admin,"movements")[1][0]["stockAfter"],21)
    def test_static_files(self):
        for path in ("/","/style.css","/app.js"):
            with urllib.request.urlopen(self.base+path,timeout=5) as r:self.assertEqual(r.status,200)
if __name__=="__main__":unittest.main()
