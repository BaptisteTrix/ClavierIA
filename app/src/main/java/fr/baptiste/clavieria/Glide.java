package fr.baptiste.clavieria;

import java.io.BufferedReader;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Saisie glissée : compare le tracé du doigt au tracé idéal de chaque mot du dictionnaire.
 * Les coordonnées sont exprimées en largeurs de touche.
 */
class Glide {
    private static final int POINTS = 48;
    /** Écart toléré entre le bout du tracé et la première ou dernière lettre. */
    private static final float REACH = 1.3f;

    private static final class Word {
        final String text, letters;
        final int rank;

        Word(String text, String letters, int rank) {
            this.text = text;
            this.letters = letters;
            this.rank = rank;
        }
    }

    private static final class Match {
        final String text;
        final double score;

        Match(String text, double score) {
            this.text = text;
            this.score = score;
        }
    }

    private final List<Word> words = new ArrayList<>();

    /** Un mot par ligne, du plus fréquent au plus rare. */
    void load(BufferedReader reader) throws IOException {
        String line;
        for (int rank = 0; (line = reader.readLine()) != null; rank++) {
            words.add(new Word(line, letters(line), rank));
        }
    }

    /** Les lettres à parcourir : sans accents ni apostrophes, doubles lettres réunies. */
    static String letters(String word) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            String base = c == 'œ' ? "oe" : c == 'æ' ? "ae" : c == 'й' ? "й"
                    : Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).substring(0, 1);
            for (int j = 0; j < base.length(); j++) {
                char b = base.charAt(j);
                if (Character.isLetter(b)
                        && (out.length() == 0 || out.charAt(out.length() - 1) != b)) {
                    out.append(b);
                }
            }
        }
        return out.toString();
    }

    /**
     * @param keys centre {x, y} de chaque lettre du clavier affiché
     * @param path tracé du doigt : x0, y0, x1, y1…
     * @return les mots les plus probables, le meilleur en premier
     */
    static List<String> match(List<Glide> dictionaries, Map<Character, float[]> keys,
                              float[] path, int count) {
        List<Match> best = new ArrayList<>();
        if (path.length < 4) return new ArrayList<>();
        float[] drawn = resample(path);
        float length = length(path);
        for (Glide dictionary : dictionaries) {
            for (Word w : dictionary.words) {
                if (w.letters.length() < 2) continue;
                float[] first = keys.get(w.letters.charAt(0));
                float[] last = keys.get(w.letters.charAt(w.letters.length() - 1));
                if (first == null || last == null) continue;
                double start = Math.hypot(path[0] - first[0], path[1] - first[1]);
                double end = Math.hypot(path[path.length - 2] - last[0],
                        path[path.length - 1] - last[1]);
                if (start > REACH || end > REACH) continue;
                float[] ideal = new float[w.letters.length() * 2];
                boolean known = true;
                for (int i = 0; i < w.letters.length() && known; i++) {
                    float[] key = keys.get(w.letters.charAt(i));
                    known = key != null;
                    if (known) {
                        ideal[2 * i] = key[0];
                        ideal[2 * i + 1] = key[1];
                    }
                }
                if (!known) continue;
                float wanted = length(ideal);
                if (Math.abs(wanted - length) > 2 + .3f * wanted) continue;
                float[] shape = resample(ideal);
                double distance = 0;
                for (int i = 0; i < POINTS; i++) {
                    distance += Math.hypot(drawn[2 * i] - shape[2 * i],
                            drawn[2 * i + 1] - shape[2 * i + 1]);
                }
                // À tracé égal, le mot le plus courant l'emporte.
                double score = distance / POINTS + .12 * (start + end) + .06 * Math.log(w.rank + 10);
                add(best, new Match(w.text, score), count);
            }
        }
        List<String> out = new ArrayList<>();
        for (Match m : best) out.add(m.text);
        return out;
    }

    private static void add(List<Match> best, Match m, int count) {
        for (int i = 0; i < best.size(); i++) { // même mot dans deux langues
            if (best.get(i).text.equals(m.text)) {
                if (best.get(i).score <= m.score) return;
                best.remove(i);
                break;
            }
        }
        int at = 0;
        while (at < best.size() && best.get(at).score <= m.score) at++;
        best.add(at, m);
        if (best.size() > count) best.remove(count);
    }

    private static float length(float[] path) {
        float total = 0;
        for (int i = 2; i < path.length; i += 2) {
            total += (float) Math.hypot(path[i] - path[i - 2], path[i + 1] - path[i - 1]);
        }
        return total;
    }

    /** Le même tracé en points régulièrement espacés. */
    private static float[] resample(float[] path) {
        float[] out = new float[POINTS * 2];
        float step = length(path) / (POINTS - 1), walked = 0;
        int segment = 2;
        for (int i = 0; i < POINTS; i++) {
            float target = i * step;
            float size = 0;
            while (segment < path.length) {
                size = (float) Math.hypot(path[segment] - path[segment - 2],
                        path[segment + 1] - path[segment - 1]);
                if (walked + size >= target) break;
                walked += size;
                segment += 2;
            }
            if (segment >= path.length) {
                out[2 * i] = path[path.length - 2];
                out[2 * i + 1] = path[path.length - 1];
                continue;
            }
            float part = size == 0 ? 0 : (target - walked) / size;
            out[2 * i] = path[segment - 2] + part * (path[segment] - path[segment - 2]);
            out[2 * i + 1] = path[segment - 1] + part * (path[segment + 1] - path[segment - 1]);
        }
        return Arrays.copyOf(out, out.length);
    }
}
