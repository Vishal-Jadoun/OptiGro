# M4 Verification Report — CE-4 (Evaluation 2)

> **Module:** M4 — Security, Delivery & Platform Integration  
> **Owner:** Aditya Bansal  
> **Branch:** `m4/delivery-platform`  
> **Verification Date:** 15 December 2026  

---

## 1. M4 Implementation Status (13 / 13 Classes Verified)

| # | Class / File | Layer | Status | Verification Summary |
|---|---|---|---|---|
| 1 | `PartnerStatus.java` | Constant | Complete | `ONLINE`, `OFFLINE`, `ON_DELIVERY` states verified |
| 2 | `UserRole.java` | Constant | Complete | `ADMIN`, `CUSTOMER`, `PICKER`, `DELIVERY_PARTNER` verified |
| 3 | `User.java` | Model | Complete | Credentials, lockout counter (`>= 3`), `equals`/`hashCode` by `userId` |
| 4 | `DeliveryPartner.java` | Model | Complete | Ratings (`addRating`, `getAverageRating`, `isLowRated`), `equals`/`hashCode` |
| 5 | `Delivery.java` | Model | Complete | Timestamps, SLA flag, 1–5 rating guard, `equals`/`hashCode` |
| 6 | `InvalidAuthException.java` | Exception | Complete | Custom checked exception for invalid login & locked accounts |
| 7 | `UserRepository.java` | Repository | Complete | `ConcurrentHashMap`, `loadFromCsv`, `loadFromDb` |
| 8 | `DeliveryPartnerRepository.java` | Repository | Complete | `ConcurrentHashMap`, `loadFromCsv`, `loadFromDb`, `updatePartnerInDb` |
| 9 | `AuthService.java` | Service | Fixed & Verified | 3-strike lockout via `Set<String>` + case-insensitive lockout enforcement |
| 10 | `DeliveryService.java` | Service | Fixed & Verified | `ArrayDeque` FIFO queue, pending queue, `Duration` 10-min SLA, duplicate guard, CSV & MySQL JDBC |
| 11 | `MainMenuController.java` | Controller | Complete | Root login loop, role routing, admin panel, `BufferedWriter` report export |
| 12 | `DeliveryMenu.java` | Controller | Complete | Partner status toggle, active order view, mark delivered, performance dashboard |
| 13 | `App.java` | Bootstrap | Fixed & Verified | Manual constructor injection, `DataInitializer`, counter sync, deterministic queue seeding, callbacks |

---

## 2. Bugs Discovered & Fixed During M4 Audit

1. **Case-Insensitive Account Lockout Bypass (`AuthService.java`)**
   - **Issue:** `UserRepository.findByUsername()` matches case-insensitively (`equalsIgnoreCase`), while `lockedUsernames` stored exact user input casing and `user.isLocked()` was not checked prior to password validation. Failing 3 times with `"CUST2"` allowed `"cust2"` with the correct password to bypass lockout.
   - **Fix:** Added case-insensitive matching against `lockedUsernames`, checked `user.isLocked()` immediately after repository lookup, and stored canonical `user.getUsername()` in `lockedUsernames`.

2. **Duplicate Delivery Completion (`DeliveryService.java`)**
   - **Issue:** Calling `markDelivered(deliveryId)` twice on the same delivery had no completion guard, risking duplicate partner queue insertion, duplicate CSV rows, and `OrderStatus` transition errors.
   - **Fix:** Added guard `if (delivery.getDeliveredAt() != null) throw new IllegalStateException(...)` and guarded partner re-queue with `!availablePartners.contains(...)`.

3. **10-Minute SLA Sub-Minute Boundary Precision (`DeliveryService.java`)**
   - **Issue:** `totalDuration.toMinutes() <= 10` truncates fractional minutes (e.g., 10 minutes 5 seconds truncated to `10`), causing deliveries slightly above 10 minutes to falsely pass SLA.
   - **Fix:** Updated verdict check to `!totalDuration.isNegative() && totalDuration.getSeconds() <= 600` (exact 600-second / 10-minute boundary) and formatted `10m XXs` in SLA output when seconds exceed 600.

4. **Partner Online/Offline DB Persistence Gap (`DeliveryService.java`)**
   - **Issue:** `registerPartnerOnline` and `registerPartnerOffline` updated `PartnerStatus` only in memory and did not invoke `partnerRepo.updatePartnerInDb(p)`.
   - **Fix:** Added `partnerRepo.updatePartnerInDb(p)` calls to both methods.

