package ru.cus.client.config;

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/** Only non-secret, per-user preferences. Installation mode is deliberately not stored here. */
public final class ClientSettings {
    private final Preferences preferences;
    private ServerAddress remote;
    private ServerAddress lastSuccessful;
    private boolean dark;
    private boolean discovery;

    public ClientSettings() {
        this(Preferences.userRoot().node("ru/cus/client"));
    }

    ClientSettings(Preferences preferences) {
        this.preferences = preferences;
        try {
            remote = new ServerAddress(preferences.get("server.host", ""),
                    preferences.getInt("server.port", ServerAddress.DEFAULT_PORT));
        } catch (IllegalArgumentException ex) {
            remote = new ServerAddress("", ServerAddress.DEFAULT_PORT);
        }
        try {
            lastSuccessful = new ServerAddress(preferences.get("server.lastSuccessful.host", ""),
                    preferences.getInt("server.lastSuccessful.port", ServerAddress.DEFAULT_PORT));
        } catch (IllegalArgumentException ex) {
            lastSuccessful = new ServerAddress("", ServerAddress.DEFAULT_PORT);
        }
        dark = preferences.getBoolean("theme.dark", false);
        discovery = preferences.getBoolean("server.discovery", true);
    }

    public ServerAddress remote() { return remote; }
    public ServerAddress lastSuccessful() { return lastSuccessful; }

    /** Use the chosen address; never silently switch to a different server after a failure. */
    public ServerAddress endpoint(InstallationMode mode) {
        if (remote.configured()) return remote;
        return mode.supportsLocalServer() ? new ServerAddress("127.0.0.1", ServerAddress.DEFAULT_PORT) : remote;
    }

    public void rememberSuccessful(ServerAddress address) throws BackingStoreException {
        if (!address.configured() || address.equals(lastSuccessful)) return;
        preferences.put("server.lastSuccessful.host", address.host());
        preferences.putInt("server.lastSuccessful.port", address.port());
        preferences.flush();
        lastSuccessful = address;
    }

    public boolean dark() { return dark; }
    public boolean discovery() { return discovery; }
    public boolean bundledDatabase() { return preferences.getBoolean("server.local.bundledDatabase", true); }
    public void saveBundledDatabase(boolean value) throws BackingStoreException {
        preferences.putBoolean("server.local.bundledDatabase", value);
        preferences.flush();
    }

    public void saveConnection(ServerAddress address, boolean autoDiscovery) throws BackingStoreException {
        preferences.put("server.host", address.host());
        preferences.putInt("server.port", address.port());
        preferences.putBoolean("server.discovery", autoDiscovery);
        preferences.flush();
        remote = address;
        discovery = autoDiscovery;
    }

    public void saveTheme(boolean value) throws BackingStoreException {
        preferences.putBoolean("theme.dark", value);
        preferences.flush();
        dark = value;
    }
}
