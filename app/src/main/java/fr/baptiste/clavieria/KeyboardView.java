package fr.baptiste.clavieria;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.PopupWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Clavier dessiné d'un seul bloc : barre d'outils collée aux touches.
 * Les dimensions sont exprimées pour un écran de 1190 unités de large.
 */
class KeyboardView extends View {
    private static final int LETTERS = 0, SYMBOLS = 1, EMOJIS = 2, PANEL = 3, EDIT = 4,
            SYMBOLS2 = 5, NUMPAD = 6, LANG = 7;
    private static final float WIDTH = 1190, TOOLBAR = 141, PADDING = 8, ROW = 177;

    private static final String[] LANGUAGES = {"EN·FR", "FR", "RU"};
    private static final String[][] ROWS = {
            {"q w e r t y u i o p", "a s d f g h j k l", "z x c v b n m"},
            {"a z e r t y u i o p", "q s d f g h j k l m", "w x c v b n '"},
            {"й ц у к е н г ш щ з х", "ф ы в а п р о л д ж э", "я ч с м и т ь б ю"}};
    /** Caractères obtenus par un appui long. */
    private static final String[][] LONG = {
            {"1 2 3 4 5 6 7 8 9 0", "@ # € _ & - + ( )", "* \" ' : ; ! ?"},
            {"à 2 é 4 5 6 ù î ô 0", "@ # $ _ & - + ( ) %", "* \" ç : ; ! è"},
            {"1 2 3 4 ё 6 7 8 9 0 -", "@ # $ _ & - + ( ) / \"", "* ' : ; ! ? ъ , ."}};

    /** Menus d'appui long : lettre, rangée du haut, rangée du bas. */
    private static final String[][] POPUPS_EN = {
            {"a", "æ ã å ā", "@ à á â ä"},
            {"e", "ē ê ë", "è 3 é"},
            {"u", "ū û ü", "ù 7 ú"},
            {"i", "ī î ï", "ì 8 í"},
            {"o", "õ ō ø œ", "ò ö ô ó 9"},
            {"y", "", "6 ÿ"},
            {"s", "", "# ß"},
            {"c", "", "' ç"},
            {"n", "", "! ñ"}};
    private static final String[][] POPUPS_FR = {
            {"a", "", "à â ä æ"},
            {"e", "", "é è ê ë"},
            {"u", "", "ù û ü"},
            {"i", "", "î ï"},
            {"o", "", "ô ö œ"},
            {"c", "", "ç"}};
    private static final String[] PERIOD = {"& % + \" - : ' @", "; / ( ) # ! , ?"};

    /** Menu d'appui long ouvert : une ou deux rangées de cases. */
    private static final class Popup {
        String[][] rows;
        int row, column, startRow, startColumn;
        float left, top, cellWidth, cellHeight;

        float rowLeft(int r) { // la rangée courte s'aligne du côté de la case par défaut
            float missing = (rows[rows.length - 1].length - rows[r].length) * cellWidth;
            return left + (startColumn >= rows[rows.length - 1].length / 2 ? missing : 0);
        }
    }

    private static final float POPUP_PADDING = 25;

    private Popup popup;
    private boolean awaitingSpace;
    private long repeatStart, lastVibration;
    private PopupWindow popupWindow;
    private float downY;
    private boolean action;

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
    private int page = LETTERS;
    private int bottomInset;
    private boolean shift, capsLock;
    private long lastShiftTap;
    private Key pressed;
    private int pointer = -1;
    private boolean longPressed;
    private float downX;

    private final Runnable longPress = this::onLongPress;
    private final Runnable repeat = this::onRepeat;

    KeyboardView(ClavierService service) {
        super(service);
        this.service = service;
        prefs = service.getSharedPreferences("clavier", Context.MODE_PRIVATE);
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
        return isDark() ? 0xFF252525 : 0xFFE8E9EB;
    }

    /** Couleur de la zone sous les touches, derrière la barre de navigation. */
    int navigationColor() {
        return isDark() ? 0xFF303030 : 0xFFE8E9EB;
    }

    private float unit() {
        int width = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        return width / WIDTH;
    }

    private boolean numberRow() {
        return pref("numbers", 0) == 1;
    }

