# StockPilot · React + Spring Boot + MySQL migration (V4)
Local commerce operations demo with React dashboards and Java 21 Spring Boot REST endpoints. MySQL is the actual persistence engine, accessed through Spring JDBC (JdbcTemplate); no Python database bridge. The first React, Maven and real MySQL CI verification passed; Windows demonstration remains pending.

## Prerequisites
Node.js 20+, npm, Java 21 JDK, Maven 3.9+, MySQL Community Server 8.x running locally.
Run `create-databases.sql` in MySQL Workbench with an account allowed to create databases. Use an account with privileges on stockpilot_v4 and stockpilot_v4_test; prefer a dedicated account rather than root.
 
On Windows:
1. Run `npm install` and `npm run build`.
2. Run `powershell -NoProfile -File verify-mysql.ps1` (prompts for local DB credentials). This builds the JAR and runs the real MySQL tests in the separate test schema.
3. Run `run-windows.bat` and enter your local database credentials.
4. Visit http://127.0.0.1:8003. Demo admin/staff passwords appear in the terminal.

For other platforms set STOCKPILOT_DB_USER and STOCKPILOT_DB_PASSWORD in your process environment; optionally STOCKPILOT_DB_URL points at your local schema. For tests also set STOCKPILOT_MYSQL_PORT (default 3306) and a temporary STOCKPILOT_STAFF_PASSWORD. Run `mvn -B verify`, then `java -jar target/stockpilot-4.0.0.jar`.

## Architecture
- React component state: catalog, pagination, checkout, dashboard, suppliers, stock ledger, CSV and order record export.
- Spring Boot MVC controller: REST endpoints compatible with the React client.
- Spring JDBC service: parameterized queries, transactional stock deltas, order lines, status changes and ledger activity. A database row lock serializes mutations, including concurrent last-item orders.
- MySQL schema: products, orders, order_lines, stock_movements and portfolio_meta; foreign keys and stock constraints.
- Session-only custom local authentication: PBKDF2 salted credentials, random session cookies, admin/staff role checks, rate limiting and local-only host/origin guard. This is **not** Spring Security.
- The old V3 HTML is not served by V4; the local Spring Boot application serves static-react only.

## Testing
Five JUnit integration tests cover inventory changes, order/cancellation and rollback, last-item concurrency, HTTP role/origin enforcement, and fulfillment. They require an actual MySQL instance/test schema. All five passed using a real MySQL 8.4 service on GitHub Actions; V3 remains in main pending Windows verification. Browser smoke workflow added.

## Limits
Local demo with simulated transactions, not a public commerce platform. No payments, customer accounts, supplier integrations or multi-tenant authentication. New database separate from prior SQLite data; any real data migration would need its own explicit process.
