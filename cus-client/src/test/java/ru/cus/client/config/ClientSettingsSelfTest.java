package ru.cus.client.config;

import java.util.UUID;
import java.util.prefs.Preferences;

public final class ClientSettingsSelfTest {
    public static void main(String[] args) throws Exception {
        check(InstallationMode.parse("full").supportsLocalServer());
        check(!InstallationMode.parse("CLIENT").supportsLocalServer());
        check(new ServerAddress("", 8080).display().equals("Адрес не задан"));
        check(new ServerAddress(" 192.168.1.10 ", 8080).display().equals("192.168.1.10:8080"));
        check(new ServerAddress("[::1]", 8080).display().equals("[::1]:8080"));
        check(new ServerAddress("cus-server.local", 443).configured());
        reject("http://localhost", 8080); reject("localhost:8080", 8080);
        reject("user@localhost", 8080); reject("localhost/path", 8080);
        reject("localhost", 0); reject("localhost", 65536); reject("[]", 8080);
        Preferences node = Preferences.userRoot().node("ru/cus/test/" + UUID.randomUUID());
        try {
            ClientSettings initial = new ClientSettings(node);
            check(!initial.remote().configured() && initial.discovery() && !initial.dark());
            check(!initial.endpoint(InstallationMode.CLIENT).configured());
            check(initial.endpoint(InstallationMode.FULL).display().equals("127.0.0.1:8080"));
            check(!initial.lastSuccessful().configured());
            initial.rememberSuccessful(new ServerAddress("192.168.1.10", 8080));
            initial.saveConnection(new ServerAddress("cus-server.local", 8081), false);
            initial.saveTheme(true);
            ClientSettings loaded = new ClientSettings(node);
            check(loaded.remote().equals(new ServerAddress("cus-server.local", 8081)));
            check(loaded.endpoint(InstallationMode.FULL).equals(loaded.remote()));
            check(loaded.lastSuccessful().display().equals("192.168.1.10:8080"));
            check(loaded.dark() && !loaded.discovery());
        } finally { node.removeNode(); Preferences.userRoot().flush(); }
        System.out.println("ClientSettingsSelfTest passed");
    }
    private static void reject(String host, int port) {
        try { new ServerAddress(host, port); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted invalid host or port: " + host + ":" + port);
    }
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
}
