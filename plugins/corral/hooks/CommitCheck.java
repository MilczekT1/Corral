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
