package com.fireevac.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class TokenServiceTest {

	static final AuthProperties PROPS = new AuthProperties("p-1", "a-1", null, 12);
	static final Instant T0 = Instant.parse("2026-11-08T10:00:00Z");

	@Test
	void tokenCarriesTheRoleUntilItExpires() {
		TokenService issuer = new TokenService(PROPS, Clock.fixed(T0, ZoneOffset.UTC));
		String token = issuer.issue(Role.FIREFIGHTER).token();

		assertThat(issuer.verify(token)).contains(Role.FIREFIGHTER);
		assertThat(new TokenService(PROPS, Clock.fixed(T0.plus(Duration.ofHours(11)), ZoneOffset.UTC)).verify(token))
			.contains(Role.FIREFIGHTER);
		assertThat(new TokenService(PROPS, Clock.fixed(T0.plus(Duration.ofHours(12)), ZoneOffset.UTC)).verify(token))
			.isEmpty();
	}

	@Test
	void changingTheCodesInvalidatesOldTokens() {
		String token = new TokenService(PROPS, Clock.fixed(T0, ZoneOffset.UTC)).issue(Role.ADMIN).token();
		AuthProperties other = new AuthProperties("p-1", "a-2", null, 12);

		assertThat(new TokenService(other, Clock.fixed(T0, ZoneOffset.UTC)).verify(token)).isEmpty();
	}

	@Test
	void malformedTokensAreRejected() {
		TokenService s = new TokenService(PROPS, Clock.fixed(T0, ZoneOffset.UTC));
		String token = s.issue(Role.OCCUPANT).token();

		assertThat(s.verify(null)).isEmpty();
		assertThat(s.verify("")).isEmpty();
		assertThat(s.verify(token + "x")).isEmpty();
		assertThat(s.verify(token.replace("OCCUPANT", "ADMIN"))).isEmpty();
	}

	@Test
	void codesAreRequired() {
		assertThatThrownBy(() -> new AuthProperties("", "a", null, null)).isInstanceOf(IllegalStateException.class);
		assertThat(new AuthProperties("p", "a", null, null).tokenHours()).isEqualTo(12);
	}

}
