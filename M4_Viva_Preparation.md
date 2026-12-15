# M4 Viva Preparation Guide — OptiGro

> **Module:** M4 — Auth Security, FIFO Delivery Dispatch, 10-Minute SLA & Platform Orchestration  
> **Role Owner:** Aditya Bansal (`m4/delivery-platform`)  

---

## 1. Purpose of All 13 M4 Classes

| Layer | Class | Responsibility in Simple Terms |
|---|---|---|
| **Constants** | `PartnerStatus` | Enum (`ONLINE`, `OFFLINE`, `ON_DELIVERY`) tracking what a delivery partner is currently doing. |
| **Constants** | `UserRole` | Enum (`ADMIN`, `CUSTOMER`, `PICKER`, `DELIVERY_PARTNER`) used by `MainMenuController` to open the right menu after login. |
| **Models** | `User` | Stores `userId`, `username`, `password`, `role`, `failedAttempts`, and `locked` flag; `equals`/`hashCode` compare by `userId`. |
| **Models** | `DeliveryPartner` | Stores `partnerId`, `userId`, `name`, `status`, `totalRating`, and `deliveriesDone`; calculates average rating and flags `< 3.0` stars after `>= 3` deliveries. |
| **Models** | `Delivery` | Stores `deliveryId`, `orderId`, `partnerId`, `dispatchedAt`, `deliveredAt`, `metSla`, and `rating` (1–5 stars). |
| **Exception** | `InvalidAuthException` | Custom **checked exception** thrown when username is empty/missing, password is wrong, or account is locked. |
| **Repository** | `UserRepository` | `ConcurrentHashMap<Integer, User>` store with `findByUsername`, `loadFromCsv` (`BufferedReader`), and `loadFromDb` (`Statement` / `ResultSet`). |
| **Repository** | `DeliveryPartnerRepository` | `ConcurrentHashMap<Integer, DeliveryPartner>` store with `findByUserId`, `findOnline`, `loadFromCsv`, `loadFromDb`, and `updatePartnerInDb` (`PreparedStatement`). |
| **Service** | `AuthService` | Validates credentials, tracks 3 failed login attempts, locks accounts in `Set<String> lockedUsernames`, and blocks subsequent attempts. |
| **Service** | `DeliveryService` | Manages FIFO partner assignment (`ArrayDeque`), pending orders queue, `Duration` 10-minute SLA calculation, low-rating partner flagging (`Set<Integer>`), CSV logging, and MySQL upsert. |
| **Controller** | `MainMenuController` | Root console menu loop (`start()`), login prompt, `switch (user.getRole())` role router, Admin Control Panel, and consolidated report exporter (`exportAllReportsToFile()`). |
| **Controller** | `DeliveryMenu` | Terminal UI for delivery partners: toggle online/offline, view active order, mark delivered (triggers SLA check), and check rating dashboard. |
| **Entry Point** | `App` | Bootstrap class (`main`) creating all repositories and services via manual constructor injection, loading DB/CSV data, wiring callbacks, and calling `mainMenu.start()`. |

---

## 2. How M4 Integrates with M1, M2, and M3

M4 acts as the **orchestration glue** at the top and bottom of the pipeline without tightly coupling modules together:

1. **Startup (`App.java`):**
   - Instantiates all 7 repositories (M1, M2, M3, M4) and all services using **manual constructor injection**.
   - Calls `DataInitializer.initialize(...)` (M3) to populate all repositories from MySQL 8.0 or fallback CSV files.
   - Calls `delivery.syncCounterFromStorage("data/deliveries.csv")` and enqueues all `ONLINE` partners in ID order.
2. **Order-to-Picking-to-Delivery Callbacks (`App.java`):**
   - `orders.setOnOrderPlaced(picking::createTask)` (M2 $\to$ M3)
   - `picking.setOnOrderPacked(delivery::dispatch)` (M3 $\to$ M4)
   - `delivery.setOrderLookup(orders::getOrder)` and `delivery.setOrderStatusUpdater(orders::updateStatus)` (M4 $\to$ M2 via functional interfaces so M4 does not import `OrderService` directly).
3. **Menu Routing & Reporting (`MainMenuController.java`):**
   - Routes `CUSTOMER` to M2 (`CustomerMenu`), `PICKER` to M3 (`PickingMenu`), `ADMIN` inventory/grid to M1 (`InventoryMenu`/`BinLayoutService`), `DELIVERY_PARTNER` to M4 (`DeliveryMenu`), and exports reports from all 4 modules into `reports/full_report.txt`.

