package dev.orbnoc.core;

import java.util.regex.Pattern;

/**
 * A comunidade SNMP é uma senha: fica cifrada no banco ({@link SecretBox}), nunca volta nas
 * respostas da API e só é aberta na hora da sonda.
 */
public final class SnmpCommunity {

    private static final Pattern SEALED = Pattern.compile("^v1\\.[0-9a-f]{8}\\.[A-Za-z0-9_-]+$");

    private final SecretBox box;

    public SnmpCommunity(SecretBox box) {
        this.box = box;
    }

    public String seal(String plain) {
        return box.encrypt(plain);
    }

    /**
     * Texto original; valores gravados antes da cifragem voltam como estão. {@code null} se está
     * cifrado com uma chave desconhecida ou foi adulterado.
     */
    public String open(String stored) {
        if (stored == null) return null;
        return SEALED.matcher(stored).matches() ? box.decrypt(stored) : stored;
    }

    /** O valor a gravar no lugar de {@code stored}, ou {@code null} se não há o que mudar. */
    public String reseal(String stored) {
        if (stored == null) return null;
        boolean sealed = SEALED.matcher(stored).matches();
        if (sealed && !box.needsRotation(stored)) return null;
        String plain = open(stored);
        return plain == null ? null : box.encrypt(plain);
    }
}
