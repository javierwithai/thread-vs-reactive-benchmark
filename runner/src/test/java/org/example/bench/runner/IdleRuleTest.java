package org.example.bench.runner;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdleRuleTest {

    @Test
    void idleOnceBothCountsStayTheSameForTheWindow() {
        IdleRule rule = new IdleRule(3);
        assertFalse(rule.idle(0, 100, 90));
        assertFalse(rule.idle(1, 100, 90));
        assertFalse(rule.idle(2, 100, 90));
        assertTrue(rule.idle(3, 100, 90));
    }

    @Test
    void theLimitGivesAWarning() {
        assertNull(IdleRule.giveUp(59.9, 60));
        String warning = IdleRule.giveUp(60, 60);
        assertTrue(warning.startsWith("WARNING:") && warning.contains("60 s"), warning);
    }

    @Test
    void aChangeInEitherCountOrAnUnknownCountRestartsTheWindow() {
        IdleRule rule = new IdleRule(2);
        assertFalse(rule.idle(0, 100, 90));
        assertFalse(rule.idle(1, 101, 90));
        assertFalse(rule.idle(2, 101, 91));
        assertFalse(rule.idle(3, 101, 91));
        assertFalse(rule.idle(4, -1, 91));
        assertFalse(rule.idle(5, 101, 91));
        assertFalse(rule.idle(6, 101, 91));
        assertTrue(rule.idle(7, 101, 91));
    }
}
