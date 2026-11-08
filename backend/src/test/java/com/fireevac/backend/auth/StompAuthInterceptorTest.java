package com.fireevac.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.Principal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class StompAuthInterceptorTest {

	final TokenService tokens = new TokenService(new AuthProperties("p", "a", null, 12));
	final StompAuthInterceptor interceptor = new StompAuthInterceptor(tokens);

	@Test
	void connectWithATokenSetsTheRole() {
		StompHeaderAccessor connect = StompHeaderAccessor.create(StompCommand.CONNECT);
		connect.addNativeHeader("Authorization", "Bearer " + tokens.issue(Role.FIREFIGHTER).token());
		connect.setLeaveMutable(true);
		Message<?> msg = MessageBuilder.createMessage(new byte[0], connect.getMessageHeaders());

		interceptor.preSend(msg, null);

		assertThat(connect.getUser()).isNotNull();
		assertThat(connect.getUser().getName()).isEqualTo("FIREFIGHTER");
	}

	@Test
	void dispatchTopicNeedsFirefighterOrAdmin() {
		String topic = "/topic/building/1/occupants";

		assertThatThrownBy(() -> interceptor.preSend(subscribe(topic, null), null)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> interceptor.preSend(subscribe(topic, as(Role.OCCUPANT)), null))
			.isInstanceOf(AccessDeniedException.class);
		assertThatCode(() -> interceptor.preSend(subscribe(topic, as(Role.FIREFIGHTER)), null)).doesNotThrowAnyException();
		assertThatCode(() -> interceptor.preSend(subscribe(topic, as(Role.ADMIN)), null)).doesNotThrowAnyException();
	}

	@Test
	void occupantTopicsArePublic() {
		assertThatCode(() -> interceptor.preSend(subscribe("/topic/floor/1", null), null)).doesNotThrowAnyException();
		assertThatCode(() -> interceptor.preSend(subscribe("/topic/floor/1/reports", null), null))
			.doesNotThrowAnyException();
	}

	@Test
	void clientsCannotPublish() {
		StompHeaderAccessor send = StompHeaderAccessor.create(StompCommand.SEND);
		send.setDestination("/topic/floor/1");
		Message<?> msg = MessageBuilder.createMessage("{\"status\":\"RUNNING\"}".getBytes(), send.getMessageHeaders());

		assertThatThrownBy(() -> interceptor.preSend(msg, null)).isInstanceOf(AccessDeniedException.class);
	}

	private static Message<?> subscribe(String destination, Principal user) {
		StompHeaderAccessor sub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
		sub.setDestination(destination);
		sub.setSubscriptionId("s-1");
		if (user != null) {
			sub.setUser(user);
		}
		return MessageBuilder.createMessage(new byte[0], sub.getMessageHeaders());
	}

	private static Principal as(Role role) {
		return new UsernamePasswordAuthenticationToken(role.name(), null,
				List.of(new SimpleGrantedAuthority(role.authority())));
	}

}