5. **Delivery Counter Collision Across Restarts (`DeliveryService.java` + `App.java`)**
   - **Issue:** `deliveryCounter` initialized to `7000` on every startup, colliding with existing rows in MySQL `deliveries` where `ON DUPLICATE KEY UPDATE` preserved old `order_id`/`partner_id`.
   - **Fix:** Added `DeliveryService.syncCounterFromStorage(String csvPath)` called from `App.java` after `DataInitializer.initialize(...)` to advance `deliveryCounter` past existing DB and CSV `delivery_id` values.

6. **SLA Report In-Transit Denominator & Test Isolation (`DeliveryService.java`)**
   - **Issue:** `generateDeliverySLAReport()` counted in-transit deliveries (`deliveredAt == null`) under "Total Completed Deliveries" and SLA adherence percentage; `insertOrUpdateDeliveryInDb` was `private`.
   - **Fix:** Separated completed vs in-transit counts in `generateDeliverySLAReport()`, added directory creation in `appendDeliveryToCsv`, validated 1–5 star bounds in `rateDelivery`, and changed `insertOrUpdateDeliveryInDb` to `public` (matching M2/M3 repositories and allowing isolated unit tests).

7. **Deterministic Startup Partner Queue Order (`App.java`)**
   - **Issue:** `partnerRepo.findAll()` iterates `ConcurrentHashMap` values without guaranteed ID order when seeding `availablePartners`.
   - **Fix:** Sorted `ONLINE` partners by `partnerId` before calling `delivery.registerPartnerOnline(...)`.

---

## 3. Automated Test Suite Results (`OptiGroTestSuite.java`)

Executed command:
```powershell
javac -cp "lib/*" -d out ($src + $tst)
java -cp "out;lib/*" com.optigro.OptiGroTestSuite
```
**Result:** **`28 PASSED | 0 FAILED | TOTAL: 28`** (Exit code `0`)

| Test ID | Description | Expected | Actual | Status |
|---|---|---|---|---|
| `M1.1`–`M1.7` | M1 Inventory, 2D Grid, Expiry & 10-Thread Concurrency | All 7 pass | 7/7 passed | PASS |
| `M2.1`–`M2.4` | M2 Pricing Streams, Coupons & Atomic Rollback | All 4 pass | 4/4 passed | PASS |
| `M3.1`–`M3.3` | M3 Priority Queue, Route Planner & Substitution | All 3 pass | 3/3 passed | PASS |
| `M4.1` | Valid login returns authenticated `User` | Returns user `#9950` | Returned `#9950` | PASS |
| `M4.2` | 3 failed attempts lock account inside `Set<String>` | `"tester"` in set | Contained `"tester"` | PASS |
| `M4.2b` | Locked account rejected even with valid password & different case (`TESTER`) | Throws `InvalidAuthException` | Rejected | PASS |
| `M4.3` | `ArrayDeque` assigns first online partner FIFO (Partner A) | Assigns `#9960` | Assigned `#9960` | PASS |
| `M4.4` | Delivery marks Order `DELIVERED` and beats 10-min SLA | `DELIVERED`, `metSla=true` | Passed | PASS |
| `M4.5` | Duplicate delivery completion is rejected | Throws `IllegalStateException` | Rejected | PASS |
| `M4.6a` | Dispatch returns `null` and queues order when no partner online | Returns `null` | Returned `null` | PASS |
| `M4.6b` | Pending order auto-dispatches when partner goes `ONLINE` | Dispatched to `#9961` | Dispatched | PASS |
| `M4.7` | 10-min SLA exact boundary passes (`<=10m`) and `>10m` (`10m 5s`) breaches | `exactDel=true`, `overDel=false` | Matched | PASS |
| `M4.8` | Low-rated partner (`<3.0` avg, `>=3` deliveries) flagged in `Set<Integer>` | `#9962` flagged | Contained `#9962` | PASS |
| `M4.9` | CSV delivery log & SLA report generation succeed | CSV row + report headers | Verified | PASS |
| `JDBC.1` | MySQL 8.0 `optigro` database connection succeeds | Connection active | Connected | PASS |
| `JDBC.2` | MySQL loads 20 products, 6 customers, 15 users, 4 pickers, 4 partners | Exact counts | All counts matched | PASS |
| `JDBC.3` | M4 `updatePartnerInDb` & `deliveries` table query succeed | No SQL error | Executed cleanly | PASS |

---

## 4. MySQL & JDBC Verification

