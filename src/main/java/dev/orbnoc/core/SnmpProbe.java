package dev.orbnoc.core;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

/** SNMP v2c: GET de sysUpTime.0 por UDP, sem bibliotecas. A comunidade chega aberta em {@code keyword}. */
public final class SnmpProbe {

    private static final byte[] SYS_UPTIME = {0x2b, 6, 1, 2, 1, 1, 3, 0};

    private SnmpProbe() {}

    public static ProbeResult run(ProbeSpec spec) {
        int port = spec.port() == null ? 161 : spec.port();
        String community = spec.keyword() == null ? "public" : spec.keyword();
        int id = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        byte[] request = request(community, id);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(new InetSocketAddress(spec.address(), port));
            socket.setSoTimeout((int) (spec.timeoutSeconds() * 1000));
            long start = System.nanoTime();
            socket.send(new DatagramPacket(request, request.length));
            DatagramPacket response = new DatagramPacket(new byte[2048], 2048);
            socket.receive(response);
            double ms = (System.nanoTime() - start) / 1_000_000.0;
            return valid(ByteBuffer.wrap(response.getData(), 0, response.getLength()), id)
                    ? new ProbeResult(true, ms, "snmp", port, null)
                    : ProbeResult.fail("snmp", port, "resposta SNMP inválida ou com erro");
        } catch (SocketTimeoutException e) {
            return ProbeResult.fail("snmp", port, "sem resposta SNMP (confira a comunidade e a porta)");
        } catch (Exception e) {
            return ProbeResult.fail("snmp", port, "falha na consulta SNMP");
        }
    }

    static byte[] request(String community, int id) {
        byte[] varbind = tlv(0x30, tlv(0x06, SYS_UPTIME), tlv(0x05));
        byte[] pdu = tlv(0xa0, integer(id), integer(0), integer(0), tlv(0x30, varbind));
        return tlv(0x30, integer(1), tlv(0x04, community.getBytes(StandardCharsets.UTF_8)), pdu);
    }

    /** Confere que é um GetResponse do nosso pedido, sem erro. Pacote truncado ou malformado é recusado. */
    static boolean valid(ByteBuffer in, int id) {
        try {
            if (enter(in) != 0x30) return false;
            skip(in); // versão
            skip(in); // comunidade
            if (enter(in) != 0xa2) return false;
            return readInt(in) == id && readInt(in) == 0;
        } catch (java.nio.BufferUnderflowException | IllegalArgumentException e) {
            return false;
        }
    }

    private static int enter(ByteBuffer in) {
        int tag = in.get() & 0xff;
        length(in);
        return tag;
    }

    private static void skip(ByteBuffer in) {
        in.get();
        int size = length(in);
        in.position(in.position() + size);
    }

    private static long readInt(ByteBuffer in) {
        in.get();
        int size = length(in);
        long value = 0;
        for (int i = 0; i < size; i++) value = value << 8 | (in.get() & 0xff);
        return value;
    }

    private static int length(ByteBuffer in) {
        int first = in.get() & 0xff;
        if (first < 128) return first;
        int value = 0;
        for (int i = 0; i < (first & 0x7f); i++) value = value << 8 | (in.get() & 0xff);
        return value;
    }

    private static byte[] integer(int value) {
        return tlv(0x02, java.math.BigInteger.valueOf(value).toByteArray());
    }

    /** Comprimentos aqui ficam abaixo de 65536 (a comunidade é limitada a 255). */
    private static byte[] tlv(int tag, byte[]... parts) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] part : parts) body.writeBytes(part);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int size = body.size();
        if (size > 255) {
            out.write(0x82);
            out.write(size >> 8);
        } else if (size > 127) {
            out.write(0x81);
        }
        out.write(size);
        out.writeBytes(body.toByteArray());
        return out.toByteArray();
    }
}
