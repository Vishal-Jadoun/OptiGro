-- OptiGro 10-Minute Dark Store Logistics Engine — MySQL 8.0 Schema & Seed Data
CREATE DATABASE IF NOT EXISTS optigro;
USE optigro;

CREATE TABLE IF NOT EXISTS users (
    user_id INT PRIMARY KEY,
    username VARCHAR(50) UNIQUE NOT NULL,
    password VARCHAR(100) NOT NULL,
    role VARCHAR(30) NOT NULL
);

CREATE TABLE IF NOT EXISTS products (
    id INT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    category VARCHAR(30) NOT NULL,
    price DOUBLE NOT NULL,
    stock INT NOT NULL,
    reorder_level INT NOT NULL,
    type VARCHAR(20) NOT NULL,
    extra VARCHAR(30) NOT NULL
);

CREATE TABLE IF NOT EXISTS customers (
    customer_id INT PRIMARY KEY,
    user_id INT NOT NULL,
    name VARCHAR(100) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    address VARCHAR(200) NOT NULL,
    wallet_balance DOUBLE NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);

CREATE TABLE IF NOT EXISTS pickers (
    picker_id INT PRIMARY KEY,
    user_id INT NOT NULL,
    name VARCHAR(100) NOT NULL,
    available BOOLEAN NOT NULL DEFAULT TRUE,
    tasks_completed INT NOT NULL DEFAULT 0,
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);

CREATE TABLE IF NOT EXISTS partners (
    partner_id INT PRIMARY KEY,
    user_id INT NOT NULL,
    name VARCHAR(100) NOT NULL,
    status VARCHAR(30) NOT NULL,
    total_rating DOUBLE NOT NULL DEFAULT 0,
    deliveries_done INT NOT NULL DEFAULT 0,
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);

CREATE TABLE IF NOT EXISTS orders (
    order_id INT PRIMARY KEY,
    customer_id INT NOT NULL,
    total DOUBLE NOT NULL,
    payment_mode VARCHAR(20) NOT NULL,
    status VARCHAR(30) NOT NULL,
    placed_at DATETIME NOT NULL,
    FOREIGN KEY (customer_id) REFERENCES customers(customer_id)
);

CREATE TABLE IF NOT EXISTS pick_tasks (
    task_id INT PRIMARY KEY,
    order_id INT NOT NULL,
    picker_id INT,
    priority INT NOT NULL,
    status VARCHAR(30) NOT NULL,
    picked_count INT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS deliveries (
    delivery_id INT PRIMARY KEY,
    order_id INT NOT NULL,
    partner_id INT NOT NULL,
    dispatched_at DATETIME NOT NULL,
    delivered_at DATETIME,
    met_sla BOOLEAN DEFAULT FALSE,
    rating INT DEFAULT 0
);

-- Seed Users
INSERT IGNORE INTO users VALUES
(100,'admin','admin123','ADMIN'),
(101,'cust1','pass1','CUSTOMER'),(102,'cust2','pass2','CUSTOMER'),(103,'cust3','pass3','CUSTOMER'),
(104,'cust4','pass4','CUSTOMER'),(105,'cust5','pass5','CUSTOMER'),(106,'cust6','pass6','CUSTOMER'),
(107,'picker1','pass1','PICKER'),(108,'picker2','pass2','PICKER'),
(109,'picker3','pass3','PICKER'),(110,'picker4','pass4','PICKER'),
(111,'partner1','pass1','DELIVERY_PARTNER'),(112,'partner2','pass2','DELIVERY_PARTNER'),
(113,'partner3','pass3','DELIVERY_PARTNER'),(114,'partner4','pass4','DELIVERY_PARTNER');

-- Seed Customers
INSERT IGNORE INTO customers VALUES
(2001,101,'Rahul Sharma','9876543210','Flat 402 Galaxy Heights Sector 62',650.0),
(2002,102,'Priya Patel','9876543211','House 12 Sunrise Enclave Green Park',1200.0),
(2003,103,'Amit Verma','9876543212','Villa 8 Palm Meadows Indirapuram',450.0),
(2004,104,'Sneha Kulkarni','9876543213','Tower B Apt 901 Blue Ridge',800.0),
(2005,105,'Vikram Singh','9876543214','C-45 South City 1 Gurgaon',300.0),
(2006,106,'Ananya Roy','9876543215','Plot 77 Salt Lake Sector 3',950.0);

-- Seed Pickers & Delivery Partners
INSERT IGNORE INTO pickers VALUES
(3001,107,'Amit Kumar',TRUE,0),(3002,108,'Suresh Raina',TRUE,0),
(3003,109,'Neha Sharma',TRUE,0),(3004,110,'Ravi Kishan',TRUE,0);

INSERT IGNORE INTO partners VALUES
(6001,111,'Raju Rastogi','ONLINE',24.0,5),(6002,112,'Farhan Qureshi','ONLINE',19.0,4),
(6003,113,'Manish Rawat','ONLINE',14.5,3),(6004,114,'Deepak Joshi','ONLINE',9.0,2);

-- Seed Products (keep 1003/1004 expired for demo alerts; refresh active items to Dec 2026 / Jan 2027)
INSERT IGNORE INTO products VALUES
(1001,'Amul Taaza Milk','DAIRY',55.0,25,5,'PERISHABLE','2026-12-28'),
(1002,'Mother Dairy Curd','DAIRY',40.0,4,5,'PERISHABLE','2026-12-19'),
(1003,'Fresh Paneer','DAIRY',90.0,15,3,'PERISHABLE','2026-11-20'),
(1004,'Greek Yogurt','DAIRY',35.0,2,5,'PERISHABLE','2026-11-15'),
(1005,'Shimla Apples','FRUITS',160.0,30,8,'PERISHABLE','2027-01-05'),
(1006,'Robusta Banana','FRUITS',60.0,40,10,'PERISHABLE','2026-12-20'),
(1007,'Hybrid Tomato','VEGETABLES',30.0,50,15,'PERISHABLE','2026-12-18'),
(1008,'Nashik Red Onion','VEGETABLES',45.0,60,15,'PERISHABLE','2027-01-10'),
(1009,'Jyoti Potato','VEGETABLES',35.0,80,20,'PERISHABLE','2027-01-15'),
(1010,'Lays Classic Salted','SNACKS',20.0,45,10,'NON_PERISHABLE','6'),
(1011,'Kurkure Masala Munch','SNACKS',20.0,50,10,'NON_PERISHABLE','6'),
(1012,'Parle-G Gold','SNACKS',30.0,60,15,'NON_PERISHABLE','9'),
(1013,'Oreo Vanilla','SNACKS',40.0,35,10,'NON_PERISHABLE','9'),
(1014,'Coca Cola 750ml','BEVERAGES',45.0,30,8,'NON_PERISHABLE','6'),
(1015,'Thums Up 750ml','BEVERAGES',45.0,30,8,'NON_PERISHABLE','6'),
(1016,'Tata Tea Gold 500g','BEVERAGES',280.0,25,5,'NON_PERISHABLE','12'),
(1017,'Nescafe Classic 50g','BEVERAGES',185.0,20,5,'NON_PERISHABLE','18'),
(1018,'India Gate Basmati Rice','STAPLES',140.0,35,10,'NON_PERISHABLE','12'),
(1019,'Tata Sampann Toor Dal','STAPLES',165.0,30,8,'NON_PERISHABLE','12'),
(1020,'Fortune Sunlite Oil 1L','STAPLES',150.0,25,5,'NON_PERISHABLE','12');