    private float rowHeight() {
        return ROW * (0.88f + 0.12f * pref("height", 1)) * unit();
    }

    private int rowCount() {
        return page == LETTERS && numberRow() ? 5 : 4;
    }

    /** La hauteur reste la même sur toutes les pages. */
    private float keysHeight() {
        return (numberRow() ? 5 : 4) * rowHeight();
    }

    /** validate : le champ attend une action (OK, rechercher…) plutôt qu'un retour à la ligne. */
    void reset(boolean numeric, boolean validate) {
        release();
        action = validate;
        awaitingSpace = false;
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

    private void add(String id, String label, String alt, float left, float right, int row) {
        keys.add(new Key(id, label, alt, left / WIDTH, (right - left) / WIDTH, row));
    }

    /** Rangée de caractères centrée sur une grille de « columns » touches. */
    private void chars(int row, int columns, String chars, String alts) {
        String[] c = chars.split(" ");
        String[] a = alts == null ? null : alts.split(" ");
        float pitch = 1158f / columns;
        float x = 595 - c.length * pitch / 2;
        for (int i = 0; i < c.length; i++) {
            add("char", c[i], a == null ? null : a[i], x + i * pitch, x + (i + 1) * pitch, row);
        }
    }

    private void build() {
        keys.clear();
        add("panel", "", null, 0, 165, -1);
        add("paste", "", null, 170, 340, -1);
        add("voice", "", null, 340, 510, -1);
        add("search", "", null, 1014, 1190, -1);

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
            float span = ROWS[lang][2].split(" ").length * 1158f / columns;
            add("shift", "", null, 15, 595 - span / 2 - 11, offset + 2);
            add("delete", "", null, 595 + span / 2 + 11, 1175, offset + 2);
            bottom(offset + 3, "?123");
        } else if (page == SYMBOLS) {
            chars(0, 10, "1 2 3 4 5 6 7 8 9 0", null);
            chars(1, 10, "@ # € _ & - + ( ) /", null);
            chars(2, 10, "* \" ' : ; ! ?", null);
            add("symbols2", "=\\<", null, 15, 179, 2);
            add("delete", "", null, 1011, 1175, 2);
            symbolsBottom(",", ".");
        } else if (page == SYMBOLS2) {
            chars(0, 10, "~ ` | • √ π ÷ × ¶ Δ", null);
            chars(1, 10, "£ € $ ¢ ^ ° = { } \\", null);
            chars(2, 10, "% © ® ™ ℅ [ ]", null);
            add("symbols", "?123", null, 15, 179, 2);
            add("delete", "", null, 1011, 1175, 2);
            symbolsBottom("<", ">");
        } else if (page == NUMPAD) {
            String[][] pad = {{"1", "2", "3", "-", "+"}, {"4", "5", "6", "/", "*"},
                    {"7", "8", "9", "", ""}, {"", ",", "0", ".", ""}};
            for (int row = 0; row < 4; row++) {
                for (int i = 0; i < 5; i++) {
                    if (!pad[row][i].isEmpty()) {
                        add("char", pad[row][i], null, 15 + i * 232, 247 + i * 232, row);
                    }
                }
            }
            add("delete", "", null, 711, 943, 2);
            add("abc", "ABC", null, 15, 247, 3);
            add("space", "␣", null, 943, 1175, 2);
            add("enter", "", null, 943, 1175, 3);
        } else if (page == LANG) {
            String[] names = {"English · QWERTY", "Français · AZERTY", "Русский · ЙЦУКЕН"};
            for (int i = 0; i < names.length; i++) {
                add("lang" + i, names[i], null, 60, 1130, i);
            }
            add("switch", "Changer de clavier", null, 60, 1130, 3);
        } else if (page == EMOJIS) {
            chars(0, 8, "😀 😂 🤣 😊 😍 😘 😎 🤔", null);
            chars(1, 8, "😅 😉 😢 😭 😡 😱 😴 🙄", null);
            chars(2, 8, "👍 👎 👏 🙏 🔥 ✨ 🎉", null);
            add("delete", "", null, 1030, 1175, 2);
            bottom(3, "ABC");
        } else if (page == EDIT) {
            add("all", "Tout sélectionner", null, 15, 595, 0);
            add("cut", "Couper", null, 595, 1175, 0);
            add("copy", "Copier", null, 15, 595, 1);
            add("paste", "Coller", null, 595, 1175, 1);
            add("left", "←", null, 15, 305, 2);
            add("up", "↑", null, 305, 595, 2);
            add("down", "↓", null, 595, 885, 2);
            add("right", "→", null, 885, 1175, 2);
            add("abc", "ABC", null, 15, 595, 3);
            add("delete", "", null, 595, 1175, 3);
        } else {
            String[][] tiles = {
                    {"Thème", THEMES[pref("theme", 0)]}, {"Police", FONTS[pref("font", 0)]},
                    {"Édition", "‹ I ›"}, {"Langue", LANGUAGES[pref("lang", 0)]},
                    {"Chiffres", numberRow() ? "Oui" : "Non"},
                    {"Son", pref("sound", 0) == 1 ? "Oui" : "Non"},
                    {"Vibration", pref("vibration", 1) == 1 ? "Oui" : "Non"},
                    {"Une main", HANDS[pref("hand", 0)]},
                    {"Hauteur", SIZES[pref("height", 1)]}, {"Taille texte", SIZES[pref("textsize", 1)]},
                    {"Symboles", "@"}, {"Réglages", "⚙"}};
            for (int i = 0; i < TILES.length; i++) {
                float left = 24 + (i % 4) * 286;
                add(TILES[i], tiles[i][0], tiles[i][1], left, left + 284, i / 4);
            }
        }
        place();
        requestLayout();
        invalidate();
    }

