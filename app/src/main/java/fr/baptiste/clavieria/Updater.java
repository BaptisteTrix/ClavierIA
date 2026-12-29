package fr.baptiste.clavieria;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.Consumer;

/** Installe la dernière version publiée dans les Releases GitHub du projet. */
class Updater {
    static final String ACTION_STATUS = "fr.baptiste.clavieria.INSTALL_STATUS";
    private static final String LATEST =
            "https://api.github.com/repos/BaptisteTrix/ClavierIA/releases/latest";

    /** À appeler hors du thread principal. */
    static void run(Activity activity, Consumer<String> status) {
        try {
            HttpURLConnection c = open(LATEST);
            if (c.getResponseCode() == 404) {
                status.accept("Aucune version publiée pour le moment.");
                return;
            }
            JSONObject release = new JSONObject(read(c));
            int latest = Integer.parseInt(release.getString("tag_name").substring(1));
            int installed = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionCode;
            if (latest <= installed) {
                status.accept("L'application est à jour (version " + installed + ").");
                return;
            }
            JSONArray assets = release.getJSONArray("assets");
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                if (asset.getString("name").equals("ClavierIA.apk")) {
                    status.accept("Téléchargement de la version " + latest + "…");
                    install(activity, asset.getString("browser_download_url"));
                    return;
                }
            }
            status.accept("APK introuvable dans la dernière version.");
        } catch (Exception e) {
            status.accept("Échec de la mise à jour : " + e.getMessage());
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        return c;
    }

    private static String read(HttpURLConnection c) throws IOException {
        if (c.getResponseCode() != 200) throw new IOException("GitHub " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out);
            return out.toString("UTF-8");
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
    }

    private static void install(Activity activity, String url) throws IOException {
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            HttpURLConnection c = open(url);
            if (c.getResponseCode() != 200) throw new IOException("GitHub " + c.getResponseCode());
            try (InputStream in = c.getInputStream();
                 OutputStream out = session.openWrite("ClavierIA.apk", 0, -1)) {
                copy(in, out);
                session.fsync(out);
            }
            Intent result = new Intent(activity, MainActivity.class).setAction(ACTION_STATUS);
            // 0x02000000 = FLAG_MUTABLE : Android ajoute le résultat à l'intent.
            PendingIntent pending = PendingIntent.getActivity(activity, id, result,
                    PendingIntent.FLAG_UPDATE_CURRENT | 0x02000000);
            session.commit(pending.getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }
}
