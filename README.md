# 🛒 OptiGro — 10-Minute Grocery Delivery Logistics Engine

A modular, pure Java 11+ terminal console application modeling quick-commerce dark store operations (inspired by Blinkit / Zepto), backed by **Hybrid Persistence (MySQL 8.0 via JDBC + automatic CSV fallback)**.

---

## 📌 Project Overview
* **Architecture:** 4-Layer Architecture (`Controller` → `Service` → `Repository` → `Model`) with Manual Constructor Injection (`App.java`)
* **Persistence:** **MySQL 8.0 JDBC** (`PreparedStatement`, `ResultSet`, `DatabaseConnection`) with automatic **`data/*.csv` fallback** (`BufferedReader`/`BufferedWriter`)
* **Environment:** Java 11+ Standard Library + `mysql-connector-j-8.4.0.jar` (`lib/`)
* **Repository:** [https://github.com/Vishal-Jadoun/OptiGro.git](https://github.com/Vishal-Jadoun/OptiGro.git)
* **Team Structure:** 4 Team Members, 13 Java classes each + JDBC/CSV persistence

---

## 🔄 End-to-End Data Flow

```text
[CustomerMenu (M2)] ──places order──▶ [OrderService (M2)]
                                           │
         ┌─── reserveStock() ──────────────┘
         ▼
[InventoryService (M1)] ──updates stock──▶ MySQL (products) / CSV
         │
         ├── onOrderPlaced callback ──────▶ [PickTaskService (M3)]
         │                                     ├─ PriorityBlockingQueue<PickTask>
         │                                     ├─ PickRoutePlanner (2D Bin Grid)
         │                                     └─ PickerWorker Threads (Runnable)
         │
         └── onOrderPacked callback ──────▶ [DeliveryService (M4)]
                                               ├─ ArrayDeque<Integer> FIFO Queue
                                               └─ Duration SLA Check ──▶ MySQL (deliveries) / CSV
```

---

## 🎯 Course Evaluation Alignment (CE-4 — 25 Marks)

| Rubric Component | Marks | Implementation in OptiGro |
|---|---|---|
| **A.1 Functional Completeness & Integration** | 7 | Full order-to-delivery pipeline wired in `App.java`; MySQL 8.0 JDBC + CSV fallback across all 4 modules; `PriorityBlockingQueue`, `TreeMap`, `ArrayDeque`, `HashSet`, Streams. |
| **A.2 Reliability, Testing & Code Quality** | 4 | Defensive input checks (`ConsoleScannerUtil`), checked exceptions (`OutOfStockException`, `InvalidCouponException`, `InvalidAuthException`), `synchronized` stock locking, `try-with-resources`, 28-test automated suite. |
| **A.3 GitHub, Docs & Technical Readiness** | 4 | Meaningful per-member commit history, modular packages (`com.optigro.*`), SQL setup (`sql/schema.sql`), test evidence, and documented limitations. |
| **B.1–B.3 Demo & Viva** | 10 | Role-based portals (`admin`, `cust1`, `picker1`, `partner1`), live multi-threaded simulation, and report export (`reports/full_report.txt`). |

---

## 👥 Equal Team Ownership & Modules

| Member | Domain & Slice | Key Java & JDBC Ownership | Branch / PR Evidence | Guide |
|---|---|---|---|---|
| **M1: Vishal (Lead)** | **Inventory & Store Layout** | `Product` abstraction, `Bin` 2D grid, `TreeMap` expiry, `synchronized` stock, `Set` categories, `products` JDBC + CSV | `Vishal/*`, `Inventory*`, `feat/mysql-jdbc` | [M1 Guide](docs/M1_Vishal_Inventory_StoreLayout.md) |
| **M2: Harnoor** | **Customer & Orders** | `OrderStatus` state machine, Streams GST, `usedCoupons` `Set`, stock rollback, `customers`/`orders` JDBC + CSV | `m2/customer-orders` | [M2 Guide](docs/M2_Harnoor_Customer_Orders.md) |
| **M3: Kritika** | **Picking Engine** | `Runnable` workers, `PriorityBlockingQueue`, serpentine route `Comparator`, substitution, `pickers`/`pick_tasks` JDBC + `DataInitializer` | `Kritika/TaskStatus` | [M3 Guide](docs/M3_Kritika_Picking_Engine.md) |
| **M4: Aditya** | **Delivery & Platform** | `AuthService` lockout `Set`, `ArrayDeque` FIFO dispatch, `Duration` 10-min SLA, `users`/`partners`/`deliveries` JDBC + `App.java` | `m4/delivery-platform` | [M4 Guide](docs/M4_Aditya_Delivery_Platform.md) |

---

## 🗄️ MySQL 8.0 Setup & Execution Guidance

### 1. Database Initialization (Optional — falls back to `data/*.csv` if offline)
Make sure MySQL Server 8.0 is running, then load the schema and seed data from the project root:

```powershell
# Windows (adjust mysql.exe path if needed; default root password in DatabaseConnection is "dbms")
cmd /c '"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -u root -pdbms < sql\schema.sql'
```
*(Teammates with a different MySQL password can set an environment variable before running: `$env:OPTIGRO_DB_PASS="your_password"`)*

### 2. Compile & Run (Windows PowerShell)
```powershell
# Compile all 53 source files with MySQL JDBC driver on classpath
javac -cp "lib/*" -d out (Get-ChildItem -Recurse src -Filter "*.java").FullName

# Run OptiGro Console Application
java -cp "out;lib/*" com.optigro.App
```

### 3. Compile & Run (macOS / Linux / Git Bash)
```bash
javac -cp "lib/*" -d out src/com/optigro/*.java src/com/optigro/*/*.java
java -cp "out:lib/*" com.optigro.App
# (Use "out;lib/*" instead of "out:lib/*" in Windows Git Bash)
```

---

## ✅ Automated Test Suite & Test Evidence

Run the pure-Java test suite (`test/com/optigro/OptiGroTestSuite.java`) covering all 4 modules, concurrency, and MySQL JDBC:

```powershell
$src = (Get-ChildItem -Recurse src -Filter "*.java").FullName
$tst = (Get-ChildItem -Recurse test -Filter "*.java").FullName
javac -cp "lib/*" -d out ($src + $tst)
java -cp "out;lib/*" com.optigro.OptiGroTestSuite
```

**Verified Test Run Output (`28 PASSED | 0 FAILED`):**
* **M1 (`7/7 PASS`):** `Product` & `Bin` `equals/hashCode`, 2D grid lookup, unique active categories `Set`, `TreeMap` expiry detection, expired-item block, and **10-thread concurrent stock reservation** (exactly 3/10 succeed, 7 throw `OutOfStockException`, final stock = `0`).
* **M2 (`4/4 PASS`):** Streams API GST calculation (`12%` beverages + `0%` vegetables), `WELCOME50` minimum subtotal guard (`< Rs.300`), coupon reuse block via `Set`, and atomic stock + wallet rollback on mid-checkout failure.
* **M3 (`3/3 PASS`):** `PriorityBlockingQueue` Express (`1`) before Standard (`5`), `PickRoutePlanner` aisle sorting, and `SubstitutionService` $\pm 25\%$ category substitute match.
* **M4 (`11/11 PASS`):** `AuthService` valid login, 3-attempt account lockout (`Set<String>`) & case-insensitive lockout rejection, `ArrayDeque` FIFO dispatch, pending order auto-dispatch when partners return online, duplicate delivery rejection, `Duration` 10-minute SLA exact boundary checks (`<= 10m` vs `> 10m`), low-rated partner flagging (`Set<Integer>`), and CSV + SLA report generation.
* **JDBC (`3/3 PASS`):** Live MySQL 8.0 `optigro` connection, loading all 5 core tables (`20` products, `6` customers, `15` users, `4` pickers, `4` partners), and `DeliveryPartnerRepository.updatePartnerInDb()` + `deliveries` table verification.

---

## ⚠️ Known Limitations & Scope Boundaries
1. **Single-JVM Console Simulation:** Concurrent picker threads (`ExecutorService`) and menus run inside a single terminal JVM rather than over HTTP/REST or distributed microservices.
2. **Audit-Only Transaction Logs:** Seed entities (`users`, `products`, `customers`, `pickers`, `partners`) reload on every boot from MySQL/CSV; transactional tables (`orders`, `pick_tasks`, `deliveries`) persist new records to disk/MySQL as audit history rather than restoring in-flight order queues across restarts.
3. **Demo Authentication:** Seed passwords in `data/users.csv` / `sql/schema.sql` are plain text for classroom demonstration and are not hashed with bcrypt/PBKDF2.
4. **Simulated Payments:** Wallet balances and UPI/COD modes execute in-memory + DB wallet balance updates without calling an external payment gateway.

---

## 🔑 Demo Login Credentials

| Role | Username | Password | Scope |
|---|---|---|---|
| **Admin** | `admin` | `admin123` | Inventory CRUD, 2D Store Grid, Expiry Alerts, Live Multi-Threaded Simulation, Reports Export |
| **Customer** | `cust1` .. `cust6` | `pass1` .. `pass6` | Browse Catalog, Cart, Coupons (`WELCOME50`, `SAVE10`, `FREEDEL`), GST Invoice, Tracking |
| **Picker** | `picker1` .. `picker4` | `pass1` .. `pass4` | Queue picking, warehouse map, shift toggle |
| **Delivery Partner** | `partner1` .. `partner4` | `pass1` .. `pass4` | FIFO dispatch acceptance, 10-minute SLA completion, ratings |
