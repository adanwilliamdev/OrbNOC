package dev.orbnoc.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.naming.Context;
import javax.naming.NameNotFoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Sondas de serviço: HTTP/HTTPS (status e palavra-chave), validade de certificado TLS e DNS.
 * Java puro, sem shell. A conexão vai para o IP já validado ({@link ProbeSpec#address()}); redirecionamentos
 * não são seguidos (um 3xx é só um status), então um alvo público não consegue apontar para dentro da rede.
 */
public final class ServiceProbes {

    public static final String DEFAULT_EXPECTED_STATUS = "200-399";

    private static final int MAX_HEADER_BYTES = 16 * 1024;
    private static final int MAX_BODY_BYTES = 256 * 1024;
    private static final Pattern STATUS_SPEC = Pattern.compile("\\d{3}(-\\d{3})?(,\\d{3}(-\\d{3})?)*");
    private static final Pattern PATH = Pattern.compile("/[\\x21-\\x7e]*");

    private ServiceProbes() {}

    public static ProbeResult run(ProbeSpec spec) {
        return switch (spec.type()) {
            case "http" -> http(spec, false);
            case "https" -> http(spec, true);
            case "ssl" -> ssl(spec);
            case "dns" -> dns(spec);
            case "snmp" -> SnmpProbe.run(spec);
            default -> ProbeResult.fail(spec.type(), spec.port(), "tipo de checagem desconhecido");
        };
    }

    // ---- validação (usada também pela API) -----------------------------------------------------------

    /** {@code 200}, {@code 200-299} ou uma lista separada por vírgulas ({@code 200-299,301}). */
    public static boolean validStatusSpec(String spec) {
        if (spec == null || !STATUS_SPEC.matcher(spec).matches()) return false;
        for (String part : spec.split(",")) {
            String[] bounds = part.split("-");
            int from = Integer.parseInt(bounds[0]);
            int to = bounds.length == 2 ? Integer.parseInt(bounds[1]) : from;
            if (from < 100 || to > 599 || from > to) return false;
        }
        return true;
    }

    public static boolean statusMatches(String spec, int status) {
        String effective = spec == null || spec.isBlank() ? DEFAULT_EXPECTED_STATUS : spec;
        if (!validStatusSpec(effective)) return false;
        for (String part : effective.split(",")) {
            String[] bounds = part.split("-");
            int from = Integer.parseInt(bounds[0]);
            int to = bounds.length == 2 ? Integer.parseInt(bounds[1]) : from;
            if (status >= from && status <= to) return true;
        }
        return false;
    }

    /** Caminho de URL seguro para ir na linha de requisição: começa com "/" e só tem ASCII visível (sem CR/LF/espaço). */
    public static boolean validPath(String path) {
        return path != null && path.length() <= 512 && PATH.matcher(path).matches();
    }

    // ---- HTTP / HTTPS ---------------------------------------------------------------------------------

    static ProbeResult http(ProbeSpec spec, boolean tls) {
        String method = tls ? "https" : "http";
        int port = spec.port() != null ? spec.port() : (tls ? 443 : 80);
        String path = spec.path() == null || spec.path().isBlank() ? "/" : spec.path();
        if (!validPath(path)) return ProbeResult.fail(method, port, "caminho inválido");
        int timeoutMs = (int) Math.max(1000, spec.timeoutSeconds() * 1000);
        long start = System.nanoTime();
        Integer certDays = null;
        Integer status = null;
        try (Socket raw = new Socket()) {
            raw.connect(new InetSocketAddress(spec.address(), port), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            Socket socket = raw;
            if (tls) {
                SSLSocket ssl = handshake(raw, spec.host(), port);
                certDays = certDaysLeft(ssl);
                socket = ssl;
            }
            OutputStream out = socket.getOutputStream();
            out.write(request(spec.host(), port, tls, path).getBytes(StandardCharsets.US_ASCII));
            out.flush();

            InputStream in = socket.getInputStream();
            byte[] head = readHeaders(in);
            if (head == null) return new ProbeResult(false, null, method, port, "resposta HTTP inválida", null, certDays);
            String headText = new String(head, StandardCharsets.ISO_8859_1);
            status = statusCode(headText);
            if (status == null) return new ProbeResult(false, null, method, port, "resposta HTTP inválida", null, certDays);

            String keyword = spec.keyword() == null || spec.keyword().isBlank() ? null : spec.keyword();
            boolean statusOk = statusMatches(spec.expectedStatus(), status);
            boolean keywordOk = true;
            if (keyword != null && statusOk) {
                String body = new String(readBody(in, headText), StandardCharsets.UTF_8);
                keywordOk = body.contains(keyword);
            }
            double ms = elapsedMs(start);
            if (!statusOk) return new ProbeResult(false, null, method, port, "HTTP " + status, status, certDays);
            if (!keywordOk) return new ProbeResult(false, null, method, port, "palavra-chave não encontrada", status, certDays);
            return new ProbeResult(true, ms, method, port, null, status, certDays);
        } catch (SocketTimeoutException e) {
            return new ProbeResult(false, null, method, port, "timeout", status, certDays);
        } catch (SSLException e) {
            return new ProbeResult(false, null, method, port, tlsError(e), status, certDays);
        } catch (IOException e) {
            String msg = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
            String error = msg.contains("refused") ? "conexão recusada" : shorten(e.getMessage(), "erro de rede");
            return new ProbeResult(false, null, method, port, error, status, certDays);
        }
    }

    private static String request(String host, int port, boolean tls, String path) {
        boolean defaultPort = port == (tls ? 443 : 80);
        String hostHeader = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
        if (!defaultPort) hostHeader += ":" + port;
        return "GET " + path + " HTTP/1.1\r\nHost: " + hostHeader + "\r\nUser-Agent: OrbNOC/1.0\r\n"
                + "Accept: */*\r\nConnection: close\r\n\r\n";
    }

    /** Lê até a linha em branco que fecha o cabeçalho; {@code null} se passar do limite ou não vier nada. */
    private static byte[] readHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int matched = 0; // posição dentro de \r\n\r\n
        int b;
        while ((b = in.read()) != -1) {
            buffer.write(b);
            if (buffer.size() > MAX_HEADER_BYTES) return null;
            int expected = (matched % 2 == 0) ? '\r' : '\n';
            matched = (b == expected) ? matched + 1 : (b == '\r' ? 1 : 0);
            if (matched == 4) return buffer.toByteArray();
        }
        return null;
    }

    static Integer statusCode(String headText) {
        int eol = headText.indexOf('\n');
        String line = (eol < 0 ? headText : headText.substring(0, eol)).strip();
        if (!line.startsWith("HTTP/")) return null;
        String[] parts = line.split("\\s+");
        if (parts.length < 2) return null;
        try {
            int code = Integer.parseInt(parts[1]);
            return code >= 100 && code <= 599 ? code : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static byte[] readBody(InputStream in, String headText) throws IOException {
        boolean chunked = headText.toLowerCase(Locale.ROOT).contains("transfer-encoding: chunked");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (!chunked) {
            byte[] chunk = new byte[8192];
            int n;
            while (body.size() < MAX_BODY_BYTES && (n = in.read(chunk)) != -1) body.write(chunk, 0, n);
            return body.toByteArray();
        }
        while (body.size() < MAX_BODY_BYTES) {
            String sizeLine = readLine(in);
            if (sizeLine == null) break;
            int semi = sizeLine.indexOf(';');
            String hex = (semi >= 0 ? sizeLine.substring(0, semi) : sizeLine).strip();
            if (hex.isEmpty()) continue;
            int size;
            try {
                size = Integer.parseInt(hex, 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (size == 0) break;
            byte[] data = new byte[Math.min(size, MAX_BODY_BYTES - body.size())];
            int read = 0;
            while (read < data.length) {
                int n = in.read(data, read, data.length - read);
                if (n < 0) break;
                read += n;
            }
            body.write(data, 0, read);
            if (read < size) break;
            readLine(in); // CRLF depois do bloco
        }
        return body.toByteArray();
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') return sb.toString().stripTrailing();
            if (sb.length() > 64) break;
            sb.append((char) b);
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    // ---- TLS / certificado ---------------------------------------------------------------------------

    static ProbeResult ssl(ProbeSpec spec) {
        int port = spec.port() != null ? spec.port() : 443;
        int timeoutMs = (int) Math.max(1000, spec.timeoutSeconds() * 1000);
        long start = System.nanoTime();
        try (Socket raw = new Socket()) {
            raw.connect(new InetSocketAddress(spec.address(), port), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            SSLSocket ssl = handshake(raw, spec.host(), port);
            Integer days = certDaysLeft(ssl);
            double ms = elapsedMs(start);
            if (days == null) return new ProbeResult(false, null, "ssl", port, "certificado não apresentado", null, null);
            if (days < 0) return new ProbeResult(false, null, "ssl", port, "certificado expirado", null, days);
            return new ProbeResult(true, ms, "ssl", port, null, null, days);
        } catch (SocketTimeoutException e) {
            return ProbeResult.fail("ssl", port, "timeout");
        } catch (SSLException e) {
            return ProbeResult.fail("ssl", port, tlsError(e));
        } catch (IOException e) {
            return ProbeResult.fail("ssl", port, shorten(e.getMessage(), "erro de rede"));
        }
    }

    /** Handshake TLS com SNI e verificação do nome do host (o certificado precisa ser válido para ele). */
    private static SSLSocket handshake(Socket raw, String host, int port) throws IOException {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket ssl = (SSLSocket) factory.createSocket(raw, host, port, true);
        SSLParameters params = ssl.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        ssl.setSSLParameters(params);
        ssl.startHandshake();
        return ssl;
    }

    /** Dias inteiros até o vencimento do certificado do servidor (negativo se já venceu); {@code null} se não houver. */
    private static Integer certDaysLeft(SSLSocket ssl) {
        try {
            Certificate[] chain = ssl.getSession().getPeerCertificates();
            if (chain.length > 0 && chain[0] instanceof X509Certificate x509) {
                return (int) ChronoUnit.DAYS.between(Instant.now(), x509.getNotAfter().toInstant());
            }
        } catch (SSLException e) {
            // sem certificado de par
        }
        return null;
    }

    private static String tlsError(SSLException e) {
        String message = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if (message.contains("certificateexpired") || message.contains("has expired") || message.contains("notafter")) {
            return "certificado expirado";
        }
        if (message.contains("no subject alternative") || message.contains("doesn't match") || message.contains("hostname")) {
            return "certificado não vale para este nome";
        }
        if (message.contains("pkix") || message.contains("unable to find valid certification path")) {
            return "certificado não confiável";
        }
        if (e instanceof SSLHandshakeException) return "falha no handshake TLS";
        return "erro TLS";
    }

    // ---- DNS --------------------------------------------------------------------------------------------

    static ProbeResult dns(ProbeSpec spec) {
        String type = spec.dnsRecordType() == null ? "A" : spec.dnsRecordType().toUpperCase(Locale.ROOT);
        if (!DiagnosticsService.RECORD_TYPES.contains(type)) return ProbeResult.fail("dns", null, "tipo de registro não suportado");
        int timeoutMs = (int) Math.max(1000, spec.timeoutSeconds() * 1000);
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
        env.put(Context.PROVIDER_URL, "dns:");
        env.put("com.sun.jndi.dns.timeout.initial", String.valueOf(timeoutMs));
        env.put("com.sun.jndi.dns.timeout.retries", "1");
        long start = System.nanoTime();
        DirContext ctx = null;
        try {
            ctx = new InitialDirContext(env);
            Attributes attrs = ctx.getAttributes(spec.host(), new String[] {type});
            Attribute attr = attrs.get(type);
            if (attr == null || attr.size() == 0) return ProbeResult.fail("dns", null, "sem resposta (NoAnswer)");
            List<String> values = new ArrayList<>();
            NamingEnumeration<?> all = attr.getAll();
            while (all.hasMore()) values.add(DiagnosticsService.dnsValue(type, String.valueOf(all.next())));
            double ms = elapsedMs(start);
            String expected = spec.dnsExpected() == null ? "" : spec.dnsExpected().strip();
            if (!expected.isEmpty() && !matchesExpected(type, values, expected)) {
                return ProbeResult.fail("dns", null, "valor esperado não encontrado");
            }
            return new ProbeResult(true, ms, "dns", null, null);
        } catch (NameNotFoundException e) {
            return ProbeResult.fail("dns", null, "domínio inexistente (NXDOMAIN)");
        } catch (NamingException e) {
            return ProbeResult.fail("dns", null, "falha na consulta DNS");
        } finally {
            if (ctx != null) {
                try {
                    ctx.close();
                } catch (NamingException ignored) {
                    // nada a fazer
                }
            }
        }
    }

    static boolean matchesExpected(String type, List<String> values, String expected) {
        String wanted = stripDot(expected.toLowerCase(Locale.ROOT));
        for (String value : values) {
            String got = stripDot(value.toLowerCase(Locale.ROOT));
            if ("TXT".equals(type) ? got.contains(wanted) : got.equals(wanted)) return true;
        }
        return false;
    }

    // ---- util ------------------------------------------------------------------------------------------

    private static String stripDot(String value) {
        return value.endsWith(".") ? value.substring(0, value.length() - 1) : value;
    }

    private static double elapsedMs(long startNanos) {
        return Stats.round((System.nanoTime() - startNanos) / 1_000_000.0, 2);
    }

    private static String shorten(String message, String fallback) {
        if (message == null || message.isBlank()) return fallback;
        return message.length() > 200 ? message.substring(0, 200) : message;
    }
}
