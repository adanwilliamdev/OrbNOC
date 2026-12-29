package dev.orbnoc.service;

import dev.orbnoc.core.SecretBox;
import dev.orbnoc.core.Totp;
import dev.orbnoc.repo.TwoFactorRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import org.springframework.stereotype.Service;

/** Conferência dos códigos (TOTP e recuperação). O limite de tentativas fica em quem chama. */
@Service
public class TwoFactorService {

    static final int RECOVERY_CODES = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TwoFactorRepository repository;
    private final SecretBox box;

    public TwoFactorService(TwoFactorRepository repository, SecretBox box) {
        this.repository = repository;
        this.box = box;
    }

    public boolean isEnabled(Long userId) {
        return repository.find(userId).map(TwoFactorRepository.State::enabled).orElse(false);
    }

    public int remainingCodes(Long userId) {
        return repository.remainingCodes(userId);
    }

    /** Segredo novo, ainda pendente; {@code null} se a verificação já está ativa. */
    String begin(Long userId) {
        String secret = Totp.newSecret();
        return repository.savePending(userId, box.encrypt(secret)) ? secret : null;
    }

    /** Aceita um código do aplicativo ou um código de recuperação; cada um vale uma única vez. */
    boolean verify(Long userId, String input) {
        if (input == null) return false;
        String code = input.replaceAll("[\\s-]", "");
        if (code.matches("\\d{6}")) return verifyTotp(userId, code);
        return repository.consumeRecoveryCode(userId, hash(code));
    }

    boolean verifyTotp(Long userId, String code) {
        TwoFactorRepository.State state = repository.find(userId).orElse(null);
        if (state == null || state.secretEncrypted() == null) return false;
        String secret = box.decrypt(state.secretEncrypted());
        if (secret == null) return false; // chave trocada sem ENCRYPTION_KEY_PREVIOUS
        if (box.needsRotation(state.secretEncrypted())) repository.reencrypt(userId, box.encrypt(secret));
        OptionalLong step = Totp.verify(secret, code, Instant.now(), state.lastStep());
        return step.isPresent() && repository.consumeStep(userId, step.getAsLong());
    }

    /** Ativa e devolve os códigos de recuperação, mostrados só desta vez. */
    List<String> enable(Long userId) {
        repository.enable(userId);
        List<String> codes = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            byte[] raw = new byte[10];
            RANDOM.nextBytes(raw);
            String code = Totp.encode(raw).substring(0, 12);
            codes.add(code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8));
            hashes.add(hash(code));
        }
        repository.replaceRecoveryCodes(userId, hashes);
        return codes;
    }

    void disable(Long userId) {
        repository.clear(userId);
    }

    private static String hash(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(code.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
