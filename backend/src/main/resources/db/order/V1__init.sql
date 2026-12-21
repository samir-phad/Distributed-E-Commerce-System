CREATE TABLE carts (user_id CHAR(36) PRIMARY KEY, revision BIGINT NOT NULL DEFAULT 0);
CREATE TABLE cart_items (
  user_id CHAR(36) NOT NULL, product_id CHAR(36) NOT NULL, qty INT NOT NULL CHECK (qty BETWEEN 1 AND 99),
  PRIMARY KEY(user_id, product_id), FOREIGN KEY(user_id) REFERENCES carts(user_id)
);
CREATE TABLE orders (
  id CHAR(36) PRIMARY KEY, user_id CHAR(36) NOT NULL, request_key VARCHAR(100) NOT NULL,
  request_hash CHAR(64) NOT NULL, cart_revision BIGINT NOT NULL, status VARCHAR(24) NOT NULL,
  total DECIMAL(16,2) NOT NULL, delivery_address JSON NOT NULL, payment_mode VARCHAR(20) NOT NULL,
  failure_reason VARCHAR(255), created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE(user_id, request_key), INDEX order_history(user_id, created_at)
);
CREATE TABLE order_items (
  order_id CHAR(36) NOT NULL, product_id CHAR(36) NOT NULL, name VARCHAR(100) NOT NULL,
  qty INT NOT NULL, unit_price DECIMAL(12,2) NOT NULL,
  PRIMARY KEY(order_id, product_id), FOREIGN KEY(order_id) REFERENCES orders(id)
);
CREATE TABLE saga_steps (
  order_id CHAR(36) PRIMARY KEY, attempts INT NOT NULL DEFAULT 0,
  next_retry_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  lease_token CHAR(36), INDEX saga_due(next_retry_at),
  FOREIGN KEY(order_id) REFERENCES orders(id)
);