---

## 3. Manual Constructor Injection & Why Spring Is Not Used

- **Manual Constructor Injection:** Instead of classes calling `new UserRepository()` internally, `App.java` creates dependencies once (`userRepo`, `partnerRepo`, `orders`, etc.) and passes them into constructors (`new AuthService(userRepo)`, `new DeliveryService(partnerRepo)`).
- **Benefits:**
  - Easy to unit-test (in `OptiGroTestSuite`, we pass isolated repositories or override CSV/DB methods cleanly).
  - Clear dependency graph without reflection magic or runtime proxy overhead.
- **Why Spring is not required:** OptiGro is a pure Java 11+ terminal console application built only with the Java Standard Library and `mysql-connector-j`. Spring Boot would add heavy external dependencies (IoC container, servlet/web server) unnecessary for a single-JVM console logistics simulation.

---

## 4. Functional Interface Callbacks Used in M4

| Functional Interface | Package / Where Used | Example in Code | Purpose |
|---|---|---|---|
| `Consumer<User>` | `MainMenuController` (`customerMenuHandler`, `pickerMenuHandler`) | `mainMenu.setCustomerMenuHandler(user -> ...)` | Lets `MainMenuController` open M2/M3 menus without depending on M2/M3 controller classes. |
| `Function<Integer, Optional<Order>>` | `DeliveryService` (`orderLookup`) | `delivery.setOrderLookup(orders::getOrder)` | Lets `DeliveryService` fetch an `Order`'s `placedAt` timestamp for SLA checking without importing `OrderService`. |
| `BiConsumer<Integer, OrderStatus>` | `DeliveryService` (`orderStatusUpdater`) | `delivery.setOrderStatusUpdater(orders::updateStatus)` | Lets `DeliveryService` transition an order to `OUT_FOR_DELIVERY` / `DELIVERED` decoupled from `OrderService`. |
| `Supplier<String>` | `MainMenuController` (`stockReportSupplier`, `salesReportSupplier`, `pickerReportSupplier`) | `inventory::generateStockReport` | Pulls text reports on demand from M1/M2/M3 for display and file export. |
| `Runnable` | `MainMenuController` (`inventoryMenuHandler`, `gridLayoutHandler`, `simulationHandler`) | `inventoryMenu::show` | Executes zero-argument menu or simulation actions cleanly. |

---

## 5. Authentication, 3-Strike Lockout & Why `Set<String>` Is Used

- **Flow in `AuthService.login(username, password)`:**
  1. Trims username and rejects empty strings.
  2. Checks `lockedUsernames` case-insensitively (`O(1)` average for `HashSet`, safe against case tricks like `"CUST2"` vs `"cust2"`).
  3. Looks up `User` via `userRepo.findByUsername(cleanUsername)`.
  4. Checks `user.isLocked()` as a second line of defense before checking password.
  5. Compares password. On mismatch, calls `user.incrementFailedAttempts()`. On the 3rd failure (`failedAttempts >= 3`), sets `user.locked = true` and adds canonical `user.getUsername()` to `lockedUsernames`.
  6. On success, calls `user.resetFailedAttempts()` and returns the `User`.
- **Why `Set<String>` (`HashSet`)?**
  - Guarantees **no duplicate usernames** in the locked set.
  - Provides **$O(1)$ average lookup** rather than scanning a `List` linearly.
- **Custom Exception (`InvalidAuthException`):**
  - Extends `Exception` (checked exception), forcing callers (`MainMenuController`) to explicitly catch and handle login errors cleanly without crashing the menu loop.

---

## 6. Delivery Dispatch (`ArrayDeque`), 10-Min SLA & Flagged Partners

- **Why `ArrayDeque<Integer>` for FIFO (`Queue<Integer>` `availablePartners` & `Queue<Order>` `pendingOrders`)?**
  - Implements FIFO fairness: partners who go online or finish deliveries first (`offer`) get the next order (`poll`).
  - `ArrayDeque` is backed by a resizable array with no per-node object allocation overhead, making it faster and more memory-efficient than `LinkedList` for queues.
  - When `availablePartners.isEmpty()`, `dispatch(order)` stores the order in `pendingOrders`; as soon as a partner goes online (`registerPartnerOnline`) or completes a delivery (`markDelivered`), the next waiting order auto-dispatches.
