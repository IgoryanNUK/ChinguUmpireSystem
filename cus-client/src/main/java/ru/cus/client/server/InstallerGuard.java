package ru.cus.client.server;

import ru.cus.client.api.ServerHealthClient;

/** Invoked by the existing installation before updating/uninstalling, never force-stops a CUS server. */
public final class InstallerGuard {
    public static void main(String[] args) {
        try {
            new LocalServerManager(new ServerHealthClient()).prepareForMaintenance();
        } catch (Exception ex) {
            System.exit(1);
        }
    }
}
