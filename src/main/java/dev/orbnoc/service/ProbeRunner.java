package dev.orbnoc.service;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.core.HostRejectedException;
import dev.orbnoc.core.ProbeResult;
import dev.orbnoc.core.ProbeSpec;
import dev.orbnoc.core.Prober;
import dev.orbnoc.core.ServiceProbes;
import dev.orbnoc.core.SnmpCommunity;
import dev.orbnoc.domain.Device;
import org.springframework.stereotype.Component;

/**
 * Ponto único que transforma a configuração de um monitor numa sonda: valida e resolve o alvo
 * conforme o papel do dono ({@link TargetPolicy}) e escolhe entre as sondas de rede ({@link Prober}:
 * icmp, tcp) e as de serviço ({@link ServiceProbes}: http, https, ssl, dns). Usado pelo monitor e
 * pela checagem manual, para os dois se comportarem igual.
 */
@Component
public class ProbeRunner {

    /** O que é preciso para sondar; independe de onde os dados vieram (linha do banco ou entidade). */
    public record Target(
            String host,
            String type,
            Integer port,
            String path,
            String expectedStatus,
            String keyword,
            String dnsRecordType,
            String dnsExpected) {

        public static Target of(Device d) {
            return new Target(
                    d.getIp(), d.getCheckType(), d.getPort(), d.getHttpPath(), d.getExpectedStatus(), d.getKeyword(),
                    d.getDnsRecordType(), d.getDnsExpected());
        }
    }

    /** Serviços web e TLS precisam de mais folga que um ping para conectar, negociar TLS e ler a resposta. */
    private static final double SERVICE_MIN_TIMEOUT_SECONDS = 5.0;

    private final Prober prober;
    private final TargetPolicy policy;
    private final OrbNocProperties props;

    private final SnmpCommunity communities;

    public ProbeRunner(Prober prober, TargetPolicy policy, OrbNocProperties props, SnmpCommunity communities) {
        this.communities = communities;
        this.prober = prober;
        this.policy = policy;
        this.props = props;
    }

    /** Nunca lança por alvo proibido: devolve uma falha com o motivo (a política de alvos vale em toda sonda). */
    public ProbeResult run(Target target, boolean ownerAdmin) {
        try {
            if (!ProbeSpec.isAdvanced(target.type())) {
                String address = policy.resolve(target.host(), ownerAdmin).get(0);
                return prober.probe(address, target.type(), target.port());
            }
            // DNS vigia um nome, não um endereço alcançável: não há conexão a validar.
            String address = "dns".equals(target.type()) ? null : policy.resolve(target.host(), ownerAdmin).get(0);
            double timeout = Math.max(props.probeTimeoutSeconds(), SERVICE_MIN_TIMEOUT_SECONDS);
            String keyword = target.keyword();
            if ("snmp".equals(target.type())) {
                keyword = communities.open(keyword);
                // Sem isto a sonda tentaria "public" no lugar da comunidade configurada.
                if (keyword == null && target.keyword() != null) {
                    return ProbeResult.fail("snmp", target.port(), "Comunidade SNMP ilegível: grave-a novamente");
                }
            }
            return ServiceProbes.run(new ProbeSpec(
                    target.type(), target.host(), address, target.port(), target.path(), target.expectedStatus(),
                    keyword, target.dnsRecordType(), target.dnsExpected(), timeout));
        } catch (HostRejectedException e) {
            return ProbeResult.fail(target.type(), target.port(), e.getMessage());
        }
    }
}
