package com.orderflow;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

@Profile("inventory")
@RestController
class Inventory {
	record Quantity(@NotBlank @Size(max = 36) String productId, @Min(1) @Max(99) int qty) {
	}

	record Reservation(@NotBlank @Size(max = 36) String orderId,
			@NotEmpty @Size(max = 50) List<@NotNull @Valid Quantity> items) {
	}

	record Adjustment(@Min(-100000) @Max(100000) int delta, @NotBlank @Size(max = 255) String reason) {
	}

	record Stock(String productId, int available, int reserved) {
	}

	record Result(String state) {
	}

	private final JdbcTemplate db;
	private final Services services;

	@GetMapping("/api/products/stock")
	List<Stock> stock() {
		return db.query("SELECT * FROM stock ORDER BY product_id",
				(rs, row) -> new Stock(rs.getString("product_id"), rs.getInt("available"), rs.getInt("reserved")));
	}

	@PostMapping("/api/admin/stock/{id}/adjust")
	Stock adjust(@PathVariable String id, @Valid @RequestBody Adjustment input, @AuthenticationPrincipal Jwt actor) {
		if (input.delta() == 0)
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a nonzero adjustment.");
		try {
			services.catalog.get().uri("/internal/products/{id}", id).retrieve().toBodilessEntity();
		} catch (HttpClientErrorException.NotFound error) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found.");
		}
		return operations.adjust(id, input, actor.getSubject());
	}

	private final InventoryOperations operations;

	Inventory(JdbcTemplate db, Services services, InventoryOperations operations) {
		this.db = db;
		this.services = services;
		this.operations = operations;
	}

	@PostMapping("/internal/reservations")
	@Transactional
	Result reserve(@Valid @RequestBody Reservation input) {
		db.update(
				"INSERT INTO reservation_batches(order_id,state) VALUES(?, 'NEW') ON DUPLICATE KEY UPDATE order_id=order_id",
				input.orderId());
		String existing = lock(input.orderId());
		if (!"NEW".equals(existing))
			return new Result(existing);

		var items = input.items().stream().sorted(Comparator.comparing(Quantity::productId)).toList();
		for (var item : items) {
			if (db.update("""
					UPDATE stock SET available=available-?, reserved=reserved+?
					WHERE product_id=? AND available>=?
					""", item.qty(), item.qty(), item.productId(), item.qty()) != 1)
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient stock for one or more items.");
			db.update("INSERT INTO reservations(order_id,product_id,qty) VALUES(?,?,?)", input.orderId(),
					item.productId(), item.qty());
		}
		return state(input.orderId(), "RESERVED");
	}

	@PostMapping("/internal/reservations/{id}/commit")
	@Transactional
	Result commit(@PathVariable String id) {
		return finish(id, "COMMITTED");
	}

	@PostMapping("/internal/reservations/{id}/release")
	@Transactional
	Result release(@PathVariable String id) {
		return finish(id, "RELEASED");
	}

	private Result finish(String id, String target) {
		String existing = lock(id);
		if (target.equals(existing))
			return new Result(target);
		if (!"RESERVED".equals(existing))
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Reservation cannot transition to " + target);
		var items = db.query("SELECT product_id,qty FROM reservations WHERE order_id=? ORDER BY product_id",
				(rs, row) -> new Quantity(rs.getString(1), rs.getInt(2)), id);
		for (var item : items) {
			int restore = "RELEASED".equals(target) ? item.qty() : 0;
			db.update("UPDATE stock SET reserved=reserved-?,available=available+? WHERE product_id=?", item.qty(),
					restore, item.productId());
		}
		return state(id, target);
	}

	private String lock(String id) {
		return db
				.query("SELECT state FROM reservation_batches WHERE order_id=? FOR UPDATE",
						(rs, row) -> rs.getString(1), id)
				.stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reservation not found."));
	}

	private Result state(String id, String state) {
		db.update("UPDATE reservation_batches SET state=? WHERE order_id=?", state, id);
		return new Result(state);
	}
}

@Profile("inventory")
@org.springframework.stereotype.Service
class InventoryOperations {
	private final JdbcTemplate db;

	InventoryOperations(JdbcTemplate db) {
		this.db = db;
	}

	@Transactional
	Inventory.Stock adjust(String id, Inventory.Adjustment input, String actor) {
		db.update(
				"INSERT INTO stock(product_id,available,reserved) VALUES(?,0,0) ON DUPLICATE KEY UPDATE product_id=product_id",
				id);
		if (db.update("""
				UPDATE stock SET available=available+? WHERE product_id=?
				AND CAST(available AS SIGNED)+? BETWEEN 0 AND 1000000000-reserved
				""", input.delta(), id, input.delta()) != 1)
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Adjustment exceeds the available stock or stock limit.");
		db.update("INSERT INTO stock_audit(product_id,delta,reason,actor) VALUES(?,?,?,?)", id, input.delta(),
				input.reason(), actor);
		return db.queryForObject("SELECT * FROM stock WHERE product_id=?",
				(rs, row) -> new Inventory.Stock(id, rs.getInt("available"), rs.getInt("reserved")), id);
	}
}
