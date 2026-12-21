package com.orderflow;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Profile("identity")
@RestController
@RequestMapping("/api/auth")
class Identity {
	record Registration(@NotBlank @Size(max = 100) String name, @NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Size(min = 8, max = 72) String password) {
	}

	record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {
	}

	record Session(String token, String name, String email, String role) {
	}

	record User(String id, String name, String email, String passwordHash, String role) {
	}

	private final JdbcTemplate db;
	private final RSASSASigner signer;
	private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
	private final String dummyHash = passwords.encode(UUID.randomUUID().toString());

	Identity(JdbcTemplate db, @Value("${JWT_PRIVATE:/private/private.der}") String keyPath) throws Exception {
		this.db = db;
		var key = (RSAPrivateKey) KeyFactory.getInstance("RSA")
				.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(Path.of(keyPath))));
		signer = new RSASSASigner(key);
	}

	@Bean
	ApplicationRunner seedAdmin(@Value("${DEMO_ADMIN_EMAIL:}") String email,
			@Value("${DEMO_ADMIN_PASSWORD:}") String password) {
		return args -> {
			if (!email.isBlank() && !password.isBlank()) {
				db.update("""
						INSERT INTO users(id,name,email,password_hash,role) VALUES(?,?,?,?, 'ADMIN')
						ON DUPLICATE KEY UPDATE id=id
						""", UUID.randomUUID().toString(), "Store Admin", normalize(email), hash(password));
			}
		};
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	Session register(@Valid @RequestBody Registration request) throws JOSEException {
		var user = new User(UUID.randomUUID().toString(), request.name().strip(), normalize(request.email()),
				hash(request.password()), "CUSTOMER");
		db.update("INSERT INTO users(id,name,email,password_hash,role) VALUES(?,?,?,?,?)", user.id(), user.name(),
				user.email(), user.passwordHash(), user.role());
		return session(user);
	}

	@PostMapping("/login")
	Session login(@Valid @RequestBody Login request) throws JOSEException {
		var user = db
				.query("SELECT * FROM users WHERE email=?",
						(rs, row) -> new User(rs.getString("id"), rs.getString("name"), rs.getString("email"),
								rs.getString("password_hash"), rs.getString("role")),
						normalize(request.email()))
				.stream().findFirst().orElse(null);
		boolean valid = request.password().getBytes(StandardCharsets.UTF_8).length <= 72
				&& passwords.matches(request.password(), user == null ? dummyHash : user.passwordHash());
		if (!valid || user == null)
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password.");
		return session(user);
	}

	private Session session(User user) throws JOSEException {
		var now = Instant.now();
		var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256),
				new JWTClaimsSet.Builder().issuer(Security.ISSUER).audience(Security.AUDIENCE).subject(user.id())
						.claim("role", user.role()).issueTime(Date.from(now))
						.expirationTime(Date.from(now.plusSeconds(1800))).build());
		jwt.sign(signer);
		return new Session(jwt.serialize(), user.name(), user.email(), user.role());
	}

	private String hash(String password) {
		int length = password.getBytes(StandardCharsets.UTF_8).length;
		if (length < 8 || length > 72)
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a password between 8 and 72 UTF-8 bytes.");
		return passwords.encode(password);
	}

	private static String normalize(String email) {
		return email.strip().toLowerCase(Locale.ROOT);
	}
}
