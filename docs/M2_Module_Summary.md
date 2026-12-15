# Module 2 (M2): Customer & Orders — Module Summary

**Owner:** Harnoor Kaur Khakh (`HarnoorKaurKhakh`)  
**Branch:** `m2/customer-orders`  
**Project:** OptiGro — 10-Minute Dark Store Grocery Delivery Logistics Engine

---

## 1. Module Responsibility
Module 2 implements the **customer-facing ordering and business-rules layer** of OptiGro:
- Browsing and searching available products
- Managing per-customer shopping carts with live stock checks
- Calculating category-wise GST, delivery fees, and single-use coupon discounts
- Placing orders with atomic stock reservation & rollback
- Persisting customer profiles and placed orders in CSV files
- Generating ASCII GST invoices and tracking order status

---

## 2. Files Owned by M2

| Layer | File | Purpose |
|---|---|---|
| Constants | `OrderStatus.java` | Order lifecycle state machine (`PLACED` -> `PICKING` -> `PACKED` -> `OUT_FOR_DELIVERY` -> `DELIVERED`, plus `CANCELLED`) |
| Constants | `PaymentMode.java` | Supported payment modes: `COD`, `WALLET`, `UPI` |
| Models | `Customer.java` | Customer profile, wallet balance, and `Set<String> usedCoupons` |
| Models | `Order.java` | Order header, items list, pricing breakdown, timestamp, status |
| Models | `OrderItem.java` | Single line item (`productId`, `productName`, `quantity`, `unitPrice`) |
| Exception | `InvalidCouponException.java` | Checked exception for invalid, ineligible, or already-used coupons |
| Repository | `CustomerRepository.java` | `ConcurrentHashMap` store + CSV loader (`data/customers.csv`) |
| Repository | `OrderRepository.java` | `ConcurrentHashMap` store + CSV append logger (`data/orders.csv`) |
| Service | `CartService.java` | Thread-safe in-memory shopping carts validated against inventory |
| Service | `PricingService.java` | Streams API subtotal & GST calculation, delivery fee, and coupon rules |
| Service | `OrderService.java` | Atomic stock reservation/rollback, wallet deduction, CSV save, and `Consumer<Order>` callback |
| Controller | `CustomerMenu.java` | 8-option interactive console portal with GST invoice printing |
| Util | `AsciiTableFormatter.java` | Reusable ASCII table and divider formatter |

---

## 3. Integration with Other Modules
- **Uses M1 (`InventoryService`):** Checks stock availability (`isAvailable`), reserves stock (`reserveStock`), and releases stock (`releaseStock`) on failure.
- **Notifies M3 (`PickTaskService`):** Fires `onOrderPlaced` (`Consumer<Order>`) callback in `OrderService.placeOrder()` to trigger warehouse picking without circular dependencies.
