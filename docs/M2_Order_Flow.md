# Module 2 (M2): Order Checkout & Pricing Flow

## 1. Checkout Flow

```mermaid
flowchart TD
    A["Customer selects Checkout (CustomerMenu)"] --> B["OrderService.placeOrder()"]
    B --> C["Build OrderItems from Cart"]
    C --> D["PricingService: Subtotal, GST, Coupon, Delivery Fee"]
    D --> E{"Payment = WALLET and balance < total?"}
    E -- Yes --> F["Throw IllegalStateException"]
    E -- No --> G["Reserve stock per item via InventoryService"]
    G --> H{"OutOfStockException?"}
    H -- Yes --> I["Rollback: releaseStock() for reserved items"]
    H -- No --> J["Deduct Wallet (if WALLET) & mark coupon used"]
    J --> K["Save Order to OrderRepository & append data/orders.csv"]
    K --> L["Fire onOrderPlaced callback to M3"]
```

---

## 2. Pricing & Business Rules (`PricingService`)

### Category GST Rates
| Category | GST Rate |
|---|---|
| `FRUITS`, `VEGETABLES` | 0% |
| `STAPLES`, `DAIRY` | 5% |
| `SNACKS`, `BEVERAGES` | 12% |

### Coupon Rules (Single-Use per Customer via `HashSet`)
| Coupon Code | Benefit | Condition |
|---|---|---|
| `WELCOME50` | Rs. 50.00 off | Minimum subtotal Rs. 300.00 |
| `SAVE10` | 10% off (capped at Rs. 100.00) | Any subtotal |
| `FREEDEL` | Free delivery (Rs. 0.00) | Any subtotal |

### Delivery Fee
- **Rs. 0.00** if `subtotal >= 500.0` or coupon `FREEDEL` is applied
- **Rs. 30.00** otherwise
