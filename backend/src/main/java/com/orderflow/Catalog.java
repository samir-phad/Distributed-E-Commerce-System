package com.orderflow;

import java.math.BigDecimal;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Profile("catalog")
@RestController
class Catalog {
	record Product(String id, String sku, String name, String category, String description, BigDecimal price,
			boolean active) {
	}

	record ProductInput(@NotBlank @Size(max = 40) String sku, @NotBlank @Size(max = 100) String name,
			@NotBlank @Size(max = 60) String category, @NotBlank @Size(max = 500) String description,
			@NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal price, boolean active) {
	}

	record ProductPage(List<Product> items, int page, boolean hasNext) {
	}

	private final JdbcTemplate db;

	Catalog(JdbcTemplate db) {
		this.db = db;
	}

	@GetMapping("/api/products")
	ProductPage products(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String category,
			@RequestParam(defaultValue = "name") String sort, @RequestParam(defaultValue = "0") int page) {
		if (page < 0 || page > 100000 || q.length() > 100 || category.length() > 60)
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid catalog filter.");
		String order = switch (sort) {
		case "price-asc" -> "price ASC";
		case "price-desc" -> "price DESC";
		default -> "name ASC";
		};
		var rows = query(
				"""
						SELECT * FROM products WHERE active = TRUE AND INSTR(LOWER(CONCAT(name,' ',sku,' ', description)),LOWER(?)) > 0
						AND (? = '' OR category = ?) ORDER BY
						"""
						+ order + ", id LIMIT 13 OFFSET ?",
				q, category, category, page * 12);
		return new ProductPage(rows.subList(0, Math.min(12, rows.size())), page, rows.size() > 12);
	}

	@GetMapping("/api/products/categories")
	List<String> categories() {
		return db.queryForList("SELECT DISTINCT category FROM products WHERE active=TRUE ORDER BY category",
				String.class);
	}

	@GetMapping("/api/products/{id}")
	Product detail(@PathVariable String id) {
		Product product = find(id);
		if (!product.active())
			throw missing();
		return product;
	}

	@GetMapping("/internal/products/{id}")
	Product internal(@PathVariable String id) {
		return find(id);
	}

	@GetMapping("/api/admin/products")
	List<Product> adminProducts() {
		return query("SELECT * FROM products ORDER BY name, id");
	}

	@PostMapping("/api/admin/products")
	@ResponseStatus(HttpStatus.CREATED)
	Product create(@Valid @RequestBody ProductInput input) {
		String id = UUID.randomUUID().toString();
		db.update("INSERT INTO products(sku,name,category,description,price,active,id) VALUES(?,?,?,?,?,?,?)",
				input.sku(), input.name(), input.category(), input.description(), input.price(), input.active(), id);
		return find(id);
	}

	@PatchMapping("/api/admin/products/{id}")
	Product update(@PathVariable String id, @Valid @RequestBody ProductInput input) {
		find(id);
		db.update("UPDATE products SET sku=?,name=?,category=?,description=?,price=?,active=? WHERE id=?", input.sku(),
				input.name(), input.category(), input.description(), input.price(), input.active(), id);
		return find(id);
	}

	private Product find(String id) {
		return query("SELECT * FROM products WHERE id=?", id).stream().findFirst().orElseThrow(Catalog::missing);
	}

	private List<Product> query(String sql, Object... arguments) {
		return db.query(sql,
				(rs, row) -> new Product(rs.getString("id"), rs.getString("sku"), rs.getString("name"),
						rs.getString("category"), rs.getString("description"), rs.getBigDecimal("price"),
						rs.getBoolean("active")),
				arguments);
	}

	private static ResponseStatusException missing() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found.");
	}
}
