package com.fireevac.backend.auth;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Citește {@code Authorization: Bearer <token>} și, dacă tokenul e valid, autentifică cererea cu rolul din el.
 * Fără token (sau cu unul invalid/expirat) cererea rămâne anonimă: merge pe endpoint-urile publice, iar pe cele
 * protejate primește 401.
 */
class TokenAuthFilter extends OncePerRequestFilter {

	private static final String PREFIX = "Bearer ";

	private final TokenService tokens;

	TokenAuthFilter(TokenService tokens) {
		this.tokens = tokens;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header != null && header.startsWith(PREFIX)) {
			tokens.verify(header.substring(PREFIX.length()).trim()).ifPresent(role -> {
				var auth = new UsernamePasswordAuthenticationToken(role.name(), null,
						List.of(new SimpleGrantedAuthority(role.authority())));
				SecurityContextHolder.getContext().setAuthentication(auth);
			});
		}
		chain.doFilter(request, response);
	}

}
