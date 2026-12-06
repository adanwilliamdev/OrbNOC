package dev.orbnoc.service;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.core.RateLimiter;
import dev.orbnoc.core.RecoveryCodes;
import dev.orbnoc.core.SecretBox;
import dev.orbnoc.core.Totp;
import dev.orbnoc.domain.AccessLog;
import dev.orbnoc.domain.User;
import dev.orbnoc.repo.AccessLogRepository;
import dev.orbnoc.repo.RecoveryCodeRepository;
import dev.orbnoc.repo.SessionRepository;
import dev.orbnoc.repo.UserRepository;
import dev.orbnoc.web.api.ApiException;
import dev.orbnoc.web.api.Validate;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Login, registro e administração de usuários. */
@Service
public class UserService {

    private final UserRepository users;
    private final AccessLogRepository accessLogs;
    private final SessionRepository sessions;
    private final PasswordEncoder encoder;
    private final RateLimiter limiter;
    private final OrbNocProperties props;
    private final SecretBox secretBox;
    private final RecoveryCodeRepository recoveryCodes;
    private final SessionCache sessionCache;
    private final TransactionTemplate tx;
    /** Hash de mentira usado para gastar o mesmo tempo quando o usuário não existe. */
    private final String dummyHash;

    public UserService(
            UserRepository users,
            AccessLogRepository accessLogs,
            SessionRepository sessions,
            PasswordEncoder encoder,
            RateLimiter limiter,
            OrbNocProperties props,
            SecretBox secretBox,
            RecoveryCodeRepository recoveryCodes,
            SessionCache sessionCache,
            TransactionTemplate tx) {
        this.users = users;
        this.accessLogs = accessLogs;
        this.sessions = sessions;
        this.encoder = encoder;
        this.limiter = limiter;
        this.props = props;
        this.secretBox = secretBox;
        this.recoveryCodes = recoveryCodes;
        this.sessionCache = sessionCache;
        this.tx = tx;
        this.dummyHash = encoder.encode("orbnoc-dummy-password");
    }

    public String hash(String password) {
        return encoder.encode(password);
    }

