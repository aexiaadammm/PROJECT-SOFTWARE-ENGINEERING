package com.fireevac.backend.auth;

import java.io.IOException;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Cine are acces la ce (DEMO — codurile sunt simple, nu conturi reale):
 * <ul>
 * <li>public (și ocupantul, care intră fără cont): clădiri, planuri, rute, starea focului, WebSocket-ul /ws;</li>
 * <li>{@code FIREFIGHTER} și {@code ADMIN}: dispeceratul (/api/dispatch/**) și evenimentele incidentelor;</li>
 * <li>{@code ADMIN}: simularea (pornește / oprește / resetează focul) și importul planurilor.</li>
 * </ul>
 * Autentificarea e cu token în antetul Authorization (fără sesiune și fără cookie-uri, deci fără CSRF).
 * Lipsa tokenului dă 401, un rol fără drept dă 403, ambele ca application/problem+json.
 */
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, TokenService tokens, ObjectMapper json) throws Exception {
		http.csrf(AbstractHttpConfigurer::disable)
			.cors(Customizer.withDefaults())
			.httpBasic(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.addFilterBefore(new TokenAuthFilter(tokens), UsernamePasswordAuthenticationFilter.class)
			.exceptionHandling(e -> e
				.authenticationEntryPoint((req, res, ex) -> problem(json, res, HttpStatus.UNAUTHORIZED,
						"Intră cu un cod de " + requiredRole(req) + " pentru această acțiune."))
				.accessDeniedHandler((req, res, ex) -> problem(json, res, HttpStatus.FORBIDDEN,
						"Rolul " + currentRole() + " nu are acces aici; e nevoie de rolul " + requiredRole(req) + ".")))
			.authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.OPTIONS, "/**")
				.permitAll()
				.requestMatchers("/api/fire/start", "/api/fire/stop", "/api/fire/reset")
				.hasRole(Role.ADMIN.name())
				.requestMatchers(HttpMethod.POST, "/api/buildings/*/floors/import")
				.hasRole(Role.ADMIN.name())
				.requestMatchers("/api/dispatch/**")
				.hasAnyRole(Role.FIREFIGHTER.name(), Role.ADMIN.name())
				.requestMatchers(HttpMethod.GET, "/api/fire/*/events", "/api/fire/incidents")
				.hasAnyRole(Role.FIREFIGHTER.name(), Role.ADMIN.name())
				.anyRequest()
				.permitAll());
		return http.build();
	}

	/** Rolul cerut de URL, pentru mesajul de eroare. */
	static String requiredRole(HttpServletRequest req) {
		String path = req.getRequestURI();
		boolean dispatch = path.startsWith("/api/dispatch") || path.matches("/api/fire/[^/]+/events")
				|| path.equals("/api/fire/incidents");
		return dispatch ? "Pompier sau Administrator" : Role.ADMIN.label();
	}

	private static String currentRole() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null) {
			return "anonim";
		}
		try {
			return Role.valueOf(auth.getName()).label();
		}
		catch (IllegalArgumentException e) {
			return auth.getName();
		}
	}

	private static void problem(ObjectMapper json, HttpServletResponse res, HttpStatus status, String detail)
			throws IOException {
		ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
		res.setStatus(status.value());
		res.setContentType("application/problem+json");
		res.setCharacterEncoding("UTF-8");
		json.writeValue(res.getOutputStream(), p);
	}

}
