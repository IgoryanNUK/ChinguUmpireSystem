package ru.cus.hardware;

import java.util.Optional;

/** Text protocol of CUS_Controller 0.1. No UI or scoring dependencies. */
public final class CusProtocol {
    private CusProtocol() {}
    public enum PortState { UNKNOWN, CONNECTED, DISCONNECTED, DISABLED }
    public enum Side { RED, BLUE }
    public sealed interface Event permits Ready, Status, Press {}
    public record Ready() implements Event {}
    public record Status(int judge, PortState state, long millis) implements Event {}
    public record Press(int judge, Side side, long millis) implements Event {}

    public static Optional<Event> parse(String line) {
        if (line == null || line.length() > 200) return Optional.empty();
        String[] p = line.strip().split(",", -1);
        try {
            if (p.length == 3 && p[0].equals("READY") && p[1].equals("CUS") && p[2].equals("0.1")) return Optional.of(new Ready());
            if (p.length < 3) return Optional.empty();
            int judge = Integer.parseInt(p[1]);
            if (judge < 1 || judge > 5) return Optional.empty();
            long time = Long.parseLong(p[p.length-1]);
            if (time < 0 || time > 0xffffffffL) return Optional.empty();
            return switch (p[0]) {
                case "CONNECT" -> p.length == 3 ? Optional.of(new Status(judge, PortState.CONNECTED,time)) : Optional.empty();
                case "DISCONNECT" -> p.length == 3 ? Optional.of(new Status(judge, PortState.DISCONNECTED,time)) : Optional.empty();
                case "STATUS" -> p.length == 4 ? Optional.of(new Status(judge, PortState.valueOf(p[2]),time)) : Optional.empty();
                case "PRESS" -> p.length == 4 ? Optional.of(new Press(judge,Side.valueOf(p[2]),time)) : Optional.empty();
                default -> Optional.empty();
            };
        } catch (IllegalArgumentException ex) { return Optional.empty(); }
    }
}
