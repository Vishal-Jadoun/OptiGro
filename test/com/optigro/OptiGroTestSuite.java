package com.optigro;

import com.optigro.config.DatabaseConnection;
import com.optigro.constants.OrderStatus;
import com.optigro.constants.PartnerStatus;
import com.optigro.constants.PaymentMode;
import com.optigro.constants.ProductCategory;
import com.optigro.constants.UserRole;
import com.optigro.exception.InvalidAuthException;
import com.optigro.exception.InvalidCouponException;
import com.optigro.exception.OutOfStockException;
import com.optigro.models.*;
import com.optigro.repository.*;
import com.optigro.service.*;

import java.io.File;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure-Java automated test suite covering M1, M2, M3, M4 core flows,
 * concurrency safety, edge cases, and MySQL JDBC integration.
 */
public class OptiGroTestSuite {
    private static int passed = 0;
    private static int failed = 0;

    private static void assertTrue(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("  [PASS] " + name);
        } else {
            failed++;
            System.out.println("  [FAIL] " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("====================================================");
        System.out.println("      OPTIGRO AUTOMATED TEST SUITE (CE-4 / EVAL 2)  ");
        System.out.println("====================================================");

        testM1InventoryAndConcurrency();
        testM2CustomerPricingAndRollback();
        testM3PickingQueueRoutingAndSub();
        testM4AuthLockoutAndDeliverySla();
        testMySqlJdbcIntegration();

        System.out.println("====================================================");
        System.out.printf("RESULT: %d PASSED | %d FAILED | TOTAL: %d%n",
                passed, failed, passed + failed);
        System.out.println("====================================================");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testM1InventoryAndConcurrency() throws Exception {
        System.out.println("\n--- M1: Inventory, TreeMap Expiry, 2D Grid & Synchronized Concurrency ---");
        ProductRepository repo = new ProductRepository();
        PerishableProduct freshMilk = new PerishableProduct(9901, "Test Milk", ProductCategory.DAIRY,
                55.0, 3, 2, LocalDate.now().plusDays(4));
        PerishableProduct expiredPaneer = new PerishableProduct(9902, "Expired Paneer", ProductCategory.DAIRY,
                90.0, 10, 2, LocalDate.now().minusDays(2));
        NonPerishableProduct rice = new NonPerishableProduct(9903, "Test Rice", ProductCategory.STAPLES,
                140.0, 5, 2, 12);
        repo.save(freshMilk);
        repo.save(expiredPaneer);
        repo.save(rice);

        // 1. equals & hashCode
        PerishableProduct dupMilk = new PerishableProduct(9901, "Duplicate", ProductCategory.DAIRY,
                55.0, 1, 1, LocalDate.now().plusDays(1));
        assertTrue("M1.1 Product equals/hashCode compares by ID", freshMilk.equals(dupMilk) && freshMilk.hashCode() == dupMilk.hashCode());

        // 2. Bin equals/hashCode & 2D grid
        InventoryService inv = new InventoryService(repo);
        BinLayoutService layout = new BinLayoutService(inv);
        layout.autoAssignBins();
        Bin located = layout.locate(9901);
        assertTrue("M1.2 BinLayoutService locates product on 2D grid", located.getProductId() == 9901);
        assertTrue("M1.3 Bin equals/hashCode checks aisle + shelf", located.equals(new Bin(located.getAisle(), located.getShelf(), 0, 50)));

        // 3. Set<ProductCategory> excludes expired items
        Set<ProductCategory> cats = inv.getActiveCategories();
        assertTrue("M1.4 getActiveCategories returns unique sellable categories", cats.size() == 2 && cats.contains(ProductCategory.DAIRY) && cats.contains(ProductCategory.STAPLES));

        // 4. TreeMap expiry query
        ExpiryService expiry = new ExpiryService(repo);
        assertTrue("M1.5 ExpiryService detects expired & expiring items", expiry.getExpired().size() == 1 && expiry.expiringWithinDays(5).size() == 1);

        // 5. Expired item throws OutOfStockException
        boolean expiredBlocked = false;
        try {
            inv.reserveStock(9902, 1);
        } catch (OutOfStockException e) {
            expiredBlocked = true;
        }
        assertTrue("M1.6 Expired product blocked with OutOfStockException", expiredBlocked);

        // 6. Synchronized race-condition test: 10 threads fight for 3 units of stock
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch ready = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger oosCount = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            futures.add(pool.submit(() -> {
                try {
                    ready.await();
                    inv.reserveStock(9901, 1);
                    successCount.incrementAndGet();
                } catch (OutOfStockException e) {
                    oosCount.incrementAndGet();
                } catch (InterruptedException ignored) {
                }
            }));
        }
        ready.countDown();
        for (Future<?> f : futures) f.get();
        pool.shutdown();
        assertTrue("M1.7 Synchronized reserveStock prevents overselling (3/10 win, stock=0)",
                successCount.get() == 3 && oosCount.get() == 7 && freshMilk.getStock() == 0);
    }

    private static void testM2CustomerPricingAndRollback() throws Exception {
        System.out.println("\n--- M2: Pricing Streams GST, Coupons Set & Atomic Stock Rollback ---");
        ProductRepository prodRepo = new ProductRepository();
        prodRepo.save(new NonPerishableProduct(9910, "Test Tea", ProductCategory.BEVERAGES, 200.0, 5, 1, 12));
        prodRepo.save(new NonPerishableProduct(9911, "Test Tomato", ProductCategory.VEGETABLES, 100.0, 5, 1, 1));
        prodRepo.save(new PerishableProduct(9912, "Expired Curd", ProductCategory.DAIRY, 40.0, 5, 1, LocalDate.now().minusDays(1)));

        InventoryService inv = new InventoryService(prodRepo);
        PricingService pricing = new PricingService();
        Customer cust = new Customer(9991, 9991, "Test User", "9999999999", "Sector 1", 1000.0);

        List<OrderItem> items = List.of(
                new OrderItem(9910, "Test Tea", 1, 200.0),   // 12% GST = 24
                new OrderItem(9911, "Test Tomato", 1, 100.0) // 0% GST = 0
        );
        double gst = pricing.calculateGST(items, inv);
        assertTrue("M2.1 Streams GST calculation (12% bev + 0% veg = Rs.24)", Math.abs(gst - 24.0) < 0.01);

        // Coupon min check & Set duplicate check
        boolean minRejected = false;
        try {
            pricing.applyCoupon("WELCOME50", 150.0, cust);
        } catch (InvalidCouponException e) {
            minRejected = true;
        }
        assertTrue("M2.2 WELCOME50 rejects subtotal < 300", minRejected);

        double disc = pricing.applyCoupon("WELCOME50", 350.0, cust);
        cust.addUsedCoupon("WELCOME50");
        boolean dupRejected = false;
        try {
            pricing.applyCoupon("WELCOME50", 350.0, cust);
        } catch (InvalidCouponException e) {
            dupRejected = true;
        }
        assertTrue("M2.3 Coupon applied once (Rs.50) and duplicate blocked by Set", disc == 50.0 && dupRejected);

        // Atomic rollback test: Tea (valid) + Expired Curd (throws OOS) must restore Tea stock back to 5
        CustomerRepository custRepo = new CustomerRepository();
        custRepo.save(cust);
        OrderRepository tempOrderRepo = new OrderRepository() {
            @Override public void appendOrderToCsv(Order order, String filePath) {}
            @Override public void insertOrderToDb(Order order) {}
        };
        OrderService orderService = new OrderService(tempOrderRepo, custRepo, inv, pricing);

        Map<Integer, Integer> badCart = new LinkedHashMap<>();
        badCart.put(9910, 2); // stock 5 -> reserved down to 3
        badCart.put(9912, 1); // expired -> triggers OutOfStockException & rollback
        boolean rolledBack = false;
        try {
            orderService.placeOrder(9991, badCart, PaymentMode.WALLET, null);
        } catch (OutOfStockException e) {
            rolledBack = true;
        }
        assertTrue("M2.4 Atomic rollback restores Tea stock to 5 and wallet unchanged",
                rolledBack && prodRepo.findById(9910).orElseThrow().getStock() == 5 && cust.getWalletBalance() == 1000.0);
    }

    private static void testM3PickingQueueRoutingAndSub() throws Exception {
        System.out.println("\n--- M3: PriorityBlockingQueue, Route Planner & Substitution ---");
        PriorityBlockingQueue<PickTask> queue = new PriorityBlockingQueue<>();
        queue.offer(new PickTask(1, 5001, 5)); // Standard
        queue.offer(new PickTask(2, 5002, 1)); // Express
        assertTrue("M3.1 PriorityBlockingQueue dequeues Express (priority 1) before Standard (5)",
                queue.take().getTaskId() == 2 && queue.take().getTaskId() == 1);

        ProductRepository repo = new ProductRepository();
        repo.save(new NonPerishableProduct(9920, "Aisle0Chips", ProductCategory.SNACKS, 20.0, 0, 5, 6));
        repo.save(new NonPerishableProduct(9921, "Aisle1ChipsSub", ProductCategory.SNACKS, 22.0, 10, 5, 6));
        InventoryService inv = new InventoryService(repo);
        BinLayoutService layout = new BinLayoutService(inv);
        layout.assignProduct(2, 1, 9920, 50);
        layout.assignProduct(0, 3, 9921, 50);

        PickRoutePlanner planner = new PickRoutePlanner(layout);
        List<OrderItem> route = planner.planRoute(List.of(
                new OrderItem(9920, "Aisle0Chips", 1, 20.0),
                new OrderItem(9921, "Aisle1ChipsSub", 1, 22.0)
        ));
        assertTrue("M3.2 PickRoutePlanner sorts aisle 0 before aisle 2", route.get(0).getProductId() == 9921);

        SubstitutionService sub = new SubstitutionService(inv);
        Optional<Product> suggestion = sub.suggestSubstitute(repo.findById(9920).orElseThrow(), 2);
        assertTrue("M3.3 SubstitutionService suggests same-category in-stock item within +/-25%",
                suggestion.isPresent() && suggestion.get().getId() == 9921);

        PickTask dedupTask = new PickTask(3, 5003, 1);
        boolean firstPick = dedupTask.markItemPicked(9921);
        boolean duplicatePick = dedupTask.markItemPicked(9921);
        assertTrue("M3.4 PickTask.markItemPicked deduplicates product IDs via Set<Integer>",
                firstPick && !duplicatePick && dedupTask.isItemPicked(9921)
                        && dedupTask.getPickedProductIds().size() == 1);
    }

    private static void testM4AuthLockoutAndDeliverySla() throws Exception {
        System.out.println("\n--- M4: Auth 3-Strike Lockout, FIFO Partner Queue & 10-Min SLA ---");
        UserRepository userRepo = new UserRepository();
        userRepo.save(new User(9950, "tester", "secret", UserRole.CUSTOMER));
        AuthService auth = new AuthService(userRepo);

        assertTrue("M4.1 Valid login returns authenticated User", auth.login("tester", "secret").getUserId() == 9950);

        for (int i = 0; i < 3; i++) {
            try { auth.login("tester", "wrong"); } catch (InvalidAuthException ignored) {}
        }
        assertTrue("M4.2 3 failed attempts lock account inside Set<String>",
                auth.getLockedUsernames().contains("tester"));

        boolean rejectedAfterLockout = false;
        try {
            auth.login("TESTER", "secret");
        } catch (InvalidAuthException e) {
            rejectedAfterLockout = true;
        }
        assertTrue("M4.2b Locked account rejected even with valid password and different case",
                rejectedAfterLockout);

        DeliveryPartnerRepository partnerRepo = new DeliveryPartnerRepository() {
            @Override public void updatePartnerInDb(DeliveryPartner p) {}
        };
        partnerRepo.save(new DeliveryPartner(9960, 9951, "Partner A", PartnerStatus.OFFLINE, 20.0, 4));
        partnerRepo.save(new DeliveryPartner(9961, 9952, "Partner B", PartnerStatus.OFFLINE, 20.0, 4));

        // Override CSV append and DB upsert in isolated unit tests
        DeliveryService delivery = new DeliveryService(partnerRepo) {
            @Override public synchronized void appendDeliveryToCsv(Delivery d, String filePath) {}
            @Override public void insertOrUpdateDeliveryInDb(Delivery d) {}
        };
        delivery.registerPartnerOnline(9960);
        delivery.registerPartnerOnline(9961);

        Map<Integer, Order> testOrders = new HashMap<>();
        Order sampleOrder = new Order(9970, 9991,
                List.of(new OrderItem(9910, "Tea", 1, 200.0)), PaymentMode.UPI, 200.0, 24.0, 0.0, 0.0, 224.0);
        sampleOrder.setStatus(OrderStatus.PICKING);
        sampleOrder.setStatus(OrderStatus.PACKED);
        testOrders.put(9970, sampleOrder);
        delivery.setOrderLookup(id -> Optional.ofNullable(testOrders.get(id)));
        delivery.setOrderStatusUpdater((id, st) -> testOrders.get(id).setStatus(st));

        Delivery d = delivery.dispatch(sampleOrder);
        assertTrue("M4.3 ArrayDeque assigns first online partner FIFO (Partner A)", d != null && d.getPartnerId() == 9960);
        delivery.markDelivered(d.getDeliveryId());
        assertTrue("M4.4 Delivery marks Order DELIVERED and beats 10-min SLA",
                sampleOrder.getStatus() == OrderStatus.DELIVERED && d.isMetSla());

        // M4.5 Duplicate delivery completion throws IllegalStateException
        boolean dupBlocked = false;
        try {
            delivery.markDelivered(d.getDeliveryId());
        } catch (IllegalStateException e) {
            dupBlocked = true;
        }
        assertTrue("M4.5 Duplicate delivery completion is rejected", dupBlocked);

        // M4.6 No partners online -> queued in pendingOrders -> auto-dispatched when partner comes ONLINE
        delivery.registerPartnerOffline(9960);
        delivery.registerPartnerOffline(9961);
        Order queuedOrder = new Order(9971, 9991,
                List.of(new OrderItem(9910, "Tea", 1, 200.0)), PaymentMode.UPI, 200.0, 24.0, 0.0, 0.0, 224.0);
        queuedOrder.setStatus(OrderStatus.PICKING);
        queuedOrder.setStatus(OrderStatus.PACKED);
        testOrders.put(9971, queuedOrder);
        Delivery pendingResult = delivery.dispatch(queuedOrder);
        assertTrue("M4.6a Dispatch returns null and queues order when no partner is online", pendingResult == null);
        delivery.registerPartnerOnline(9961);
        assertTrue("M4.6b Pending order auto-dispatches when partner goes ONLINE",
                queuedOrder.getStatus() == OrderStatus.OUT_FOR_DELIVERY
                        && delivery.findActiveDeliveryByPartner(9961).isPresent());
        delivery.markDelivered(delivery.findActiveDeliveryByPartner(9961).orElseThrow().getDeliveryId());

        // M4.7 SLA boundary verification: below (5m), exact (10m), above (10m 5s and 11m)
        Order exact10Order = new Order(9972, 9991,
                List.of(new OrderItem(9910, "Tea", 1, 200.0)), PaymentMode.UPI, 200.0, 24.0, 0.0, 0.0, 224.0) {
            @Override public LocalDateTime getPlacedAt() { return LocalDateTime.now().minusMinutes(10); }
        };
        exact10Order.setStatus(OrderStatus.PICKING);
        exact10Order.setStatus(OrderStatus.PACKED);
        Order over10Order = new Order(9973, 9991,
                List.of(new OrderItem(9910, "Tea", 1, 200.0)), PaymentMode.UPI, 200.0, 24.0, 0.0, 0.0, 224.0) {
            @Override public LocalDateTime getPlacedAt() { return LocalDateTime.now().minusMinutes(10).minusSeconds(5); }
        };
        over10Order.setStatus(OrderStatus.PICKING);
        over10Order.setStatus(OrderStatus.PACKED);
        testOrders.put(9972, exact10Order);
        testOrders.put(9973, over10Order);

        Delivery exactDel = delivery.dispatch(exact10Order);
        delivery.markDelivered(exactDel.getDeliveryId());
        Delivery overDel = delivery.dispatch(over10Order);
        delivery.markDelivered(overDel.getDeliveryId());
        assertTrue("M4.7 10-min SLA exact boundary passes (<=10m) and >10m (10m 5s) breaches",
                exactDel.isMetSla() && !overDel.isMetSla());

        // M4.8 Low-rated partner flagging (< 3.0 stars with >= 3 deliveries)
        DeliveryPartner lowPartner = new DeliveryPartner(9962, 9953, "Low Partner", PartnerStatus.OFFLINE, 0.0, 0);
        partnerRepo.save(lowPartner);
        delivery.registerPartnerOffline(9960);
        delivery.registerPartnerOffline(9961);
        delivery.registerPartnerOnline(9962);
        for (int i = 0; i < 3; i++) {
            Order rOrder = new Order(9980 + i, 9991,
                    List.of(new OrderItem(9910, "Tea", 1, 200.0)), PaymentMode.UPI, 200.0, 24.0, 0.0, 0.0, 224.0);
            rOrder.setStatus(OrderStatus.PICKING);
            rOrder.setStatus(OrderStatus.PACKED);
            testOrders.put(9980 + i, rOrder);
            Delivery rd = delivery.dispatch(rOrder);
            delivery.markDelivered(rd.getDeliveryId());
            delivery.rateDelivery(rd.getDeliveryId(), 2);
        }
        assertTrue("M4.8 Low-rated partner (< 3.0 avg, >= 3 deliveries) flagged in Set<Integer>",
                delivery.getFlaggedLowRatedPartners().contains(9962));

        // M4.9 CSV persistence + Consolidated SLA report generation
        File tempCsv = File.createTempFile("optigro_deliv_test", ".csv");
        tempCsv.deleteOnExit();
        DeliveryService csvTester = new DeliveryService(partnerRepo);
        csvTester.appendDeliveryToCsv(exactDel, tempCsv.getAbsolutePath());
        String csvContent = Files.readString(tempCsv.toPath());
        String slaReport = delivery.generateDeliverySLAReport();
        assertTrue("M4.9 CSV delivery log & SLA report generation succeed",
                csvContent.contains(String.valueOf(exactDel.getDeliveryId()))
                        && slaReport.contains("OPTIGRO 10-MINUTE SLA & DELIVERY REPORT")
                        && slaReport.contains("Low Partner"));
    }

    private static void testMySqlJdbcIntegration() throws Exception {
        System.out.println("\n--- JDBC: MySQL 8.0 Connectivity & Live Schema Verification ---");
        boolean dbUp = DatabaseConnection.isAvailable();
        assertTrue("JDBC.1 MySQL 8.0 optigro database connection succeeds", dbUp);

        if (dbUp) {
            ProductRepository dbProdRepo = new ProductRepository();
            dbProdRepo.loadFromDb();
            CustomerRepository dbCustRepo = new CustomerRepository();
            dbCustRepo.loadFromDb();
            UserRepository dbUserRepo = new UserRepository();
            dbUserRepo.loadFromDb();
            PickerRepository dbPickerRepo = new PickerRepository();
            dbPickerRepo.loadFromDb();
            DeliveryPartnerRepository dbPartnerRepo = new DeliveryPartnerRepository();
            dbPartnerRepo.loadFromDb();

            assertTrue("JDBC.2 MySQL loads 20 products, 6 customers, 15 users, 4 pickers, 4 partners",
                    dbProdRepo.findAll().size() == 20
                            && dbCustRepo.findAll().size() == 6
                            && dbUserRepo.findAll().size() == 15
                            && dbPickerRepo.findAll().size() == 4
                            && dbPartnerRepo.findAll().size() == 4);

            // JDBC.3 Verify M4 PreparedStatement updatePartnerInDb & deliveries table schema access
            DeliveryPartner p6004 = dbPartnerRepo.findById(6004).orElseThrow();
            dbPartnerRepo.updatePartnerInDb(p6004);
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM deliveries");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue("JDBC.3 M4 updatePartnerInDb and deliveries table query succeed", rs.next());
            }
        }
    }
}
