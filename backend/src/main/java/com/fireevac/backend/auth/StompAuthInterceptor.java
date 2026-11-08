package com.fireevac.backend.auth;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Permisiunile pe WebSocket (STOMP), unde filtrul HTTP nu se aplică:
 * <ul>
 * <li>CONNECT poate avea antetul {@code Authorization: Bearer <token>} (browserul nu poate pune antete HTTP pe
 * WebSocket, dar le poate pune în cadrul STOMP); rolul din token devine utilizatorul sesiunii;</li>
 * <li>abonarea la /topic/building/{id}/occupants (dispecerat) cere FIREFIGHTER sau ADMIN;</li>
 * <li>clienții nu pot trimite (SEND) nimic: toate mesajele vin de la server. Altfel oricine ar putea publica o stare
 * falsă a focului pe /topic/floor/{id}.</li>
 * </ul>
 */
public class StompAuthInterceptor implements ChannelInterceptor {

	private static final Pattern STAFF_TOPIC = Pattern.compile("^/topic/building/\\d+/occupants$");
	private static final Set<Role> STAFF = Set.of(Role.FIREFIGHTER, Role.ADMIN);

	private final TokenService tokens;

	public StompAuthInterceptor(TokenService tokens) {
		this.tokens = tokens;
	}

	@Override
	public Message<?> preSend(Message<?> message, MessageChannel channel) {
		StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
		if (accessor == null || accessor.getCommand() == null) {
			return message;
		}
		switch (accessor.getCommand()) {
			case CONNECT, STOMP -> {
				String header = accessor.getFirstNativeHeader("Authorization");
				if (header != null && header.startsWith("Bearer ")) {
					tokens.verify(header.substring(7).trim())
						.ifPresent(role -> accessor.setUser(new UsernamePasswordAuthenticationToken(role.name(), null,
								List.of(new SimpleGrantedAuthority(role.authority())))));
				}
			}
			case SUBSCRIBE -> {
				String dest = accessor.getDestination();
				if (dest != null && STAFF_TOPIC.matcher(dest).matches() && !isStaff(accessor)) {
					throw new AccessDeniedException("Abonarea la " + dest + " e doar pentru Pompier sau Administrator.");
				}
			}
			case SEND -> throw new AccessDeniedException("Clienții nu pot publica mesaje.");
			default -> {
			}
		}
		return message;
	}

	private static boolean isStaff(StompHeaderAccessor accessor) {
		if (accessor.getUser() == null) {
			return false;
		}
		try {
			return STAFF.contains(Role.valueOf(accessor.getUser().getName()));
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}

}
