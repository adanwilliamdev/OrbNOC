package dev.orbnoc.repo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Guarda as regras de migração do Flyway sem precisar de banco: nomes no padrão, versões
 * sequenciais sem buracos e migrações já publicadas imutáveis. Todo ajuste de schema entra como
 * uma nova versão (V2, V3, ...), nunca como edição de uma existente.
 */
class MigrationConventionsTest {

    private static final Path DIR = Path.of("src/main/resources/db/migration");
    private static final Pattern NOME = Pattern.compile("V(\\d+)__([a-z0-9_]+)\\.sql");

    /**
     * SHA-256 (com quebras de linha normalizadas) das migrações já publicadas. Ao publicar uma nova
     * versão, acrescente-a aqui no mesmo PR: a partir daí ela não pode mais mudar.
     */
    private static final Map<Integer, String> PUBLICADAS =
            Map.ofEntries(
                    Map.entry(1, "5acdb27b9a419f8e3740251fa0656b3b9a848772e4fdb74e082f99dbe6a98afd"),
                    Map.entry(2, "0007420fb3a85d8437556f4c44778236190d6db301cd280bdca99ceca4d8a2de"),
                    Map.entry(3, "08f9087ef41d498106c19267e85b5dc1efb407f2203dca05096aef2e7c8a0bd1"),
                    Map.entry(4, "b362c8136b2b5f04f0630445183f1574ee567ceb814e4a20be3d385139f19229"),
                    Map.entry(5, "a5fd3eb26b0ebba5ca34e3292e03e58c78ee528cf8b320eb3ddbdaf67d194ccd"),
                    Map.entry(6, "a07ad6a3a085fc2affb4a7dbcf4f5ad3f3614ead00f68038ec0ef582b02ba8e3"),
                    Map.entry(7, "e0e97fa7ca59ed6fdc4ea9be36383ef07f75a613423a69b371a9f16142f3e00a"),
                    Map.entry(8, "32cab62f56f4cb264fe768baafa96788c55c264243fda57fa46c4aa59fe626c6"),
                    Map.entry(9, "18c1784b42d3072bd40afa975137e2d16d160ca16ed1efc67cfe24fafc68903e"),
                    Map.entry(10, "accbc64552ae59d0a428a33db43b0bae8f0f3f773b78ac141bca18b4cea32c85"),
                    Map.entry(11, "2fe814512ad88f049c6e13e600cc771ebc13c1b8e427f17dee434d53a60138be"),
                    Map.entry(12, "2c2041128500a71e34c2d488612a08a6324a47b18687b98d37e008811b90dbda"),
                    Map.entry(13, "cd67b14f44809703be5fc427e437d73c853c7f1c8bdd4de54f954cd3d9fe943f"),
                    Map.entry(14, "a998c197c081bf3c7345d33184b5ed462bb6b1322e36003ea80529f029f8f55a"));

    private static Map<Integer, Path> migracoes() throws IOException {
        Map<Integer, Path> porVersao = new TreeMap<>();
        try (Stream<Path> arquivos = Files.list(DIR)) {
            for (Path arquivo : arquivos.toList()) {
                String nome = arquivo.getFileName().toString();
                Matcher m = NOME.matcher(nome);
                assertTrue(m.matches(), "Nome fora do padrão V<n>__descricao_em_minusculas.sql: " + nome);
                Path anterior = porVersao.put(Integer.parseInt(m.group(1)), arquivo);
                assertEquals(null, anterior, "Versão repetida: " + nome);
            }
        }
        return porVersao;
    }

    @Test
    void versoesSaoSequenciaisAPartirDeUm() throws IOException {
        List<Integer> versoes = List.copyOf(migracoes().keySet());
        assertFalse(versoes.isEmpty(), "Nenhuma migração encontrada em " + DIR);
        for (int i = 0; i < versoes.size(); i++) {
            assertEquals(i + 1, versoes.get(i), "Buraco na sequência de migrações: " + versoes);
        }
    }

    @Test
    void migracoesPublicadasNaoMudam() throws Exception {
        Map<Integer, Path> migracoes = migracoes();
        for (Map.Entry<Integer, String> publicada : PUBLICADAS.entrySet()) {
            Path arquivo = migracoes.get(publicada.getKey());
            assertTrue(arquivo != null, "Migração publicada V" + publicada.getKey() + " foi removida");
            assertEquals(
                    publicada.getValue(),
                    sha256(arquivo),
                    arquivo.getFileName() + " já foi publicada e não pode ser editada; crie a próxima versão");
        }
    }

    @Test
    void todaMigracaoExistenteEstaRegistradaComoPublicadaOuEhNova() throws IOException {
        // Documenta o fluxo: a versão mais alta pode ser nova (ainda em revisão); as anteriores precisam estar fixas.
        Map<Integer, Path> migracoes = migracoes();
        int ultima = migracoes.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        for (int versao : migracoes.keySet()) {
            if (versao < ultima) {
                assertTrue(
                        PUBLICADAS.containsKey(versao),
                        "V" + versao + " não é a mais recente; registre o hash em PUBLICADAS");
            }
        }
    }

    private static String sha256(Path arquivo) throws Exception {
        String texto = Files.readString(arquivo, StandardCharsets.UTF_8).replace("\r\n", "\n");
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }
}
