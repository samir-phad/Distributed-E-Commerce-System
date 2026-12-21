package com.orderflow;

import java.math.BigDecimal;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Profile("payment")
@RestController
@RequestMapping("/internal/payments")
class Payment {
	record Charge(@NotBlank @Size(max = 36) String orderId,
			@NotNull @DecimalMin("0.01") @Digits(integer = 14, fraction = 2) BigDecimal amount,
			@NotNull OrderData.Mode mode) {
	}

	record Receipt(String orderId, BigDecimal amount, String status, String providerRef) {
	}

	private final JdbcTemplate db;

	Payment(JdbcTemplate db) {
		this.db = db;
	}

	@PostMapping
	@Transactional
	Receipt charge(@Valid @RequestBody Charge request) {
		String status = request.mode() == OrderData.Mode.DECLINE ? "DECLINED" : "PAID";
		db.update("""
				INSERT INTO payments(order_id,amount,status,provider_ref) VALUES(?,?,?,?)
				ON DUPLICATE KEY UPDATE order_id=order_id
				""", request.orderId(), request.amount(), status, UUID.randomUUID().toString());
		Receipt stored = receipt(request.orderId());
		if (stored.amount().compareTo(request.amount()) != 0)
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment amount differs from the original.");
		return stored;
	}

	@GetMapping("/{id}")
	Receipt receipt(@PathVariable String id) {
		return db
				.query("SELECT * FROM payments WHERE order_id=?",
						(rs, row) -> new Receipt(id, rs.getBigDecimal("amount"), rs.getString("status"),
								rs.getString("provider_ref")),
						id)
				.stream().findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found."));
	}

	@PostMapping("/{id}/refund")
	@Transactional
	Receipt refund(@PathVariable String id) {
		db.update("UPDATE payments SET status='REFUNDED' WHERE order_id=? AND status='PAID'", id);
		Receipt stored = receipt(id);
		if (!"REFUNDED".equals(stored.status()))
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a paid order can be refunded.");
		return stored;
	}
}
