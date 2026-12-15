# Module 2 (M2): Viva Preparation & Demo Script

## 1. Quick 1-Minute Live Demo Flow
1. Run `com.optigro.App` and log in as customer: **`cust1`** / **`pass1`**.
2. Choose **Option 1** (Browse Products) or **Option 2** (Add to Cart): add Milk (`1001`) and Chips (`1010`).
3. Choose **Option 3** (View Shopping Cart) to show the ASCII table and estimated subtotal.
4. Choose **Option 5** (Checkout & Place Order):
   - Select **WALLET** payment.
   - Apply coupon **`WELCOME50`** (Rs. 50 off on subtotal >= Rs. 300).
   - Show the generated **ASCII GST Invoice** (5% GST on Dairy/Staples, 12% on Snacks/Beverages, 0% on Fruits/Vegetables).
5. Open `data/orders.csv` to show the newly appended order persisted on disk.

---

## 2. Top 5 M2 Viva Questions & Answers

1. **Why use `OrderStatus` as a state machine enum?**  
   `next()` and `canCancel()` keep transition rules inside the enum itself so orders cannot jump illegally (e.g., `PLACED` directly to `DELIVERED`) or reopen terminal states (`DELIVERED`, `CANCELLED`).

2. **Why use `Set<String>` (`HashSet`) for `usedCoupons` in `Customer`?**  
   A `Set` automatically blocks duplicate entries and checks `contains()` in `O(1)` average time, ensuring a customer can redeem single-use coupons like `WELCOME50` or `FREEDEL` only once.

3. **How does `PricingService` use the Java Streams API?**  
   `calculateSubtotal()` and `calculateGST()` use `items.stream().mapToDouble(...).sum()` to aggregate line totals and category-based GST cleanly in a single pass.

4. **Why does `OrderService` use `Consumer<Order>` (`onOrderPlaced`) instead of calling `PickTaskService` directly?**  
   Using a `Consumer<Order>` callback avoids tight coupling and circular dependencies between M2 and M3; `App.java` wires them together at startup.

5. **How does `OrderService` handle partial stock failure during checkout?**  
   It tracks each reserved item in `successfullyReserved`. If a later item throws `OutOfStockException`, the `catch` block calls `inventoryService.releaseStock(...)` for every already-reserved item (atomic rollback).
