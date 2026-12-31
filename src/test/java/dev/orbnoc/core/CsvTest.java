package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class CsvTest {

    @Test
    void idaEVoltaComAspasSeparadorEFormula() {
        List<String> row = List.of("a;b", "diz \"oi\"", "=1+1", "");
        assertEquals(List.of(row), Csv.parse(Csv.line(row)));
    }

    @Test
    void aceitaVirgulaEIgnoraLinhasVazias() {
        assertEquals(List.of(List.of("name", "ip"), List.of("r", "10.0.0.1")), Csv.parse("name,ip\r\n\r\nr,10.0.0.1\n"));
    }
}
