package fr.baptiste.clavieria;

import android.content.Context;
import android.graphics.Paint;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Tous les emojis par catégorie, limités à ceux que le téléphone sait dessiner. */
final class Emojis {
    static final int COLUMNS = 8;
    static final String[] TITLES = {"Utilisés récemment", "Smileys et émotions",
            "Personnes et corps", "Animaux et nature", "Nourriture et boissons",
            "Voyages et lieux", "Activités", "Objets", "Symboles", "Drapeaux"};
    static final String[] ICONS = {"🕘", "😀", "👋", "🐻", "🍔", "🚗", "⚽", "💡", "🔣", "🏁"};

    private final List<List<String>> groups = new ArrayList<>();
    private final Set<String> toned = new HashSet<>();
    private final Paint paint = new Paint();

    /** La grille, rangée par rangée ; les cases vides terminent une catégorie. */
    final List<String> cells = new ArrayList<>();
    /** Première rangée de chaque catégorie (0 = récents). */
    final int[] start = new int[TITLES.length];

    Emojis(Context context) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("emoji.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.startsWith("#")) {
                    groups.add(new ArrayList<>());
                    continue;
                }
                String[] parts = line.split(" ");
                if (!paint.hasGlyph(parts[0])) continue;
                groups.get(groups.size() - 1).add(parts[0]);
                if (parts.length > 1) toned.add(parts[0]);
            }
        } catch (IOException e) {
            groups.clear();
        }
    }

    /** Reconstruit la grille, les derniers emojis utilisés en tête. */
    void arrange(String recents) {
        cells.clear();
        for (int g = 0; g < TITLES.length; g++) {
            start[g] = cells.size() / COLUMNS;
            if (g == 0) {
                if (!recents.isEmpty()) for (String e : recents.split(" ")) cells.add(e);
            } else if (g <= groups.size()) {
                cells.addAll(groups.get(g - 1));
            }
            while (cells.size() % COLUMNS != 0) cells.add("");
        }
    }

    int rows() {
        return cells.size() / COLUMNS;
    }

    int group(int row) {
        int group = 0;
        for (int g = 0; g < start.length; g++) {
            if (start[g] <= row) group = g;
        }
        return group;
    }

    /** L'emoji et ses cinq couleurs de peau, ou null s'il n'en a pas. */
    String[] tones(String emoji) {
        if (!toned.contains(emoji)) return null;
        List<String> all = new ArrayList<>();
        all.add(emoji);
        int first = Character.charCount(emoji.codePointAt(0));
        String rest = emoji.substring(first);
        if (rest.startsWith("\uFE0F")) rest = rest.substring(1);
        for (int tone = 0x1F3FB; tone <= 0x1F3FF; tone++) {
            String variant = emoji.substring(0, first) + new String(Character.toChars(tone)) + rest;
            if (paint.hasGlyph(variant)) all.add(variant);
        }
        return all.size() > 1 ? all.toArray(new String[0]) : null;
    }
}
