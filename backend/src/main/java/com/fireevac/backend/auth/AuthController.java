package com.fireevac.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Roluri", description = "DEMO: ocupantul intră fără cont; pompierul și adminul cu un cod simplu")
public class AuthController {

	public record LoginRequest(@NotNull @Schema(example = "ADMIN") Role role,
			@Schema(description = "Codul rolului; nu e necesar pentru OCCUPANT") String code) {
	}

	@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
	public record Session(Role role, String label, String token, Instant expiresAt) {
	}

	private static final Logger log = LoggerFactory.getLogger(AuthController.class);

	private final AuthProperties props;
	private final TokenService tokens;

	public AuthController(AuthProperties props, TokenService tokens) {
		this.props = props;
		this.tokens = tokens;
	}

	@PostMapping("/login")
	@Operation(summary = "Intră cu un rol; întoarce tokenul pentru antetul Authorization: Bearer",
			description = "401 dacă codul e greșit.")
	public Session login(@Valid @RequestBody LoginRequest req) {
		if (req.role().needsCode() && !matches(req.code(), props.codeFor(req.role()))) {
			log.warn("Cod greșit pentru rolul {}", req.role());
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Cod greșit pentru " + req.role().label() + ".");
		}
		TokenService.Issued t = tokens.issue(req.role());
		return new Session(t.role(), t.role().label(), t.token(), t.expiresAt());
	}

	@GetMapping("/me")
	@Operation(summary = "Rolul din tokenul trimis", description = "401 dacă lipsește tokenul sau a expirat.")
	public Session me(Authentication auth) {
		if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName())) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Nu ești autentificat sau tokenul a expirat.");
		}
		try {
			Role role = Role.valueOf(auth.getName());
			return new Session(role, role.label(), null, null);
		}
		catch (IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Rol necunoscut.");
		}
	}

	/** Comparație în timp constant (nu dezvăluie prin timp câte caractere se potrivesc). */
	private static boolean matches(String given, String expected) {
		if (given == null || expected == null) {
			return false;
		}
		return MessageDigest.isEqual(given.trim().getBytes(StandardCharsets.UTF_8),
				expected.getBytes(StandardCharsets.UTF_8));
	}

}