    private boolean verify(String hash, String password) {
        try {
            return encoder.matches(password, hash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // ---- login / registro ----------------------------------------------------------------------

    public User login(String username, String password, String ip) {
        return login(username, password, null, ip);
    }

    /**
     * Três limites independentes: IP + usuário (o clássico), só usuário (atacante que varia o IP) e
     * só IP (um IP testando muitos usuários). Os dois últimos são mais folgados, para um atacante
     * não conseguir trancar de fora o dono legítimo com poucas tentativas.
     */
    public User login(String username, String password, String totpCode, String ip) {
        Validate.require(username != null && !username.isEmpty() && username.length() <= 255, "Informe o usuário");
        Validate.require(password != null && !password.isEmpty() && password.length() <= 256, "Informe a senha");
        String lower = username.toLowerCase(Locale.ROOT);
        String pairKey = "login:" + ip + ":" + lower;
        String userKey = "login-user:" + lower;
        String ipKey = "login-ip:" + ip;
        int max = props.loginMaxAttempts();
        if (limiter.isBlocked(pairKey, max) || limiter.isBlocked(userKey, max * 3) || limiter.isBlocked(ipKey, max * 5)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas; tente mais tarde");
        }
        User user = users.findFirstByUsernameOrEmail(username, lower).orElse(null);
        // Verifica sempre um hash, para não revelar (pelo tempo) se o usuário existe.
        boolean valid = verify(user != null ? user.getPasswordHash() : dummyHash, password);
        if (user == null || !valid || !user.isActive()) {
            registerLoginFailure(pairKey, userKey, ipKey);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Credenciais inválidas");
        }
        if (user.isTotpEnabled()) {
            if (totpCode == null || totpCode.isBlank()) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "Informe o código de verificação em duas etapas");
            }
            if (!secondFactorAccepted(user, totpCode, ip)) {
                registerLoginFailure(pairKey, userKey, ipKey);
                throw new ApiException(HttpStatus.UNAUTHORIZED, "Código de verificação inválido");
            }
        }
        limiter.clear(pairKey);
        user.setLastLogin(Instant.now());
        users.save(user);
        log(user.getId(), "login", ip);
        return user;
    }

    private void registerLoginFailure(String pairKey, String userKey, String ipKey) {
        int window = props.loginWindowSeconds();
        limiter.hit(pairKey, window);
        limiter.hit(userKey, window);
        limiter.hit(ipKey, window);
    }

    // ---- senha própria e segundo fator -----------------------------------------------------------

    /** Troca a própria senha e invalida todas as outras sessões; devolve o usuário atualizado (nova versão de token). */
    public User changePassword(User current, String currentPassword, String newPassword, String ip) {
        Validate.require(currentPassword != null && !currentPassword.isEmpty(), "Informe a senha atual");
        String key = "pwchange:" + current.getId();
        if (limiter.isBlocked(key, props.loginMaxAttempts())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas; tente mais tarde");
        }
        User user = reload(current.getId()); // o objeto da requisição pode vir do cache: grava a partir do banco
        if (!verify(user.getPasswordHash(), currentPassword)) {
            limiter.hit(key, props.loginWindowSeconds());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Senha atual incorreta");
        }
        Validate.password(newPassword);
        Validate.require(!newPassword.equals(currentPassword), "A nova senha deve ser diferente da atual");
        limiter.clear(key);
        user.setPasswordHash(hash(newPassword));
        users.save(user);
        users.bumpTokenVersion(user.getId());
        evictAfterCommit(user.getId());
        audit(user.getId(), "password_change", null, ip);
        return users.findById(user.getId()).orElse(user);
    }

    // ---- 2FA (TOTP + códigos de recuperação) ---------------------------------------------------------

    /** Gera um segredo TOTP novo (ainda inativo) e devolve o segredo e a URI para o aplicativo autenticador. */
    public Map<String, Object> startTotpSetup(User current, String ip) {
        User user = reload(current.getId());
        Validate.require(!user.isTotpEnabled(), "A verificação em duas etapas já está ativa");
        String secret = Totp.newSecret();
        user.setTotpSecretEncrypted(secretBox.encrypt(secret));
        users.save(user);
        users.clearTotpStep(user.getId()); // segredo novo: o contador começa do zero
        audit(user.getId(), "totp_setup", null, ip);
        return Map.of("secret", secret, "otpauth_uri", Totp.uri("OrbNOC", user.getUsername(), secret));
    }

    /**
     * Ativa o 2FA e devolve os códigos de recuperação, que só aparecem agora (no banco fica o hash).
     * Sessões abertas antes do 2FA deixam de valer.
     */
    public List<String> enableTotp(User current, String code, String ip) {
        String key = totpManageKey(current.getId());
        checkTotpManageLimit(key);
        User user = reload(current.getId());
        Validate.require(!user.isTotpEnabled(), "A verificação em duas etapas já está ativa");
        Validate.require(user.getTotpSecretEncrypted() != null, "Inicie a configuração antes de ativar");
        if (!totpAccepted(user, code)) {
            limiter.hit(key, props.loginWindowSeconds());
            Validate.require(false, "Código de verificação inválido");
        }
        limiter.clear(key);
        List<String> codes = tx.execute(status -> {
            user.setTotpEnabled(true);
            users.save(user);
            users.bumpTokenVersion(user.getId()); // sessões abertas antes do 2FA deixam de valer
            return storeNewRecoveryCodes(user.getId());
        });
        evictAfterCommit(user.getId());
        audit(user.getId(), "totp_enable", null, ip);
        return codes;
    }

    /** Desativa o 2FA. Exige a senha e um segundo fator (código do app ou de recuperação). */
    public void disableTotp(User current, String password, String code, String ip) {
        String key = totpManageKey(current.getId());
        checkTotpManageLimit(key);
        User user = reload(current.getId());
        Validate.require(user.isTotpEnabled(), "A verificação em duas etapas não está ativa");
        if (!verify(user.getPasswordHash(), password == null ? "" : password) || !secondFactorAccepted(user, code, ip)) {
            limiter.hit(key, props.loginWindowSeconds());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Senha ou código de verificação inválidos");
        }
        limiter.clear(key);
        tx.executeWithoutResult(status -> {
            clearTotp(user);
            users.bumpTokenVersion(user.getId());
        });
        evictAfterCommit(user.getId());
        audit(user.getId(), "totp_disable", null, ip);
    }

    /** Gera um conjunto novo de códigos de recuperação; os anteriores (usados ou não) deixam de valer. */
    public List<String> regenerateRecoveryCodes(User current, String password, String code, String ip) {
        String key = totpManageKey(current.getId());
        checkTotpManageLimit(key);
        User user = reload(current.getId());
        Validate.require(user.isTotpEnabled(), "A verificação em duas etapas não está ativa");
        if (!verify(user.getPasswordHash(), password == null ? "" : password) || !secondFactorAccepted(user, code, ip)) {
            limiter.hit(key, props.loginWindowSeconds());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Senha ou código de verificação inválidos");
        }
        limiter.clear(key);
        List<String> codes = tx.execute(status -> storeNewRecoveryCodes(user.getId()));
        audit(user.getId(), "totp_recovery_regenerate", null, ip);
        return codes;
    }

    /**
     * Admin remove o 2FA de outro usuário (quem perdeu o celular e os códigos de recuperação). Derruba
     * as sessões dele; no próximo login ele entra só com a senha e pode ativar o 2FA de novo.
     */
    public User resetTotp(Long adminId, Long userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Usuário não encontrado"));
        if (user.getId().equals(adminId)) {
            throw ApiException.conflict("Para a própria conta, use a desativação normal do 2FA");
        }
        Validate.require(user.isTotpEnabled() || user.getTotpSecretEncrypted() != null,
                "A verificação em duas etapas não está ativa");
        tx.executeWithoutResult(status -> {
            clearTotp(user);
            users.bumpTokenVersion(user.getId());
        });
        evictAfterCommit(user.getId());
        return users.findById(userId).orElse(user);
    }

    /** Remove segredo, passo e códigos de recuperação do usuário (também usado na recuperação por ADMIN_FORCE_RESET). */
    public void clearTotp(User user) {
        user.setTotpEnabled(false);
        user.setTotpSecretEncrypted(null);
        users.save(user);
        users.clearTotpStep(user.getId());
        recoveryCodes.deleteAll(user.getId());
    }

    private List<String> storeNewRecoveryCodes(Long userId) {
        List<String> codes = RecoveryCodes.generate(RecoveryCodes.COUNT);
        recoveryCodes.replaceAll(userId, codes.stream().map(c -> RecoveryCodes.hash(RecoveryCodes.normalize(c))).toList());
        return codes;
    }

    /** Enable/disable/regenerar dividem um só orçamento de tentativas por usuário (o mesmo do login). */
    private static String totpManageKey(Long userId) {
        return "totp-manage:" + userId;
    }

    private void checkTotpManageLimit(String key) {
        if (limiter.isBlocked(key, props.loginMaxAttempts())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas; tente mais tarde");
        }
    }

    /**
     * Segundo fator no login e em operações sensíveis: código do aplicativo (6 dígitos) ou código de
     * recuperação (16 caracteres, uso único). O formato decide qual dos dois conferir.
     */
    private boolean secondFactorAccepted(User user, String code, String ip) {
        if (code == null) return false;
        String recovery = RecoveryCodes.normalize(code);
        if (recovery == null) return totpAccepted(user, code);
        if (!recoveryCodes.consume(user.getId(), RecoveryCodes.hash(recovery))) return false;
        audit(user.getId(), "totp_recovery_used", "restantes=" + recoveryCodes.countUnused(user.getId()), ip);
        return true;
    }

    /**
     * Código TOTP válido <em>e ainda não usado</em>: o passo que casou precisa ser maior que o último
     * aceito (gravado de forma atômica), então o mesmo código não vale duas vezes na janela de ±30 s.
     */
    private boolean totpAccepted(User user, String code) {
        String secret = user.getTotpSecretEncrypted() == null ? null : secretBox.decrypt(user.getTotpSecretEncrypted());
        long step = Totp.matchingStep(secret, code, Instant.now());
        return step >= 0 && users.claimTotpStep(user.getId(), step);
    }

    /** Descarta o cache de sessões do usuário depois do commit (antes dele, uma leitura concorrente repopularia o cache velho). */
    private void evictAfterCommit(Long userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sessionCache.evictUser(userId);
                }
            });
        } else {
            sessionCache.evictUser(userId);
        }
    }

    /** Cadastros por IP por hora (o registro só existe com REGISTRATION_ENABLED=true). */
    private static final int REGISTER_PER_IP_PER_HOUR = 10;

    public User register(String username, String email, String password, String ip) {
        if (!props.registrationEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Registro desativado; peça a um administrador");
        }
        if (limiter.hit("register:" + ip, 3600) > REGISTER_PER_IP_PER_HOUR) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitos cadastros deste endereço; tente mais tarde");
        }
        User user = create(username, email, password, "user");
        log(user.getId(), "register", ip);
        return user;
    }

    /**
     * Sai e revoga o token. Com {@code sid}, só esta sessão é removida (as dos outros dispositivos
     * continuam); sem ele (token anterior às sessões individuais), a versão do token é incrementada
     * e todas as sessões do usuário caem.
     */
    public void logout(User user, String sid, String ip) {
        if (sid != null) {
            sessions.delete(sid);
        } else {
            users.bumpTokenVersion(user.getId());
        }
        evictAfterCommit(user.getId());
        log(user.getId(), "logout", ip);
    }

    private void log(Long userId, String action, String ip) {
        audit(userId, action, null, ip);
    }

    /** Trilha de auditoria (tabela access_logs): quem fez, o quê, sobre o quê e de onde. */
    public void audit(Long userId, String action, String detail, String ip) {
        AccessLog entry = new AccessLog();
        entry.setUserId(userId);
        entry.setAction(action);
        entry.setDetail(detail == null ? null : (detail.length() > 255 ? detail.substring(0, 255) : detail));
        entry.setIpAddress(ip == null ? null : (ip.length() > 64 ? ip.substring(0, 64) : ip));
        accessLogs.save(entry);
    }

    // ---- administração ----------------------------------------------------------------------------

    /** Usuário atual do banco (por exemplo, para reemitir o cookie com a nova versão de token). */
    public User reload(Long id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("Usuário não encontrado"));
    }

    public List<User> list() {
        return users.findAllByOrderByIdAsc();
    }

    public User create(String username, String email, String password, String role) {
        Validate.username(username);
        String mail = Validate.email(email);
        Validate.password(password);
        Validate.require("admin".equals(role) || "user".equals(role), "Perfil inválido");
        User user = new User();
        user.setUsername(username);
        user.setEmail(mail);
        user.setPasswordHash(hash(password));
        user.setRole(role);
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Usuário ou email já existe");
        }
    }

    @Transactional
    public User patch(Long adminId, Long userId, Boolean active, String role, String password) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Usuário não encontrado"));
        if (role != null) Validate.require("admin".equals(role) || "user".equals(role), "Perfil inválido");
        if (password != null) Validate.password(password);
        String previousRole = user.getRole();
        boolean demoting = "user".equals(role) && "admin".equals(user.getRole());
        boolean deactivating = Boolean.FALSE.equals(active) && user.isActive();
        if ((demoting || deactivating) && "admin".equals(user.getRole()) && users.countByRoleAndActiveTrue("admin") <= 1) {
            throw ApiException.conflict("Não é possível remover o último admin");
        }
        if (user.getId().equals(adminId) && (demoting || deactivating)) {
            throw ApiException.conflict("Você não pode desativar ou rebaixar a própria conta");
        }
        if (active != null) user.setActive(active);
        if (role != null) user.setRole(role);
        if (password != null) user.setPasswordHash(hash(password));
        User saved = users.save(user);
        // Senha nova, desativação ou mudança de perfil derrubam as sessões já emitidas.
        if (password != null || deactivating || (role != null && !role.equals(previousRole))) {
            users.bumpTokenVersion(user.getId());
        }
        evictAfterCommit(user.getId());
        return saved;
    }

    /** Remove o usuário e, em cascata (banco), dispositivos, alertas e configurações dele. */
    @Transactional
    public void delete(Long adminId, Long userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Usuário não encontrado"));
        if (user.getId().equals(adminId)) throw ApiException.conflict("Você não pode remover a própria conta");
        if ("admin".equals(user.getRole()) && user.isActive() && users.countByRoleAndActiveTrue("admin") <= 1) {
            throw ApiException.conflict("Não é possível remover o último admin");
        }
        users.delete(user);
        evictAfterCommit(user.getId());
    }
}
