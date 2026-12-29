package dev.orbnoc.web.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.orbnoc.domain.Device;
import dev.orbnoc.web.api.Dto;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeviceGroupsTest {

    private static Dto.DeviceOut device(String group, String status) {
        Device d = new Device();
        d.setName("n");
        d.setIp("h");
        d.setGroupName(group);
        d.setStatus(status);
        return Dto.DeviceOut.from(d);
    }

    @Test
    void totaisPorGrupoComSemGrupoPorUltimo() {
        var all = List.of(device("Filial SP", "online"), device("Filial SP", "offline"), device(null, "unknown"),
                device("alfa", "online"));
        var groups = DeviceQuery.groups(all);
        assertEquals(List.of("alfa", "Filial SP", "Sem grupo"), groups.stream().map(DeviceQuery.GroupStats::label).toList());
        assertEquals(1, groups.get(1).offline());
        assertEquals(1, DeviceQuery.inGroup(all, DeviceQuery.NO_GROUP).size());
        assertEquals(4, DeviceQuery.inGroup(all, "").size());
    }

    @Test
    void semNenhumGrupoNaoHaFiltro() {
        assertTrue(DeviceQuery.groups(List.of(device(null, "online"))).isEmpty());
    }

    @Test
    void urlCodificaONomeDoGrupo() {
        assertEquals("/?grupo=P%26D+1", ViewHelper.buildUrl("", "all", "", "", "name", "asc", "P&D 1"));
    }
}
