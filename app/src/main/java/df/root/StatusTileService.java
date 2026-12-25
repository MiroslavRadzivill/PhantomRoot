package df.root;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import java.io.File;

/**
 * Read-only Quick Settings status tile showing root / Epoch Lease / autostart state.
 * Tapping always opens MainActivity and never launches the exploit.
 */
public class StatusTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile == null) return;

        Context deCtx = createDeviceProtectedStorageContext();
        boolean hookPresent = new File("/dev/df").exists();
        boolean paused = BootGuard.isPaused(deCtx);
        boolean epochMismatch = BootGuard.isEpochMismatch(deCtx);
        boolean bootEnabled = BootGuard.isBootReceiverEnabled(this);

        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_qs_root));
        tile.setLabel(getString(R.string.qs_tile_label));

        if (paused && epochMismatch) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.qs_tile_epoch_paused));
        } else if (paused) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.qs_tile_paused));
        } else if (hookPresent) {
            tile.setState(Tile.STATE_ACTIVE);
            setSubtitle(tile, getString(R.string.qs_tile_root_active));
        } else if (!bootEnabled) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.qs_tile_boot_off));
        } else {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.qs_tile_idle));
        }
        tile.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pi = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            startActivityAndCollapse(pi);
        } else {
            @SuppressWarnings("deprecation")
            Runnable launch = () -> startActivityAndCollapse(intent);
            launch.run();
        }
    }

    private static void setSubtitle(Tile tile, String text) {
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(text);
        }
    }
}