- **10-Minute SLA Calculation:**
  - Uses `java.time.Duration.between(order.getPlacedAt(), deliveredAt)`.
  - Checks `!totalDuration.isNegative() && totalDuration.getSeconds() <= 600` (exact 10-minute / 600-second cutoff so `10m 00s` meets SLA and `10m 05s` breaches SLA).
- **Duplicate Guard:**
  - `markDelivered` throws `IllegalStateException` if `delivery.getDeliveredAt() != null`, preventing double completion, double CSV logging, or duplicate queue insertion.
- **Low-Rated Partner Flagging:**
  - In `rateDelivery(deliveryId, stars)`, `DeliveryPartner.addRating(stars)` updates `totalRating` and `deliveriesDone`.
  - If `p.isLowRated()` (`deliveriesDone >= 3 && getAverageRating() < 3.0`), `p.getPartnerId()` is added to `Set<Integer> flaggedLowRatedPartners` and printed in the SLA report.

---

## 7. Persistence: JDBC (`PreparedStatement`), `ON DUPLICATE KEY UPDATE`, CSV & `BufferedWriter`

- **JDBC & `PreparedStatement`:**
  - Configured centrally in `DatabaseConnection` using MySQL 8.0 driver (`mysql-connector-j-8.4.0.jar`) and optional environment variables (`OPTIGRO_DB_URL`, `OPTIGRO_DB_USER`, `OPTIGRO_DB_PASS`).
  - `UserRepository.loadFromDb()` and `DeliveryPartnerRepository.loadFromDb()` load seed data on boot via `DataInitializer`.
  - `DeliveryPartnerRepository.updatePartnerInDb()` uses parameterized `PreparedStatement` (`UPDATE partners SET status = ?, total_rating = ?, deliveries_done = ? WHERE partner_id = ?`) — preventing SQL injection and reusing precompiled SQL plans.
- **`ON DUPLICATE KEY UPDATE` (`DeliveryService.insertOrUpdateDeliveryInDb`):**
  ```sql
  INSERT INTO deliveries (delivery_id, order_id, partner_id, dispatched_at, delivered_at, met_sla, rating)
  VALUES (?, ?, ?, ?, ?, ?, ?)
  ON DUPLICATE KEY UPDATE delivered_at = VALUES(delivered_at), met_sla = VALUES(met_sla), rating = VALUES(rating)
  ```
  - Allows the same method to **insert** a row when dispatched (`delivered_at = NULL`) and **update** that exact row when delivered or rated, without writing separate INSERT and UPDATE SQL paths.
  - `syncCounterFromStorage()` ensures `deliveryCounter` starts past existing DB/CSV IDs so new runs don't collide with past deliveries.
- **CSV Persistence & `BufferedWriter` Report Export:**
  - `loadFromCsv()` (`BufferedReader`) acts as automatic fallback when MySQL is unreachable.
  - `appendDeliveryToCsv()` uses `new BufferedWriter(new FileWriter(file, true))` in `try-with-resources` to append audit rows to `data/deliveries.csv`.
  - `MainMenuController.exportAllReportsToFile()` uses `BufferedWriter` to write consolidated M1+M2+M3+M4 reports to `reports/full_report.txt`.

---

## 8. Key OOP Concepts & Time Complexities

- **OOP Concepts Used:**
  - **Encapsulation:** Private fields (`locked`, `availablePartners`, `failedAttempts`) modified only via controlled domain methods (`incrementFailedAttempts()`, `markDelivered()`).
  - **Abstraction:** `BaseRepository<T>` generic interface and functional interfaces (`Function`, `BiConsumer`, `Consumer`, `Supplier`) hide implementation details across modules.
  - **Polymorphism:** `OptiGroTestSuite` subclasses `DeliveryService` / `Order` cleanly to isolate unit tests without altering production code.
  - **Thread Safety:** `synchronized` methods in `DeliveryService`, `ConcurrentHashMap` and `AtomicInteger` in repositories.
- **Time Complexities:**
  - `ConcurrentHashMap.get()` / `put()` (`findById`, `save`): **$O(1)$** average
  - `HashSet.contains()` / `add()` (`lockedUsernames`, `flaggedLowRatedPartners`): **$O(1)$** average
  - `ArrayDeque.offer()` / `poll()`: **$O(1)$** amortized
  - `findByUsername` / `findByUserId` / `findOnline` (stream scan over repository values): **$O(n)$**

---

## 9. Known Limitations

1. Demo passwords in `users.csv` / `sql/schema.sql` are plain text (not salted hashes) for classroom inspection.
2. Transaction tables (`orders`, `pick_tasks`, `deliveries`) act as audit logs and do not restore in-flight queues after a JVM restart.
3. Terminal rating prompt is not wired in `CustomerMenu` interactively (ratings are invoked via `DeliveryService.rateDelivery()`).