    private void symbolsBottom(String before, String after) {
        add("abc", "ABC", null, 15, 190, 3);
        add("numpad", "123", null, 190, 306, 3);
        add("char", before, null, 306, 423, 3);
        add("space", LANGUAGES[pref("lang", 0)], null, 423, 885, 3);
        add("char", after, null, 885, 1001, 3);
        add("enter", "", null, 1001, 1176, 3);
    }

    private void bottom(int row, String mode) {
        add(mode.equals("ABC") ? "abc" : "symbols", mode, null, 15, 190, row);
        add("emoji", "", null, 190, 306, row);
        add("comma", ",", null, 306, 423, row);
        add("space", LANGUAGES[pref("lang", 0)], null, 423, 885, row);
        add("period", ".", "?", 885, 1001, row);
        add("enter", "", null, 1001, 1176, row);
    }

    private void place() {
        int hand = page == PANEL ? 0 : pref("hand", 0);
        float width = getWidth() * (hand == 0 ? 1 : .82f);
        float left = hand == 2 ? getWidth() - width : 0;
        float toolbar = TOOLBAR * unit();
        float top = toolbar + PADDING * unit();
        float height = page == PANEL ? keysHeight() / 3 : keysHeight() / rowCount();
        for (Key k : keys) {
            if (k.row < 0) {
                k.box.set(k.x * getWidth(), 0, (k.x + k.width) * getWidth(), toolbar);
            } else {
                k.box.set(left + k.x * width, top + k.row * height,
                        left + (k.x + k.width) * width, top + (k.row + 1) * height);
            }
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int height = Math.round((TOOLBAR + PADDING) * unit() + keysHeight()) + bottomInset;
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
        float u = unit();
        int text = dark ? 0xFFF0F0F0 : 0xFF1C1C1E;
        int hint = dark ? 0xFF9A9A9A : 0xFF9B9CA0;
        int plain = dark ? 0xFF595959 : 0xFFFFFFFF;
        int special = dark ? 0xFF202020 : 0xFFCACCD1;
        int press = dark ? 0xFF7A7A7A : 0xFFB4B7BD;
        Typeface[] fonts = {Typeface.DEFAULT, Typeface.SERIF, Typeface.MONOSPACE};
        float scale = 0.88f + 0.12f * pref("textsize", 1);
        float toolbar = TOOLBAR * u;
        paint.setTypeface(fonts[pref("font", 0)]);

        canvas.drawColor(background());
        fill(dark ? 0xFF121212 : 0xFFE8E9EB);
        canvas.drawRect(0, 0, getWidth(), toolbar, paint);
        fill(dark ? 0xFF3A3A3A : 0xFFD5D6DA);
        canvas.drawRect(0, toolbar - 2 * u, getWidth(), toolbar, paint);
        fill(navigationColor());
        canvas.drawRect(0, getHeight() - bottomInset, getWidth(), getHeight(), paint);

        for (Key k : keys) {
            float cx = k.box.centerX(), cy = k.box.centerY();
            if (k.row < 0) {
                float x = k.id.equals("panel") ? 79 * u : k.id.equals("paste") ? 255 * u
                        : k.id.equals("voice") ? 424 * u : 1099 * u;
                float y = 70 * u;
                if (k.id.equals("panel")) {
                    fill(dark ? 0xFF595959 : 0xFFFFFFFF);
                    canvas.drawCircle(x, y, 53 * u, paint);
                }
                String name = !k.id.equals("panel") ? k.id
                        : page == PANEL || page == LANG ? "back" : "grid";
                icon(canvas, name, x, y, u, text);
                continue;
            }
            if (page == PANEL) {
                fill(k == pressed ? press : dark ? 0xFF3C3C3E : 0xFFFFFFFF);
                float bottom = k.box.bottom - 62 * u;
                canvas.drawRoundRect(k.box.left + 16 * u, k.box.top + 14 * u,
                        k.box.right - 16 * u, bottom, 32 * u, 32 * u, paint);
                draw(canvas, k.alt, cx, (k.box.top + 14 * u + bottom) / 2, 48 * u, text);
                draw(canvas, k.label, cx, k.box.bottom - 30 * u, 38 * u, text);
                continue;
            }

            if (page == LANG) {
                fill(k == pressed ? press : k.id.equals("switch") ? 0xFFAFC6F7 : plain);
                canvas.drawRoundRect(k.box.left, k.box.top + 12 * u, k.box.right,
                        k.box.bottom - 12 * u, 60 * u, 60 * u, paint);
                if (k.id.equals("switch")) {
                    draw(canvas, k.label, cx, cy, 52 * u, 0xFF10203F);
                    continue;
                }
                float x = k.box.left + 80 * u;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(7 * u);
                paint.setColor(0xFF4A86F0);
                canvas.drawCircle(x, cy, 30 * u, paint);
                if (k.id.equals("lang" + pref("lang", 0))) {
                    fill(0xFF4A86F0);
                    canvas.drawCircle(x, cy, 16 * u, paint);
                }
                draw(canvas, k.label, cx, cy, 52 * u, text);
                continue;
            }

            boolean character = k.id.equals("char");
            boolean light = character || k.id.equals("space") || page == EMOJIS && k.row < 3
                    && !k.id.equals("delete");
            float l = k.box.left + 8 * u, r = k.box.right - 8 * u;
            float t = k.box.top + rowHeight() * 17.5f / ROW;
            float b = k.box.bottom - rowHeight() * 17.5f / ROW;
            fill(dark ? 0xFF161616 : 0xFFB9BBC0); // fine ombre sous la touche
            canvas.drawRoundRect(l, t + 4 * u, r, b + 4 * u, 20 * u, 20 * u, paint);
            fill(k == pressed ? press : light ? plain : special);
            canvas.drawRoundRect(l, t, r, b, 20 * u, 20 * u, paint);

            switch (k.id) {
                case "shift":
                    icon(canvas, capsLock ? "capslock" : shift ? "shift_on" : "shift", cx, cy, u, text);
                    break;
                case "delete": icon(canvas, "delete", cx, cy, u, text); break;
                case "emoji": icon(canvas, "smile", cx, cy, u, text); break;
                case "enter":
                    icon(canvas, action ? "check" : "enter", cx, cy, u,
                            dark ? 0xFF9DB7E8 : 0xFF3F86F0);
                    break;
                case "space":
                    if (page == NUMPAD) {
                        draw(canvas, k.label, cx, cy, 54 * u, text);
                        break;
                    }
                    draw(canvas, "◂  " + k.label + "  ▸", cx, cy, 48 * u, text);
                    icon(canvas, "globe", r - 30 * u, t + 27 * u, u, hint);
                    break;
                case "comma":
                    draw(canvas, ",", cx, cy + 8 * u, 72 * u, text);
                    icon(canvas, "smallmic", r - 22 * u, t + 27 * u, u, hint);
                    break;
                case "period":
                    draw(canvas, ".", cx, cy + 4 * u, 72 * u, text);
                    draw(canvas, "!?", r - 25 * u, t + 25 * u, 34 * u, hint);
                    break;
                default:
                    String label = character && shift && page == LETTERS
                            ? k.label.toUpperCase() : k.label;
                    float size = character ? 82 * scale : label.length() > 4 ? 46 : 54;
                    draw(canvas, label, cx, cy + (character ? 10 * u : 0), size * u, text);
                    if (character && k.alt != null) {
                        draw(canvas, k.alt, r - 21 * u, t + 24 * u, 34 * u, hint);
                    }
            }
        }

        if (popup == null && pressed != null && pressed.row >= 0 && pressed.id.equals("char")) {
            // Aperçu agrandi au-dessus de la touche enfoncée.
            String label = shift && page == LETTERS ? pressed.label.toUpperCase() : pressed.label;
            float x = pressed.box.centerX(), y = pressed.box.top - 45 * u;
            fill(plain);
            paint.setShadowLayer(14 * u, 0, 3 * u, 0x66000000);
            canvas.drawRoundRect(x - 68 * u, y - 72 * u, x + 68 * u, y + 62 * u,
                    24 * u, 24 * u, paint);
            paint.clearShadowLayer();
            draw(canvas, label, x, y - 5 * u, 90 * u, text);
        }

        if (page != PANEL && pref("hand", 0) != 0) {
            float x = getWidth() * (pref("hand", 0) == 1 ? .91f : .09f);
            draw(canvas, "⤢", x, toolbar + keysHeight() / 2, 80 * u, text);
        }
    }

    private String cased(String value) {
        return shift && page == LETTERS && value.length() == 1 && !value.equals("ß")
                ? value.toUpperCase() : value;
    }

    private void openPopup(Key k) {
        String top = "", bottom = k.alt;
        String start = k.alt;
        if (k.id.equals("period")) {
            top = PERIOD[0];
            bottom = PERIOD[1];
            start = ",";
        } else {
            int lang = pref("lang", 0);
            String[][] table = lang == 0 ? POPUPS_EN : lang == 1 ? POPUPS_FR : new String[0][];
            for (String[] entry : table) {
                if (entry[0].equals(k.label)) {
                    top = entry[1];
                    bottom = entry[2];
                }
            }
        }
        float u = unit();
        Popup p = new Popup();
        p.rows = top.isEmpty() ? new String[][] {bottom.split(" ")}
                : new String[][] {top.split(" "), bottom.split(" ")};
        String[] last = p.rows[p.rows.length - 1];
        for (int i = 0; i < last.length; i++) {
            if (last[i].equals(start)) p.startColumn = i;
        }
        p.row = p.startRow = p.rows.length - 1;
        p.column = p.startColumn;
        int columns = last.length;
        p.cellWidth = Math.min(112 * u, 1090 * u / columns);
        p.cellHeight = 175 * u;
        float width = columns * p.cellWidth;
        p.left = k.box.centerX() - (p.startColumn + .5f) * p.cellWidth;
        p.left = Math.max(49 * u, Math.min(p.left, getWidth() - 49 * u - width));
        // Posée juste au-dessus de la touche ; peut dépasser en haut du clavier.
        p.top = k.box.top + 13 * u - p.rows.length * p.cellHeight - 2 * POPUP_PADDING * u;
        popup = p;
        showPopup();
    }

    /** Une fenêtre à part permet de dessiner au-dessus du clavier. */
    private void showPopup() {
        final Popup p = popup;
        final int margin = Math.round(40 * unit()); // place pour l'ombre
        int width = Math.round(p.rows[p.rows.length - 1].length * p.cellWidth) + 2 * margin;
        int height = Math.round(p.rows.length * p.cellHeight + 2 * POPUP_PADDING * unit())
                + 2 * margin;
        View content = new View(getContext()) {
            @Override
            protected void onDraw(Canvas canvas) {
                if (popup != p) return;
                canvas.translate(margin - p.left, margin - p.top);
                drawPopup(canvas, isDark(), isDark() ? 0xFFF0F0F0 : 0xFF1C1C1E);
            }
        };
        popupWindow = new PopupWindow(content, width, height);
        popupWindow.setClippingEnabled(false);
        popupWindow.setTouchable(false); // le doigt reste suivi par le clavier
        int[] origin = new int[2];
        getLocationInWindow(origin);
        popupWindow.showAtLocation(this, Gravity.NO_GRAVITY,
                origin[0] + Math.round(p.left) - margin, origin[1] + Math.round(p.top) - margin);
    }

    /** La case choisie suit le déplacement du doigt. */
    private void movePopup(float x, float y) {
        Popup p = popup;
        int row = p.startRow;
        if (p.rows.length == 2 && y - downY < -p.cellHeight / 2) row = 0;
        float wanted = p.left + (p.startColumn + .5f) * p.cellWidth + (x - downX);
        int column = (int) Math.floor((wanted - p.rowLeft(row)) / p.cellWidth);
        p.row = row;
        p.column = Math.max(0, Math.min(column, p.rows[row].length - 1));
        if (popupWindow != null) popupWindow.getContentView().invalidate();
    }

    private void drawPopup(Canvas canvas, boolean dark, int text) {
        Popup p = popup;
        float u = unit();
        float width = p.rows[p.rows.length - 1].length * p.cellWidth;
        fill(dark ? 0xFF1E1E1E : 0xFFFFFFFF);
        paint.setShadowLayer(16 * u, 0, 4 * u, 0x88000000);
        canvas.drawRoundRect(p.left - 25 * u, p.top, p.left + width + 25 * u,
                p.top + p.rows.length * p.cellHeight + 2 * POPUP_PADDING * u,
                36 * u, 36 * u, paint);
        paint.clearShadowLayer();
        for (int r = 0; r < p.rows.length; r++) {
            for (int c = 0; c < p.rows[r].length; c++) {
                float x = p.rowLeft(r) + c * p.cellWidth, y = p.top + POPUP_PADDING * u + r * p.cellHeight;
                boolean chosen = r == p.row && c == p.column;
                if (chosen) {
                    fill(0xFFAFC6F7);
                    canvas.drawRoundRect(x + u, y, x + p.cellWidth - u,
                            y + p.cellHeight, 18 * u, 18 * u, paint);
                }
                draw(canvas, cased(p.rows[r][c]), x + p.cellWidth / 2, y + p.cellHeight / 2,
                        72 * u, chosen ? 0xFF10203F : text);
            }
        }
    }

    private void fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    /** Taille du texte en pixels. */
    private void draw(Canvas canvas, String s, float x, float y, float size, int color) {
        fill(color);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size);
        canvas.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    /** Icônes au trait, dessinées autour de (0, 0) en unités de la maquette. */
    private void icon(Canvas canvas, String name, float x, float y, float u, int color) {
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(u, u);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(6);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        Path path = new Path();
        switch (name) {
            case "grid":
                for (int i = 0; i < 4; i++) {
                    float left = i % 2 == 0 ? -25 : 5, top = i < 2 ? -25 : 5;
                    canvas.drawRoundRect(left, top, left + 20, top + 20, 4, 4, paint);
                }
                break;
            case "back":
                line(canvas, -24, 0, 24, 0);
                line(canvas, -24, 0, -4, -20);
                line(canvas, -24, 0, -4, 20);
                break;
            case "paste":
                canvas.drawRoundRect(-25, -22, 25, 30, 7, 7, paint);
                canvas.drawRoundRect(-11, -30, 11, -16, 4, 4, paint);
                line(canvas, -11, -4, 11, -4);
                line(canvas, -11, 7, 11, 7);
                line(canvas, -11, 18, 1, 18);
                break;
            case "smallmic":
            case "voice":
                if (name.equals("smallmic")) canvas.scale(.55f, .55f);
                canvas.drawRoundRect(-13, -31, 13, 8, 13, 13, paint);
                canvas.drawArc(-27, -28, 27, 22, 20, 140, false, paint);
                line(canvas, 0, 22, 0, 31);
                break;
            case "search":
                canvas.drawCircle(-4, -4, 23, paint);
                line(canvas, 13, 13, 27, 27);
                break;
            case "shift":
            case "shift_on":
            case "capslock":
                path.moveTo(0, -31);
                path.lineTo(31, 1);
                path.lineTo(15, 1);
                path.lineTo(15, 27);
                path.lineTo(-15, 27);
                path.lineTo(-15, 1);
                path.lineTo(-31, 1);
                path.close();
                if (!name.equals("shift")) paint.setStyle(Paint.Style.FILL_AND_STROKE);
                canvas.drawPath(path, paint);
                if (name.equals("capslock")) line(canvas, -15, 39, 15, 39);
                break;
            case "delete":
                path.moveTo(-36, 0);
                path.lineTo(-16, -26);
                path.lineTo(34, -26);
                path.lineTo(34, 26);
                path.lineTo(-16, 26);
                path.close();
                canvas.drawPath(path, paint);
                line(canvas, -2, -10, 18, 10);
                line(canvas, -2, 10, 18, -10);
                break;
            case "enter":
                path.moveTo(28, -22);
                path.lineTo(28, 6);
                path.lineTo(-28, 6);
                canvas.drawPath(path, paint);
                line(canvas, -28, 6, -12, -10);
                line(canvas, -28, 6, -12, 22);
                break;
            case "check":
                line(canvas, -28, 0, -8, 20);
                line(canvas, -8, 20, 30, -20);
                break;
            case "smile":
                canvas.drawCircle(0, 0, 30, paint);
                canvas.drawArc(-17, -15, 17, 17, 30, 120, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(-11, -9, 4.5f, paint);
                canvas.drawCircle(11, -9, 4.5f, paint);
                break;
            case "globe":
                paint.setStrokeWidth(3);
                canvas.drawCircle(0, 0, 17, paint);
                canvas.drawOval(-8, -17, 8, 17, paint);
                line(canvas, -17, 0, 17, 0);
                break;
        }
        canvas.restore();
        paint.setStyle(Paint.Style.FILL);
    }

    private void line(Canvas canvas, float x1, float y1, float x2, float y2) {
        canvas.drawLine(x1, y1, x2, y2, paint);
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
                downX = e.getX(i);
                downY = e.getY(i);
                pressed = find(e.getX(i), e.getY(i));
                if (pressed != null) {
                    // Effacer vibre au moment de la suppression (voir tap).
                    if (!pressed.id.equals("delete")) feedback();
                    postDelayed(longPress, 350);
                } else if (pref("hand", 0) != 0 && e.getY(i) > TOOLBAR * unit()) {
                    prefs.edit().putInt("hand", 0).apply(); // retour en pleine largeur
                    build();
                }
                invalidate();
                break;
            case MotionEvent.ACTION_MOVE:
                int index = e.findPointerIndex(pointer);
                if (popup != null && index >= 0) movePopup(e.getX(index), e.getY(index));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(i) != pointer) break;
                float moved = e.getX(i) - downX;
                if (pressed != null && pressed.id.equals("space") && !longPressed
                        && Math.abs(moved) > 130 * unit()) {
                    release();
                    prefs.edit().putInt("lang", (pref("lang", 0) + (moved > 0 ? 1 : 2)) % 3).apply();
                    build();
                } else {
                    finish();
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                release();
                break;
        }
        return true;
    }

    private void feedback() {
        if (pref("vibration", 1) == 1) vibrate();
        if (pref("sound", 0) == 1) {
            ((AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE))
                    .playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.5f);
        }
    }

