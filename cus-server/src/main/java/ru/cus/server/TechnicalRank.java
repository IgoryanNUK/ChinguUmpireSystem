package ru.cus.server;

public enum TechnicalRank {
    BEGINNER(1), GUP_10(1), GUP_9(2), GUP_8(3), GUP_7(4), GUP_6(5),
    GUP_5(6), GUP_4(7), GUP_3(8), GUP_2(9), GUP_1(10),
    DAN_1(11), DAN_2(12), DAN_3(13), DAN_4(14), DAN_5(15), DAN_6(16), DAN_7(17), DAN_8(18), DAN_9(19);
    private final int level;
    TechnicalRank(int level) { this.level = level; }
    public int level() { return level; }
    public boolean inRange(TechnicalRank min, TechnicalRank max) { return level >= min.level && level <= max.level; }
}
