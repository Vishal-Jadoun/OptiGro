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

import java.time.LocalDate;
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

        DeliveryPartnerRepository partnerRepo = new DeliveryPartnerRepository();
        partnerRepo.save(new DeliveryPartner(9960, 9951, "Partner A", PartnerStatus.OFFLINE, 20.0, 4));
        partnerRepo.save(new DeliveryPartner(9961, 9952, "Partner B", PartnerStatus.OFFLINE, 20.0, 4));

        // Override CSV append in test via isolated DeliveryService
        DeliveryService delivery = new DeliveryService(partnerRepo) {
            @Override public synchronized void appendDeliveryToCsv(Delivery d, String filePath) {}
        };
        delivery.registerPartnerOnline(9960);
        delivery.registerPartnerOnline(9961);

        Order sampleOrder = new Order(9970, 9991,
                List.of(new OrderItem(9910, "Tea", 1, 200.0)), PaymentMode.UPI, 200.0, 24.0, 0.0, 0.0, 224.0);
        sampleOrder.setStatus(OrderStatus.PICKING);
        sampleOrder.setStatus(OrderStatus.PACKED);
        delivery.setOrderLookup(id -> Optional.of(sampleOrder));
        delivery.setOrderStatusUpdater((id, st) -> sampleOrder.setStatus(st));

        Delivery d = delivery.dispatch(sampleOrder);
        assertTrue("M4.3 ArrayDeque assigns first online partner FIFO (Partner A)", d != null && d.getPartnerId() == 9960);
        delivery.markDelivered(d.getDeliveryId());
        assertTrue("M4.4 Delivery marks Order DELIVERED and beats 10-min SLA",
                sampleOrder.getStatus() == OrderStatus.DELIVERED && d.isMetSla());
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
        }
    }
}
