package com.artem389.musicplayer.data;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import com.artem389.musicplayer.BuildConfig;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class UpdateManager {
    public interface CheckListener {
        void onResult(UpdateInfo update, String error);
    }

    public interface InstallListener {
        void onProgress(int percent, String message);

        void onInstalling();

        void onPermissionRequired();

        void onError(String message);
    }

    private static final String API_URL =
            "https://api.github.com/repos/Artem389/MusicPlayer/releases/latest";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;

    private final android.content.Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public UpdateManager(android.content.Context context) {
        this.context = context.getApplicationContext();
    }

    public void checkForUpdate(CheckListener listener) {
        executor.execute(() -> {
            try {
                UpdateInfo update = fetchUpdate();
                mainHandler.post(() -> listener.onResult(update, null));
            } catch (Exception exception) {
                mainHandler.post(() -> listener.onResult(null, message(exception)));
            }
        });
    }

    public void downloadAndInstall(Activity activity, UpdateInfo update, InstallListener listener) {
        executor.execute(() -> {
            try {
                File apk = download(update, listener);
                mainHandler.post(() -> install(activity, apk, listener));
            } catch (Exception exception) {
                mainHandler.post(() -> listener.onError(message(exception)));
            }
        });
    }

    private UpdateInfo fetchUpdate() throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(API_URL).openConnection();
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent",
                "MusicPlayer/" + BuildConfig.VERSION_NAME
                        + " (https://github.com/Artem389/MusicPlayer)");
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        try {
            int code = connection.getResponseCode();
            if (code == 404) {
                return null;
            }
            if (code != 200) {
                throw new IOException("GitHub вернул HTTP " + code);
            }
            String json = readAll(connection.getInputStream());
            JSONObject root = new JSONObject(json);
            String tag = root.optString("tag_name", "");
            String version = versionFromTag(tag);
            if (version.isEmpty() || compareVersions(version, BuildConfig.VERSION_NAME) <= 0) {
                return null;
            }

            JSONArray assets = root.optJSONArray("assets");
            if (assets == null) {
                return null;
            }
            JSONObject apkAsset = null;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset != null && asset.optString("name", "").toLowerCase(Locale.ROOT)
                        .endsWith(".apk")) {
                    apkAsset = asset;
                    break;
                }
            }
            if (apkAsset == null) {
                return null;
            }

            UpdateInfo update = new UpdateInfo();
            update.version = version;
            update.tag = tag;
            update.downloadUrl = apkAsset.optString("browser_download_url", "");
            update.digest = apkAsset.optString("digest", "");
            update.notes = root.optString("body", "");
            update.releaseUrl = root.optString("html_url", "");
            if (update.downloadUrl.isEmpty()) {
                return null;
            }
            return update;
        } finally {
            connection.disconnect();
        }
    }

    private File download(UpdateInfo update, InstallListener listener) throws Exception {
        File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) {
            dir = new File(context.getCacheDir(), "updates");
        }
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Не удалось создать папку обновлений");
        }
        File apk = new File(dir, "MusicPlayer-" + update.version + ".apk");

        HttpURLConnection connection =
                (HttpURLConnection) new URL(update.downloadUrl).openConnection();
        connection.setRequestProperty("User-Agent",
                "MusicPlayer/" + BuildConfig.VERSION_NAME
                        + " (https://github.com/Artem389/MusicPlayer)");
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        try {
            int code = connection.getResponseCode();
            if (code != 200) {
                throw new IOException("Не удалось скачать обновление: HTTP " + code);
            }
            long total = connection.getContentLengthLong();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(apk)) {
                byte[] buffer = new byte[16 * 1024];
                int read;
                long downloaded = 0;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    downloaded += read;
                    int percent = total > 0
                            ? (int) Math.min(100, downloaded * 100 / total)
                            : 0;
                    mainHandler.post(() -> listener.onProgress(percent, "Скачивание обновления"));
                }
            }
            if (update.digest != null && update.digest.startsWith("sha256:")) {
                String actual = toHex(digest.digest());
                String expected = update.digest.substring("sha256:".length());
                if (!actual.equalsIgnoreCase(expected)) {
                    //noinspection ResultOfMethodCallIgnored
                    apk.delete();
                    throw new IOException("Контрольная сумма обновления не совпала");
                }
            }
        } finally {
            connection.disconnect();
        }
        return apk;
    }

    private void install(Activity activity, File apk, InstallListener listener) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())
            );
            activity.startActivity(settings);
            listener.onPermissionRequired();
            return;
        }

        Uri apkUri = FileProvider.getUriForFile(
                activity,
                BuildConfig.APPLICATION_ID + ".fileprovider",
                apk
        );
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(apkUri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(install);
        listener.onInstalling();
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        }
    }

    private static String versionFromTag(String tag) {
        if (tag == null) {
            return "";
        }
        return tag.trim().replaceFirst("^[vV]", "");
    }

    public static int compareVersions(String left, String right) {
        String[] leftParts = left.replaceFirst("^[vV]", "").split("\\.");
        String[] rightParts = right.replaceFirst("^[vV]", "").split("\\.");
        int length = Math.max(leftParts.length, rightParts.length);
        for (int i = 0; i < length; i++) {
            int leftValue = parsePart(i < leftParts.length ? leftParts[i] : "0");
            int rightValue = parsePart(i < rightParts.length ? rightParts[i] : "0");
            if (leftValue != rightValue) {
                return Integer.compare(leftValue, rightValue);
            }
        }
        return 0;
    }

    private static int parsePart(String part) {
        String digits = part.replaceAll("[^0-9].*$", "");
        if (digits.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            builder.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        return builder.toString();
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
                ? "Не удалось проверить обновления"
                : text;
    }
}
