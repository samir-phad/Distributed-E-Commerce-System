package com.orderflow;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

class OrderData {
	enum Mode {
		DEMO, DECLINE
	}

	enum Status {
		PENDING, RESERVED, PAYMENT_PENDING, CANCEL_PENDING, CONFIRMED, CANCELLED
	}

	record Address(@NotBlank @Size(max = 100) String name, @NotBlank @Size(max = 180) String street,
			@NotBlank @Size(max = 80) String city, @Pattern(regexp = "[1-9][0-9]{5}") @NotNull String pin) {
	}

	record Checkout(@Valid @NotNull Address address, @NotNull Mode paymentMode) {
	}

	record CartUpdate(@NotNull @Min(0) @Max(99) Integer qty) {
	}

	record CartSnapshot(long revision, List<Inventory.Quantity> items) {
	}

	record CartLine(String productId, String name, int qty, BigDecimal unitPrice, boolean active) {
	}

	record Cart(long revision, List<CartLine> items, BigDecimal total) {
	}

	record Order(String id, String userId, Status status, BigDecimal total, long revision, String address, Mode mode,
			String failureReason, Instant createdAt, String requestHash) {
	}

	record OrderView(String orderId, Status status, BigDecimal total, Address address, Instant createdAt,
			String failureReason, List<CartLine> items) {
	}

	record Job(String id, int attempts, String token) {
	}

	static BigDecimal total(List<CartLine> items) {
		return items.stream().map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.qty())))
				.reduce(BigDecimal.ZERO, BigDecimal::add);
	}
}
