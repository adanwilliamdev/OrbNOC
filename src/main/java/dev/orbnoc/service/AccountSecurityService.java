package dev.orbnoc.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import dev.orbnoc.domain.User;
import dev.orbnoc.web.api.ApiException;
import dev.orbnoc.web.api.Dto;
import dev.orbnoc.web.api.Validate;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** O usuário liga e desliga a própria verificação em duas etapas; o admin redefine a de outros. */
@Service
public class AccountSecurityService {

    private final UserService users;
    private final TwoFactorService twoFactor;

    private final TransactionTemplate tx;

    public AccountSecurityService(UserService users, TwoFactorService twoFactor, TransactionTemplate tx) {
        this.tx = tx;
        this.users = users;
        this.twoFactor = twoFactor;
    }

    public Dto.TwoFactorStatus status(Long userId) {
        boolean enabled = twoFactor.isEnabled(userId);
        return new Dto.TwoFactorStatus(enabled, enabled ? twoFactor.remainingCodes(userId) : 0);
    }

    public Dto.TwoFactorSetup setup(User user, String password) {
        users.confirmPassword(user, password);
        String secret = twoFactor.begin(user.getId());
        if (secret == null) throw ApiException.conflict("A verificação em duas etapas já está ativa");
        String account = URLEncoder.encode("OrbNOC:" + user.getUsername(), StandardCharsets.UTF_8).replace("+", "%20");
        String uri = "otpauth://totp/" + account + "?secret=" + secret + "&issuer=OrbNOC";
        return qr(secret, uri);
    }

    /**
     * Confirma o primeiro código, liga a verificação e derruba as outras sessões. O limite de tentativas
     * fica fora da transação: dentro dela, um código errado desfaria a própria contagem.
     */
    public List<String> enable(User user, String code, String ip) {
        users.limitSecondFactor(user.getId());
        Validate.require(!twoFactor.isEnabled(user.getId()), "A verificação em duas etapas já está ativa");
        Validate.require(code != null && twoFactor.verifyTotp(user.getId(), code.strip()), "Código inválido");
        users.clearSecondFactorLimit(user.getId());
        List<String> codes = tx.execute(status -> {
            List<String> created = twoFactor.enable(user.getId());
            users.revokeSessions(user.getId());
            return created;
        });
        users.audit(user.getId(), "2fa_enable", null, ip);
        return codes;
    }

    public void disable(User user, String password, String code, String ip) {
        users.confirmPassword(user, password);
        users.limitSecondFactor(user.getId());
        Validate.require(twoFactor.isEnabled(user.getId()), "A verificação em duas etapas não está ativa");
        Validate.require(twoFactor.verify(user.getId(), code), "Código inválido");
        users.clearSecondFactorLimit(user.getId());
        twoFactor.disable(user.getId());
        users.revokeSessions(user.getId());
        users.audit(user.getId(), "2fa_disable", null, ip);
    }

    /** Para quem perdeu o celular e os códigos. O admin não redefine a própria por aqui. */
    public void adminReset(User admin, Long userId, String ip) {
        if (admin.getId().equals(userId)) {
            throw ApiException.conflict("Para a própria conta, desative em Segurança usando um código");
        }
        users.reload(userId); // 404 se não existe
        twoFactor.disable(userId);
        users.revokeSessions(userId);
        users.audit(admin.getId(), "admin.user_2fa_reset", "usuário " + userId, ip);
    }

    private static Dto.TwoFactorSetup qr(String secret, String uri) {
        try {
            BitMatrix m = new QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 0, 0, Map.of(EncodeHintType.MARGIN, 2));
            StringBuilder path = new StringBuilder();
            for (int y = 0; y < m.getHeight(); y++) {
                for (int x = 0; x < m.getWidth(); x++) {
                    if (m.get(x, y)) path.append('M').append(x).append(' ').append(y).append("h1v1h-1z");
                }
            }
            return new Dto.TwoFactorSetup(secret, uri, m.getWidth(), path.toString());
        } catch (WriterException e) {
            throw new IllegalStateException(e);
        }
    }
}
