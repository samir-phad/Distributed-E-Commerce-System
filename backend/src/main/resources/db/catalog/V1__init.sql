CREATE TABLE products (
  id CHAR(36) PRIMARY KEY, sku VARCHAR(40) NOT NULL UNIQUE, name VARCHAR(100) NOT NULL,
  category VARCHAR(60) NOT NULL, description VARCHAR(500) NOT NULL,
  price DECIMAL(12,2) NOT NULL CHECK (price > 0), active BOOLEAN NOT NULL,
  INDEX product_catalog (category, active)
);
INSERT INTO products VALUES
('laptop','OF-LT01','Studio Laptop','Computers','A 15-inch laptop for work, study and everyday projects.',59999,TRUE),
('mouse','OF-MS01','Wireless Mouse','Accessories','A compact wireless mouse with adjustable sensitivity.',799,TRUE),
('keyboard','OF-KB01','Mechanical Keyboard','Accessories','A tactile keyboard with a compact layout.',1999,TRUE),
('headphones','OF-HP01','Wireless Headphones','Audio','Over-ear headphones with cushioned ear cups.',2499,TRUE),
('monitor','OF-MN01','27-inch Display','Computers','A 27-inch display for a comfortable desktop setup.',14999,TRUE),
('speaker','OF-SP01','Portable Speaker','Audio','A compact Bluetooth speaker for your desk or bag.',3299,TRUE);
