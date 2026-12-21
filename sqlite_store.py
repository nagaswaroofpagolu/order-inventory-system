"""SQLite adapter for the Java service, using Python's standard library.
Java owns business rules and synchronization; this process persists one snapshot
atomically in a real relational database. No driver or server download needed.
"""
import base64
import json
from datetime import datetime, timezone
import sqlite3
import sys
from pathlib import Path

SCHEMA = """
CREATE TABLE IF NOT EXISTS products(
 id INTEGER PRIMARY KEY, name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 100),
 price_paise INTEGER NOT NULL CHECK(price_paise>0), stock INTEGER NOT NULL CHECK(stock>=0),
 category TEXT NOT NULL DEFAULT 'General', supplier TEXT NOT NULL DEFAULT 'Unassigned', reorder_point INTEGER NOT NULL DEFAULT 5 CHECK(reorder_point>=0));
CREATE TABLE IF NOT EXISTS orders(
 id INTEGER PRIMARY KEY, total_paise INTEGER NOT NULL CHECK(total_paise>0),
 status TEXT NOT NULL CHECK(status IN ('PLACED','CANCELLED','FULFILLED')), created TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS order_items(
 order_id INTEGER NOT NULL REFERENCES orders(id), product_id INTEGER NOT NULL REFERENCES products(id),
 name TEXT NOT NULL, quantity INTEGER NOT NULL CHECK(quantity BETWEEN 1 AND 1000),
 price_paise INTEGER NOT NULL CHECK(price_paise>0), PRIMARY KEY(order_id,product_id));
CREATE TABLE IF NOT EXISTS stock_movements(
 id INTEGER PRIMARY KEY, product_id INTEGER NOT NULL, product_name TEXT NOT NULL,
 delta INTEGER NOT NULL, stock_after INTEGER NOT NULL, reason TEXT NOT NULL, created TEXT NOT NULL);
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
            products.append((int(t[1]),dec(t[2]),int(t[3]),int(t[4]),dec(t[5]) if len(t)>=8 else "General",dec(t[6]) if len(t)>=8 else "Unassigned",int(t[7]) if len(t)>=8 else 5))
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
        columns={row[1] for row in db.execute("PRAGMA table_info(products)")}
        for column,definition in (("category","TEXT NOT NULL DEFAULT 'General'"),("supplier","TEXT NOT NULL DEFAULT 'Unassigned'"),("reorder_point","INTEGER NOT NULL DEFAULT 5")):
            if column not in columns:db.execute(f"ALTER TABLE products ADD COLUMN {column} {definition}")
        db.commit()
        if operation=="movements":
            rows=db.execute("SELECT id,product_id,product_name,delta,stock_after,reason,created FROM stock_movements ORDER BY id DESC LIMIT 1000").fetchall()
            snapshot_path.write_text(json.dumps([dict(zip(("id","productId","productName","delta","stockAfter","reason","created"),row)) for row in rows]),encoding="utf-8")
            return
        if operation=="load":
            # A read transaction holds a consistent snapshot across tables.
            db.execute("BEGIN")
            meta=db.execute("SELECT next_id FROM meta WHERE singleton=1").fetchone()
            if meta is None:db.commit();return
            rows=[str(meta[0])]
            for pid,name,price,stock,cat,supplier,reorder in db.execute("SELECT id,name,price_paise,stock,category,supplier,reorder_point FROM products ORDER BY id"):
                rows.append(f"P\t{pid}\t{enc(name)}\t{price}\t{stock}\t{enc(cat)}\t{enc(supplier)}\t{reorder}")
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
                old_stock=dict(db.execute("SELECT id,stock FROM products"))
                old_orders=dict(db.execute("SELECT id,status FROM orders"))
                has_new_order=any(o[0] not in old_orders for o in orders)
                has_cancel=any(o[2]=="CANCELLED" and old_orders.get(o[0])=="PLACED" for o in orders)
                for pid,name,price,stock,category,supplier,reorder in products:
                    delta=stock-old_stock.get(pid,0)
                    if delta or pid not in old_stock:
                        reason="Opening stock" if pid not in old_stock else "Order placed" if delta<0 and has_new_order else "Order cancelled" if delta>0 and has_cancel else "Restock" if delta>0 else "Stock adjustment"
                        db.execute("INSERT INTO stock_movements(product_id,product_name,delta,stock_after,reason,created) VALUES(?,?,?,?,?,?)",
                                   (pid,name,delta,stock,reason,datetime.now(timezone.utc).isoformat()))
                for table in ("order_items","orders","products","meta"):db.execute("DELETE FROM "+table)
                db.executemany("INSERT INTO products(id,name,price_paise,stock,category,supplier,reorder_point) VALUES(?,?,?,?,?,?,?)",products)
                db.executemany("INSERT INTO orders VALUES(?,?,?,?)",orders)
                db.executemany("INSERT INTO order_items VALUES(?,?,?,?,?)",items)
                db.execute("INSERT INTO meta VALUES(1,?)",(next_id,))
        else:raise ValueError("Unsupported operation")
    finally:db.close()

if __name__=="__main__":
    if len(sys.argv)!=4:raise SystemExit("Usage: sqlite_store.py load|save|movements database snapshot")
    run(sys.argv[1],Path(sys.argv[2]),Path(sys.argv[3]))
