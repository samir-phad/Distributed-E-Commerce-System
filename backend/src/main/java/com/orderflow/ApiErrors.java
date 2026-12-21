package com.orderflow;

import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class ApiErrors {
	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<?> status(ResponseStatusException error) {
		return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
	}

	@ExceptionHandler(DuplicateKeyException.class)
	ResponseEntity<?> duplicate() {
		return ResponseEntity.status(409).body(Map.of("message", "This record already exists."));
	}

	@ExceptionHandler(RestClientException.class)
	ResponseEntity<?> upstream() {
		return ResponseEntity.status(503)
				.body(Map.of("message", "A service is temporarily unavailable. Please retry."));
	}
}
