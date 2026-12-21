package com.orderflow;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.List;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class Security {
	static final String ISSUER = "orderflow-identity";
	static final String AUDIENCE = "orderflow-api";

	@Bean
	JwtDecoder decoder(@Value("${JWT_PUBLIC:/keys/public.der}") String publicKey) throws Exception {
		var key = (RSAPublicKey) KeyFactory.getInstance("RSA")
				.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(Path.of(publicKey))));
		var decoder = NimbusJwtDecoder.withPublicKey(key).build();
		OAuth2TokenValidator<Jwt> audience = jwt -> jwt.getAudience().contains(AUDIENCE)
				? OAuth2TokenValidatorResult.success()
				: OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
		decoder.setJwtValidator(
				new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(ISSUER), audience));
		return decoder;
	}

	@Bean
	SecurityFilterChain api(HttpSecurity http, @Value("${INTERNAL_TOKEN}") String serviceToken) throws Exception {
		return http.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.addFilterBefore(new OncePerRequestFilter() {
					@Override
					protected boolean shouldNotFilter(HttpServletRequest request) {
						return !request.getServletPath().startsWith("/internal/");
					}

					@Override
					protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
							FilterChain chain) throws IOException, ServletException {
						String incoming = request.getHeader("X-OrderFlow-Service");
						if (incoming == null || !MessageDigest.isEqual(incoming.getBytes(StandardCharsets.UTF_8),
								serviceToken.getBytes(StandardCharsets.UTF_8))) {
							response.sendError(401);
							return;
						}
						chain.doFilter(request, response);
					}
				}, BearerTokenAuthenticationFilter.class)
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/api/auth/**", "/actuator/health", "/internal/**", "/error").permitAll()
						.requestMatchers(HttpMethod.GET, "/api/products", "/api/products/**").permitAll()
						.requestMatchers("/api/admin/**").hasRole("ADMIN").anyRequest().hasAnyRole("CUSTOMER", "ADMIN"))
				.oauth2ResourceServer(oauth -> oauth
						.jwt(jwt -> jwt.jwtAuthenticationConverter(token -> new JwtAuthenticationToken(token,
								List.of(new SimpleGrantedAuthority("ROLE_" + token.getClaimAsString("role")))))))
				.build();
	}
}
