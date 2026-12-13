# Module 2 (M2): UML Class Diagram

```mermaid
classDiagram
    class CustomerMenu {
        -Customer customer
        -CartService cartService
        -OrderService orderService
        -InventoryService inventoryService
        -PricingService pricingService
        +show() void
    }

    class CartService {
        -InventoryService inventoryService
        -ConcurrentHashMap~Integer, Map~Integer, Integer~~ carts
        +addItem(customerId, productId, qty) void
        +removeItem(customerId, productId) void
        +updateQuantity(customerId, productId, newQty) void
        +getCart(customerId) Map~Integer, Integer~
        +clearCart(customerId) void
    }

    class PricingService {
        +getGSTRate(ProductCategory) double
        +calculateSubtotal(List~OrderItem~) double
        +calculateGST(List~OrderItem~, InventoryService) double
        +calculateDeliveryFee(double, String) double
        +applyCoupon(String, double, Customer) double
    }

    class OrderService {
        -OrderRepository orderRepo
        -CustomerRepository customerRepo
        -InventoryService inventoryService
        -PricingService pricingService
        -Consumer~Order~ onOrderPlaced
        +placeOrder(customerId, cartItems, mode, couponCode) Order
        +getOrder(orderId) Optional~Order~
        +getOrdersByCustomer(customerId) List~Order~
        +updateStatus(orderId, newStatus) void
    }

    class BaseRepository~T~ {
        <<interface>>
        +save(T) void
        +findById(int) Optional~T~
        +findAll() List~T~
        +deleteById(int) boolean
        +nextId() int
    }

    class CustomerRepository {
        -ConcurrentHashMap~Integer, Customer~ store
        +findByUserId(int) Optional~Customer~
        +loadFromCsv(String) void
    }

    class OrderRepository {
        -ConcurrentHashMap~Integer, Order~ store
        +findByCustomerId(int) List~Order~
        +appendOrderToCsv(Order, String) void
    }

    class Customer {
        -int customerId
        -int userId
        -String name
        -double walletBalance
        -Set~String~ usedCoupons
        +deductWallet(double) boolean
        +addUsedCoupon(String) boolean
        +hasUsedCoupon(String) boolean
    }

    class Order {
        -int orderId
        -int customerId
        -List~OrderItem~ items
        -PaymentMode paymentMode
        -OrderStatus status
        -double total
    }

    class OrderItem {
        -int productId
        -String productName
        -int quantity
        -double unitPrice
        +getLineTotal() double
    }

    class InvalidCouponException {
        <<exception>>
    }

    CustomerMenu --> CartService
    CustomerMenu --> OrderService
    CustomerMenu --> PricingService
    CustomerMenu --> Customer
    OrderService --> OrderRepository
    OrderService --> CustomerRepository
    OrderService --> PricingService
    PricingService ..> InvalidCouponException : throws
    CustomerRepository ..|> BaseRepository
    OrderRepository ..|> BaseRepository
    CustomerRepository o-- Customer
    OrderRepository o-- Order
    Order *-- OrderItem
```
