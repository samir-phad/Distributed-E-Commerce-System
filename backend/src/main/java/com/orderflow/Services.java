package com.orderflow;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class Services {
	final RestClient catalog;
	final RestClient inventory;
	final RestClient payment;

	Services(@Value("${CATALOG_URL:http://localhost:8082}") String catalogUrl,
			@Value("${INVENTORY_URL:http://localhost:8084}") String inventoryUrl,
			@Value("${PAYMENT_URL:http://localhost:8085}") String paymentUrl,
			@Value("${INTERNAL_TOKEN}") String token) {
		var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
		var factory = new JdkClientHttpRequestFactory(client);
		factory.setReadTimeout(Duration.ofSeconds(5));
		var builder = RestClient.builder().requestFactory(factory).defaultHeader("X-OrderFlow-Service", token);
		catalog = builder.clone().baseUrl(catalogUrl).build();
		inventory = builder.clone().baseUrl(inventoryUrl).build();
		payment = builder.clone().baseUrl(paymentUrl).build();
	}
}
