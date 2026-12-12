package dev.stone.solsmod;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

public class UpdatePreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        AutoUpdater.preLaunch();
    }
}
