package com.fireevac.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import com.fireevac.backend.auth.StompAuthInterceptor;
import com.fireevac.backend.auth.TokenService;

/**
 * WebSocket cu STOMP: clientul se conectează la ws://localhost:8080/ws și se abonează la /topic/floor/{floorId}
 * (starea focului simulat pe etaj, la fiecare pas) și /topic/floor/{floorId}/reports (holuri raportate ca blocate).
 * Dispeceratul (/topic/building/{id}/occupants) cere un token de pompier sau admin în cadrul CONNECT
 * ({@link StompAuthInterceptor}). Originile permise sunt aceleași ca la CORS.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

	private final String[] allowedOrigins;
	private final TokenService tokens;

	public WebSocketConfig(@Value("${fireevac.cors.allowed-origins:http://localhost:5173}") String[] allowedOrigins,
			TokenService tokens) {
		this.allowedOrigins = allowedOrigins;
		this.tokens = tokens;
	}

	@Override
	public void configureClientInboundChannel(ChannelRegistration registration) {
		registration.interceptors(new StompAuthInterceptor(tokens));
	}

	@Override
	public void registerStompEndpoints(StompEndpointRegistry registry) {
		registry.addEndpoint("/ws").setAllowedOrigins(allowedOrigins);
	}

	@Override
	public void configureMessageBroker(MessageBrokerRegistry registry) {
		registry.enableSimpleBroker("/topic");
		registry.setApplicationDestinationPrefixes("/app");
	}

}
