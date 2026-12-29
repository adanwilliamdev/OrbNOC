package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;

class SnmpProbeTest {

    private static final int ID = 0x01020304;

    private static byte[] tlv(int tag, byte[]... parts) {
        var body = new ByteArrayOutputStream();
        for (byte[] p : parts) body.writeBytes(p);
        var out = new ByteArrayOutputStream();
        out.write(tag);
        if (body.size() > 255) {
            out.write(0x82);
            out.write(body.size() >> 8);
        } else if (body.size() > 127) {
            out.write(0x81);
        }
        out.write(body.size());
        out.writeBytes(body.toByteArray());
        return out.toByteArray();
    }

    private static byte[] integer(int v) {
        return tlv(0x02, java.math.BigInteger.valueOf(v).toByteArray());
    }

    private static byte[] response(int tag, int id, int error, int padding) {
        return tlv(0x30, integer(1), tlv(0x04, new byte[padding]),
                tlv(tag, integer(id), integer(error), integer(0), tlv(0x30)));
    }

    private static boolean valid(byte[] packet) {
        return SnmpProbe.valid(ByteBuffer.wrap(packet), ID);
    }

    @Test
    void aceitaRespostaCorretaInclusiveComComprimentoLongo() {
        assertTrue(valid(response(0xa2, ID, 0, 6)));
        assertTrue(valid(response(0xa2, ID, 0, 200)));
        assertTrue(valid(response(0xa2, ID, 0, 300)));
    }

    @Test
    void recusaErroIdAlheioEPduDeOutroTipo() {
        assertFalse(valid(response(0xa2, ID, 2, 6)));
        assertFalse(valid(response(0xa2, ID + 1, 0, 6)));
        assertFalse(valid(response(0xa0, ID, 0, 6)));
    }

    @Test
    void recusaPacotesTruncadosOuMalformadosSemLancar() {
        byte[] full = response(0xa2, ID, 0, 6);
        for (int size = 0; size < full.length - 8; size++) {
            assertFalse(SnmpProbe.valid(ByteBuffer.wrap(full, 0, size).slice(), ID), "tamanho " + size);
        }
        assertFalse(valid(new byte[] {0x30, 0x7f, 0x02, 0x7f, 0x00}));
        assertFalse(valid(new byte[] {0x30, (byte) 0x84, -1, -1, -1, -1, 0x02, (byte) 0x84, -1, -1, -1, -1}));
    }

    /** Agente falso em loopback: devolve o que {@code answer} montar para o id recebido. */
    private static ProbeResult probeAgainst(IntFunction<byte[]> answer, double timeout) throws Exception {
        try (var agent = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            Thread thread = Thread.ofVirtual().start(() -> {
                try {
                    var packet = new DatagramPacket(new byte[2048], 2048);
                    agent.receive(packet);
                    ByteBuffer in = ByteBuffer.wrap(packet.getData(), 0, packet.getLength());
                    byte[] data = packet.getData();
                    int at = 0;
                    while (at < in.limit() && (data[at] & 0xff) != 0xa0) at++;
                    // a0 <len> 02 <n> <id...>
                    int size = data[at + 3];
                    int id = 0;
                    for (int i = 0; i < size; i++) id = id << 8 | (data[at + 4 + i] & 0xff);
                    byte[] out = answer.apply(id);
                    if (out != null) agent.send(new DatagramPacket(out, out.length, packet.getSocketAddress()));
                } catch (Exception ignored) {
                    // socket fechado ao fim do teste
                }
            });
            ProbeResult result = SnmpProbe.run(new ProbeSpec("snmp", "localhost",
                    agent.getLocalAddress().getHostAddress(), agent.getLocalPort(),
                    null, null, "segredo", null, null, timeout));
            thread.interrupt();
            return result;
        }
    }

    @Test
    void conversaComAgenteEDistingueFalhas() throws Exception {
        assertTrue(probeAgainst(id -> response(0xa2, id, 0, 7), 2).ok());
        assertEquals("resposta SNMP inválida ou com erro",
                probeAgainst(id -> new byte[] {0x30, 0x10, 0x02}, 2).error());
        assertTrue(probeAgainst(id -> null, 0.3).error().startsWith("sem resposta SNMP"));
    }
}
