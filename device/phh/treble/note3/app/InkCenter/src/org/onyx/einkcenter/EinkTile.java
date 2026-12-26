package org.onyx.einkcenter.note3;

import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: open/toggle the floating E-ink Center panel. */
public class EinkTile extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile t = getQsTile();
        if (t != null) {
            String mode = EinkBackend.currentMode();
            t.setLabel("E-ink");
            if (Build.VERSION.SDK_INT >= 29) {
                t.setSubtitle(EinkBackend.modeLabel(mode));
            }
            t.setState(Tile.STATE_INACTIVE);
            t.updateTile();
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!EinkAccessibilityService.togglePanel(this)) {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivityAndCollapse(i);
            } catch (Throwable ignored) {}
        }
    }
}
