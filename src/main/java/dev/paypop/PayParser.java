package dev.paypop;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads "you got paid" lines. Plain Java, no Minecraft classes. */
public final class PayParser {
    private static final String AMT = "\\$?(?<amt>\\d[\\d,]*(?:\\.\\d+)?)\\s?(?<unit>[kKmMbBtT])?(?![A-Za-z0-9])";
    public static final List<String> DEFAULTS = List.of(
        "^(?:You(?:'ve| have)? )?(?:received|got) " + AMT + " from ",
        "^\\.?[A-Za-z0-9_]{1,16} (?:has )?(?:paid|sent) you " + AMT);

    public static List<Pattern> compile(List<String> raw) {
        return raw.stream().map(s -> Pattern.compile(s.replace("{amount}", AMT), Pattern.CASE_INSENSITIVE)).toList();
    }

    /** Returns the amount, or -1 if the line is not a payment. */
    public static double parse(String line, List<Pattern> patterns) {
        String clean = line.replaceAll("§.", "").trim();
        for (Pattern p : patterns) {
            Matcher m = p.matcher(clean);
            if (!m.find()) continue;
            double v = Double.parseDouble(m.group("amt").replace(",", ""));
            String u = m.group("unit");
            if (u != null) v *= switch (u.toLowerCase()) {
                case "k" -> 1e3; case "m" -> 1e6; case "b" -> 1e9; default -> 1e12;
            };
            return v;
        }
        return -1;
    }
}
