package org.onyx.einkcenter.note3;

import android.content.Intent;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** Quick Settings tile: toggle portrait / landscape (no accelerometer on Note 3). */
public class RotateTile extends TileService {
    private boolean isLandscape(int r) {
        return r == 1 || r == 3;
    }

    private void updateTile(Tile t, boolean land) {
        if (t == null) return;
        t.setLabel("Rotate");
        t.setState(land ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        int r = 0;
        try {
            r = Settings.System.getInt(getContentResolver(), Settings.System.USER_ROTATION, 0);
        } catch (Throwable ignored) {}
        updateTile(getQsTile(), isLandscape(r));
    }

    @Override
    public void onClick() {
        super.onClick();
        int r = 0;
        try {
            r = Settings.System.getInt(getContentResolver(), Settings.System.USER_ROTATION, 0);
        } catch (Throwable ignored) {}
        boolean land = isLandscape(r);
        int next = land ? 0 : 1;
        boolean ok = false;
        try {
            Settings.System.putInt(getContentResolver(),
                    Settings.System.ACCELEROMETER_ROTATION, 0);
            Settings.System.putInt(getContentResolver(),
                    Settings.System.USER_ROTATION, next);
            ok = true;
        } catch (Throwable ignored) {}
        if (!ok) {
            try {
                sendBroadcast(new Intent("org.b1051c.einkui.TOGGLE_ROTATION")
                        .setPackage("com.android.systemui"));
            } catch (Throwable ignored) {}
        }
        try {
            Toast.makeText(this, next == 1 ? "Landscape" : "Portrait", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
        updateTile(getQsTile(), next == 1);
    }
}
