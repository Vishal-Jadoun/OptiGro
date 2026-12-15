package com.optigro;

import com.optigro.config.DataInitializer;
import com.optigro.constants.PaymentMode;
import com.optigro.controller.CustomerMenu;
import com.optigro.controller.InventoryMenu;
import com.optigro.controller.MainMenuController;
import com.optigro.controller.PickingMenu;
import com.optigro.models.Customer;
import com.optigro.models.Picker;
import com.optigro.repository.*;
import com.optigro.service.*;

import java.util.HashMap;
import java.util.Map;


public class App {

    public static void main(String[] args) {
        System.out.println("Initializing OptiGro 10-Minute Grocery Logistics Engine...");

        // ==========================================
        // 1. REPOSITORIES  (Data Access Layer)
        // ==========================================
        UserRepository userRepo                = new UserRepository();
        DeliveryPartnerRepository partnerRepo  = new DeliveryPartnerRepository();
        ProductRepository productRepo          = new ProductRepository();
        CustomerRepository customerRepo        = new CustomerRepository();
        OrderRepository orderRepo              = new OrderRepository();
        PickerRepository pickerRepo            = new PickerRepository();
        PickTaskRepository taskRepo            = new PickTaskRepository();

        // ==========================================
        // 2. SERVICES  (Constructor Injection)
        // ==========================================
        // Layer 1: Core & Foundation Services
        AuthService auth                       = new AuthService(userRepo);
        DeliveryService delivery               = new DeliveryService(partnerRepo);
        InventoryService inventory             = new InventoryService(productRepo);
        BinLayoutService layout                = new BinLayoutService(inventory);
        ExpiryService expiry                   = new ExpiryService(productRepo);
        PricingService pricing                 = new PricingService();

        // Layer 2: Domain Logic Services
        CartService cart                       = new CartService(inventory);
        SubstitutionService substitutions      = new SubstitutionService(inventory);
        PickRoutePlanner planner               = new PickRoutePlanner(layout);
        OrderService orders                    = new OrderService(orderRepo, customerRepo, inventory, pricing);

        // Layer 3: Fulfillment Engine
        PickTaskService picking                = new PickTaskService(
                taskRepo, pickerRepo, orders, inventory, planner, substitutions);

        // ==========================================
        // 3. LOAD SEED DATA FROM CSV  (File I/O)
        // ==========================================
        DataInitializer.initialize(
                userRepo, productRepo, layout, customerRepo, pickerRepo, partnerRepo, orders);
        delivery.syncCounterFromStorage("data/deliveries.csv");

        // Register seeded ONLINE delivery partners into the FIFO dispatch queue
        partnerRepo.findAll().stream()
                .filter(p -> p.getStatus() == com.optigro.constants.PartnerStatus.ONLINE)
                .sorted(java.util.Comparator.comparingInt(com.optigro.models.DeliveryPartner::getPartnerId))
                .forEach(p -> delivery.registerPartnerOnline(p.getPartnerId()));

        // ==========================================
        // 4. DECOUPLED CALLBACK WIRING
        // ==========================================
        delivery.setOrderLookup(orders::getOrder);
        delivery.setOrderStatusUpdater(orders::updateStatus);
        orders.setOnOrderPlaced(picking::createTask);
        picking.setOnOrderPacked(delivery::dispatch);

        // ==========================================
        // 5. CONTROLLERS & MENU HANDLERS
        // ==========================================
        MainMenuController mainMenu = new MainMenuController(auth, delivery, partnerRepo);
        InventoryMenu inventoryMenu = new InventoryMenu(inventory, layout, expiry, productRepo);

        mainMenu.setCustomerMenuHandler(user -> {
            Customer customer = customerRepo.findByUserId(user.getUserId())
                    .orElseThrow(() -> new IllegalStateException("Customer profile missing for: " + user.getUsername()));
            new CustomerMenu(customer, cart, orders, inventory, pricing).show();
        });

        mainMenu.setPickerMenuHandler(user -> {
            Picker picker = pickerRepo.findByUserId(user.getUserId())
                    .orElseThrow(() -> new IllegalStateException("Picker profile missing for: " + user.getUsername()));
            new PickingMenu(picker, picking, layout, taskRepo).show();
        });

        mainMenu.setInventoryMenuHandler(inventoryMenu::show);
        mainMenu.setGridLayoutHandler(layout::printGrid);

        mainMenu.setSimulationHandler(() -> {
            System.out.println("\n========================================================");
            System.out.println("      LAUNCHING LIVE MULTI-THREADED DEMO SIMULATION     ");
            System.out.println("========================================================");

            delivery.registerPartnerOnline(6001);
            delivery.registerPartnerOnline(6002);
            picking.startPickers(3);

            System.out.println("\n[Simulation] Auto-placing 2 customer orders...");
            try {
                Map<Integer, Integer> cart1 = new HashMap<>();
                cart1.put(1001, 2); // Amul Taaza Milk (Rs.55 x 2 = Rs.110)
                cart1.put(1016, 1); // Tata Tea Gold 500g (Rs.280) -> Subtotal Rs.390 >= 300 for WELCOME50
                orders.placeOrder(2001, cart1, PaymentMode.WALLET, "WELCOME50");

                Map<Integer, Integer> cart2 = new HashMap<>();
                cart2.put(1005, 1); // Shimla Apples
                cart2.put(1018, 1); // Basmati Rice
                orders.placeOrder(2002, cart2, PaymentMode.UPI, null);

                System.out.println("\n[Simulation] Pickers are actively processing queue in background...");
                Thread.sleep(3500);
            } catch (Exception e) {
                System.out.println("[Simulation Error] " + e.getMessage());
            } finally {
                picking.stopPickers();
            }
            System.out.println("\n[Simulation] Live run completed successfully!");
        });

        mainMenu.setReportSuppliers(
                inventory::generateStockReport,
                orders::generateSalesReport,
                picking::generatePickerReport
        );

        // ==========================================
        // 6. LAUNCH
        // ==========================================
        System.out.println("  ✓ All 4 modules (M1, M2, M3, M4) wired and ready!\n");
        mainMenu.start();
    }
}
