package com.orderflow;

import java.security.MessageDigest;
import java.util.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;
import static com.orderflow.OrderData.*;

@Profile("order")
@RestController
class Orders {
	private final OrderStore store;
	private final Services services;
	private final ObjectMapper json;

	Orders(OrderStore store, Services services, ObjectMapper json) {
		this.store = store;
		this.services = services;
		this.json = json;
	}

	@GetMapping("/api/cart")
	Cart cart(@AuthenticationPrincipal Jwt user) {
		var snapshot = store.snapshot(user.getSubject());
		List<CartLine> lines = snapshot.items().stream().map(item -> {
			var product = product(item.productId());
			return new CartLine(product.id(), product.name(), item.qty(), product.price(), product.active());
		}).toList();
		return new Cart(snapshot.revision(), lines, total(lines));
	}

	@PutMapping("/api/cart/items/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void setQuantity(@PathVariable String id, @Valid @RequestBody CartUpdate update,
			@AuthenticationPrincipal Jwt user) {
		if (id.length() > 36)
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found.");
		if (update.qty() > 0 && !product(id).active())
			throw new ResponseStatusException(HttpStatus.CONFLICT, "This product is inactive.");
		store.setQuantity(user.getSubject(), id, update.qty());
	}

	@PostMapping("/api/orders")
	@ResponseStatus(HttpStatus.ACCEPTED)
	OrderView checkout(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Checkout input,
			@AuthenticationPrincipal Jwt user) throws Exception {
		if (!key.matches("[A-Za-z0-9._-]{1,100}"))
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Idempotency-Key.");
		String hash = HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(input)));
		var existing = store.byKey(user.getSubject(), key);
		if (existing.isPresent())
			return view(OrderStore.checkHash(existing.get(), hash));
		Cart cart = cart(user);
		return view(store.create(user.getSubject(), key, hash, json.writeValueAsString(input.address()),
				input.paymentMode(), cart));
	}

	@GetMapping("/api/orders")
	List<OrderView> history(@AuthenticationPrincipal Jwt user) {
		return store.history(user.getSubject()).stream().map(this::view).toList();
	}

	@GetMapping("/api/orders/{id}")
	OrderView order(@PathVariable String id, @AuthenticationPrincipal Jwt user) {
		var order = store.find(id);
		if (!order.userId().equals(user.getSubject()) && !"ADMIN".equals(user.getClaimAsString("role")))
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found.");
		return view(order);
	}

	@GetMapping("/api/admin/orders")
	List<OrderView> admin(@RequestParam(defaultValue = "") String status) {
		return store.adminHistory(status).stream().map(this::view).toList();
	}

	@GetMapping("/api/admin/orders/{id}/payment")
	Payment.Receipt payment(@PathVariable String id) {
		store.find(id);
		try {
			return services.payment.get().uri("/internal/payments/{id}", id).retrieve().body(Payment.Receipt.class);
		} catch (HttpClientErrorException.NotFound error) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No payment attempt has been recorded.");
		}
	}

	private Catalog.Product product(String id) {
		try {
			return services.catalog.get().uri("/internal/products/{id}", id).retrieve().body(Catalog.Product.class);
		} catch (HttpClientErrorException.NotFound error) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found.");
		}
	}

	private OrderView view(Order order) {
		try {
			return new OrderView(order.id(), order.status(), order.total(),
					json.readValue(order.address(), Address.class), order.createdAt(), order.failureReason(),
					store.items(order.id()));
		} catch (JsonProcessingException error) {
			throw new IllegalStateException("Invalid persisted delivery address", error);
		}
	}
}
