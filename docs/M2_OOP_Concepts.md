# Module 2 (M2): OOP Concepts & Java Features Map

| Concept | Where Used in M2 | How It Works |
|---|---|---|
| **Encapsulation** | `Customer.java`, `Order.java`, `OrderItem.java` | Private fields with validated getters/setters and `Collections.unmodifiableSet(...)` / `Collections.unmodifiableMap(...)`. |
| **Abstraction & Interfaces** | `CustomerRepository`, `OrderRepository` (`implements BaseRepository<T>`) | Repositories implement a shared generic contract (`save`, `findById`, `findAll`, `deleteById`, `nextId`). |
| **Enums with Behavior** | `OrderStatus.java` | State machine enum with `next()` and `canCancel()` enforcing valid order transitions. |
| **Custom Checked Exception** | `InvalidCouponException.java` | Extends `Exception`; thrown by `PricingService.applyCoupon()` when a coupon is invalid, below minimum subtotal, or already used. |
| **Collections (`Set` / `HashSet`)** | `Customer.usedCoupons` | Prevents duplicate single-use coupon redemption with fast `O(1)` lookup. |
| **Thread-Safe Collections** | `CustomerRepository`, `OrderRepository`, `CartService` | Uses `ConcurrentHashMap` and `AtomicInteger` for safe concurrent access and ID generation. |
| **Streams API** | `PricingService.java`, `OrderService.java` | Uses `mapToDouble(...).sum()` for subtotal/GST and `Collectors.groupingBy(...)` for sales reports. |
| **Functional Callback** | `OrderService.onOrderPlaced` (`Consumer<Order>`) | Triggers M3 picking engine cleanly without tight coupling or circular dependencies. |
| **File I/O (CSV)** | `CustomerRepository.loadFromCsv()`, `OrderRepository.appendOrderToCsv()` | Uses `BufferedReader` to load customers and synchronized `BufferedWriter` to append placed orders. |