- **Database Engine:** MySQL 8.0.46 (`MySQL80` service running on localhost:3306).
- **Environment Variable (`OPTIGRO_DB_PASS`):** Not set in shell environment; `DatabaseConnection` safely used default `"dbms"` (no credentials committed).
- **Schema:** Executed `sql/schema.sql` creating `optigro` database and all 8 tables (`users`, `products`, `customers`, `pickers`, `partners`, `orders`, `pick_tasks`, `deliveries`).
- **Verified M4 JDBC Methods:**
  - `UserRepository.loadFromDb()` — Loaded 15 seeded users.
  - `DeliveryPartnerRepository.loadFromDb()` — Loaded 4 seeded partners (`6001`–`6004`).
  - `DeliveryPartnerRepository.updatePartnerInDb()` — Verified `PreparedStatement` `UPDATE partners` during tests and live Flow B (`6001` switched `ONLINE -> ON_DELIVERY -> ONLINE`, `6002` switched `ONLINE -> ON_DELIVERY`).
  - `DeliveryService.insertOrUpdateDeliveryInDb()` — Verified `PreparedStatement` with `ON DUPLICATE KEY UPDATE`: `Delivery #7002` inserted with `delivered_at = NULL, met_sla = 0` on dispatch and updated to `delivered_at = 2026-12-15 13:44:48, met_sla = 1` on completion.

---

## 5. Live Console Testing Results (`App.java`)

Executed `java -cp "out;lib/*" com.optigro.App` with scripted end-to-end inputs across all 3 flows (Exit code `0`):

1. **Flow A — Three-Strike Auth Lockout (`cust2`):**
   - 3 failed attempts decremented attempts (`2` -> `1` -> locked) and recorded `"cust2"` in `lockedUsernames`.
   - 4th attempt with valid password `pass2` was blocked with `Security Alert: Account 'cust2' is permanently locked`.
2. **Flow B — Admin Simulation (`admin`) & Partner Delivery (`partner1`):**
   - Option 3 auto-placed Order `#5001` and `#5002`, picked via 3 worker threads, and dispatched `#5001` (`Delivery #7002` -> `Raju Rastogi #6001`) and `#5002` (`Delivery #7003` -> `Farhan Qureshi #6002`).
   - Logged in as `partner1` (`pass1`), Option 2 displayed `Delivery #7002 | Order #5001 | Partner #6001`.
   - Option 3 marked `#7002` delivered (`0 minutes`, `MET ✓ (Within 10 Mins)`), transitioned partner `#6001` back to `ONLINE`, updated MySQL `deliveries` and `partners`, and appended row `7002,5001,6001,...,true,0` to `data/deliveries.csv`.
3. **Flow C — Consolidated Audit Export (`admin`):**
   - Option 4 -> Option 4 displayed Delivery SLA Report (`Total Completed Deliveries: 1`, `In Transit Deliveries: 1`, `10-Minute SLA Adherence: 1/1 (100.0%)`).
   - Option 5 exported full 4-module report (Inventory, Sales, Picker, Delivery SLA) to `reports/full_report.txt` via `BufferedWriter`.

---

## 6. CE-4 Alignment Summary

- **Criterion A.1 (Functional Completeness & Integration):** `App.java` wires all 7 repositories, 10 services, `DataInitializer`, `Order->Picking->Delivery` callbacks, and pluggable menu/report suppliers cleanly.
- **Criterion A.2 (Reliability, Testing & Code Quality):** Checked exceptions (`InvalidAuthException`), thread-safe synchronization on dispatch/completion, input safety via `ConsoleScannerUtil`, `try-with-resources` on all JDBC and file streams, and 28/28 automated tests passing.
- **Criterion A.3 (GitHub, Docs & Technical Readiness):** Incremental feature/fix/test/docs commits on `m4/delivery-platform`, verified README links & evidence, and reproducible SQL setup.

---

## 7. Known Limitations & Remaining Blockers

1. **Classroom Demo Passwords:** Seed passwords in `data/users.csv` and `sql/schema.sql` are stored in plain text for demo clarity rather than hashed with bcrypt/PBKDF2.
2. **Audit-Only Transaction Log Restoration:** On app restart, `deliveries`, `orders`, and `pick_tasks` are persisted for audit history rather than restoring active in-flight deliveries into memory (`DeliveryMenu` only shows active deliveries created during the current JVM session).
3. **Rating Menu Hook:** `DeliveryService.rateDelivery(deliveryId, stars)` and low-rating flagging (`Set<Integer>`) are implemented and verified in automated tests, while interactive terminal menus (`CustomerMenu` / `DeliveryMenu`) do not prompt customers for star ratings interactively.
4. **No Blocking Technical Issues:** All M4 requirements, JDBC persistence, and automated/console tests pass on `m4/delivery-platform`.
