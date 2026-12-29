package fr.baptiste.clavieria;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;

import java.util.ArrayList;
import java.util.List;

/** Clavier style iPhone dessiné d'un seul bloc : barre d'outils collée aux touches. */
class KeyboardView extends View {
    private static final int LETTERS = 0, SYMBOLS = 1, EMOJIS = 2, PANEL = 3, EDIT = 4;
    private static final float TOOLBAR_DP = 44, ROW_DP = 54;

    private static final String[] LANGUAGES = {"English", "Français", "Русский"};
    private static final String[][] ROWS = {
            {"q w e r t y u i o p", "a s d f g h j k l", "z x c v b n m"},
            {"a z e r t y u i o p", "q s d f g h j k l m", "w x c v b n '"},
            {"й ц у к е н г ш щ з х", "ф ы в а п р о л д ж э", "я ч с м и т ь б ю"}};
    /** Caractères obtenus par un appui long. */
    private static final String[][] LONG = {
            {"1 2 3 4 5 6 7 8 9 0", "@ # $ _ & - + ( )", "* \" ' : ; ! ?"},
            {"à 2 é 4 5 6 ù î ô 0", "@ # $ _ & - + ( ) %", "* \" ç : ; ! è"},
            {"1 2 3 4 ё 6 7 8 9 0 -", "@ # $ _ & - + ( ) / \"", "* ' : ; ! ? ъ , ."}};

    private static final String[] THEMES = {"Auto", "Clair", "Sombre"};
    private static final String[] FONTS = {"Normale", "Serif", "Mono"};
    private static final String[] SIZES = {"Petit", "Normal", "Grand"};
    private static final String[] HANDS = {"Non", "Gauche", "Droite"};
    private static final String[] TILES = {"theme", "font", "edit", "lang",
            "numbers", "sound", "vibration", "hand",
            "height", "textsize", "symbols", "settings"};

    private static final class Key {
        final String id, label, alt;
        final float x, width; // en fraction de la largeur du clavier
        final int row;        // -1 : barre d'outils
        final RectF box = new RectF();

        Key(String id, String label, String alt, float x, float width, int row) {
            this.id = id;
            this.label = label;
            this.alt = alt;
            this.x = x;
            this.width = width;
            this.row = row;
        }
    }

    private final ClavierService service;
    private final SharedPreferences prefs;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Key> keys = new ArrayList<>();
    private final float dp;
    private int page = LETTERS;
    private int bottomInset;
    private boolean shift, capsLock;
    private long lastShiftTap;
    private Key pressed;
    private int pointer = -1;
    private boolean longPressed;

    private final Runnable longPress = this::onLongPress;
    private final Runnable repeat = this::onRepeat;

    KeyboardView(ClavierService service) {
        super(service);
        this.service = service;
        prefs = service.getSharedPreferences("clavier", Context.MODE_PRIVATE);
        dp = getResources().getDisplayMetrics().density;
        setHapticFeedbackEnabled(true);
        build();
    }

    private int pref(String name, int fallback) {
        return prefs.getInt(name, fallback);
    }

    private void cycle(String name, int fallback, int count) {
        prefs.edit().putInt(name, (pref(name, fallback) + 1) % count).apply();
    }

