package stockdate;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

class StatusBadgeContrastTest {

    private static final Pattern VARIABLE_PATTERN =
            Pattern.compile("--([a-z0-9-]+):\\s*(#[0-9a-fA-F]{6})\\s*;");
    private static final Pattern COLOR_PATTERN =
            Pattern.compile("(?m)^\\s*(background|color):\\s*([^;]+);");

    @Test
    void statusBadgeTextMeetsWcagAaContrast() throws IOException {
        String stylesheet = Files.readString(Path.of("src/main/resources/static/css/styles.css"));
        Map<String, String> variables = readVariables(stylesheet);
        for (String status : new String[] {"expired", "red", "yellow", "green"}) {
            String rule = readRule(stylesheet, ".status-" + status);
            String foreground = resolveColor(readProperty(rule, "color"), variables);
            String background = resolveColor(readProperty(rule, "background"), variables);
            double contrast = contrastRatio(foreground, background);
            assertTrue(contrast >= 4.5,
                    () -> status + " badge contrast is " + contrast + ":1, below WCAG AA 4.5:1");
        }
    }

    // BUG-02: Lighthouse found subtitles (.muted) and form hints (.form-hint) below 4.5:1.
    // Both use --muted, which must stay readable on the card (--surface) and page (--page) backgrounds.
    @Test
    void secondaryTextMeetsWcagAaContrast() throws IOException {
        String stylesheet = Files.readString(Path.of("src/main/resources/static/css/styles.css"));
        Map<String, String> variables = readVariables(stylesheet);
        for (String background : new String[] {"surface", "page"}) {
            double contrast = contrastRatio(variables.get("muted"), variables.get(background));
            assertTrue(contrast >= 4.5,
                    () -> "--muted text on --" + background + " is " + contrast + ":1, below WCAG AA 4.5:1");
        }
    }

    private Map<String, String> readVariables(String stylesheet) {
        Map<String, String> variables = new HashMap<>();
        Matcher matcher = VARIABLE_PATTERN.matcher(stylesheet);
        while (matcher.find()) {
            variables.put(matcher.group(1), matcher.group(2));
        }
        return variables;
    }

    private String readRule(String stylesheet, String selector) {
        Pattern pattern = Pattern.compile(Pattern.quote(selector) + "\\s*\\{([^}]*)}");
        Matcher matcher = pattern.matcher(stylesheet);
        assertTrue(matcher.find(), () -> "Missing CSS rule for " + selector);
        return matcher.group(1);
    }

    private String readProperty(String rule, String property) {
        Matcher matcher = COLOR_PATTERN.matcher(rule);
        while (matcher.find()) {
            if (matcher.group(1).equals(property)) {
                return matcher.group(2).trim();
            }
        }
        throw new AssertionError("Missing " + property + " property in status badge CSS.");
    }

    private String resolveColor(String color, Map<String, String> variables) {
        if (color.startsWith("var(--") && color.endsWith(")")) {
            String variable = color.substring(6, color.length() - 1);
            String resolved = variables.get(variable);
            assertTrue(resolved != null, () -> "Missing CSS variable --" + variable);
            return resolved;
        }
        return color;
    }

    private double contrastRatio(String first, String second) {
        double firstLuminance = relativeLuminance(first);
        double secondLuminance = relativeLuminance(second);
        double lighter = Math.max(firstLuminance, secondLuminance);
        double darker = Math.min(firstLuminance, secondLuminance);
        return (lighter + 0.05) / (darker + 0.05);
    }

    private double relativeLuminance(String color) {
        double red = linearChannel(Integer.parseInt(color.substring(1, 3), 16) / 255.0);
        double green = linearChannel(Integer.parseInt(color.substring(3, 5), 16) / 255.0);
        double blue = linearChannel(Integer.parseInt(color.substring(5, 7), 16) / 255.0);
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
    }

    private double linearChannel(double channel) {
        return channel <= 0.04045
                ? channel / 12.92
                : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
