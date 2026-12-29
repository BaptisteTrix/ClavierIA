package fr.baptiste.clavieria;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private Button update;
    private TextView status;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFitsSystemWindows(true);
        int p = (int) (24 * getResources().getDisplayMetrics().density);
        page.setPadding(p, p, p, p);

        Button enable = new Button(this);
        enable.setText("1. Activer ClavierIA");
        enable.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        page.addView(enable);

        Button choose = new Button(this);
        choose.setText("2. Choisir le clavier");
        choose.setOnClickListener(v ->
                ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker());
        page.addView(choose);

        EditText test = new EditText(this);
        test.setHint("3. Essaie ici");
        page.addView(test);

        update = new Button(this);
        update.setText("\u21BB Mettre à jour");
        update.setOnClickListener(v -> {
            update.setEnabled(false);
            status.setText("Recherche d'une mise à jour…");
            new Thread(() -> Updater.run(this, message -> runOnUiThread(() -> {
                status.setText(message);
                update.setEnabled(!message.startsWith("Téléchargement"));
            }))).start();
        });
        page.addView(update);

        status = new TextView(this);
        page.addView(status);

        TextView version = new TextView(this);
        try {
            version.setText("Version installée : "
                    + getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            version.setText("Version inconnue");
        }
        page.addView(version);

        setContentView(page);
    }

    /** Résultat de l'installation envoyé par Android. */
    @Override
    @SuppressWarnings("deprecation")
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!Updater.ACTION_STATUS.equals(intent.getAction())) return;
        update.setEnabled(true);
        int code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) startActivity(confirm);
        } else if (code != PackageInstaller.STATUS_SUCCESS) {
            status.setText("Installation impossible : "
                    + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    }
}