---

## 10. Expected Viva Questions & Concise Answers

1. **Q: Why did you use `ConcurrentHashMap` in `UserRepository` and `DeliveryPartnerRepository` instead of `HashMap`?**  
   **A:** Multiple background picker threads (`PickerWorker`) and the main menu thread can read partner/delivery data concurrently; `ConcurrentHashMap` prevents race conditions and `ConcurrentModificationException`.

2. **Q: Why does `AuthService` keep both `Set<String> lockedUsernames` and `User.locked`?**  
   **A:** `Set<String>` provides fast $O(1)$ centralized tracking of locked accounts (inspectable via `getLockedUsernames()`), while `User.locked` keeps state encapsulated inside the domain object so even case-variant retries are blocked.

3. **Q: Why use `ArrayDeque` instead of `LinkedList` for the dispatch queue?**  
   **A:** `ArrayDeque` uses a contiguous resizable array with better CPU cache locality and no extra node allocations, making FIFO `offer()` and `poll()` faster than `LinkedList`.

4. **Q: How are M2 (`OrderService`) and M4 (`DeliveryService`) decoupled so there is no circular compile dependency?**  
   **A:** `DeliveryService` holds `Function<Integer, Optional<Order>>` (`orderLookup`) and `BiConsumer<Integer, OrderStatus>` (`orderStatusUpdater`) instead of importing `OrderService`. `App.java` injects `orders::getOrder` and `orders::updateStatus` using method references.

5. **Q: Why did you choose `getSeconds() <= 600` alongside `Duration.between()` for the 10-minute SLA?**  
   **A:** `Duration.toMinutes()` truncates seconds, so 10 minutes 30 seconds would return `10` and wrongly pass `<= 10`. Checking `<= 600` seconds enforces the exact 10-minute SLA cutoff.

6. **Q: What happens if a customer places an order when all delivery partners are busy?**  
   **A:** `availablePartners.isEmpty()` is true, so `dispatch()` returns `null` and places the `Order` into `pendingOrders` (`ArrayDeque`). As soon as a partner marks a delivery complete or logs in and toggles online, the queued order auto-dispatches.

7. **Q: What happens if MySQL is turned off during the demo?**  
   **A:** `DatabaseConnection.isAvailable()` returns `false`, so `DataInitializer` automatically falls back to `data/*.csv`, and DB write methods catch `SQLException` gracefully while CSV logging continues working.

8. **Q: Why use `PreparedStatement` with `ON DUPLICATE KEY UPDATE`?**  
   **A:** `PreparedStatement` prevents SQL injection and precompiles queries; `ON DUPLICATE KEY UPDATE` cleanly inserts a new delivery row on dispatch and updates `delivered_at`, `met_sla`, and `rating` on completion/rating.

---

## 11. Complete Live Demonstration Sequence (For Viva)

1. **Run Automated Test Suite (28/28 Pass):**
   ```powershell
   java -cp "out;lib/*" com.optigro.OptiGroTestSuite
   ```
2. **Start Application (`java -cp "out;lib/*" com.optigro.App`):** Show MySQL 8.0 boot message (`Users: 15 | Products: 20 | Customers: 6 | Pickers: 4 | Partners: 4`).
3. **Flow A — Security Lockout (`cust2`):** Login with wrong password 3 times $\to$ show remaining attempt countdown $\to$ lock alert $\to$ enter valid `pass2` $\to$ show rejection.
4. **Flow B — End-to-End Dispatch & SLA:** Login as `admin` (`admin123`) $\to$ Option `3` (Multi-threaded simulation places 2 orders, 3 picker threads pack them, `onOrderPacked` dispatches to `partner1` & `partner2`). Logout (`5`).
5. **Flow B Continued — Partner Delivery (`partner1` / `pass1`):** Option `2` (View Assigned Order) $\to$ Option `3` (Mark Delivered $\to$ show 0-min SLA `MET ✓` banner & status returning to `ONLINE`). Logout (`5`).
6. **Flow C — Audit Reports (`admin`):** Option `4` $\to$ Option `4` (Delivery SLA Report) $\to$ Option `5` (Export `reports/full_report.txt`).
7. **Verify Persistence:** Open `reports/full_report.txt`, `data/deliveries.csv`, and run `SELECT * FROM deliveries;` in MySQL.
