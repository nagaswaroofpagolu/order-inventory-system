"""SQLite adapter for the Java service, using Python's standard library.
Java owns business rules and synchronization; this process persists one snapshot
atomically in a real relational database. No driver or server download needed.
"""
import base64
import sqlite3
import sys
from pathlib import Path

SCHEMA = """
CREATE TABLE IF NOT EXISTS products(
 id INTEGER PRIMARY KEY, name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 100),
 price_paise INTEGER NOT NULL CHECK(price_paise>0), stock INTEGER NOT NULL CHECK(stock>=0));
CREATE TABLE IF NOT EXISTS orders(
 id INTEGER PRIMARY KEY, total_paise INTEGER NOT NULL CHECK(total_paise>0),
 status TEXT NOT NULL CHECK(status IN ('PLACED','CANCELLED','FULFILLED')), created TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS order_items(
 order_id INTEGER NOT NULL REFERENCES orders(id), product_id INTEGER NOT NULL REFERENCES products(id),
 name TEXT NOT NULL, quantity INTEGER NOT NULL CHECK(quantity BETWEEN 1 AND 1000),
 price_paise INTEGER NOT NULL CHECK(price_paise>0), PRIMARY KEY(order_id,product_id));
CREATE TABLE IF NOT EXISTS meta(singleton INTEGER PRIMARY KEY CHECK(singleton=1), next_id INTEGER NOT NULL CHECK(next_id>0));
"""

def enc(text):return base64.urlsafe_b64encode(text.encode("utf-8")).decode("ascii")
def dec(text):return base64.urlsafe_b64decode(text).decode("utf-8")

def parse(path):
    rows=path.read_text(encoding="utf-8").splitlines()
    next_id=int(rows[0]);products=[];orders=[];items=[]
    for row in rows[1:]:
        t=row.split("\t")
        if t[0]=="P":
            products.append((int(t[1]),dec(t[2]),int(t[3]),int(t[4])))
        elif t[0]=="O":
            oid=int(t[1]);orders.append((oid,int(t[2]),t[3],t[4]));subtotal=0
            for element in t[5].split(";"):
                pid,name,qty,price=element.split(",")
                items.append((oid,int(pid),dec(name),int(qty),int(price)))
                subtotal+=int(qty)*int(price)
            if subtotal!=int(t[2]):raise ValueError("Order total mismatch")
        else:raise ValueError("Invalid input row")
    if next_id<=max((o[0] for o in orders),default=0):raise ValueError("Invalid next order ID")
    return next_id,products,orders,items

def run(operation,db_path,snapshot_path):
    db_path.parent.mkdir(parents=True,exist_ok=True)
    db=sqlite3.connect(db_path,timeout=10)
    try:
        db.execute("PRAGMA foreign_keys=ON")
        db.executescript(SCHEMA)
        if operation=="load":
            # A read transaction holds a consistent snapshot across tables.
            db.execute("BEGIN")
            meta=db.execute("SELECT next_id FROM meta WHERE singleton=1").fetchone()
            if meta is None:db.commit();return
            rows=[str(meta[0])]
            for pid,name,price,stock in db.execute("SELECT id,name,price_paise,stock FROM products ORDER BY id"):
                rows.append(f"P\t{pid}\t{enc(name)}\t{price}\t{stock}")
            for oid,total,status,created in db.execute("SELECT id,total_paise,status,created FROM orders ORDER BY id"):
                items=[f"{pid},{enc(name)},{qty},{price}" for pid,name,qty,price in db.execute("SELECT product_id,name,quantity,price_paise FROM order_items WHERE order_id=? ORDER BY product_id",(oid,))]
                if not items:raise ValueError("Order has no items")
                rows.append(f"O\t{oid}\t{total}\t{status}\t{created}\t{';'.join(items)}")
            snapshot_path.write_text("\n".join(rows)+"\n",encoding="utf-8")
            db.commit()
        elif operation=="save":
            next_id,products,orders,items=parse(snapshot_path)
            with db:
                db.execute("BEGIN IMMEDIATE")
                for table in ("order_items","orders","products","meta"):db.execute("DELETE FROM "+table)
                db.executemany("INSERT INTO products VALUES(?,?,?,?)",products)
                db.executemany("INSERT INTO orders VALUES(?,?,?,?)",orders)
                db.executemany("INSERT INTO order_items VALUES(?,?,?,?,?)",items)
                db.execute("INSERT INTO meta VALUES(1,?)",(next_id,))
        else:raise ValueError("Unsupported operation")
    finally:db.close()

if __name__=="__main__":
    if len(sys.argv)!=4:raise SystemExit("Usage: sqlite_store.py load|save database snapshot")
    run(sys.argv[1],Path(sys.argv[2]),Path(sys.argv[3]))
