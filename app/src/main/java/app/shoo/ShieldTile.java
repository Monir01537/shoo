package app.shoo;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The button in the pull-down panel. */
public final class ShieldTile extends TileService {
    @Override public void onStartListening() { show(ShieldService.isOn()); }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Override public void onClick() {
        if (ShieldService.isOn()) { ShieldService.stop(this); show(false); return; }
        if (VpnService.prepare(this) == null) { ShieldService.start(this); show(true); return; }
        Intent home = new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, home, PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(home);
    }

    private void show(boolean on) {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }
}
