package com.artem389.musicplayer.ui;

import android.app.Activity;
import android.app.ProgressDialog;
import android.widget.Toast;

import com.artem389.musicplayer.R;
import com.artem389.musicplayer.data.UpdateInfo;
import com.artem389.musicplayer.data.UpdateManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class UpdateFlow {
    private UpdateFlow() {
    }

    public static void show(Activity activity, UpdateInfo update) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        String notes = update.notes == null ? "" : update.notes.trim();
        if (notes.length() > 1200) {
            notes = notes.substring(0, 1200) + "…";
        }
        String message = activity.getString(
                R.string.update_available_message,
                update.version,
                notes
        );

        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_available_title)
                .setMessage(message)
                .setPositiveButton(R.string.update_now, (dialog, which) ->
                        startDownload(activity, update)
                )
                .setNegativeButton(R.string.update_later, null)
                .show();
    }

    private static void startDownload(Activity activity, UpdateInfo update) {
        ProgressDialog progress = new ProgressDialog(activity);
        progress.setTitle(R.string.update_available_title);
        progress.setMessage(activity.getString(R.string.update_downloading));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setIndeterminate(false);
        progress.setMax(100);
        progress.setCancelable(false);
        progress.show();

        UpdateManager manager = new UpdateManager(activity);
        manager.downloadAndInstall(activity, update, new UpdateManager.InstallListener() {
            @Override
            public void onProgress(int percent, String message) {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                progress.setProgress(percent);
                progress.setMessage(message);
            }

            @Override
            public void onInstalling() {
                dismiss(activity, progress);
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    Toast.makeText(activity, R.string.update_installing, Toast.LENGTH_SHORT)
                            .show();
                }
            }

            @Override
            public void onPermissionRequired() {
                dismiss(activity, progress);
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    Toast.makeText(activity, R.string.update_permission, Toast.LENGTH_LONG)
                            .show();
                }
            }

            @Override
            public void onError(String message) {
                dismiss(activity, progress);
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.update_error)
                        .setMessage(message)
                        .setPositiveButton(R.string.update_close, null)
                        .show();
            }
        });
    }

    private static void dismiss(Activity activity, ProgressDialog progress) {
        if (!activity.isFinishing() && !activity.isDestroyed() && progress.isShowing()) {
            progress.dismiss();
        }
    }
}
