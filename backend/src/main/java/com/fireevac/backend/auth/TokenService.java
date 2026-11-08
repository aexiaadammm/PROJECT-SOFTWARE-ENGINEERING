package com.fireevac.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Tokenuri semnate, fără stare pe server: {@code ROL.expirare.semnătură}, semnătura fiind HMAC-SHA256 peste
 * „ROL.expirare”. Frontend-ul le trimite în antetul {@code Authorization: Bearer ...}.
 */
@Service
public class TokenService {

	/** Un token emis. */
	public record Issued(String token, Role role, Instant expiresAt) {
	}

	private static final String HMAC = "HmacSHA256";
	private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

	private final byte[] key;
	private final long ttlHours;
	private final Clock clock;

	@Autowired
	public TokenService(AuthProperties props) {
		this(props, Clock.systemUTC());
	}

	TokenService(AuthProperties props, Clock clock) {
		String secret = props.tokenSecret();
		if (secret == null || secret.isBlank()) {
			secret = "fireevac-demo|" + props.firefighterCode() + "|" + props.adminCode();
		}
		this.key = sha256(secret.getBytes(StandardCharsets.UTF_8));
		this.ttlHours = props.tokenHours();
		this.clock = clock;
	}

	public Issued issue(Role role) {
		Instant exp = clock.instant().plus(ttlHours, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
		String payload = role.name() + "." + exp.getEpochSecond();
		return new Issued(payload + "." + sign(payload), role, exp);
	}

	/** Rolul din token, dacă semnătura e bună și tokenul nu a expirat. */
	public Optional<Role> verify(String token) {
		if (token == null) {
			return Optional.empty();
		}
		String[] parts = token.split("\\.");
		if (parts.length != 3) {
			return Optional.empty();
		}
		String payload = parts[0] + "." + parts[1];
		byte[] expected = sign(payload).getBytes(StandardCharsets.US_ASCII);
		if (!MessageDigest.isEqual(expected, parts[2].getBytes(StandardCharsets.US_ASCII))) {
			return Optional.empty();
		}
		try {
			Role role = Role.valueOf(parts[0]);
			long exp = Long.parseLong(parts[1]);
			return clock.instant().getEpochSecond() < exp ? Optional.of(role) : Optional.empty();
		}
		catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	private String sign(String payload) {
		try {
			Mac mac = Mac.getInstance(HMAC);
			mac.init(new SecretKeySpec(key, HMAC));
			return B64.encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	private static byte[] sha256(byte[] in) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(in);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

}
