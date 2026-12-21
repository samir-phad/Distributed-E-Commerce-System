package com.orderflow;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.orderflow.OrderData.*;

@Profile("order")
@Repository
class OrderStore {
	private final JdbcTemplate db;

	OrderStore(JdbcTemplate db) {
		this.db = db;
	}

	private static final RowMapper<Order> ORDER_ROW = (rs, row) -> new Order(rs.getString("id"),
			rs.getString("user_id"), Status.valueOf(rs.getString("status")), rs.getBigDecimal("total"),
			rs.getLong("cart_revision"), rs.getString("delivery_address"), Mode.valueOf(rs.getString("payment_mode")),
			rs.getString("failure_reason"), rs.getTimestamp("created_at").toInstant(), rs.getString("request_hash"));

	Order find(String id) {
		return db.query("SELECT * FROM orders WHERE id=?", ORDER_ROW, id).stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found."));
	}

	Optional<Order> byKey(String user, String key) {
		return db.query("SELECT * FROM orders WHERE user_id=? AND request_key=?", ORDER_ROW, user, key).stream()
				.findFirst();
	}

	List<Order> history(String user) {
		return db.query("SELECT * FROM orders WHERE user_id=? ORDER BY created_at DESC,id LIMIT 100", ORDER_ROW, user);
	}

	List<Order> adminHistory(String status) {
		return db.query("SELECT * FROM orders WHERE (?='' OR status=?) ORDER BY created_at DESC,id LIMIT 100",
				ORDER_ROW, status, status);
	}

	List<CartLine> items(String id) {
		return db.query("SELECT * FROM order_items WHERE order_id=? ORDER BY product_id",
				(rs, row) -> new CartLine(rs.getString("product_id"), rs.getString("name"), rs.getInt("qty"),
						rs.getBigDecimal("unit_price"), true),
				id);
	}

	@Transactional
	CartSnapshot snapshot(String user) {
		long revision = lockCart(user);
		return new CartSnapshot(revision,
				db.query("SELECT product_id,qty FROM cart_items WHERE user_id=? ORDER BY product_id",
						(rs, row) -> new Inventory.Quantity(rs.getString(1), rs.getInt(2)), user));
	}

	@Transactional
	void setQuantity(String user, String id, int qty) {
		lockCart(user);
		int current = db.query("SELECT qty FROM cart_items WHERE user_id=? AND product_id=?", (rs, row) -> rs.getInt(1),
				user, id).stream().findFirst().orElse(0);
		if (current == qty)
			return;
		if (qty == 0) {
			db.update("DELETE FROM cart_items WHERE user_id=? AND product_id=?", user, id);
		} else {
			Integer count = db.queryForObject("SELECT COUNT(*) FROM cart_items WHERE user_id=? AND product_id<>?",
					Integer.class, user, id);
			if (count != null && count >= 50)
				throw new ResponseStatusException(HttpStatus.CONFLICT,
						"Cart can contain at most 50 different products.");
			db.update("""
					INSERT INTO cart_items(user_id,product_id,qty) VALUES(?,?,?)
					ON DUPLICATE KEY UPDATE qty=?
					""", user, id, qty, qty);
		}
		db.update("UPDATE carts SET revision=revision+1 WHERE user_id=?", user);
	}

	@Transactional
	Order create(String user, String key, String hash, String address, Mode mode, Cart cart) {
		long revision = lockCart(user);
		var original = byKey(user, key);
		if (original.isPresent())
			return checkHash(original.get(), hash);
		if (revision != cart.revision())
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Cart changed. Review it and try checkout again.");
		if (cart.items().isEmpty())
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your cart is empty.");
		if (cart.items().stream().anyMatch(line -> !line.active()))
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Remove inactive products before checkout.");
		Integer active = db.queryForObject("""
				SELECT COUNT(*) FROM orders WHERE user_id=? AND cart_revision=? AND status<>'CANCELLED'
				""", Integer.class, user, revision);
		if (active != null && active > 0)
			throw new ResponseStatusException(HttpStatus.CONFLICT, "This cart already has an order. Check My orders.");
		String id = UUID.randomUUID().toString();
		db.update(
				"""
						INSERT INTO orders(id,user_id,request_key,request_hash,cart_revision,status,total,delivery_address,payment_mode)
						VALUES(?,?,?,?,?,'PENDING',?,?,?)
						""",
				id, user, key, hash, revision, cart.total(), address, mode.name());
		for (var line : cart.items()) {
			db.update("INSERT INTO order_items(order_id,product_id,name,qty,unit_price) VALUES(?,?,?,?,?)", id,
					line.productId(), line.name(), line.qty(), line.unitPrice());
		}
		db.update("INSERT INTO saga_steps(order_id) VALUES(?)", id);
		return find(id);
	}

	static Order checkHash(Order order, String hash) {
		if (!order.requestHash().equals(hash))
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"This checkout key was used with different details.");
		return order;
	}

	@Transactional
	Optional<Job> claim() {
		var jobs = db.query("""
				SELECT order_id,attempts FROM saga_steps WHERE next_retry_at<=CURRENT_TIMESTAMP(6)
				ORDER BY next_retry_at LIMIT 1 FOR UPDATE SKIP LOCKED
				""", (rs, row) -> new Job(rs.getString(1), rs.getInt(2), UUID.randomUUID().toString()));
		for (var job : jobs) {
			db.update("""
					UPDATE saga_steps SET lease_token=?,next_retry_at=TIMESTAMPADD(SECOND,30,CURRENT_TIMESTAMP(6))
					WHERE order_id=?
					""", job.token(), job.id());
		}
		return jobs.stream().findFirst();
	}

	@Transactional
	void advance(Job job, Order order, Status status, String failure) {
		if (!ownsLease(job))
			return;
		db.update("UPDATE orders SET status=?,failure_reason=? WHERE id=?", status.name(), failure, order.id());
		if (status == Status.CONFIRMED || status == Status.CANCELLED) {
			db.update("DELETE FROM saga_steps WHERE order_id=?", job.id());
			if (status == Status.CONFIRMED && lockCart(order.userId()) == order.revision()) {
				db.update("DELETE FROM cart_items WHERE user_id=?", order.userId());
				db.update("UPDATE carts SET revision=revision+1 WHERE user_id=?", order.userId());
			}
		} else {
			db.update(
					"UPDATE saga_steps SET attempts=0,lease_token=NULL,next_retry_at=CURRENT_TIMESTAMP(6) WHERE order_id=?",
					job.id());
		}
	}

	void retry(Job job) {
		int delay = Math.min(60, 1 << Math.min(job.attempts(), 6));
		db.update("""
				UPDATE saga_steps SET attempts=attempts+1,lease_token=NULL,
				next_retry_at=TIMESTAMPADD(SECOND,?,CURRENT_TIMESTAMP(6)) WHERE order_id=? AND lease_token=?
				""", delay, job.id(), job.token());
	}

	private boolean ownsLease(Job job) {
		return db.query("SELECT lease_token FROM saga_steps WHERE order_id=? FOR UPDATE", (rs, row) -> rs.getString(1),
				job.id()).stream().anyMatch(job.token()::equals);
	}

	private long lockCart(String user) {
		db.update("INSERT INTO carts(user_id) VALUES(?) ON DUPLICATE KEY UPDATE user_id=user_id", user);
		return db.queryForObject("SELECT revision FROM carts WHERE user_id=? FOR UPDATE", Long.class, user);
	}
}
