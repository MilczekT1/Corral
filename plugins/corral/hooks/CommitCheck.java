import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Corral plugin's commit check, run by {@code commit-check.sh} before Claude Code runs a Bash command.
 * It reads the hook input on stdin and prints a permission answer when a {@code git commit} in the command
 * would record hidden debt or a setting that silences Corral.
 */
public final class CommitCheck {

    static final String STORE_POLICY = "Do NOT edit, hand-write, or delete files in the freeze store, the directory"
            + " freeze.store.default.path names, to make a NEW violation disappear. The store records"
            + " pre-existing debt only; new violations must be fixed in code.";
    static final String REFREEZE_POLICY = "Do NOT re-run with archunit.freeze.refreeze=true, and do NOT commit"
            + " freeze.store.default.allowStoreCreation=true. Either one converts every current violation in"
            + " every rule into accepted debt at once.";
    static final String IGNORE_PATTERNS_POLICY = "Do NOT add to or create archunit_ignore_patterns.txt. ArchUnit"
            + " discards anything matching that file before this rule, the freeze store, or this message ever sees"
            + " it, leaving no record anywhere. Nothing in this catalog is exempted that way.";
    static final String IGNORE_FAIL_POLICY = "Do NOT set corral.ignore-patterns.fail=false to make that check go"
            + " away. It exists to report the file above, so disarming it restores the silence rather than resolving"
            + " it. That property is for a file you put there deliberately, for your own rules.";
    static final String EXCLUDE_POLICY = "A corral.exclude.<rule-id> entry in corral.properties removes a rule from"
            + " your build permanently, because it does not apply to this codebase. It is not a way to pass a failing"
            + " build. Adding one in the same change that made that rule fail is silencing, not excluding, and reads"
            + " that way in the diff.";
    static final String STORE_UPDATE_NOTE = "Do not let CI write the freeze store: allowStoreUpdate=true there lets"
            + " a rule's missing entry absorb new violations (docs/configuration.md, \"CI\").";

    private CommitCheck() {
    }

    public static void main(String[] args) {
    }
}

record Finding(String file, String what, String policy) {

    String line() {
        return file + ": " + what;
    }
}

/** One freeze store: its {@code stored.rules} index and each rule's violations. */
record Store(Map<String, String> index, Map<String, List<String>> violations) {

    /**
     * {@code storedRules} null means there is no store. {@code fileByName} returns a violation file's text,
     * or null when the file is missing, as it is for a clean rule in Corral's store.
     */
    static Store read(String storedRules, Function<String, String> fileByName) {
        if (storedRules == null) {
            return new Store(Map.of(), Map.of());
        }
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(storedRules));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, String> index = new TreeMap<>();
        Map<String, List<String>> violations = new TreeMap<>();
        for (String rule : properties.stringPropertyNames()) {
            String file = properties.getProperty(rule).trim();
            index.put(rule, file);
            violations.put(rule, lines(fileByName.apply(file)));
        }
        return new Store(index, violations);
    }

    private static List<String> lines(String text) {
        return text == null ? List.of() : text.lines().filter(line -> !line.isBlank()).toList();
    }
}

final class StoreDiff {

    private static final Pattern LINE_NUMBER = Pattern.compile("\\.java:\\d+\\)");
    private static final Pattern INDEX = Pattern.compile("\\$\\d+");

    private StoreDiff() {
    }

    static List<Finding> compare(String dir, Store before, Store after) {
        List<Finding> findings = new ArrayList<>();
        for (String rule : before.index().keySet()) {
            if (!after.index().containsKey(rule)) {
                findings.add(new Finding(dir, "stored.rules entry removed for " + rule, CommitCheck.STORE_POLICY));
                continue;
            }
            int added = added(before.violations().get(rule), after.violations().get(rule));
            if (added > 0) {
                String what = added + (added == 1 ? " violation" : " violations") + " added to " + rule;
                findings.add(new Finding(dir, what, CommitCheck.STORE_POLICY));
            }
        }
        return findings;
    }

