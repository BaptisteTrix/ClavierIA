package fr.baptiste.clavieria;

import java.io.BufferedReader;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saisie glissée : compare le tracé du doigt au tracé idéal de chaque mot du dictionnaire.
 * Les coordonnées sont exprimées en largeurs de touche.
 */
class Glide {
    private static final int POINTS = 48;
    /** Écart toléré entre le bout du tracé et la première ou dernière lettre. */
    private static final float REACH = 1.3f;

    private static final class Word {
        final String text, letters, plain;
        final int rank;

        Word(String text, String letters, int rank) {
            this.text = text;
            this.letters = letters;
            plain = plain(text);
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
    private final Map<String, Integer> ranks = new HashMap<>();

    /** Un mot par ligne, du plus fréquent au plus rare. */
    void load(BufferedReader reader) throws IOException {
        String line;
        for (int rank = 0; (line = reader.readLine()) != null; rank++) {
            words.add(new Word(line, letters(line), rank));
            ranks.put(line, rank);
        }
    }

    /** Le mot sans accents, apostrophes ni traits d'union, pour le correcteur. */
    static String plain(String word) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char c = Character.toLowerCase(word.charAt(i));
            if (!Character.isLetter(c)) continue;
            if (c == 'œ') out.append("oe");
            else if (c == 'æ') out.append("ae");
            else if (c == 'й') out.append(c);
            else out.append(Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0));
        }
        return out.toString();
    }

    /**
     * Correcteur : mots qui corrigent ou complètent ce qui est tapé, le plus probable en premier.
     * Une erreur sur une touche voisine compte moins qu'une autre.
     */
    static List<String> suggest(List<Glide> dictionaries, Map<Character, float[]> keys,
                                String typed, int count) {
        // « l'aut » : on complète « aut » et on remet « l' » devant.
        Matcher elided = elision(dictionaries, typed);
        if (elided != null) {
            List<String> out = new ArrayList<>();
            for (String word : suggest(dictionaries, keys, elided.group(2), count)) {
                out.add(elided.group(1).toLowerCase() + word);
            }
            return out;
        }
        List<Match> best = new ArrayList<>();
        String t = plain(typed);
        if (t.isEmpty()) return new ArrayList<>();
        double allowed = t.length() < 2 ? 0 : t.length() == 2 ? .7 : t.length() < 6 ? 1 : 2;
        for (Glide dictionary : dictionaries) {
            for (Word w : dictionary.words) {
                double cost;
                if (w.plain.startsWith(t)) {
                    int more = w.plain.length() - t.length();
                    cost = more == 0 ? 0 : 1.6 + .12 * more;
                } else {
                    if (allowed == 0 || Math.abs(w.plain.length() - t.length()) > allowed) continue;
                    double errors = distance(t, w.plain, keys, allowed);
                    if (errors > allowed) continue;
                    cost = 3.2 * errors;
                }
                double score = cost + .55 * Math.log(w.rank + 10);
                // « très » passe devant « tres » : l'accent oublié est la faute la plus courante.
                if (cost == 0 && !w.text.equals(w.plain)) score -= .3;
                add(best, new Match(w.text, score), count);
            }
        }
        List<String> out = new ArrayList<>();
        for (Match m : best) out.add(m.text);
        String joined = joined(dictionaries, typed);
        if (joined != null) {
            out.remove(joined);
            out.add(0, joined);
            while (out.size() > count) out.remove(out.size() - 1);
        }
        return out;
    }

    private static final Pattern NO_APOSTROPHE =
            Pattern.compile("(jusqu|lorsqu|puisqu|qu|[ldjcnmts])([aeiouh].+)");
    /** À l'oral, « je » s'écrit aussi « j' » devant une consonne : « j'verrais ». */
    private static final Pattern SPOKEN_J = Pattern.compile("(j)([b-df-hj-np-tv-z].+)");

    /** Formes orales présentes telles quelles dans les listes, à écrire avec l'apostrophe. */
    private static final List<String> SPOKEN =
            Arrays.asList("jsuis", "jvais", "jte", "jme", "jpeux", "jsais");

    /**
     * « jaimerais » → « j'aimerais » : l'apostrophe a été oubliée devant un mot français connu.
     * Le dictionnaire français est le dernier de la liste.
     */
    private static String joined(List<Glide> dictionaries, String typed) {
        if (dictionaries.isEmpty() || typed.indexOf('\'') >= 0 || typed.indexOf('’') >= 0) {
            return null;
        }
        Matcher m = NO_APOSTROPHE.matcher(plain(typed));
        if (!m.matches()) {
            m = SPOKEN_J.matcher(plain(typed));
            // Seulement pour ce qui n'est pas déjà un mot (« jsp », « jour »).
            if (!m.matches() || rank(dictionaries, typed.toLowerCase()) >= 0
                    && !SPOKEN.contains(plain(typed))) {
                return null;
            }
        }
        Word rest = null;
        for (Word w : dictionaries.get(dictionaries.size() - 1).words) {
            if (w.plain.equals(m.group(2)) && w.text.indexOf('\'') < 0) {
                rest = w;
                break; // la liste va du plus fréquent au plus rare
            }
        }
        if (rest == null || rest.rank > 20000) return null;
        if (SPOKEN.contains(plain(typed))) return m.group(1) + "'" + rest.text;
        // Un mot courant tel quel (« lune », « donner ») reste entier.
        int known = rank(dictionaries, typed.toLowerCase());
        if (known >= 0 && known < (rest.rank + 1) * 8) return null;
        Integer french = dictionaries.get(dictionaries.size() - 1).ranks.get(typed.toLowerCase());
        if (french != null && french < 5000) return null;
        return m.group(1) + "'" + rest.text;
    }

    private static final Pattern ELISION = Pattern.compile(
            "((?:[ldjcnmts]|qu|jusqu|lorsqu|puisqu)['’])(.+)", Pattern.CASE_INSENSITIVE);

    /** Découpe « l'auto » en « l' » et « auto », sauf si le mot entier est connu. */
    private static Matcher elision(List<Glide> dictionaries, String typed) {
        Matcher m = ELISION.matcher(typed);
        if (!m.matches() || rank(dictionaries, typed.toLowerCase().replace('’', '\'')) >= 0) {
            return null;
        }
        return m;
    }

    private static int rank(List<Glide> dictionaries, String word) {
        int best = -1;
        for (Glide dictionary : dictionaries) {
            Integer rank = dictionary.ranks.get(word);
            if (rank != null && (best < 0 || rank < best)) best = rank;
        }
        return best;
    }

    /**
     * Le mot que la barre d'espace doit écrire à la place de celui tapé, ou null pour le garder.
     * Un mot connu n'est changé que pour un accent ou une apostrophe oubliés.
     *
     * @param found les propositions de {@link #suggest}
     */
    static String correction(List<Glide> dictionaries, String typed, List<String> found) {
        String t = typed.toLowerCase().replace('’', '\'');
        if (t.length() < 2 || found.isEmpty()) return null;
        Matcher elided = elision(dictionaries, t);
        if (elided != null) {
            String rest = elided.group(2);
            List<String> words = new ArrayList<>();
            for (String word : found) {
                if (word.startsWith(elided.group(1))) {
                    words.add(word.substring(elided.group(1).length()));
                }
            }
            String fixed = correction(dictionaries, rest, words);
            return fixed == null ? null : elided.group(1) + fixed;
        }
        int known = rank(dictionaries, t);
        // Un accent tapé est voulu : « là » ne redevient jamais « la ».
        if ((known >= 0 || t.length() <= 3) && !t.equals(plain(t)) && t.indexOf('\'') < 0 && t.indexOf('-') < 0) {
            return null;
        }
        // « ke » → « le » : mot de deux lettres inconnu ou rare, à une touche d'un mot très courant.
        if (t.length() == 2 && (known < 0 || known > 8000)) {
            for (String word : found) {
                int rank = rank(dictionaries, word);
                if (word.length() == 2 && rank >= 0 && rank < 100 && !plain(word).equals(plain(t))
                        && (word.charAt(0) == t.charAt(0) || word.charAt(1) == t.charAt(1))) {
                    return word;
                }
            }
        }
        if (SPOKEN.contains(t) && found.get(0).indexOf('\'') > 0) return found.get(0);
        for (String word : found) {
            if (!plain(word).equals(plain(t))) continue;
            if (word.equals(t)) continue;
            // « tres » → « très », mais « ou » reste « ou ».
            if (known < 0 || (rank(dictionaries, word) + 1) * 4 < known + 1) return word;
        }
        // Un mot composé de mots connus (« vingt-deux ») est terminé.
        if (known < 0 && t.indexOf('-') > 0) {
            boolean all = true;
            for (String part : t.split("-")) all &= rank(dictionaries, part) >= 0;
            if (all) return null;
        }
        // Le « j » du début n'est jamais retiré : « jverai » ne devient pas « vrai ».
        if (t.matches("j[b-df-hj-np-tv-z].+") && !found.get(0).startsWith("j")) return null;
        return known < 0 && t.length() > 2 && !found.get(0).equals(t) ? found.get(0) : null;
    }

    /** Lettres ajoutées, oubliées, remplacées ou inversées. */
    private static double distance(String a, String b, Map<Character, float[]> keys, double max) {
        double[] before = new double[b.length() + 1], previous = new double[b.length() + 1];
        double[] current = new double[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            double lowest = i;
            for (int j = 1; j <= b.length(); j++) {
                char x = a.charAt(i - 1), y = b.charAt(j - 1);
                double replace = 0;
                if (x != y) {
                    float[] p = keys.get(x), q = keys.get(y);
                    replace = p != null && q != null
                            && Math.hypot(p[0] - q[0], p[1] - q[1]) < 1.8 ? .7 : 1;
                }
                double d = Math.min(previous[j - 1] + replace,
                        Math.min(previous[j], current[j - 1]) + 1);
                if (i > 1 && j > 1 && x == b.charAt(j - 2) && a.charAt(i - 2) == y) {
                    d = Math.min(d, before[j - 2] + .7);
                }
                current[j] = d;
                lowest = Math.min(lowest, d);
            }
            if (lowest > max) return lowest;
            double[] spare = before;
            before = previous;
            previous = current;
            current = spare;
        }
        return previous[b.length()];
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
