package edu.ashoka.library.core;

/** A5 core: ISBN-10/ISBN-13 check-digit validation and normalisation (A4 A5, ER2). Pure, framework-free. */
public final class IsbnValidator {
    private IsbnValidator() {}

    /** Strips spaces/hyphens and returns a valid ISBN-13, converting ISBN-10; null if invalid. */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String d = raw.replaceAll("[^0-9Xx]", "").toUpperCase();
        if (d.length() == 13 && isValid13(d)) return d;
        if (d.length() == 10 && isValid10(d)) return to13(d);
        return null;
    }

    public static boolean isValid13(String d) {
        if (d == null || !d.matches("\\d{13}")) return false;
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (d.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        return (10 - sum % 10) % 10 == d.charAt(12) - '0';
    }

    public static boolean isValid10(String d) {
        if (d == null || !d.matches("\\d{9}[\\dX]")) return false;
        int sum = 0;
        for (int i = 0; i < 10; i++) {
            char c = d.charAt(i);
            sum += (10 - i) * (c == 'X' ? 10 : c - '0');
        }
        return sum % 11 == 0;
    }

    public static String to13(String d10) {
        String core = "978" + d10.substring(0, 9);
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (core.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        return core + ((10 - sum % 10) % 10);
    }

    /** A4 A5 normalised duplicate key: lower-case, punctuation stripped title + first author. */
    public static String normalizedKey(String title, String firstAuthor) {
        return norm(title) + "|" + norm(firstAuthor);
    }

    private static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase().replaceAll("[^a-z0-9 ]+", " ").replaceAll("\\s+", " ").trim();
    }
}
