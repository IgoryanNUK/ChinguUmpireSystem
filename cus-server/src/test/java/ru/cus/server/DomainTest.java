package ru.cus.server;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DomainTest {
    @Test void ranks() {
        assertEquals(20, TechnicalRank.values().length);
        assertEquals(TechnicalRank.BEGINNER.level(), TechnicalRank.GUP_10.level());
        assertTrue(TechnicalRank.BEGINNER.inRange(TechnicalRank.GUP_10, TechnicalRank.GUP_10));
        assertTrue(TechnicalRank.DAN_9.inRange(TechnicalRank.GUP_6, TechnicalRank.DAN_9));
        assertFalse(TechnicalRank.GUP_7.inRange(TechnicalRank.GUP_6, TechnicalRank.DAN_9));
    }
    @Test void passwords() {
        String h = Passwords.hash("Example-long-password");
        assertTrue(Passwords.verify("Example-long-password", h));
        assertFalse(Passwords.verify("wrong", h));
        assertFalse(Passwords.verify("Example-long-password", "broken"));
        assertNotEquals(h, Passwords.hash("Example-long-password"));
        assertNotEquals(Passwords.token(), Passwords.token());
    }
}
