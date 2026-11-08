package com.fireevac.backend.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Codurile de acces pentru demo (fireevac.auth.*). Valorile implicite sunt în application.properties; cele
 * proprii se pun în application-local.properties (în .gitignore). Nu sunt conturi reale.
 *
 * @param firefighterCode codul pentru rolul Pompier
 * @param adminCode codul pentru rolul Administrator
 * @param tokenSecret cheia cu care se semnează tokenurile; dacă lipsește, se derivă din coduri (tokenurile rămân
 * valide după o repornire și se invalidează când se schimbă codurile)
 * @param tokenHours cât e valabil un token
 */
@ConfigurationProperties(prefix = "fireevac.auth")
public record AuthProperties(String firefighterCode, String adminCode, String tokenSecret, Integer tokenHours) {

	public AuthProperties {
		if (firefighterCode == null || firefighterCode.isBlank() || adminCode == null || adminCode.isBlank()) {
			throw new IllegalStateException(
					"Lipsesc codurile de acces: setează fireevac.auth.firefighter-code și fireevac.auth.admin-code");
		}
		if (tokenHours == null || tokenHours < 1) {
			tokenHours = 12;
		}
	}

	String codeFor(Role role) {
		return switch (role) {
			case FIREFIGHTER -> firefighterCode;
			case ADMIN -> adminCode;
			case OCCUPANT -> null;
		};
	}

}
