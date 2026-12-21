CREATE TABLE stock (
  product_id CHAR(36) PRIMARY KEY,
  available INT NOT NULL CHECK (available >= 0),
  reserved INT NOT NULL CHECK (reserved >= 0)
);
CREATE TABLE reservation_batches (order_id CHAR(36) PRIMARY KEY, state VARCHAR(20) NOT NULL);
CREATE TABLE reservations (
  order_id CHAR(36) NOT NULL, product_id CHAR(36) NOT NULL, qty INT NOT NULL CHECK (qty > 0),
  PRIMARY KEY(order_id, product_id),
  FOREIGN KEY(order_id) REFERENCES reservation_batches(order_id)
);
CREATE TABLE stock_audit (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, product_id CHAR(36) NOT NULL, delta INT NOT NULL,
  reason VARCHAR(255) NOT NULL, actor CHAR(36) NOT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO stock VALUES ('laptop',8,0),('mouse',25,0),('keyboard',12,0),('headphones',16,0),('monitor',3,0),('speaker',9,0);
