package ru.cus.server;
public class Verify {
    public static void main(String[] args) {
        if (TechnicalRank.values().length != 20 || !TechnicalRank.BEGINNER.inRange(TechnicalRank.GUP_10, TechnicalRank.GUP_10)
                || !TechnicalRank.DAN_9.inRange(TechnicalRank.GUP_6, TechnicalRank.DAN_9)
                || TechnicalRank.GUP_7.inRange(TechnicalRank.GUP_6, TechnicalRank.DAN_9)) throw new AssertionError("ranks");
        String p = "test-long-password"; String h = Passwords.hash(p);
        if (!Passwords.verify(p, h) || Passwords.verify("wrong", h) || Passwords.verify(p, "broken") || h.equals(Passwords.hash(p))) throw new AssertionError("passwords");
        String t = Passwords.token(); if (t.equals(Passwords.token()) || Passwords.tokenHash(t).length != 32) throw new AssertionError("tokens");
        System.out.println("PASS: rank boundaries, PBKDF2 password checks, salt and tokens");
    }
}
