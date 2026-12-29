package fr.baptiste.clavieria;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;

import java.util.ArrayList;
import java.util.List;

/** Clavier dessiné d'un seul bloc : la barre d'outils touche directement les touches. */
class KeyboardView extends View {
    private static final int LETTERS = 0, SYMBOLS = 1, EMOJIS = 2;
    private static final float TOOLBAR_DP = 44, ROW_DP = 56;

    private static final class Key {
        final String label, hint;
        final float x, width; // en dixièmes de la largeur
        final int row;        // -1 : barre d'outils
        final RectF box = new RectF();

        Key(String label, String hint, float x, float width, int row) {
            this.label = label;
            this.hint = hint;
            this.x = x;
            this.width = width;
            this.row = row;
        }
    }

    private final ClavierService service;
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

    private void onLongPress() {
        if (pressed == null) return;
        if (pressed.label.equals("⌫")) {
            repeatDelete();
        } else if (pressed.hint != null) {
            longPressed = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            service.type(pressed.hint);
            invalidate();
        }
    }

    private final Runnable repeat = this::repeatDelete;

    private void repeatDelete() {
        if (pressed == null) return;
        longPressed = true;
        service.delete();
        postDelayed(repeat, 50);
    }

    KeyboardView(ClavierService service) {
        super(service);
        this.service = service;
        dp = getResources().getDisplayMetrics().density;
        setHapticFeedbackEnabled(true);
        build();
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

    private void row(int row, float x, float width, String chars, String hints) {
        String[] c = chars.split(" ");
        String[] h = hints == null ? null : hints.split(" ");
        for (int i = 0; i < c.length; i++) {
            keys.add(new Key(c[i], h == null ? null : h[i], x + i * width, width, row));
        }
    }

    private void build() {
        keys.clear();
        String[] tools = {"⌨", "Tout", "Copier", "Coller"};
        for (int i = 0; i < tools.length; i++) {
            keys.add(new Key(tools[i], null, i * 2.5f, 2.5f, -1));
        }
        if (page == LETTERS) {
            row(0, 0, 1, "q w e r t y u i o p", "1 2 3 4 5 6 7 8 9 0");
            row(1, 0.5f, 1, "a s d f g h j k l", "@ # $ _ & - + ( )");
            keys.add(new Key("⇧", null, 0, 1.5f, 2));
            row(2, 1.5f, 1, "z x c v b n m", "* \" ' : ; ! ?");
        } else if (page == SYMBOLS) {
            row(0, 0, 1, "1 2 3 4 5 6 7 8 9 0", null);
            row(1, 0, 1, "@ # € _ & - + ( ) /", null);
            keys.add(new Key("$", null, 0, 1.5f, 2));
            row(2, 1.5f, 1, "* \" ' : ; ! ?", null);
        } else {
            row(0, 0, 1, "😀 😂 🤣 😊 😍 😘 😎 🤔 😅 😉", null);
            row(1, 0, 1, "😢 😭 😡 😱 😴 🙄 😬 🥳 🤯 🥰", null);
            keys.add(new Key("💀", null, 0, 1.5f, 2));
            row(2, 1.5f, 1, "👍 👎 👏 🙏 🔥 ✨ 🎉", null);
        }
        keys.add(new Key("⌫", null, 8.5f, 1.5f, 2));
        keys.add(new Key(page == LETTERS ? "?123" : "ABC", null, 0, 1.5f, 3));
        keys.add(new Key("☺", null, 1.5f, 1, 3));
        keys.add(new Key(",", null, 2.5f, 1, 3));
        keys.add(new Key("English", null, 3.5f, 4, 3));
        keys.add(new Key(".", null, 7.5f, 1, 3));
        keys.add(new Key("↵", null, 8.5f, 1.5f, 3));
        place();
        invalidate();
    }

    private void place() {
        float unit = getWidth() / 10f;
        for (Key k : keys) {
            float top = k.row < 0 ? 0 : (TOOLBAR_DP + k.row * ROW_DP) * dp;
            float height = (k.row < 0 ? TOOLBAR_DP : ROW_DP) * dp;
            k.box.set(k.x * unit, top, (k.x + k.width) * unit, top + height);
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int height = Math.round((TOOLBAR_DP + 4 * ROW_DP) * dp) + bottomInset;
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
        canvas.drawColor(0xFF252525);
        paint.setColor(0xFF121212);
        canvas.drawRect(0, 0, getWidth(), TOOLBAR_DP * dp, paint);
        for (Key k : keys) {
            boolean letter = page == LETTERS && k.hint != null;
            boolean light = letter || k.label.equals("English")
                    || (page != LETTERS && k.row >= 0 && k.row < 3 && !k.label.equals("⌫"));
            if (k.row >= 0) {
                paint.setColor(k == pressed ? 0xFF808080 : light ? 0xFF595959 : 0xFF202020);
                canvas.drawRoundRect(k.box.left + 3 * dp, k.box.top + 4 * dp,
                        k.box.right - 3 * dp, k.box.bottom - 4 * dp, 7 * dp, 7 * dp, paint);
            }
            String label = letter && shift ? k.label.toUpperCase() : k.label;
            float size = k.row < 0 ? 16 : letter ? 25 : label.length() > 2 ? 17 : 22;
            paint.setColor(k.label.equals("⇧") && capsLock ? 0xFF9DB7F0
                    : k.label.equals("⇧") && !shift ? 0xFF999999 : 0xFFF0F0F0);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(size * dp);
            canvas.drawText(label, k.box.centerX(),
                    k.box.centerY() - (paint.ascent() + paint.descent()) / 2, paint);
            if (letter) {
                paint.setColor(0xFF999999);
                paint.setTextAlign(Paint.Align.RIGHT);
                paint.setTextSize(11 * dp);
                canvas.drawText(k.hint, k.box.right - 7 * dp, k.box.top + 17 * dp, paint);
            }
        }
    }

    private Key find(float x, float y) {
        Key best = null;
        float bestDistance = Float.MAX_VALUE;
        for (Key k : keys) {
            if (k.box.contains(x, y)) return k;
            // Les bords des rangées décalées reviennent à la touche la plus proche.
            if (y >= k.box.top && y < k.box.bottom) {
                float d = Math.abs(x - k.box.centerX());
                if (d < bestDistance) {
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
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    postDelayed(longPress, 350);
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

    private void finish() {
        Key k = pressed;
        boolean done = longPressed;
        release();
        if (k != null && !done) tap(k);
    }

    private void release() {
        removeCallbacks(longPress);
        removeCallbacks(repeat);
        pressed = null;
        pointer = -1;
        longPressed = false;
        invalidate();
    }

    private void tap(Key k) {
        switch (k.label) {
            case "⌨": service.switchKeyboard(); break;
            case "Tout": service.menu(android.R.id.selectAll); break;
            case "Copier": service.menu(android.R.id.copy); break;
            case "Coller": service.menu(android.R.id.paste); break;
            case "⌫": service.delete(); break;
            case "↵": service.enter(); break;
            case "English": service.type(" "); break;
            case "?123": page = SYMBOLS; build(); break;
            case "ABC": page = LETTERS; build(); service.updateShift(); break;
            case "☺": page = EMOJIS; build(); break;
            case "⇧":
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
                boolean upper = page == LETTERS && k.hint != null && shift;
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
