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
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.VelocityTracker;
import android.widget.OverScroller;
import android.widget.PopupWindow;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Clavier dessiné d'un seul bloc : barre d'outils collée aux touches.
 * Les dimensions sont exprimées pour un écran de 1190 unités de large.
 */
class KeyboardView extends View {
    private static final int LETTERS = 0, SYMBOLS = 1, EMOJIS = 2, PANEL = 3, EDIT = 4,
            SYMBOLS2 = 5, NUMPAD = 6, LANG = 7,
            VIBRATION = 8;
    /** Le panneau de réglages est plus haut que les touches, pour rester lisible. */
    private static final float PANEL_EXTRA = 300, SELECTOR = 105;
    private static final String[] STYLES = {"Pastilles", "Tuiles", "Couleurs", "Liste"};
    private static final int[] TINTS = {0xFF7F6BE0, 0xFF378ADD, 0xFF1D9E75, 0xFF4E9A2A,
            0xFFD9772B, 0xFFC0519A, 0xFFD6504F, 0xFFB98A17, 0xFF378ADD, 0xFF7F6BE0,
            0xFF1D9E75, 0xFF4E9A2A, 0xFFD9772B};
    /** Niveaux d'intensité : durée et force (la durée sert aux vibreurs sans réglage de force). */
    private static final long[] VIBRATION_MS = {25, 40, 55, 75, 100};
    private static final int[] VIBRATION_FORCE = {180, 255, 255, 255, 255};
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
            {"u", "ū ü ù", "û 7 ú"},
            {"i", "ì ï ī", "î 8 í"},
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
    private boolean numericField;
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
            "height", "textsize", "symbols", "settings", "doublespace"};
    private static final String[] DOUBLE_SPACE = {"Virgule", "Point", "Non"};

    /** La page des emojis est plus haute, pour en montrer cinq rangées. */
    private static final float EMOJI_EXTRA = 220, EMOJI_TITLE = 75, EMOJI_TABS = 140;
    private static final int RECENTS = 40;
    private Emojis emojis;
    private OverScroller scroller;
    private VelocityTracker velocity;
    private float scroll, scrollStart;
    private boolean onGrid, scrolling;

    private static final class Key {
        final String id, label, alt;
        final float x, width; // en fraction de la largeur du clavier
        final int row;        // -1 : barre d'outils
        final RectF box = new RectF();
        float y, height; // panneau de réglages : position en unités de la maquette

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
    private int bottomInset, reportedInset;
    private boolean shift, capsLock;
    private long lastShiftTap;
    private Key pressed;
    private int pointer = -1;
    private boolean longPressed;
    private float downX;

    private final Map<String, Glide> dictionaries = new HashMap<>();
    private final List<Float> trail = new ArrayList<>();
    private final List<String> suggestions = new ArrayList<>();
    private int chosenSuggestion;
    /** Ce que le clavier devine pendant que le doigt glisse, le meilleur en premier. */
    private final List<String> preview = new ArrayList<>();
    private final ExecutorService guesser = Executors.newSingleThreadExecutor();
    private boolean guessing;
    private int glideNumber, guessedSize;
    private volatile int wordNumber;
    /** Vrai si la barre montre les propositions d'un mot glissé. */
    private boolean glideSuggestions;
    /** Dernier mot analysé et ce que la barre d'espace mettrait à sa place (ou null). */
    private String analysed, fix;
    private boolean gliding, movingCursor;
    private float cursorX;

    private final Runnable longPress = this::onLongPress;
    private final Runnable repeat = this::onRepeat;

    KeyboardView(ClavierService service) {
        super(service);
        this.service = service;
        prefs = service.getSharedPreferences("clavier", Context.MODE_PRIVATE);
        build();
    }

    /** Charge en arrière-plan les dictionnaires de la langue choisie. */
    private void loadDictionaries() {
        for (String name : dictionaryNames()) {
            synchronized (dictionaries) {
                if (dictionaries.containsKey(name)) continue;
                dictionaries.put(name, null);
            }
            new Thread(() -> {
                Glide glide = new Glide();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        getContext().getAssets().open("dict_" + name + ".txt"),
                        StandardCharsets.UTF_8))) {
                    glide.load(reader);
                } catch (IOException e) {
                    return;
                }
                synchronized (dictionaries) {
                    dictionaries.put(name, glide);
                }
            }).start();
        }
    }

    private String[] dictionaryNames() {
        int lang = pref("lang", 0);
        return lang == 0 ? new String[] {"en", "fr"}
                : new String[] {lang == 1 ? "fr" : "ru"};
    }

    private int pref(String name, int fallback) {
        return prefs.getInt(name, fallback);
    }

    private void cycle(String name, int fallback, int count) {
        prefs.edit().putInt(name, (pref(name, fallback) + 1) % count).apply();
    }

    /** Ce qu'écrivent deux appuis sur espace : virgule, point ou rien de plus. */
    String doubleSpace() {
        String[] marks = {",", ".", ""};
        return marks[pref("doublespace", 0)];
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
        requestApplyInsets();
        suggestions.clear();
        analysed = null;
        action = validate;
        numericField = numeric;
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

    private void addToolbar() {
        add("panel", "", null, 0, 165, -1);
        if (suggestions.isEmpty() || page != LETTERS) {
            add("paste", "", null, 170, 340, -1);
            add("voice", "", null, 340, 510, -1);
        } else {
            for (int i = 0; i < suggestions.size(); i++) {
                float left = 170 + column(i) * 280;
                add("sugg" + i, suggestions.get(i), null, left, left + 280, -1);
            }
        }
        add("search", "", null, 1014, 1190, -1);
    }

    /** Renouvelle la barre du haut sans toucher aux touches en cours d'appui. */
    private void updateStrip() {
        keys.removeIf(k -> k.row < 0);
        addToolbar();
        place();
        invalidate();
    }

    /** Actualise les propositions du correcteur après chaque changement du texte. */
    void textChanged() {
        if (gliding || page != LETTERS) return;
        // Juste après un mot glissé, ses autres propositions restent affichées.
        if (glideSuggestions && service.hasGlided()) return;
        final String word = service.currentWord();
        final int number = ++wordNumber;
        if (word.isEmpty()) {
            showCorrections(word, new ArrayList<>(), null);
            return;
        }
        final Map<Character, float[]> centres = centres();
        final List<Glide> loaded = loaded();
        guesser.execute(() -> {
            if (number != wordNumber) return; // une autre lettre est déjà arrivée
            List<String> found = Glide.suggest(loaded, centres, word, 3);
            String replacement = Glide.correction(loaded, word, found);
            post(() -> {
                if (number == wordNumber && !gliding) showCorrections(word, found, replacement);
            });
        });
    }

    /** Reprend la casse du mot tapé. */
    private static String like(String typed, String w) {
        if (typed.length() > 1 && typed.equals(typed.toUpperCase())) return w.toUpperCase();
        return Character.isUpperCase(typed.charAt(0))
                ? w.substring(0, 1).toUpperCase() + w.substring(1) : w;
    }

    /** Applique la correction au moment de l'espace. Faux s'il n'y a rien à changer. */
    private boolean correctOnSpace() {
        if (page != LETTERS) return false;
        String word = service.currentWord();
        String replacement = pendingCorrection(word);
        if (replacement == null) return false;
        service.correct(word, replacement);
        return true;
    }

    /** Ce que le correcteur doit écrire à la place du mot en cours, ou null pour le garder. */
    private String pendingCorrection(String word) {
        if (!service.canCorrect(word)) return null;
        if (!word.equals(analysed)) { // l'espace est arrivé avant l'analyse
            List<Glide> loaded = loaded();
            List<String> found = Glide.suggest(loaded, centres(), word, 3);
            fix = Glide.correction(loaded, word, found);
            analysed = word;
        }
        if (fix == null) return null;
        String replacement = like(word, fix);
        return replacement.equals(word) ? null : replacement;
    }

    /** Au centre ce que l'espace écrira, à gauche ce qui est tapé tel quel. */
    private void showCorrections(String word, List<String> found, String replacement) {
        analysed = word;
        fix = replacement;
        List<String> words = new ArrayList<>();
        if (!word.isEmpty()) {
            for (String w : found) words.add(like(word, w));
            String main = replacement != null && service.canCorrect(word)
                    ? like(word, replacement) : word;
            words.remove(main);
            words.add(0, main);
            if (!main.equals(word)) {
                words.remove(word);
                words.add(1, word);
            }
            while (words.size() > 3) words.remove(words.size() - 1);
        }
        if (words.equals(suggestions) && !glideSuggestions) return;
        glideSuggestions = false;
        chosenSuggestion = 0;
        suggestions.clear();
        suggestions.addAll(words);
        updateStrip();
    }

    private void build() {
        if (dictionaries != null) loadDictionaries();
        keys.clear();
        addToolbar();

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
            add("abc", "ABC", null, 15, 170, 0);
            for (int i = 0; i < Emojis.TITLES.length; i++) {
                add("tab" + i, Emojis.ICONS[i], null, 175 + i * 84, 259 + i * 84, 0);
            }
            add("delete", "", null, 1020, 1175, 0);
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
        } else if (page == VIBRATION) {
            add("vib_less", "−", null, 60, 330, 1);
            add("vib_more", "+", null, 860, 1130, 1);
            add("vib_toggle", "", null, 60, 1130, 2);
            add("vib_done", "OK", null, 60, 1130, 3);
        } else {
            buildPanel();
        }
        place();
        requestLayout();
        invalidate();
    }

    private void tile(String id, String label, String value, float left, float right,
                      float y, float height) {
        Key k = new Key(id, label, value, left / WIDTH, (right - left) / WIDTH, 0);
        k.y = y;
        k.height = height;
        keys.add(k);
    }

    private void buildPanel() {
        String[][] tiles = {
                {"Thème", THEMES[pref("theme", 0)]}, {"Police", FONTS[pref("font", 0)]},
                {"Édition", "Ouvrir"}, {"Langue", LANGUAGES[pref("lang", 0)]},
                {"Chiffres", numberRow() ? "Oui" : "Non"},
                {"Son", pref("sound", 0) == 1 ? "Oui" : "Non"},
                {"Vibration", pref("vibration", 1) == 1 ? "Oui · " + (intensity() + 1) : "Non"},
                {"Une main", HANDS[pref("hand", 0)]},
                {"Hauteur", SIZES[pref("height", 1)]}, {"Taille texte", SIZES[pref("textsize", 1)]},
                {"Symboles", "Ouvrir"}, {"Réglages", "Ouvrir"},
                {"Double espace", DOUBLE_SPACE[pref("doublespace", 0)]}};
        float total = keysHeight() / unit() + PANEL_EXTRA;
        float area = total - SELECTOR;
        int style = pref("style", 3);
        if (style == 3) {
            float pills = area * .18f, row = area * .11f, last = area - pills - 6 * row;
            int[] top = {4, 5, 6, 7}, list = {0, 1, 3, 8, 9, 12}, bottom = {2, 10, 11};
            for (int i = 0; i < top.length; i++) {
                int t = top[i];
                tile(TILES[t], tiles[t][0], tiles[t][1], 24 + i * 286, 24 + (i + 1) * 286, 0, pills);
            }
            for (int i = 0; i < list.length; i++) {
                int t = list[i];
                tile(TILES[t], tiles[t][0], tiles[t][1], 36, 1154, pills + i * row, row);
            }
            for (int i = 0; i < bottom.length; i++) {
                int t = bottom[i];
                float width = 1142f / 3;
                tile(TILES[t], tiles[t][0], tiles[t][1], 24 + i * width, 24 + (i + 1) * width,
                        pills + 6 * row, last);
            }
        } else {
            int columns = style == 2 ? 2 : 4;
            int rows = (TILES.length + columns - 1) / columns;
            float height = area / rows, width = 1142f / columns;
            for (int i = 0; i < TILES.length; i++) {
                float left = 24 + (i % columns) * width;
                tile(TILES[i], tiles[i][0], tiles[i][1], left, left + width,
                        (i / columns) * height, height);
            }
        }
        for (int i = 0; i < STYLES.length; i++) {
            tile("style" + i, STYLES[i], null, 24 + i * 285.5f, 24 + (i + 1) * 285.5f,
                    area, SELECTOR);
        }
    }

    private int intensity() {
        return pref("vibrationLevel", 1);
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
        int hand = page == PANEL || page == VIBRATION ? 0 : pref("hand", 0);
        float width = getWidth() * (hand == 0 ? 1 : .82f);
        float left = hand == 2 ? getWidth() - width : 0;
        float toolbar = TOOLBAR * unit();
        float top = toolbar + PADDING * unit();
        float height = keysHeight() / rowCount();
        for (Key k : keys) {
            if (k.row < 0) {
                k.box.set(k.x * getWidth(), 0, (k.x + k.width) * getWidth(), toolbar);
            } else if (page == EMOJIS) {
                float bottom = top + keysHeight() + EMOJI_EXTRA * unit();
                k.box.set(left + k.x * width, bottom - EMOJI_TABS * unit(),
                        left + (k.x + k.width) * width, bottom);
            } else if (page == PANEL) {
                k.box.set(k.x * getWidth(), top + k.y * unit(),
                        (k.x + k.width) * getWidth(), top + (k.y + k.height) * unit());
            } else {
                k.box.set(left + k.x * width, top + k.row * height,
                        left + (k.x + k.width) * width, top + (k.row + 1) * height);
            }
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        float extra = page == PANEL ? PANEL_EXTRA * unit()
                : page == EMOJIS ? EMOJI_EXTRA * unit() : 0;
        bottomInset = navigationInset();
        int height = Math.round((TOOLBAR + PADDING) * unit() + keysHeight() + extra) + bottomInset;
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
        reportedInset = insets.getSystemWindowInsetBottom();
        if (reportedInset > 0) prefs.edit().putInt(insetKey(), reportedInset).apply();
        if (navigationInset() != bottomInset) requestLayout();
        return insets;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
    }

    private String insetKey() {
        return "inset" + getResources().getConfiguration().orientation;
    }

    /**
     * Hauteur à laisser sous les touches. Depuis Android 15 le clavier s'étend sous la barre de
     * navigation et le système n'annonce pas toujours sa hauteur : on reprend alors la dernière.
     */
    private int navigationInset() {
        if (reportedInset > 0 || Build.VERSION.SDK_INT < 35) return reportedInset;
        int saved = pref(insetKey(), 0);
        if (saved > 0) return saved;
        WindowManager manager = (WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE);
        return manager.getCurrentWindowMetrics().getWindowInsets()
                .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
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

        if (page == VIBRATION) drawIntensity(canvas, dark, text);
        if (page == EMOJIS) drawEmojis(canvas, hint);
        for (Key k : keys) {
            float cx = k.box.centerX(), cy = k.box.centerY();
            if (k.row < 0 && (k.id.startsWith("sugg")
                    || showsPreview() && (k.id.equals("paste") || k.id.equals("voice")))) {
                continue; // dessinés avec la barre de propositions
            }
            if (k.row < 0) {
                float x = k.id.equals("panel") ? 79 * u : k.id.equals("paste") ? 255 * u
                        : k.id.equals("voice") ? 424 * u : 1099 * u;
                float y = 70 * u;
                if (k.id.equals("panel")) {
                    fill(dark ? 0xFF595959 : 0xFFFFFFFF);
                    canvas.drawCircle(x, y, 53 * u, paint);
                }
                String name = !k.id.equals("panel") ? k.id
                        : page == PANEL || page == LANG || page == VIBRATION ? "back" : "grid";
                icon(canvas, name, x, y, u, text);
                continue;
            }
            if (page == EMOJIS && k.id.startsWith("tab")) {
                if (k.id.charAt(3) - '0' == emojis.group(firstRow())) {
                    fill(plain);
                    canvas.drawCircle(cx, cy, 42 * u, paint);
                }
                draw(canvas, k.label, cx, cy, 48 * u, text);
                continue;
            }
            if (page == PANEL) {
                drawTile(canvas, k, dark, text, press);
                continue;
            }

            if (page == VIBRATION) {
                boolean done = k.id.equals("vib_done");
                fill(k == pressed ? press : done ? 0xFFAFC6F7 : dark ? 0xFF3C3C3E : 0xFFFFFFFF);
                canvas.drawRoundRect(k.box.left, k.box.top + 14 * u, k.box.right,
                        k.box.bottom - 14 * u, 50 * u, 50 * u, paint);
                String label = !k.id.equals("vib_toggle") ? k.label
                        : "Vibration : " + (pref("vibration", 1) == 1 ? "Oui" : "Non");
                boolean sign = k.id.equals("vib_less") || k.id.equals("vib_more");
                draw(canvas, label, cx, cy, (sign ? 90 : 52) * u, done ? 0xFF10203F : text);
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
            // Virgule et point gardent leur gris sur les pages de symboles.
            boolean punctuation = (page == SYMBOLS || page == SYMBOLS2) && k.row == 3;
            boolean light = character && !punctuation || k.id.equals("space");
            float l = k.box.left + 8 * u, r = k.box.right - 8 * u;
            float margin = page == EMOJIS ? 16 * u : rowHeight() * 17.5f / ROW;
            float t = k.box.top + margin;
            float b = k.box.bottom - margin;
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

        if (showsPreview()) {
            drawStrip(canvas, preview, 0, dark, text);
        } else if (!suggestions.isEmpty() && page == LETTERS) {
            drawStrip(canvas, suggestions, chosenSuggestion, dark, text);
        }
        if (gliding) drawTrail(canvas, u);
        if (showsPreview()) drawBubble(canvas, preview.get(0), dark, text);

        if (popup == null && !gliding && pressed != null && pressed.row >= 0
                && pressed.id.equals("char")) {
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

        if (page != PANEL && page != VIBRATION && pref("hand", 0) != 0) {
            float x = getWidth() * (pref("hand", 0) == 1 ? .91f : .09f);
            draw(canvas, "⤢", x, toolbar + keysHeight() / 2, 80 * u, text);
        }
    }

    /** Titre et jauge à cinq barres de la page d'intensité. */
    private void drawIntensity(Canvas canvas, boolean dark, int text) {
        float u = unit();
        float top = (TOOLBAR + PADDING) * u, row = rowHeight() * (numberRow() ? 1.25f : 1);
        boolean on = pref("vibration", 1) == 1;
        draw(canvas, "Intensité de la vibration : " + (intensity() + 1) + " / 5",
                getWidth() / 2f, top + row / 2, 54 * u, text);
        for (int i = 0; i < 5; i++) {
            fill(on && i <= intensity() ? 0xFF3F86F0 : dark ? 0xFF4A4A4C : 0xFFCACCD1);
            float left = (380 + i * 90) * u;
            float bottom = top + 2 * row - 40 * u;
            canvas.drawRoundRect(left, bottom - (40 + i * 20) * u, left + 66 * u, bottom,
                    14 * u, 14 * u, paint);
        }
    }

    private void drawTile(Canvas canvas, Key k, boolean dark, int text, int press) {
        float u = unit();
        float cx = k.box.centerX(), cy = k.box.centerY();
        int card = dark ? 0xFF3C3C3E : 0xFFFFFFFF;
        int muted = dark ? 0xFFA8A8AC : 0xFF6E6F73;
        int accent = 0xFF3F86F0;
        int style = pref("style", 3);
        if (k.id.startsWith("style")) {
            boolean chosen = k.id.equals("style" + style);
            fill(chosen ? accent : k == pressed ? press : card);
            canvas.drawRoundRect(k.box.left + 6 * u, k.box.top + 16 * u, k.box.right - 6 * u,
                    k.box.bottom - 10 * u, 40 * u, 40 * u, paint);
            draw(canvas, k.label, cx, cy + 3 * u, 36 * u, chosen ? 0xFFFFFFFF : text);
            return;
        }
        int index = 0;
        for (int i = 0; i < TILES.length; i++) {
            if (TILES[i].equals(k.id)) index = i;
        }
        boolean on = k.id.equals("vibration") ? pref("vibration", 1) == 1
                : (k.id.equals("numbers") || k.id.equals("sound") || k.id.equals("hand"))
                && pref(k.id, 0) != 0;
        String icon = "i_" + k.id;
        float l = k.box.left + 10 * u, r = k.box.right - 10 * u;
        float t = k.box.top + 8 * u, b = k.box.bottom - 8 * u;

        if (style == 0) { // Pastilles
            float radius = Math.min(k.box.height() * .34f, 100 * u);
            float y = t + radius;
            fill(on ? accent : k == pressed ? press : card);
            canvas.drawCircle(cx, y, radius, paint);
            icon(canvas, icon, cx, y, u * 1.3f, on ? 0xFFFFFFFF : text);
            draw(canvas, k.label, cx, y + radius + 27 * u, 36 * u, text);
            draw(canvas, k.alt, cx, y + radius + 68 * u, 31 * u, muted);
        } else if (style == 1) { // Tuiles
            fill(on ? accent : k == pressed ? press : card);
            canvas.drawRoundRect(l, t, r, b, 36 * u, 36 * u, paint);
            int color = on ? 0xFFFFFFFF : text;
            icon(canvas, icon, cx, cy - 58 * u, u * 1.2f, color);
            draw(canvas, k.label, cx, cy + 18 * u, 36 * u, color);
            draw(canvas, k.alt, cx, cy + 65 * u, 33 * u, on ? 0xFFFFFFFF : accent);
        } else if (style == 2) { // Couleurs
            fill(k == pressed ? press : card);
            canvas.drawRoundRect(l, t, r, b, 30 * u, 30 * u, paint);
            float x = l + 68 * u;
            fill(TINTS[index]);
            canvas.drawRoundRect(x - 46 * u, cy - 46 * u, x + 46 * u, cy + 46 * u,
                    24 * u, 24 * u, paint);
            icon(canvas, icon, x, cy, u, 0xFFFFFFFF);
            left(canvas, k.label, l + 140 * u, cy - 24 * u, 40 * u, text);
            left(canvas, k.alt, l + 140 * u, cy + 27 * u, 34 * u, muted);
        } else if (k.height > 0 && k.width > .5f) { // Liste : une ligne par réglage
            fill(k == pressed ? press : card);
            canvas.drawRect(k.box.left, k.box.top, k.box.right, k.box.bottom, paint);
            if (!k.id.equals("theme")) {
                fill(dark ? 0xFF55555A : 0xFFE2E3E6);
                canvas.drawRect(k.box.left + 30 * u, k.box.top, k.box.right - 30 * u,
                        k.box.top + 2 * u, paint);
            }
            icon(canvas, icon, k.box.left + 70 * u, cy, u, text);
            left(canvas, k.label, k.box.left + 140 * u, cy, 42 * u, text);
            paint.setTextAlign(Paint.Align.RIGHT);
            fill(muted);
            paint.setTextSize(40 * u);
            canvas.drawText(k.alt + "  ›", k.box.right - 36 * u,
                    cy - (paint.ascent() + paint.descent()) / 2, paint);
        } else { // Liste : pastilles du haut et boutons du bas
            boolean pill = index >= 4 && index <= 7;
            fill(on ? accent : k == pressed ? press : card);
            float radius = (pill ? 70 : 36) * u;
            canvas.drawRoundRect(l, t + 4 * u, r, b - 4 * u, radius, radius, paint);
            int color = on ? 0xFFFFFFFF : text;
            icon(canvas, icon, cx, cy - 28 * u, u * 1.1f, color);
            draw(canvas, k.label, cx, cy + 36 * u, 35 * u, color);
        }
    }

    private void left(Canvas canvas, String s, float x, float y, float size, int color) {
        fill(color);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(size);
        canvas.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private boolean showsPreview() {
        return gliding && !preview.isEmpty();
    }

    /** Colonne d'une proposition : la première au centre, la deuxième à gauche. */
    private static int column(int rank) {
        return rank == 0 ? 1 : rank == 1 ? 0 : 2;
    }

    private void drawStrip(Canvas canvas, List<String> words, int chosen, boolean dark, int text) {
        float u = unit();
        int muted = dark ? 0xFFA8A8AC : 0xFF6E6F73;
        fill(dark ? 0xFF3A3A3A : 0xFFD5D6DA);
        for (float x : new float[] {450, 730}) {
            canvas.drawRect(x * u - u, 42 * u, x * u + u, 100 * u, paint);
        }
        for (int i = 0; i < words.size(); i++) {
            float cx = (310 + column(i) * 280) * u;
            if (pressed != null && pressed.id.equals("sugg" + i)) {
                fill(dark ? 0xFF3A3A3A : 0xFFD5D6DA);
                canvas.drawRoundRect(cx - 134 * u, 20 * u, cx + 134 * u, 120 * u,
                        24 * u, 24 * u, paint);
            }
            boolean main = i == chosen;
            float size = (main ? 52 : 45) * u;
            paint.setFakeBoldText(main);
            paint.setTextSize(size);
            size *= Math.min(1, 250 * u / paint.measureText(words.get(i)));
            draw(canvas, words.get(i), cx, 70 * u, size,
                    main ? (dark ? 0xFF8AB4F8 : 0xFF1A66D9) : muted);
            paint.setFakeBoldText(false);
        }
    }

    /** Le mot deviné, affiché juste au-dessus du doigt. */
    private void drawBubble(Canvas canvas, String word, boolean dark, int text) {
        float u = unit();
        paint.setTextSize(68 * u);
        float half = paint.measureText(word) / 2 + 44 * u;
        float x = trail.get(trail.size() - 2), y = trail.get(trail.size() - 1) - 185 * u;
        x = Math.max(half + 10 * u, Math.min(x, getWidth() - half - 10 * u));
        y = Math.max(68 * u, y);
        fill(dark ? 0xFF1E1E1E : 0xFFFFFFFF);
        paint.setShadowLayer(18 * u, 0, 5 * u, 0x77000000);
        canvas.drawRoundRect(x - half, y - 62 * u, x + half, y + 62 * u, 62 * u, 62 * u, paint);
        paint.clearShadowLayer();
        draw(canvas, word, x, y, 68 * u, text);
    }

    /** Le trait qui suit le doigt, limité à sa partie récente. */
    private void drawTrail(Canvas canvas, float u) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(18 * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0xB04A86F0);
        for (int i = Math.max(2, trail.size() - 120); i < trail.size(); i += 2) {
            canvas.drawLine(trail.get(i - 2), trail.get(i - 1), trail.get(i), trail.get(i + 1),
                    paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private static boolean isLetter(Key k) {
        return k.id.equals("char") && Character.isLetter(k.label.charAt(0));
    }

    private void addPoint(float x, float y) {
        trail.add(x);
        trail.add(y);
    }

    /** Suit le doigt : un grand déplacement depuis une lettre lance la saisie glissée. */
    private void glideTo(MotionEvent e, int index) {
        if (page != LETTERS || !isLetter(pressed) || longPressed && !gliding) return;
        for (int h = 0; h < e.getHistorySize(); h++) {
            addPoint(e.getHistoricalX(index, h), e.getHistoricalY(index, h));
        }
        addPoint(e.getX(index), e.getY(index));
        double moved = Math.hypot(e.getX(index) - downX, e.getY(index) - downY);
        // Un départ lent ne doit pas ouvrir la boîte d'appui long : le doigt s'en va déjà.
        if (!gliding && moved > .3f * pressed.box.width() && service.canGlide()) {
            removeCallbacks(longPress);
        }
        if (!gliding && moved > .9f * pressed.box.width() && service.canGlide()) {
            removeCallbacks(longPress);
            gliding = true;
        }
        if (gliding) {
            guess();
            invalidate();
        }
    }

    /** Devine le mot en cours de tracé, sans ralentir le suivi du doigt. */
    private void guess() {
        if (guessing || trail.size() == guessedSize) return;
        guessing = true;
        guessedSize = trail.size();
        final int number = glideNumber;
        final Map<Character, float[]> centres = centres();
        final float[] path = path();
        final List<Glide> loaded = loaded();
        guesser.execute(() -> {
            List<String> found = Glide.match(loaded, centres, path, 3);
            post(() -> {
                guessing = false;
                if (number != glideNumber || !gliding) return;
                if (!found.isEmpty()) {
                    preview.clear();
                    for (String word : found) preview.add(capitalized(word));
                    invalidate();
                }
                guess(); // le doigt a pu avancer pendant le calcul
            });
        });
    }

    private String capitalized(String word) {
        if (capsLock) return word.toUpperCase();
        return shift ? word.substring(0, 1).toUpperCase() + word.substring(1) : word;
    }

    private float keyWidth() {
        for (Key k : keys) {
            if (k.row >= 0 && isLetter(k)) return k.box.width();
        }
        return 1;
    }

    /** Centre de chaque lettre, en largeurs de touche. */
    private Map<Character, float[]> centres() {
        Map<Character, float[]> centres = new HashMap<>();
        float width = keyWidth();
        for (Key k : keys) {
            if (k.row >= 0 && isLetter(k)) {
                centres.put(k.label.charAt(0),
                        new float[] {k.box.centerX() / width, k.box.centerY() / width});
            }
        }
        float[] e = centres.get('е');
        if (e != null) centres.put('ё', e);
        return centres;
    }

    private float[] path() {
        float width = keyWidth();
        float[] path = new float[trail.size()];
        for (int i = 0; i < path.length; i++) path[i] = trail.get(i) / width;
        return path;
    }

    private List<Glide> loaded() {
        List<Glide> loaded = new ArrayList<>();
        synchronized (dictionaries) {
            for (String name : dictionaryNames()) {
                Glide glide = dictionaries.get(name);
                if (glide != null) loaded.add(glide);
            }
        }
        return loaded;
    }

    private void finishGlide() {
        List<String> found = Glide.match(loaded(), centres(), path(), 3);
        boolean upper = shift, all = capsLock;
        release();
        suggestions.clear();
        for (String word : found) {
            if (all) word = word.toUpperCase();
            else if (upper) word = word.substring(0, 1).toUpperCase() + word.substring(1);
            suggestions.add(word);
        }
        chosenSuggestion = 0;
        glideSuggestions = true;
        wordNumber++;
        if (!suggestions.isEmpty()) {
            if (!capsLock) shift = false;
            service.glide(suggestions.get(0));
        }
        build();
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
                24 * u, 24 * u, paint);
        paint.clearShadowLayer();
        for (int r = 0; r < p.rows.length; r++) {
            for (int c = 0; c < p.rows[r].length; c++) {
                float x = p.rowLeft(r) + c * p.cellWidth, y = p.top + POPUP_PADDING * u + r * p.cellHeight;
                boolean chosen = r == p.row && c == p.column;
                if (chosen) {
                    fill(0xFF3B82F6);
                    canvas.drawRoundRect(x + u, y, x + p.cellWidth - u,
                            y + p.cellHeight, 14 * u, 14 * u, paint);
                }
                draw(canvas, cased(p.rows[r][c]), x + p.cellWidth / 2, y + p.cellHeight / 2,
                        72 * u, chosen ? 0xFFFFFFFF : text);
            }
        }
    }

    private float gridTop() {
        return (TOOLBAR + PADDING + EMOJI_TITLE) * unit();
    }

    private float gridBottom() {
        return (TOOLBAR + PADDING + EMOJI_EXTRA - EMOJI_TABS) * unit() + keysHeight();
    }

    private float gridLeft() {
        return pref("hand", 0) == 2 ? getWidth() * .18f : 0;
    }

    private float gridWidth() {
        return getWidth() * (pref("hand", 0) == 0 ? 1 : .82f);
    }

    private float cellWidth() {
        return gridWidth() / Emojis.COLUMNS;
    }

    /** Cinq rangées sont visibles à la fois. */
    private float cellHeight() {
        return (gridBottom() - gridTop()) / 5;
    }

    private int firstRow() {
        return (int) ((scroll + cellHeight() / 2) / cellHeight());
    }

    private float maxScroll() {
        return Math.max(0, emojis.rows() * cellHeight() - (gridBottom() - gridTop()));
    }

    private void scrollTo(float y) {
        scroll = Math.max(0, Math.min(y, maxScroll()));
        invalidate();
    }

    private void drawEmojis(Canvas canvas, int hint) {
        float u = unit(), width = cellWidth(), height = cellHeight();
        float left = gridLeft(), top = gridTop();
        fill(hint);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(38 * u);
        canvas.drawText(Emojis.TITLES[emojis.group(firstRow())], left + 30 * u,
                top - 22 * u, paint);
        canvas.save();
        canvas.clipRect(left, top, left + gridWidth(), gridBottom());
        float size = Math.min(width * .66f, height * .72f);
        for (int row = (int) (scroll / height); row < emojis.rows()
                && row * height - scroll < gridBottom() - top; row++) {
            for (int column = 0; column < Emojis.COLUMNS; column++) {
                String emoji = emojis.cells.get(row * Emojis.COLUMNS + column);
                if (!emoji.isEmpty()) {
                    draw(canvas, emoji, left + (column + .5f) * width,
                            top + (row + .5f) * height - scroll, size, 0xFF000000);
                }
            }
        }
        canvas.restore();
    }

    /** La case d'emoji sous le doigt, sous forme de touche ; null sur une case vide. */
    private Key emojiAt(float x, float y) {
        float width = cellWidth(), height = cellHeight();
        int column = Math.min(Emojis.COLUMNS - 1, (int) ((x - gridLeft()) / width));
        int row = (int) ((y - gridTop() + scroll) / height);
        int index = row * Emojis.COLUMNS + column;
        if (index < 0 || index >= emojis.cells.size() || emojis.cells.get(index).isEmpty()) {
            return null;
        }
        Key k = new Key("emo", emojis.cells.get(index), null, 0, 0, 0);
        float left = gridLeft() + column * width;
        float top = gridTop() + row * height - scroll;
        k.box.set(left, top, left + width, top + height);
        return k;
    }

    private void typeEmoji(String emoji) {
        if (!service.type(emoji)) return;
        // Il passe en tête des récents ; la grille ne bougera qu'à la prochaine ouverture.
        StringBuilder recents = new StringBuilder(emoji);
        int count = 1;
        for (String old : prefs.getString("recents", "").split(" ")) {
            if (old.isEmpty() || old.equals(emoji) || count++ >= RECENTS) continue;
            recents.append(' ').append(old);
        }
        prefs.edit().putString("recents", recents.toString()).apply();
    }

    @Override
    public void computeScroll() {
        if (page == EMOJIS && scroller != null && scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrY());
            postInvalidateOnAnimation();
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
            case "i_theme":
                canvas.drawCircle(0, 0, 14, paint);
                for (int i = 0; i < 8; i++) {
                    double angle = i * Math.PI / 4;
                    float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                    line(canvas, 23 * cos, 23 * sin, 30 * cos, 30 * sin);
                }
                break;
            case "i_doublespace": draw(canvas, ", .", 0, -6, 56, color); break;
            case "i_font": draw(canvas, "Aa", 0, 0, 50, color); break;
            case "i_numbers": draw(canvas, "123", 0, 0, 40, color); break;
            case "i_textsize": draw(canvas, "tT", 0, 0, 50, color); break;
            case "i_symbols": draw(canvas, "@", 0, 0, 58, color); break;
            case "i_edit":
                line(canvas, 0, -24, 0, 24);
                line(canvas, -9, -28, 9, -28);
                line(canvas, -9, 28, 9, 28);
                line(canvas, -30, 0, -20, -10);
                line(canvas, -30, 0, -20, 10);
                line(canvas, 30, 0, 20, -10);
                line(canvas, 30, 0, 20, 10);
                break;
            case "i_lang":
                canvas.drawCircle(0, 0, 28, paint);
                canvas.drawOval(-13, -28, 13, 28, paint);
                line(canvas, -28, 0, 28, 0);
                break;
            case "i_sound":
                path.moveTo(-28, -10);
                path.lineTo(-14, -10);
                path.lineTo(3, -25);
                path.lineTo(3, 25);
                path.lineTo(-14, 10);
                path.lineTo(-28, 10);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawArc(-8, -16, 24, 16, -50, 100, false, paint);
                canvas.drawArc(-18, -28, 36, 28, -45, 90, false, paint);
                break;
            case "i_vibration":
                canvas.drawRoundRect(-14, -28, 14, 28, 7, 7, paint);
                line(canvas, -27, -12, -27, 12);
                line(canvas, 27, -12, 27, 12);
                break;
            case "i_hand":
                canvas.drawRoundRect(-22, -28, 22, 28, 8, 8, paint);
                line(canvas, -8, 12, 14, 12);
                line(canvas, 4, 2, 14, 12);
                break;
            case "i_height":
                line(canvas, 0, -28, 0, 28);
                line(canvas, 0, -28, -11, -17);
                line(canvas, 0, -28, 11, -17);
                line(canvas, 0, 28, -11, 17);
                line(canvas, 0, 28, 11, 17);
                break;
            case "i_settings":
                canvas.drawCircle(0, 0, 9, paint);
                canvas.drawCircle(0, 0, 21, paint);
                for (int i = 0; i < 8; i++) {
                    double angle = i * Math.PI / 4;
                    float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                    line(canvas, 22 * cos, 22 * sin, 29 * cos, 29 * sin);
                }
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
            if (page != PANEL && y >= k.box.top && y < k.box.bottom) {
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
                trail.clear();
                addPoint(downX, downY);
                pressed = find(e.getX(i), e.getY(i));
                onGrid = page == EMOJIS && downY >= gridTop() && downY < gridBottom()
                        && downX >= gridLeft() && downX < gridLeft() + gridWidth();
                if (onGrid) {
                    // Toucher la grille arrête le défilement lancé.
                    scroller.forceFinished(true);
                    scrollStart = scroll;
                    scrolling = false;
                    if (velocity != null) velocity.recycle();
                    velocity = VelocityTracker.obtain();
                    velocity.addMovement(e);
                    pressed = emojiAt(downX, downY);
                    postDelayed(longPress, 350);
                    break;
                }
                if (pressed != null) {
                    // Effacer vibre au moment de la suppression (voir tap).
                    // Les boutons d'intensité font sentir le nouveau niveau (voir tap).
                    if (!pressed.id.equals("delete") && !pressed.id.equals("vib_less")
                            && !pressed.id.equals("vib_more")) {
                        feedback();
                    }
                    postDelayed(longPress, 350);
                } else if (page != PANEL && page != VIBRATION && pref("hand", 0) != 0
                        && e.getY(i) > TOOLBAR * unit()) {
                    prefs.edit().putInt("hand", 0).apply(); // retour en pleine largeur
                    build();
                }
                invalidate();
                break;
            case MotionEvent.ACTION_MOVE:
                int index = e.findPointerIndex(pointer);
                if (index < 0) break;
                if (onGrid && popup == null) {
                    velocity.addMovement(e);
                    float moved = e.getY(index) - downY;
                    if (!scrolling && Math.abs(moved) > 25 * unit()) {
                        scrolling = true;
                        removeCallbacks(longPress);
                        pressed = null;
                    }
                    if (scrolling) scrollTo(scrollStart - moved);
                    break;
                }
                if (pressed == null) break;
                if (popup != null) {
                    movePopup(e.getX(index), e.getY(index));
                } else if (pressed.id.equals("delete") && longPressed
                        && e.getX(index) - downX < -150 * unit()) {
                    // Effacer maintenu puis glissé d'un coup à gauche : tout disparaît.
                    release();
                    service.deleteAll();
                    feedback();
                    post(this::textChanged);
                } else if (pressed.id.equals("space") && page != NUMPAD) {
                    moveCursor(e.getX(index));
                } else {
                    glideTo(e, index);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(i) != pointer) break;
                if (onGrid && scrolling) {
                    velocity.computeCurrentVelocity(1000);
                    scroller.fling(0, (int) scroll, 0, (int) -velocity.getYVelocity(pointer),
                            0, 0, 0, (int) maxScroll());
                    postInvalidateOnAnimation();
                }
                finish();
                break;
            case MotionEvent.ACTION_CANCEL:
                release();
                break;
        }
        return true;
    }

    /** Glisser sur la barre d'espace déplace le curseur. */
    private void moveCursor(float x) {
        float u = unit();
        if (!movingCursor) {
            if (Math.abs(x - downX) < 45 * u) return;
            removeCallbacks(longPress);
            movingCursor = true;
            cursorX = downX;
            suggestions.clear();
            build();
            // La touche a été reconstruite : on la retrouve sous le point de départ.
            pressed = find(downX, downY);
        }
        float step = 32 * u;
        while (Math.abs(x - cursorX) >= step) {
            boolean right = x > cursorX;
            service.moveCursor(right);
            cursorX += right ? step : -step;
        }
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
            vibrator.vibrate(VibrationEffect.createOneShot(
                    VIBRATION_MS[intensity()], VIBRATION_FORCE[intensity()]), new AudioAttributes.Builder()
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
        } else if (pressed.id.equals("vibration")) {
            release();
            open(VIBRATION);
        } else if (pressed.id.equals("emo")) {
            String[] tones = emojis.tones(pressed.label);
            if (tones == null) return;
            longPressed = true;
            feedback();
            Popup p = new Popup();
            float u = unit();
            p.rows = new String[][] {tones};
            p.cellWidth = 1090 * u / 8;
            p.cellHeight = 175 * u;
            p.left = pressed.box.centerX() - p.cellWidth / 2;
            p.left = Math.max(49 * u,
                    Math.min(p.left, getWidth() - 49 * u - tones.length * p.cellWidth));
            p.top = pressed.box.top - p.cellHeight - 2 * POPUP_PADDING * u;
            popup = p;
            showPopup();
            invalidate();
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
        if (gliding) {
            finishGlide();
            return;
        }
        if (movingCursor) {
            release();
            return;
        }
        Key k = pressed;
        boolean held = longPressed;
        String chosen = popup == null ? null : cased(popup.rows[popup.row][popup.column]);
        release();
        if (k == null) return;
        if (k.id.equals("emo")) {
            if (chosen != null) {
                typeEmoji(chosen);
            } else if (!held) {
                feedback();
                typeEmoji(k.label);
            }
        } else if (chosen != null) {
            if (shift && !capsLock) shift = false;
            typeAndRefresh(chosen);
            post(this::textChanged);
            invalidate();
        } else if (!held) {
            tap(k);
        }
    }

    private void typeAndRefresh(String text) {
        // Une ponctuation termine le mot : il est corrigé avant qu'elle s'écrive.
        if (text.length() == 1 && ".,;:!?".contains(text)) {
            String word = service.currentWord();
            String replacement = pendingCorrection(word);
            if (replacement != null) service.correctBeforePunctuation(word, replacement);
        }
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
        gliding = false;
        movingCursor = false;
        preview.clear();
        guessedSize = 0;
        glideNumber++;
        invalidate();
    }

    private void open(int newPage) {
        page = newPage;
        build();
    }

    private void tap(Key k) {
        if (k.id.startsWith("sugg")) {
            int index = k.id.charAt(4) - '0';
            if (index >= suggestions.size()) return;
            if (glideSuggestions) {
                chosenSuggestion = index;
                service.replaceGlided(suggestions.get(index));
            } else {
                service.complete(suggestions.get(index));
                post(this::textChanged);
            }
            invalidate();
            return;
        }
        if (k.id.startsWith("tab")) {
            scroller.forceFinished(true);
            scrollTo(emojis.start[k.id.charAt(3) - '0'] * cellHeight());
            return;
        }
        if (!k.id.equals("shift")) post(this::textChanged);
        switch (k.id) {
            case "panel":
                open(page == PANEL || page == LANG ? LETTERS : PANEL);
                break;
            case "style0":
            case "style1":
            case "style2":
            case "style3":
                prefs.edit().putInt("style", k.id.charAt(5) - '0').apply();
                build();
                break;
            case "vib_less":
            case "vib_more":
                int level = intensity() + (k.id.equals("vib_more") ? 1 : -1);
                prefs.edit().putInt("vibrationLevel", Math.max(0, Math.min(level, 4)))
                        .putInt("vibration", 1).apply();
                vibrate();
                break;
            case "vib_toggle": cycle("vibration", 1, 2); break;
            case "vib_done": open(PANEL); break;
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
            case "comma": typeAndRefresh(","); break;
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
                if (!correctOnSpace()) service.space();
                // Sur les pages de chiffres et symboles, espace ramène aux lettres
                // (sauf dans un champ numérique, où il n'y a rien à écrire en lettres).
                if (!numericField && (page == SYMBOLS || page == SYMBOLS2 || page == NUMPAD)) {
                    open(LETTERS);
                    service.updateShift();
                }
                break;
            case "symbols": open(SYMBOLS); break;
            case "abc": open(LETTERS); service.updateShift(); break;
            case "emoji":
                if (emojis == null) {
                    emojis = new Emojis(getContext());
                    scroller = new OverScroller(getContext());
                }
                String recents = prefs.getString("recents", "");
                emojis.arrange(recents);
                // Sans récents, on commence aux smileys.
                scroll = emojis.start[recents.isEmpty() ? 1 : 0] * cellHeight();
                open(EMOJIS);
                break;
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
            case "doublespace": cycle("doublespace", 0, 3); build(); break;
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
