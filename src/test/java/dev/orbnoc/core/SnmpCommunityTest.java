package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class SnmpCommunityTest {

    private final SnmpCommunity old = new SnmpCommunity(new SecretBox("chave-antiga"));
    private final SnmpCommunity rotating = new SnmpCommunity(new SecretBox("chave-nova", "chave-antiga"));

    @Test
    void cifraEAbre() {
        String sealed = old.seal("segredo");
        assertNotEquals("segredo", sealed);
        assertEquals("segredo", old.open(sealed));
        assertNull(old.reseal(sealed));
    }

    @Test
    void migraTextoPuroERotacionaChave() {
        assertEquals("public", old.open("public"));
        assertEquals("public", old.open(old.reseal("public")));
        String sealed = rotating.reseal(old.seal("segredo"));
        assertEquals("segredo", new SnmpCommunity(new SecretBox("chave-nova")).open(sealed));
    }

    @Test
    void chaveDesconhecidaNaoViraTextoPuro() {
        String sealed = old.seal("segredo");
        var other = new SnmpCommunity(new SecretBox("outra"));
        assertNull(other.open(sealed));
        assertNull(other.reseal(sealed));
    }
}
