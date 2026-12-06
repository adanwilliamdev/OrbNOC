package dev.orbnoc.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Códigos de recuperação do 2FA: 16 caracteres Base32 (80 bits) mostrados como {@code XXXX-XXXX-XXXX-XXXX}.
 * Com 80 bits de entropia, um SHA-256 simples no banco já é inviável de quebrar por força bruta, e
 * cada código só vale uma vez.
 */
public final class RecoveryCodes {

    public static final int COUNT = 10;
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final int LENGTH = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private RecoveryCodes() {}

    /** Códigos novos, já no formato de exibição. */
    public static List<String> generate(int count) {
        List<String> codes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            StringBuilder sb = new StringBuilder(LENGTH + 3);
            for (int c = 0; c < LENGTH; c++) {
                if (c > 0 && c % 4 == 0) sb.append('-');
                sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            codes.add(sb.toString());
        }
        return codes;
    }

    /** Forma canônica (maiúsculas, sem espaços e hífens) ou {@code null} se não parece um código de recuperação. */
    public static String normalize(String input) {
        if (input == null) return null;
        String clean = input.replace(" ", "").replace("-", "").toUpperCase(Locale.ROOT);
        if (clean.length() != LENGTH) return null;
        for (int i = 0; i < clean.length(); i++) {
            if (ALPHABET.indexOf(clean.charAt(i)) < 0) return null;
        }
        return clean;
    }

    /** SHA-256 hexadecimal da forma canônica; é o que vai para o banco. */
    public static String hash(String normalized) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
