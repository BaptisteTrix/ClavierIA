package fr.baptiste.clavieria;

import android.app.SearchManager;
import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.view.Window;
import android.view.inputmethod.InputMethodInfo;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

public class ClavierService extends InputMethodService {
    private KeyboardView keyboard;
    /** Vrai juste après l'espace ajouté automatiquement derrière un point. */
    private boolean autoSpaced;
    /** Dernier mot écrit en glissant, avec l'espace ajouté devant ; null sinon. */
    private String glided;
    /** Vrai juste après un mot choisi dans la barre, suivi de son espace. */
    private boolean completed;
    /** Vrai si cet espace vient d'une correction : un second appui compte comme double espace. */
    private boolean bySpace;
    /** Dernière correction automatique, pour pouvoir l'annuler avec effacer. */
    private String typedWord, correctedWord;
    /** Mot que l'utilisateur a rétabli : on ne le corrige plus. */
    private String rejected;

    @Override
    public View onCreateInputView() {
        keyboard = new KeyboardView(this);
        return keyboard;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        autoSpaced = false;
        glided = null;
        completed = false;
        correctedWord = null;
        rejected = null;
        int type = info.inputType & InputType.TYPE_MASK_CLASS;
        boolean numeric = type == InputType.TYPE_CLASS_NUMBER
                || type == InputType.TYPE_CLASS_PHONE
                || type == InputType.TYPE_CLASS_DATETIME;
        int wanted = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean validate = (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0
                && wanted != EditorInfo.IME_ACTION_NONE
                && wanted != EditorInfo.IME_ACTION_UNSPECIFIED;
        keyboard.reset(numeric, validate);
        updateShift();
        colorNavigationBar();
    }

    @Override
    public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd,
                                  int candStart, int candEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candStart, candEnd);
        updateShift();
        if (keyboard != null) keyboard.textChanged();
    }

    /** Majuscule automatique en début de phrase, si le champ le demande. */
    void updateShift() {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo info = getCurrentInputEditorInfo();
        if (keyboard == null || ic == null || info == null) return;
        keyboard.setAutoShift(info.inputType != InputType.TYPE_NULL
                && (ic.getCursorCapsMode(info.inputType) != 0 || isProse() && afterPeriod(ic)));
    }

    private static boolean afterPeriod(InputConnection ic) {
        CharSequence before = ic.getTextBeforeCursor(2, 0);
        return before != null && before.toString().equals(". ");
    }

    /** Retourne vrai si un espace a été ajouté derrière un point. */
    boolean type(String text) {
        autoSpaced = false;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return false;
        // Une lettre tapée après un mot glissé commence un nouveau mot.
        if (text.length() == 1 && Character.isLetter(text.charAt(0)) && endsWithGlided(ic)) {
            text = " " + text;
        }
        glided = null;
        // La ponctuation se colle au mot choisi dans la barre.
        if (completed && (text.equals(".") || text.equals(","))) {
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            if (before != null && before.toString().equals(" ")) ic.deleteSurroundingText(1, 0);
        }
        completed = false;
        if (text.equals(".") && isProse()) {
            // Points de suspension : le nouveau point se colle au précédent.
            if (afterPeriod(ic)) ic.deleteSurroundingText(1, 0);
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            // Pas d'espace après un chiffre, pour garder « 3.14 ».
            if (before != null && before.length() == 1 && !Character.isDigit(before.charAt(0))
                    && !Character.isWhitespace(nextChar(ic))) {
                ic.commitText(". ", 1);
                autoSpaced = true;
                return true;
            }
        }
        // La virgule est suivie tout de suite d'un espace, sauf après un chiffre (« 3,14 »).
        if (text.equals(",") && isProse()) {
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            if (before != null && before.length() == 1 && !Character.isDigit(before.charAt(0))
                    && !Character.isWhitespace(nextChar(ic))) {
                ic.commitText(", ", 1);
                autoSpaced = true;
                return false;
            }
        }
        // Une lettre tapée juste après une virgule en est séparée par un espace.
        if (text.length() == 1 && Character.isLetter(text.charAt(0)) && isProse()) {
            CharSequence before = ic.getTextBeforeCursor(1, 0);
            if (before != null && before.toString().equals(",")) text = " " + text;
        }
        ic.commitText(text, 1);
        return false;
    }

    /** La saisie glissée est réservée au texte : ni adresses ni mots de passe. */
    boolean canGlide() {
        return isProse();
    }

    /** Écrit un mot tracé au doigt, précédé d'un espace s'il le faut. */
    void glide(String word) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        autoSpaced = false;
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        boolean space = before != null && before.length() == 1
                && !Character.isWhitespace(before.charAt(0))
                && "('’-@\"".indexOf(before.charAt(0)) < 0;
        glided = (space ? " " : "") + word;
        ic.commitText(glided, 1);
    }

    /** Remplace le dernier mot glissé par une autre proposition. */
    void replaceGlided(String word) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || !endsWithGlided(ic)) return;
        String prefix = glided.startsWith(" ") ? " " : "";
        ic.beginBatchEdit();
        ic.deleteSurroundingText(glided.length(), 0);
        glided = prefix + word;
        ic.commitText(glided, 1);
        ic.endBatchEdit();
    }

    private boolean endsWithGlided(InputConnection ic) {
        if (glided == null || !android.text.TextUtils.isEmpty(ic.getSelectedText(0))) return false;
        CharSequence before = ic.getTextBeforeCursor(glided.length(), 0);
        return before != null && before.toString().equals(glided);
    }

    boolean hasGlided() {
        InputConnection ic = getCurrentInputConnection();
        return ic != null && endsWithGlided(ic);
    }

    /** Le mot en cours de frappe, vide s'il n'y en a pas à corriger. */
    String currentWord() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || !isProse() || !android.text.TextUtils.isEmpty(ic.getSelectedText(0))) {
            return "";
        }
        CharSequence after = ic.getTextAfterCursor(1, 0);
        if (after != null && after.length() == 1 && Character.isLetter(after.charAt(0))) return "";
        CharSequence before = ic.getTextBeforeCursor(48, 0);
        if (before == null) return "";
        int start = before.length();
        while (start > 0 && (Character.isLetter(before.charAt(start - 1))
                || "'’-".indexOf(before.charAt(start - 1)) >= 0)) {
            start--;
        }
        while (start < before.length() && !Character.isLetter(before.charAt(start))) start++;
        return before.subSequence(start, before.length()).toString();
    }

    /** Remplace le mot en cours par la proposition choisie, suivie d'un espace. */
    void complete(String word) {
        InputConnection ic = getCurrentInputConnection();
        String current = currentWord();
        if (ic == null || current.isEmpty()) return;
        char next = nextChar(ic);
        boolean spaced = next == ' ';
        boolean punctuated = ".,;:!?)".indexOf(next) >= 0;
        String inserted = spaced || punctuated ? word : word + " ";
        ic.beginBatchEdit();
        ic.deleteSurroundingText(current.length(), 0);
        // En revenant sur un ancien mot, on passe l'espace existant au lieu d'en ajouter un.
        ic.commitText(inserted, spaced ? 2 : 1);
        ic.endBatchEdit();
        completed = !spaced && !punctuated;
        bySpace = false;
    }

    /** Le caractère qui suit le curseur, ou 0 à la fin du texte. */
    private static char nextChar(InputConnection ic) {
        CharSequence after = ic.getTextAfterCursor(1, 0);
        return after == null || after.length() == 0 ? 0 : after.charAt(0);
    }

    /** Corrige le mot en cours sans rien ajouter, juste avant une ponctuation. */
    void correctBeforePunctuation(String typed, String word) {
        InputConnection ic = getCurrentInputConnection();
        String current = currentWord();
        if (ic == null || current.isEmpty()) return;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(current.length(), 0);
        ic.commitText(word, 1);
        ic.endBatchEdit();
        completed = false;
        typedWord = typed;
        correctedWord = word;
    }

    /** Le mot en cours peut-il être remplacé sans qu'on le demande ? */
    boolean canCorrect(String word) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || word.isEmpty() || word.equals(rejected)) return false;
        // Rien dans un lien ou une adresse tapés au milieu d'un message.
        CharSequence before = ic.getTextBeforeCursor(word.length() + 1, 0);
        if (before == null || before.length() <= word.length()) return true;
        char previous = before.charAt(0);
        return Character.isWhitespace(previous) || "(\"«".indexOf(previous) >= 0;
    }

    /** La barre d'espace applique la proposition du correcteur. */
    void correct(String typed, String word) {
        InputConnection ic = getCurrentInputConnection();
        boolean spaced = ic != null && nextChar(ic) == ' ';
        complete(word);
        bySpace = true;
        typedWord = spaced ? typed + " " : typed;
        // Ce qui précède le curseur après la correction, pour pouvoir l'annuler.
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(word.length() + 1, 0);
        correctedWord = before != null && before.toString().endsWith(" ") ? word + " " : word;
    }

    /** Effacer juste après une correction rend le mot tel qu'il a été tapé. */
    private boolean undoCorrection(InputConnection ic) {
        if (correctedWord == null) return false;
        CharSequence before = ic.getTextBeforeCursor(correctedWord.length(), 0);
        if (before == null || !before.toString().equals(correctedWord)) return false;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(correctedWord.length(), 0);
        ic.commitText(typedWord, 1);
        ic.endBatchEdit();
        rejected = typedWord.trim();
        correctedWord = null;
        return true;
    }

    /** Déplace le curseur d'un caractère, sans sortir du texte. */
    void moveCursor(boolean right) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence next = right ? ic.getTextAfterCursor(1, 0) : ic.getTextBeforeCursor(1, 0);
        if (next != null && next.length() == 0) return;
        glided = null;
        completed = false;
        correctedWord = null;
        sendDownUpKeyEvents(right ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
    }

    /** Faux pour les adresses et les mots de passe, où il ne faut rien ajouter. */
    private boolean isProse() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null || (info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) {
            return false;
        }
        switch (info.inputType & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_URI:
            case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
                return false;
            default:
                return true;
        }
    }

    /** Faux seulement si l'application indique qu'il n'y a rien à effacer. */
    boolean canDelete() {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo info = getCurrentInputEditorInfo();
        if (ic == null || info == null || info.inputType == InputType.TYPE_NULL) return true;
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        return before == null || before.length() > 0
                || !android.text.TextUtils.isEmpty(ic.getSelectedText(0));
    }

    void delete() {
        autoSpaced = false;
        completed = false;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && android.text.TextUtils.isEmpty(ic.getSelectedText(0))
                && undoCorrection(ic)) {
            return;
        }
        correctedWord = null;
        // Juste après un mot glissé, effacer retire le mot entier.
        if (ic != null && endsWithGlided(ic)) {
            ic.deleteSurroundingText(glided.length(), 0);
            glided = null;
            return;
        }
        glided = null;
        // Un évènement touche gère la sélection et les emojis correctement.
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
    }

    /** Vide tout le champ de texte. */
    void deleteAll() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        autoSpaced = false;
        completed = false;
        glided = null;
        correctedWord = null;
        ic.beginBatchEdit();
        if (!android.text.TextUtils.isEmpty(ic.getSelectedText(0))) ic.commitText("", 1);
        ic.deleteSurroundingText(100000, 100000);
        ic.endBatchEdit();
    }

    void enter() {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo info = getCurrentInputEditorInfo();
        if (ic == null || info == null) return;
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean noAction = (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (!noAction && action != EditorInfo.IME_ACTION_NONE
                && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
    }

    void menu(int id) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.performContextMenuAction(id);
    }

    void switchKeyboard() {
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker();
    }

    /** Un double espace après un mot écrit une virgule ou un point, au choix. */
    void space() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        // L'espace est déjà là après un mot choisi : on n'en ajoute pas un second.
        if (completed && !bySpace) {
            completed = false;
            CharSequence last = ic.getTextBeforeCursor(1, 0);
            if (last != null && last.toString().equals(" ")) return;
        }
        // L'espace est déjà là après un point ou une virgule : on n'en ajoute pas un second.
        CharSequence two = ic.getTextBeforeCursor(2, 0);
        if (autoSpaced && two != null
                && (two.toString().equals(". ") || two.toString().equals(", "))) {
            autoSpaced = false;
            return;
        }
        CharSequence before = ic.getTextBeforeCursor(2, 0);
        String mark = keyboard == null ? "" : keyboard.doubleSpace();
        completed = false;
        if (!mark.isEmpty() && before != null && before.length() == 2 && before.charAt(1) == ' '
                && Character.isLetterOrDigit(before.charAt(0))) {
            ic.deleteSurroundingText(1, 0);
            type(mark + " ");
            autoSpaced = true;
        } else {
            type(" ");
        }
    }

    void arrow(int code) {
        sendDownUpKeyEvents(code);
    }

    /** Passe au clavier de saisie vocale installé sur le téléphone. */
    void voice() {
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        for (InputMethodInfo method : manager.getEnabledInputMethodList()) {
            for (int i = 0; i < method.getSubtypeCount(); i++) {
                if ("voice".equals(method.getSubtypeAt(i).getMode())
                        && android.os.Build.VERSION.SDK_INT >= 28) {
                    switchInputMethod(method.getId());
                    return;
                }
            }
        }
        Toast.makeText(this, "Aucune saisie vocale disponible", Toast.LENGTH_SHORT).show();
    }

    void openSettings() {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** La zone sous le clavier prend la couleur du thème. */
    @SuppressWarnings("deprecation")
    void colorNavigationBar() {
        Window window = getWindow().getWindow();
        if (window == null || keyboard == null) return;
        window.setNavigationBarColor(keyboard.navigationColor());
        View decor = window.getDecorView();
        // 0x10 = icônes sombres dans la barre de navigation.
        int flags = decor.getSystemUiVisibility() & ~0x10;
        decor.setSystemUiVisibility(keyboard.isDark() ? flags : flags | 0x10);
    }

    /** Recherche sur le web le texte sélectionné, seulement à la demande. */
    void search() {
        InputConnection ic = getCurrentInputConnection();
        CharSequence selected = ic == null ? null : ic.getSelectedText(0);
        Intent intent = new Intent(Intent.ACTION_WEB_SEARCH)
                .putExtra(SearchManager.QUERY, selected == null ? "" : selected.toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            Toast.makeText(this, "Aucune application de recherche", Toast.LENGTH_SHORT).show();
        }
    }
}