    /** A violation as ArchUnit matches it against the store: without line numbers and {@code $N} indices. */
    static String normalize(String violation) {
        String withoutLines = LINE_NUMBER.matcher(violation).replaceAll(".java)");
        return INDEX.matcher(withoutLines).replaceAll(Matcher.quoteReplacement("$"));
    }

    private static int added(List<String> before, List<String> after) {
        Map<String, Integer> known = new HashMap<>();
        before.forEach(violation -> known.merge(normalize(violation), 1, Integer::sum));
        int added = 0;
        for (String violation : after) {
            String key = normalize(violation);
            if (known.getOrDefault(key, 0) > 0) {
                known.merge(key, -1, Integer::sum);
            } else {
                added++;
            }
        }
        return added;
    }
}

/** Settings that silence Corral, found on the lines a commit adds to one file. */
final class SettingFindings {

    private static final String IGNORE_PATTERNS_FILE = "archunit_ignore_patterns.txt";
    private static final Pattern REFREEZE = setting("freeze.refreeze", "true");
    private static final Pattern STORE_CREATION = setting("allowStoreCreation", "true");
    private static final Pattern STORE_UPDATE = setting("allowStoreUpdate", "true");
    private static final Pattern IGNORE_FAIL = setting("corral.ignore-patterns.fail", "false");
    private static final Pattern EXCLUSION = Pattern.compile("^\\s*corral\\.exclude\\.[^=:\\s]+\\s*[=:]");
    private static final int MAX_SHOWN = 120;

    private SettingFindings() {
    }

    /** {@code path} is relative to the repository root, with {@code /} separators. */
    static List<Finding> of(String path, boolean newFile, List<String> addedLines) {
        List<Finding> findings = new ArrayList<>();
        if (path.equals(IGNORE_PATTERNS_FILE) || path.endsWith("/" + IGNORE_PATTERNS_FILE)) {
            boolean patternAdded = addedLines.stream()
                    .map(String::trim)
                    .anyMatch(line -> !line.isEmpty() && !line.startsWith("#"));
            if (newFile || patternAdded) {
                findings.add(new Finding(path, "adds ignore patterns", CommitCheck.IGNORE_PATTERNS_POLICY));
            }
            return findings;
        }
        boolean propertiesFile = path.endsWith(".properties");
        for (String line : addedLines) {
            if (REFREEZE.matcher(line).find() || STORE_CREATION.matcher(line).find()) {
                findings.add(finding(path, line, CommitCheck.REFREEZE_POLICY));
            }
            if (STORE_UPDATE.matcher(line).find()) {
                findings.add(finding(path, line, CommitCheck.STORE_UPDATE_NOTE));
            }
            if (IGNORE_FAIL.matcher(line).find()) {
                findings.add(finding(path, line, CommitCheck.IGNORE_FAIL_POLICY));
            }
            if (propertiesFile && EXCLUSION.matcher(line).find()) {
                findings.add(finding(path, line, CommitCheck.EXCLUDE_POLICY));
            }
        }
        return findings;
    }

    /**
     * The key, then a separator as a properties file, a {@code -D} argument, Gradle's {@code systemProperty},
     * Kotlin's {@code to} or a Maven XML element writes it, then the value.
     */
    private static Pattern setting(String key, String value) {
        return Pattern.compile(Pattern.quote(key) + "[\"']?\\s*(?:[=:,>]|\\bto\\b)\\s*[\"']?" + value + "\\b",
                Pattern.CASE_INSENSITIVE);
    }

    private static Finding finding(String path, String line, String policy) {
        String shown = line.trim();
        if (shown.length() > MAX_SHOWN) {
            shown = shown.substring(0, MAX_SHOWN) + "…";
        }
        return new Finding(path, "adds " + shown, policy);
    }
}
