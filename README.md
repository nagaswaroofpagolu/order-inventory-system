# StockPilot — E-Commerce Order and Inventory Management

Java 17+ HTTP service with original responsive browser dashboard, role-based demo access, and genuine SQLite relational persistence. It is a back-office commerce operations demo rather than a real payment storefront.

## Free local setup

Install Python 3.10+ and an OpenJDK 17+ **JDK**. No Maven, JDBC driver, external database server, cloud service or paid API is required. Windows: double-click `run-windows.bat`. Or run:
```bash
java Compile.java
java -cp out InventoryTest
java -cp out Main
```
Open http://127.0.0.1:8003. Look at the terminal for two randomly generated demo passwords (admin and staff); they change after each restart. For a fixed local demo password, configure environment variables STOCKPILOT_ADMIN_PASSWORD and STOCKPILOT_STAFF_PASSWORD privately before launching. Never commit credentials. If `python` is not on PATH, set STOCKPILOT_PYTHON to your Python executable.

The default stores products, orders and order_items in data/inventory.db; initial run seeds four products. Only one Java server may access this store. The database is retained on restart. Stop with Ctrl+C. Optional file-only mode: `java -cp out Main 8003 file`.

## Features

- Admin signs in and can create/edit products, restock, place orders, cancel or fulfill.
- Staff can read catalog and place/cancel/fulfill orders; backend rejects inventory administration.
- Session cookies HttpOnly, SameSite=Strict, expire after 30 minutes, random passwords, failed sign-in attempt limit, sign-out. App binds only to loopback; not designed for public authentication.
- Multi-item order creation validates all quantities, reserves stock once, records historical unit prices and integer-paise totals.
- Order cancellation restores stock once; fulfillment cannot subsequently be cancelled.
- Product search, order status filter, dashboard metrics, CSV order export with spreadsheet formula-prefix protection.
- Server-side validation, synchronized transaction boundary, real SQLite constraints and commit/rollback, process lock against double-start.

## Architecture
Browser → Java JDK HttpServer → session/role checks → synchronized Java Inventory service → SQLite adapter → actual database.

To avoid an untested external JDBC driver in this environment, the Java service invokes a compact Python 3 standard-library sqlite3 process using ProcessBuilder without shell interpolation. Java owns business logic. Data is transferred via a temporary encoded snapshot, persisted in a SQLite transaction, then the Java service publishes the new state. The database uses actual products, orders, order_items and meta tables, foreign keys and constraints.

The simple snapshot approach commits all rows and fits small single-instance applications. It is not designed for multi-server scale. Use database-level row/conditional updates and a conventional JDBC/Spring Boot service for a larger implementation.

## API

- GET /api/session (role or null); POST /api/login (username/password); POST /api/logout
- GET /api/state
- POST /api/orders (product ID and quantity fields)
- POST /api/status (id, status)
- POST /api/products (name, price in rupees, stock; admin)
- POST /api/edit (id, name, price in rupees; admin)
- POST /api/restock (id, qty; admin)

URL-encoded request bodies, JSON responses. Credentials are never included in source, storage or exported CSV.

## Verification
```bash
java Compile.java
java -cp out InventoryTest
java -cp out InventoryTest file
python -m unittest discover -s tests -v
```
Java harness covers price, stock, rollback on invalid cart, cancellation, concurrency, reload, restock, edit/historical price, fulfillment. Python HTTP integration tests launch real Java + SQLite and exercise authorization, cross-origin rejection, database persistence and integrity, concurrent last-unit orders, process lock and static assets.

## Limitations
Single local workspace; no actual payments, shipping integration, customer account store, production identity provider, public hosting, JWT or Spring Boot. Role credentials are session-demo accounts, not permanent user profiles. The tested default SQLite bridge is intentionally dependency-free, not JDBC. For production add HTTPS, real identity, audit events, migrations, database-level concurrency and incremental relational updates.

## Verification status

Core unit and API integration suites passed in the development environment. Run the documented tests and verify the UI on your own machine before presenting the project. The portfolio was developed with AI assistance; this repository documents the implemented scope rather than claiming production certification.

## Version 3 — Commerce Operations
New views: overview, searchable/paginated catalog, orders, supplier groups and admin-only stock movements. Editable metadata includes category, supplier and reorder point. SQLite creates an additional stock_movements table; all deltas are written within the same transaction as the inventory snapshot. Existing databases receive default metadata via schema migration; historical events are not reconstructed. The ledger is SQLite-mode only. Export order records and CSV files; no real payments, invoices, customer authentication or supplier integrations.
