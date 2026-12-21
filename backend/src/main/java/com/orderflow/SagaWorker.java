package com.orderflow;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import static com.orderflow.OrderData.*;

@Profile("order")
@Component
class SagaWorker {
	private static final Logger log = LoggerFactory.getLogger(SagaWorker.class);
	private final OrderStore store;
	private final Services services;

	SagaWorker(OrderStore store, Services services) {
		this.store = store;
		this.services = services;
	}

	@Scheduled(fixedDelay = 350)
	void process() {
		store.claim().ifPresent(job -> {
			try {
				advance(job, store.find(job.id()));
			} catch (RuntimeException error) {
				log.warn("Retrying checkout {} after attempt {}", job.id(), job.attempts() + 1, error);
				store.retry(job);
			}
		});
	}

	private void advance(Job job, Order order) {
		switch (order.status()) {
		case PENDING -> reserve(job, order);
		case RESERVED -> store.advance(job, order, Status.PAYMENT_PENDING, null);
		case PAYMENT_PENDING -> charge(job, order);
		case CANCEL_PENDING -> {
			services.inventory.post().uri("/internal/reservations/{id}/release", order.id()).retrieve()
					.toBodilessEntity();
			store.advance(job, order, Status.CANCELLED, order.failureReason());
		}
		case CONFIRMED, CANCELLED -> throw new IllegalStateException("Terminal order has a pending checkout job.");
		}
	}

	private void reserve(Job job, Order order) {
		var items = store.items(order.id()).stream().map(item -> new Inventory.Quantity(item.productId(), item.qty()))
				.toList();
		try {
			var reservation = services.inventory.post().uri("/internal/reservations")
					.body(new Inventory.Reservation(order.id(), items)).retrieve().body(Inventory.Result.class);
			if (reservation == null || !"RESERVED".equals(reservation.state()))
				throw new IllegalStateException("Reservation returned an unexpected state.");
		} catch (HttpClientErrorException.Conflict outOfStock) {
			store.advance(job, order, Status.CANCELLED, "Insufficient stock for one or more products.");
			return;
		}
		store.advance(job, order, Status.RESERVED, null);
	}

	private void charge(Job job, Order order) {
		var payment = services.payment.post().uri("/internal/payments")
				.body(new Payment.Charge(order.id(), order.total(), order.mode())).retrieve()
				.body(Payment.Receipt.class);
		if (payment == null)
			throw new IllegalStateException("Payment response was empty.");
		switch (payment.status()) {
		case "PAID" -> {
			services.inventory.post().uri("/internal/reservations/{id}/commit", order.id()).retrieve()
					.toBodilessEntity();
			store.advance(job, order, Status.CONFIRMED, null);
		}
		case "DECLINED" -> store.advance(job, order, Status.CANCEL_PENDING, "The demo payment was declined.");
		default -> throw new IllegalStateException("Unexpected payment state: " + payment.status());
		}
	}
}
