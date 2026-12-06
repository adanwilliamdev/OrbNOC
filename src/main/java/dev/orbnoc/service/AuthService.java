package dev.orbnoc.service;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.core.TokenService;
import dev.orbnoc.domain.User;
import dev.orbnoc.repo.SessionRepository;
import dev.orbnoc.repo.UserRepository;
import dev.orbnoc.web.api.ApiException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

/** Sessão por cookie httpOnly com JWT: leitura do usuário atual e emissão/limpeza do cookie. */
@Service
public class AuthService {

    private static final String USER_ATTR = "orbnoc.user";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final TokenService tokens;
    private final UserRepository users;
    private final SessionRepository sessions;
    private final OrbNocProperties props;
    private final SessionCache cache;

    public AuthService(
            TokenService tokens,
            UserRepository users,
            SessionRepository sessions,
            OrbNocProperties props,
            SessionCache cache) {
        this.tokens = tokens;
        this.users = users;
        this.sessions = sessions;
        this.props = props;
        this.cache = cache;
    }

    /** Usuário logado e ativo, ou {@code null}. O resultado fica em cache na requisição. */
    public User currentUserOrNull(HttpServletRequest request) {
        Object cached = request.getAttribute(USER_ATTR);
        if (cached instanceof User user) return user;
        User user = userFromToken(tokenFrom(request));
        if (user != null) request.setAttribute(USER_ATTR, user);
        return user;
    }

    public User userFromToken(String token) {
        return userFromSession(tokens.parse(token));
    }

    /**
     * Usuário ativo dono da sessão, desde que a versão do token ainda seja a do banco (trocar a
     * senha ou ativar o 2FA incrementa {@code token_version} e derruba todos os tokens antigos) e,
     * quando o token traz um {@code sid}, que a sessão individual ainda exista (o logout a remove).
     * Tokens sem {@code sid} são anteriores às sessões por login e valem até expirar.
     *
     * <p>O resultado positivo fica uns poucos segundos em {@link SessionCache}: revogações feitas
     * nesta réplica o esvaziam na hora; as de outra réplica chegam em até {@code AUTH_CACHE_SECONDS}.
     */
    public User userFromSession(TokenService.Session session) {
        if (session == null) return null;
        User cached = cache.get(session.userId(), session.tokenVersion(), session.sid());
        if (cached != null) return cached;
        User user = users.findById(session.userId())
                .filter(User::isActive)
                .filter(u -> u.getTokenVersion() == session.tokenVersion())
                .orElse(null);
        if (user == null) return null;
        if (session.sid() != null && !sessions.isActive(session.sid(), user.getId(), Instant.now())) return null;
        cache.put(session.userId(), session.tokenVersion(), session.sid(), user);
        return user;
    }

    /** Id da sessão individual do cookie da requisição, ou {@code null} (sem cookie ou token antigo). */
    public String sessionIdOrNull(HttpServletRequest request) {
        TokenService.Session session = tokens.parse(tokenFrom(request));
        return session == null ? null : session.sid();
    }

    public User requireUser(HttpServletRequest request) {
        User user = currentUserOrNull(request);
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "Não autenticado");
        return user;
    }

    public User requireAdmin(HttpServletRequest request) {
        User user = requireUser(request);
        if (!"admin".equals(user.getRole())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acesso restrito a administradores");
        }
        return user;
    }

    public String tokenFrom(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) if (props.cookieName().equals(c.getName())) return c.getValue();
        return null;
    }

    /** Abre uma sessão nova (linha em user_sessions) e a entrega no cookie httpOnly. */
    public void setSessionCookie(HttpServletResponse response, User user, String ip) {
        byte[] raw = new byte[16];
        RANDOM.nextBytes(raw);
        String sid = HexFormat.of().formatHex(raw);
        sessions.create(sid, user.getId(), Instant.now().plusSeconds(tokens.ttlSeconds()), ip);
        ResponseCookie cookie = ResponseCookie.from(
                        props.cookieName(), tokens.create(user.getId(), user.getTokenVersion(), sid))
                .maxAge(Duration.ofSeconds(tokens.ttlSeconds()))
                .httpOnly(true)
                .secure(props.secureCookie())
                .sameSite("Lax")
                .path("/")
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public void clearSessionCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(props.cookieName(), "")
                .maxAge(Duration.ZERO)
                .httpOnly(true)
                .secure(props.secureCookie())
                .sameSite("Lax")
                .path("/")
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public static String clientIp(HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        return ip == null ? "unknown" : ip;
    }
}
