package my.zentra.common;

public final class Mask {
    private Mask() {
    }

    public static String last4(String v) {
        if (v == null || v.isBlank()) return null;
        String digits = v.replaceAll("[^0-9A-Za-z]", "");
        if (digits.length() <= 4) return "••••";
        return "••••" + digits.substring(digits.length() - 4);
    }

    public static String ic(String v) {
        if (v == null || v.length() < 4) return null;
        return "••••••-••-" + v.substring(v.length() - 4);
    }
}
