package org.example.bench.runner;

import org.example.bench.model.CalibrationDetail;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalibrationDetailTest {

    private static CalibrationDetail detail(List<Double> bySecond, double cpu, double mockPause) {
        return new CalibrationDetail(15, bySecond.size(), 505, 520, 1500, 510, 1.2, bySecond, cpu, 1.5, 1.0, 20, 40, mockPause, 3);
    }

    @Test
    void namesTheLikelyCause() {
        List<Double> start = List.of(1400.0, 1200.0, 600.0, 520.0, 515.0, 510.0, 510.0, 512.0, 509.0, 511.0);
        List<Double> spread = List.of(600.0, 1200.0, 600.0, 520.0, 1300.0, 510.0, 510.0, 1250.0, 509.0, 511.0);
        assertTrue(detail(start, 40, 10).likelyCause(1149, 1000).contains("warming up"));
        assertTrue(detail(spread, 96, 10).likelyCause(1149, 1000).contains("CPU was 96% busy"));
        assertTrue(detail(spread, 40, 600).likelyCause(1149, 1000).contains("garbage collection"));
        assertTrue(detail(spread, 40, 10).likelyCause(1149, 1000).contains("not explained"));
        assertEquals(4, detail(spread, 40, 10).lines().size());
    }

    @Test
    void readsCpuTimeAsPrintedByPs() {
        assertEquals(520, CalibrationProbe.parsePsTime("0:00.52").toMillis());
        assertEquals(3_723_000, CalibrationProbe.parsePsTime("1:02:03").toMillis());
        assertEquals(86_460_000, CalibrationProbe.parsePsTime("1-0:01:00").toMillis());
        assertTrue(CalibrationProbe.parsePsTime("") == null);
    }

    @Test
    void readsPauseTimesFromTheGcLog() {
        assertEquals(5.123, CalibrationProbe.pauseMs("[1.234s][info][gc] GC(3) Pause Young (Normal) (G1 Evacuation Pause) 100M->20M(512M) 5.123ms"), 1e-9);
        assertEquals(0, CalibrationProbe.pauseMs("mock ready port=18001 delayMs=500"), 1e-9);
    }
}