    boolean isDark() {
        int theme = pref("theme", 0);
        if (theme != 0) return theme == 2;
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    int background() {
        return isDark() ? 0xFF2B2B2D : 0xFFD1D4DA;
    }

    private boolean numberRow() {
        return pref("numbers", 0) == 1;
    }

    private float rowHeight() {
        return ROW_DP * (0.88f + 0.12f * pref("height", 1)) * dp;
    }

    private int rowCount() {
        return page == LETTERS && numberRow() ? 5 : 4;
    }

    /** La hauteur reste la même sur toutes les pages. */
    private float keysHeight() {
        return (numberRow() ? 5 : 4) * rowHeight();
    }

    void reset(boolean numeric) {
        release();
        page = numeric ? SYMBOLS : LETTERS;
        shift = false;
        capsLock = false;
        build();
    }

    void setAutoShift(boolean on) {
        if (!capsLock && shift != on) {
            shift = on;
            invalidate();
        }
    }

    private void add(String id, String label, String alt, float x, float width, int row) {
        keys.add(new Key(id, label, alt, x, width, row));
    }

    /** Rangée de caractères centrée ; la largeur d'une touche vaut 1/columns. */
    private void chars(int row, int columns, String chars, String alts) {
        String[] c = chars.split(" ");
        String[] a = alts == null ? null : alts.split(" ");
        float width = 1f / columns;
        float x = (1 - c.length * width) / 2;
        for (int i = 0; i < c.length; i++) {
            add("char", c[i], a == null ? null : a[i], x + i * width, width, row);
        }
    }

    private void build() {
        keys.clear();
        add("panel", page == PANEL ? "←" : "⊞", null, 0, .2f, -1);
        add("paste", "📋", null, .2f, .2f, -1);
        add("voice", "🎤", null, .4f, .2f, -1);
        add("edit", "⌶", null, .6f, .2f, -1);
        add("switch", "🌐", null, .8f, .2f, -1);

        if (page == LETTERS) {
            int lang = pref("lang", 0);
            int columns = ROWS[lang][0].split(" ").length;
            int offset = 0;
            if (numberRow()) {
                chars(0, 10, "1 2 3 4 5 6 7 8 9 0", null);
                offset = 1;
            }
            chars(offset, columns, ROWS[lang][0], LONG[lang][0]);
            chars(offset + 1, columns, ROWS[lang][1], LONG[lang][1]);
            chars(offset + 2, columns, ROWS[lang][2], LONG[lang][2]);
            float side = (1 - ROWS[lang][2].split(" ").length / (float) columns) / 2 - .012f;
            add("shift", "⇧", null, 0, side, offset + 2);
            add("delete", "⌫", null, 1 - side, side, offset + 2);
            bottom(offset + 3, "123");
        } else if (page == SYMBOLS) {
            chars(0, 10, "1 2 3 4 5 6 7 8 9 0", null);
            chars(1, 10, "- / : ; ( ) € & @ \"", null);
            chars(2, 10, ". , ? ! ' # %", null);
            add("delete", "⌫", null, .86f, .14f, 2);
            add("char", "=", null, 0, .14f, 2);
            bottom(3, "ABC");
        } else if (page == EMOJIS) {
            chars(0, 8, "😀 😂 🤣 😊 😍 😘 😎 🤔", null);
            chars(1, 8, "😅 😉 😢 😭 😡 😱 😴 🙄", null);
            chars(2, 8, "👍 👎 👏 🙏 🔥 ✨ 🎉", null);
            add("delete", "⌫", null, .875f, .125f, 2);
            bottom(3, "ABC");
        } else if (page == EDIT) {
            add("all", "Tout sélectionner", null, 0, .5f, 0);
            add("cut", "Couper", null, .5f, .5f, 0);
            add("copy", "Copier", null, 0, .5f, 1);
            add("paste", "Coller", null, .5f, .5f, 1);
            add("left", "←", null, 0, .25f, 2);
            add("up", "↑", null, .25f, .25f, 2);
            add("down", "↓", null, .5f, .25f, 2);
            add("right", "→", null, .75f, .25f, 2);
            add("abc", "ABC", null, 0, .5f, 3);
            add("delete", "⌫", null, .5f, .5f, 3);
        } else {
            String[] labels = {
                    "Thème|" + THEMES[pref("theme", 0)], "Police|" + FONTS[pref("font", 0)],
                    "Édition|⌶", "Langue|" + LANGUAGES[pref("lang", 0)],
                    "Chiffres|" + (numberRow() ? "Oui" : "Non"),
                    "Son|" + (pref("sound", 0) == 1 ? "Oui" : "Non"),
                    "Vibration|" + (pref("vibration", 1) == 1 ? "Oui" : "Non"),
                    "Une main|" + HANDS[pref("hand", 0)],
                    "Hauteur|" + SIZES[pref("height", 1)], "Texte|" + SIZES[pref("textsize", 1)],
                    "Symboles|@", "Réglages|⚙"};
            for (int i = 0; i < TILES.length; i++) {
                String[] parts = labels[i].split("\\|");
                add(TILES[i], parts[0], parts[1], (i % 4) * .25f, .25f, i / 4);
            }
        }
        place();
        requestLayout();
        invalidate();
    }

    private void bottom(int row, String mode) {
        add(mode.equals("123") ? "symbols" : "abc", mode, null, 0, .13f, row);
        add("emoji", "☺", null, .13f, .12f, row);
        add("space", LANGUAGES[pref("lang", 0)], null, .25f, .5f, row);
        add("enter", "↵", null, .75f, .25f, row);
    }

    private void place() {
        int hand = page == PANEL ? 0 : pref("hand", 0);
        float width = getWidth() * (hand == 0 ? 1 : .82f);
        float left = hand == 2 ? getWidth() - width : 0;
        float top = TOOLBAR_DP * dp;
        float height = page == PANEL ? keysHeight() / 3 : keysHeight() / rowCount();
        for (Key k : keys) {
            if (k.row < 0) {
                k.box.set(k.x * getWidth(), 0, (k.x + k.width) * getWidth(), top);
            } else {
                k.box.set(left + k.x * width, top + k.row * height,
                        left + (k.x + k.width) * width, top + (k.row + 1) * height);
            }
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int height = Math.round(TOOLBAR_DP * dp + keysHeight()) + bottomInset;
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        place();
    }

    /** Laisse la place à la barre de navigation d'Android. */
    @Override
    @SuppressWarnings("deprecation")
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        int bottom = insets.getSystemWindowInsetBottom();
        if (bottom != bottomInset) {
            bottomInset = bottom;
            requestLayout();
        }
        return insets;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        boolean dark = isDark();
        int text = dark ? 0xFFFFFFFF : 0xFF000000;
        int plain = dark ? 0xFF6B6B6D : 0xFFFFFFFF;
        int special = dark ? 0xFF464648 : 0xFFABB0BC;
        Typeface[] fonts = {Typeface.DEFAULT, Typeface.SERIF, Typeface.MONOSPACE};
        float scale = 0.88f + 0.12f * pref("textsize", 1);
        canvas.drawColor(background());
        paint.setTypeface(fonts[pref("font", 0)]);

        for (Key k : keys) {
            if (k.row < 0) {
                draw(canvas, k.label, k.box.centerX(), k.box.centerY(), 21, text);
                continue;
            }
            boolean character = k.id.equals("char");
            boolean light = character || k.id.equals("space") || page == PANEL;
            int fill = light ? plain : special;
            if (k.id.equals("shift") && shift) fill = 0xFFFFFFFF;
            if (k.id.equals("enter")) fill = 0xFF007AFF;
            if (k == pressed) fill = light ? special : plain;
            float l = k.box.left + 3 * dp, t = k.box.top + 5 * dp;
            float r = k.box.right - 3 * dp, b = k.box.bottom - 5 * dp;
            paint.setColor(dark ? 0xFF141414 : 0xFF888B92); // ombre sous la touche
            canvas.drawRoundRect(l, t + dp, r, b + dp, 6 * dp, 6 * dp, paint);
            paint.setColor(fill);
            canvas.drawRoundRect(l, t, r, b, 6 * dp, 6 * dp, paint);

            if (page == PANEL) {
                draw(canvas, k.label, k.box.centerX(), k.box.centerY() - 11 * dp, 13, text);
                draw(canvas, k.alt, k.box.centerX(), k.box.centerY() + 11 * dp, 15, 0xFF007AFF);
                continue;
            }
            String label = character && shift && page == LETTERS ? k.label.toUpperCase() : k.label;
            float size = character ? 24 * scale : label.length() > 2 ? 16 : 22;
            int color = k.id.equals("enter") ? 0xFFFFFFFF
                    : k.id.equals("shift") && shift ? 0xFF000000 : text;
            draw(canvas, k.id.equals("shift") && capsLock ? "⇪" : label,
                    k.box.centerX(), k.box.centerY(), size, color);
        }

        // Aperçu agrandi au-dessus de la touche, comme sur iPhone.
        if (pressed != null && pressed.row >= 0 && pressed.id.equals("char")) {
            String label = longPressed && pressed.alt != null ? pressed.alt
                    : shift && page == LETTERS ? pressed.label.toUpperCase() : pressed.label;
            float x = pressed.box.centerX(), y = pressed.box.top - 14 * dp;
            paint.setColor(plain);
            paint.setShadowLayer(5 * dp, 0, dp, 0x66000000);
            canvas.drawRoundRect(x - 26 * dp, y - 26 * dp, x + 26 * dp, y + 22 * dp,
                    9 * dp, 9 * dp, paint);
            paint.clearShadowLayer();
            draw(canvas, label, x, y - 2 * dp, 32, text);
        }

        if (page != PANEL && pref("hand", 0) != 0) {
            float x = getWidth() * (pref("hand", 0) == 1 ? .91f : .09f);
            draw(canvas, "⤢", x, TOOLBAR_DP * dp + keysHeight() / 2, 30, text);
        }
    }

    private void draw(Canvas canvas, String s, float x, float y, float size, int color) {
        paint.setColor(color);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size * dp);
        canvas.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private Key find(float x, float y) {
        Key best = null;
        float bestDistance = Float.MAX_VALUE;
        for (Key k : keys) {
            if (k.box.contains(x, y)) return k;
            // Les bords des rangées décalées reviennent à la touche la plus proche.
            if (y >= k.box.top && y < k.box.bottom) {
                float d = Math.abs(x - k.box.centerX());
                if (d < bestDistance && d < k.box.width()) {
                    bestDistance = d;
                    best = k;
                }
            }
        }
        return best;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                // Frappe rapide : la touche précédente est validée avant la suivante.
                finish();
                pointer = e.getPointerId(i);
                pressed = find(e.getX(i), e.getY(i));
                if (pressed != null) {
                    feedback();
                    postDelayed(longPress, 350);
                } else if (pref("hand", 0) != 0 && e.getY(i) > TOOLBAR_DP * dp) {
                    prefs.edit().putInt("hand", 0).apply(); // retour en pleine largeur
                    build();
                }
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(i) == pointer) finish();
                break;
            case MotionEvent.ACTION_CANCEL:
                release();
                break;
        }
        return true;
    }

    private void feedback() {
        if (pref("vibration", 1) == 1) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        if (pref("sound", 0) == 1) {
            ((AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE))
                    .playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.5f);
        }
    }

    private static boolean repeats(String id) {
        return id.equals("delete") || id.equals("left") || id.equals("right")
                || id.equals("up") || id.equals("down");
    }

    private void onLongPress() {
        if (pressed == null) return;
        if (repeats(pressed.id)) {
            onRepeat();
        } else if (pressed.id.equals("char") && pressed.alt != null) {
            longPressed = true;
            feedback();
            invalidate();
        }
    }

    private void onRepeat() {
        if (pressed == null) return;
        longPressed = true;
        tap(pressed);
        postDelayed(repeat, 60);
    }

    private void finish() {
        Key k = pressed;
        boolean held = longPressed;
        release();
        if (k == null) return;
        if (!held) {
            tap(k);
        } else if (k.id.equals("char")) {
            service.type(k.alt);
        }
    }

    private void release() {
        removeCallbacks(longPress);
        removeCallbacks(repeat);
        pressed = null;
        pointer = -1;
        longPressed = false;
        invalidate();
    }

    private void open(int newPage) {
        page = newPage;
        build();
    }

    private void tap(Key k) {
        switch (k.id) {
            case "panel": open(page == PANEL ? LETTERS : PANEL); break;
            case "voice": service.voice(); break;
            case "switch": service.switchKeyboard(); break;
            case "edit": open(page == EDIT ? LETTERS : EDIT); break;
            case "all": service.menu(android.R.id.selectAll); break;
            case "cut": service.menu(android.R.id.cut); break;
            case "copy": service.menu(android.R.id.copy); break;
            case "paste": service.menu(android.R.id.paste); break;
            case "left": service.arrow(KeyEvent.KEYCODE_DPAD_LEFT); break;
            case "right": service.arrow(KeyEvent.KEYCODE_DPAD_RIGHT); break;
            case "up": service.arrow(KeyEvent.KEYCODE_DPAD_UP); break;
            case "down": service.arrow(KeyEvent.KEYCODE_DPAD_DOWN); break;
            case "delete": service.delete(); break;
            case "enter": service.enter(); break;
            case "space": service.space(); break;
            case "symbols": open(SYMBOLS); break;
            case "abc": open(LETTERS); service.updateShift(); break;
            case "emoji": open(EMOJIS); break;
            case "theme": cycle("theme", 0, 3); build(); service.colorNavigationBar(); break;
            case "font": cycle("font", 0, 3); build(); break;
            case "lang": cycle("lang", 0, 3); build(); break;
            case "numbers": cycle("numbers", 0, 2); build(); break;
            case "sound": cycle("sound", 0, 2); build(); break;
            case "vibration": cycle("vibration", 1, 2); build(); break;
            case "hand": cycle("hand", 0, 3); build(); break;
            case "height": cycle("height", 1, 3); build(); break;
            case "textsize": cycle("textsize", 1, 3); build(); break;
            case "settings": service.openSettings(); break;
            case "shift":
                long now = System.currentTimeMillis();
                if (capsLock) {
                    capsLock = false;
                    shift = false;
                } else if (shift && now - lastShiftTap < 400) {
                    capsLock = true;
                } else {
                    shift = !shift;
                }
                lastShiftTap = now;
                break;
            default:
                boolean upper = page == LETTERS && shift;
                if (upper && !capsLock) shift = false;
                service.type(upper ? k.label.toUpperCase() : k.label);
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }
}