    /** Pilote le vibreur directement, même si le retour tactile d'Android est coupé. */
    @SuppressWarnings("deprecation")
    private void vibrate() {
        Vibrator vibrator = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            // Classée comme notification : les vibrations « tactiles » sont souvent filtrées.
            vibrator.vibrate(VibrationEffect.createOneShot(40, 255), new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .build());
        }
    }

    private static boolean repeats(String id) {
        return id.equals("delete") || id.equals("left") || id.equals("right")
                || id.equals("up") || id.equals("down");
    }

    private void onLongPress() {
        if (pressed == null) return;
        if (repeats(pressed.id)) {
            repeatStart = SystemClock.uptimeMillis();
            onRepeat();
        } else if (pressed.id.equals("space")) {
            release();
            feedback();
            open(LANG);
        } else if (pressed.id.equals("comma")) {
            release();
            service.voice();
        } else if (pressed.id.equals("period")
                || pressed.id.equals("char") && pressed.alt != null) {
            longPressed = true;
            feedback();
            openPopup(pressed);
            invalidate();
        }
    }

    private void onRepeat() {
        if (pressed == null) return;
        longPressed = true;
        // La répétition s'arrête quand il n'y a plus de texte.
        if (pressed.id.equals("delete") && !service.canDelete()) return;
        tap(pressed);
        // Effacer accélère par paliers tant que la touche reste enfoncée.
        long held = SystemClock.uptimeMillis() - repeatStart;
        int delay = !pressed.id.equals("delete") ? 80 : held < 1200 ? 60 : held < 2800 ? 35 : 18;
        postDelayed(repeat, delay);
    }

    private void finish() {
        Key k = pressed;
        boolean held = longPressed;
        String chosen = popup == null ? null : cased(popup.rows[popup.row][popup.column]);
        release();
        if (k == null) return;
        if (chosen != null) {
            if (shift && !capsLock) shift = false;
            typeAndRefresh(chosen);
            invalidate();
        } else if (!held) {
            tap(k);
        }
    }

    private void typeAndRefresh(String text) {
        if (!service.type(text)) return;
        // Un point vient d'ajouter un espace : lettres en majuscule.
        if (page != LETTERS) open(LETTERS);
        service.updateShift();
    }

    private void release() {
        removeCallbacks(longPress);
        removeCallbacks(repeat);
        pressed = null;
        popup = null;
        if (popupWindow != null) {
            popupWindow.dismiss();
            popupWindow = null;
        }
        pointer = -1;
        longPressed = false;
        invalidate();
    }

    private void open(int newPage) {
        page = newPage;
        build();
    }

    private void tap(Key k) {
        boolean returnOnSpace = awaitingSpace;
        awaitingSpace = page == SYMBOLS && k.id.equals("char")
                && (k.label.equals("?") || k.label.equals("&"));
        switch (k.id) {
            case "panel": open(page == PANEL || page == LANG ? LETTERS : PANEL); break;
            case "symbols2": open(SYMBOLS2); break;
            case "numpad": open(NUMPAD); break;
            case "lang0":
            case "lang1":
            case "lang2":
                prefs.edit().putInt("lang", k.id.charAt(4) - '0').apply();
                open(LETTERS);
                break;
            case "voice": service.voice(); break;
            case "search": service.search(); break;
            case "switch": service.switchKeyboard(); break;
            case "comma": service.type(","); break;
            case "period": typeAndRefresh("."); break;
            case "edit": open(page == EDIT ? LETTERS : EDIT); break;
            case "all": service.menu(android.R.id.selectAll); break;
            case "cut": service.menu(android.R.id.cut); break;
            case "copy": service.menu(android.R.id.copy); break;
            case "paste": service.menu(android.R.id.paste); break;
            case "left": service.arrow(KeyEvent.KEYCODE_DPAD_LEFT); break;
            case "right": service.arrow(KeyEvent.KEYCODE_DPAD_RIGHT); break;
            case "up": service.arrow(KeyEvent.KEYCODE_DPAD_UP); break;
            case "down": service.arrow(KeyEvent.KEYCODE_DPAD_DOWN); break;
            case "delete":
                boolean erases = service.canDelete();
                service.delete();
                // Pas de vibration sur un champ vide, ni continue pendant la répétition rapide.
                long now2 = SystemClock.uptimeMillis();
                if (erases && now2 - lastVibration >= 80) {
                    lastVibration = now2;
                    feedback();
                }
                break;
            case "enter": service.enter(); break;
            case "space":
                service.space();
                // Après « ? » ou « & » puis espace, on revient aux lettres.
                if (returnOnSpace && page == SYMBOLS) {
                    open(LETTERS);
                    service.updateShift();
                }
                break;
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
                typeAndRefresh(upper ? k.label.toUpperCase() : k.label);
                // L'apostrophe ramène tout de suite aux lettres.
                if (page == SYMBOLS && k.label.equals("'")) {
                    open(LETTERS);
                    service.updateShift();
                }
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }
}
