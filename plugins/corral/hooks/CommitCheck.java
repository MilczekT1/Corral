import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.UnaryOperator;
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
    private static final String STORED_RULES = "stored.rules";

    static final List<String> POLICY_CLAUSES =
            List.of(STORE_POLICY, REFREEZE_POLICY, IGNORE_PATTERNS_POLICY, IGNORE_FAIL_POLICY, EXCLUDE_POLICY);

    private CommitCheck() {
    }

    public static void main(String[] args) throws IOException {
        run(new String(System.in.readAllBytes(), StandardCharsets.UTF_8), System.out);
        System.out.flush();
    }

    /** Prints one permission answer, or nothing. Never fails: whatever goes wrong, the commit is not checked. */
    static int run(String input, PrintStream out) {
        return run(input, out, "git");
    }

    static int run(String input, PrintStream out, String gitExecutable) {
        try {
            Optional<HookInput> hook = HookInput.from(input);
            if (hook.isEmpty()) {
                return 0;
            }
            List<Finding> findings = new ArrayList<>();
            for (CommitCommand command : CommitCommands.find(hook.get().command(), hook.get().cwd())) {
                Git git = new Git(command.dir(), gitExecutable);
                Optional<CommitView> view = CommitView.of(git, command);
                if (view.isPresent() && UsesCorral.in(git.at(view.get().root()), view.get().root())) {
                    findings.addAll(findingsIn(view.get()));
                }
            }
            if (!findings.isEmpty()) {
                out.println(Answer.json(findings, hook.get().permissionMode()));
            }
        } catch (RuntimeException | LinkageError | AssertionError e) {
            return 0;
        }
        return 0;
    }

    private static List<Finding> findingsIn(CommitView view) {
        Set<Finding> findings = new LinkedHashSet<>();
        view.versions().forEach(after -> findings.addAll(findingsIn(view, after)));
        return List.copyOf(findings);
    }

    private static List<Finding> findingsIn(CommitView view, UnaryOperator<String> after) {
        Map<String, List<String>> pathsByDir = new TreeMap<>();
        for (String path : view.changedPaths()) {
            String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
            pathsByDir.computeIfAbsent(dir, key -> new ArrayList<>()).add(path);
        }
        List<Finding> stores = new ArrayList<>();
        List<Finding> settings = new ArrayList<>();
        pathsByDir.forEach((dir, paths) -> {
            String prefix = dir.isEmpty() ? "" : dir + "/";
            Set<String> storeFiles = Set.of();
            Store oldStore = null;
            Store newStore = null;
            if (isStore(view, prefix)) {
                oldStore = Store.read(view.before(prefix + STORED_RULES), name -> view.before(prefix + name));
                newStore = Store.read(after.apply(prefix + STORED_RULES), name -> after.apply(prefix + name));
                storeFiles = new HashSet<>(oldStore.index().values());
                storeFiles.addAll(newStore.index().values());
                storeFiles.add(STORED_RULES);
            }
            boolean storeChanged = false;
            for (String path : paths) {
                if (storeFiles.contains(path.substring(prefix.length()))) {
                    storeChanged = true;
                } else {
                    settings.addAll(SettingFindings.of(path, view.before(path), after.apply(path)));
                }
            }
            if (storeChanged) {
                stores.addAll(StoreDiff.compare(dir.isEmpty() ? "." : dir, oldStore, newStore));
            }
        });
        stores.addAll(settings);
        return stores;
    }

    private static boolean isStore(CommitView view, String prefix) {
        String index = prefix + STORED_RULES;
        return view.before(index) != null || view.after(index) != null
                || Files.isRegularFile(view.root().resolve(index));
    }
}

record Finding(String file, String what, String policy) {

    String line() {
        return file + ": " + what;
    }
}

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

    private static final Pattern LINE_NUMBER = Pattern.compile(":\\d+\\)");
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
        String withoutLines = LINE_NUMBER.matcher(violation).replaceAll(")");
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

final class SettingFindings {

    private static final String IGNORE_PATTERNS_FILE = "archunit_ignore_patterns.txt";
    private static final List<String> DOCUMENTATION = List.of(".md", ".markdown", ".adoc", ".rst");
    private static final List<String> XML = List.of(".xml", ".pom");
    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern REFREEZE = setting("freeze.refreeze", "true");
    private static final Pattern STORE_CREATION = setting("allowStoreCreation", "true");
    private static final Pattern STORE_UPDATE = setting("allowStoreUpdate", "true");
    private static final Pattern IGNORE_FAIL = setting("corral.ignore-patterns.fail", "false");
    private static final int MAX_SHOWN = 120;

    private SettingFindings() {
    }

    /**
     * {@code path} is relative to the repository root, with {@code /} separators; {@code before} and
     * {@code after} are the file's text, null when the file is absent.
     */
    static List<Finding> of(String path, String before, String after) {
        List<Finding> findings = new ArrayList<>();
        if (after == null || after.indexOf('\0') >= 0 || DOCUMENTATION.stream().anyMatch(path::endsWith)) {
            return findings;
        }
        if (path.equals(IGNORE_PATTERNS_FILE) || path.endsWith("/" + IGNORE_PATTERNS_FILE)) {
            boolean patternAdded = addedLines(before, after).stream()
                    .map(String::trim)
                    .anyMatch(line -> !line.isEmpty() && !line.startsWith("#"));
            if (before == null || patternAdded) {
                findings.add(new Finding(path, "adds ignore patterns", CommitCheck.IGNORE_PATTERNS_POLICY));
            }
            return findings;
        }
        if (path.endsWith(".properties")) {
            properties(path, before, after, findings);
            return findings;
        }
        boolean xml = XML.stream().anyMatch(path::endsWith);
        String oldText = xml && before != null ? XML_COMMENT.matcher(before).replaceAll("") : before;
        String newText = xml ? XML_COMMENT.matcher(after).replaceAll("") : after;
        for (String line : addedLines(oldText, newText)) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("#") && !trimmed.startsWith("//")) {
                text(path, trimmed, trimmed, findings);
            }
        }
        return findings;
    }

    /** The lines of {@code after} that {@code before} does not have, counting repeats. */
    static List<String> addedLines(String before, String after) {
        Map<String, Integer> known = new HashMap<>();
        if (before != null) {
            before.lines().forEach(line -> known.merge(line, 1, Integer::sum));
        }
        List<String> added = new ArrayList<>();
        for (String line : after.lines().toList()) {
            if (known.getOrDefault(line, 0) > 0) {
                known.merge(line, -1, Integer::sum);
            } else {
                added.add(line);
            }
        }
        return added;
    }

    /** Compares the settings each version defines, so comments, layout and continued lines do not matter. */
    private static void properties(String path, String before, String after, List<Finding> findings) {
        Properties old = load(before);
        Properties current = load(after);
        for (String key : new TreeSet<>(current.stringPropertyNames())) {
            String value = current.getProperty(key).trim();
            if (value.equals(old.getProperty(key, "").trim()) && old.containsKey(key)) {
                continue;
            }
            String shown = key + "=" + value;
            if ((key.endsWith("freeze.refreeze") || key.endsWith("allowStoreCreation")) && value.equalsIgnoreCase("true")) {
                findings.add(finding(path, shown, CommitCheck.REFREEZE_POLICY));
            } else if (key.endsWith("allowStoreUpdate") && value.equalsIgnoreCase("true")) {
                findings.add(finding(path, shown, CommitCheck.STORE_UPDATE_NOTE));
            } else if (key.equals("corral.ignore-patterns.fail") && value.equalsIgnoreCase("false")) {
                findings.add(finding(path, shown, CommitCheck.IGNORE_FAIL_POLICY));
            } else if (key.startsWith("corral.exclude.")) {
                findings.add(finding(path, shown, CommitCheck.EXCLUDE_POLICY));
            } else {
                text(path, shown, value, findings);
            }
        }
    }

    private static Properties load(String text) {
        Properties properties = new Properties();
        if (text != null) {
            try {
                properties.load(new StringReader(text));
            } catch (IOException | IllegalArgumentException e) {
                return new Properties();
            }
        }
        return properties;
    }

    private static void text(String path, String shown, String text, List<Finding> findings) {
        if (REFREEZE.matcher(text).find() || STORE_CREATION.matcher(text).find()) {
            findings.add(finding(path, shown, CommitCheck.REFREEZE_POLICY));
        }
        if (STORE_UPDATE.matcher(text).find()) {
            findings.add(finding(path, shown, CommitCheck.STORE_UPDATE_NOTE));
        }
        if (IGNORE_FAIL.matcher(text).find()) {
            findings.add(finding(path, shown, CommitCheck.IGNORE_FAIL_POLICY));
        }
    }

    /**
     * The key, then a separator as a {@code -D} argument, Gradle's {@code systemProperty} or
     * {@code systemProperties[...]}, Kotlin's {@code to} or a Maven XML element writes it, then the value.
     */
    private static Pattern setting(String key, String value) {
        return Pattern.compile(Pattern.quote(key) + "[\"']?]?\\s*(?:[=:,>]|\\bto\\b)\\s*[\"']?" + value + "\\b",
                Pattern.CASE_INSENSITIVE);
    }

    private static Finding finding(String path, String shown, String policy) {
        String trimmed = shown.length() > MAX_SHOWN ? shown.substring(0, MAX_SHOWN) + "…" : shown;
        return new Finding(path, "adds " + trimmed, policy);
    }
}

enum CommitMode {
    /** The index. */
    INDEX,
    /** {@code -a}: the index plus tracked working-tree changes. */
    ALL,
    /** Paths without {@code -i}: the working tree for those paths, nothing else. */
    ONLY,
    /** {@code -i} with paths: the index plus the working tree for those paths. */
    INCLUDE
}

/**
 * {@code paths} are pathspecs as written, relative to {@code dir}. {@code afterOtherCommand}: an earlier command
 * in the same call may have staged files, so untracked files count too.
 */
record CommitCommand(Path dir, CommitMode mode, List<String> paths, boolean amend, boolean afterOtherCommand) {
}

final class CommitCommands {

    private static final Pattern ASSIGNMENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*=.*");
    private static final Set<String> WRAPPERS = Set.of("then", "do", "else", "!", "{", "time", "command", "exec",
            "nohup", "env");
    private static final Set<String> LONG_OPTIONS_WITH_VALUE = Set.of("--message", "--file", "--reuse-message",
            "--reedit-message", "--template", "--author", "--date", "--fixup", "--squash", "--cleanup", "--trailer");
    private static final String SHORT_OPTIONS_WITH_VALUE = "mFCct";

    private CommitCommands() {
    }

    static List<CommitCommand> find(String command, Path cwd) {
        List<CommitCommand> commits = new ArrayList<>();
        Deque<Path> subshells = new ArrayDeque<>();
        Path dir = cwd;
        boolean earlierCommand = false;
        for (List<String> words : ShellWords.split(command)) {
            if (words == ShellWords.SUBSHELL_START) {
                subshells.push(dir);
                continue;
            }
            if (words == ShellWords.SUBSHELL_END) {
                dir = subshells.isEmpty() ? dir : subshells.pop();
                continue;
            }
            int start = skipWrappers(words);
            if (start >= words.size()) {
                continue;
            }
            if (words.get(start).equals("cd")) {
                dir = cd(dir, start + 1 < words.size() ? words.get(start + 1) : null);
                continue;
            }
            commit(words, start, dir, earlierCommand).ifPresent(commits::add);
            earlierCommand = true;
        }
        return commits;
    }

    private static int skipWrappers(List<String> words) {
        int i = 0;
        boolean afterEnv = false;
        while (i < words.size()) {
            String word = words.get(i);
            if (ASSIGNMENT.matcher(word).matches() || WRAPPERS.contains(word) || afterEnv && word.startsWith("-")) {
                afterEnv |= word.equals("env");
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    private static Path cd(Path dir, String target) {
        if (target == null || target.equals("-")) {
            return dir;
        }
        String home = System.getProperty("user.home");
        String resolved = target.equals("~") ? home : target.startsWith("~/") ? home + target.substring(1) : target;
        return dir.resolve(resolved).normalize();
    }

    private static Optional<CommitCommand> commit(List<String> words, int start, Path cwd, boolean earlierCommand) {
        int i = start;
        if (!(words.get(i).equals("git") || words.get(i).endsWith("/git"))) {
            return Optional.empty();
        }
        i++;
        Path dir = cwd;
        while (i < words.size() && words.get(i).startsWith("-")) {
            String option = words.get(i++);
            if (option.equals("-C") && i < words.size()) {
                dir = dir.resolve(words.get(i++));
            } else if (option.equals("-c") && i < words.size()) {
                i++;
            }
        }
        if (i >= words.size() || !words.get(i).equals("commit")) {
            return Optional.empty();
        }
        i++;
        boolean all = false;
        boolean include = false;
        boolean amend = false;
        List<String> paths = new ArrayList<>();
        while (i < words.size()) {
            String word = words.get(i++);
            if (word.equals("--")) {
                paths.addAll(words.subList(i, words.size()));
                break;
            }
            if (word.equals("--dry-run")) {
                return Optional.empty();
            }
            if (word.startsWith("--")) {
                amend |= word.equals("--amend");
                include |= word.equals("--include");
                all |= word.equals("--all") || word.startsWith("--pathspec-from-file");
                i += LONG_OPTIONS_WITH_VALUE.contains(word) || word.equals("--pathspec-from-file") ? 1 : 0;
            } else if (word.startsWith("-") && word.length() > 1) {
                for (int c = 1; c < word.length(); c++) {
                    char flag = word.charAt(c);
                    if (SHORT_OPTIONS_WITH_VALUE.indexOf(flag) >= 0) {
                        i += c == word.length() - 1 ? 1 : 0;
                        break;
                    }
                    all |= flag == 'a';
                    include |= flag == 'i';
                }
            } else {
                paths.add(word);
            }
        }
        CommitMode mode;
        if (paths.isEmpty()) {
            mode = all ? CommitMode.ALL : CommitMode.INDEX;
        } else {
            mode = include ? CommitMode.INCLUDE : CommitMode.ONLY;
        }
        return Optional.of(new CommitCommand(dir, mode, List.copyOf(paths), amend, earlierCommand));
    }
}

/**
 * Splits a command line into simple commands and their words: quotes, {@code $(...)} and backticks stay
 * inside a word, redirections and their targets are dropped, and heredoc bodies and comments are skipped.
 * Control words such as {@code if} or {@code then} stay words. Each {@code (} and {@code )} outside a word is
 * returned as {@link #SUBSHELL_START} or {@link #SUBSHELL_END}.
 */
final class ShellWords {

    static final List<String> SUBSHELL_START = List.of("(");
    static final List<String> SUBSHELL_END = List.of(")");

    private record Heredoc(String delimiter, boolean stripTabs) {
    }

    private final String text;
    private int at;
    private final List<List<String>> commands = new ArrayList<>();
    private List<String> words = new ArrayList<>();
    private final List<Heredoc> heredocs = new ArrayList<>();

    private ShellWords(String text) {
        this.text = text;
    }

    static List<List<String>> split(String text) {
        ShellWords shell = new ShellWords(text);
        shell.read();
        return shell.commands;
    }

    private void read() {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == '\n') {
                endCommand();
                at++;
                at = skipBodies(heredocs, at);
                heredocs.clear();
            } else if (c == ' ' || c == '\t' || c == '\r') {
                at++;
            } else if (c == '#') {
                while (at < text.length() && text.charAt(at) != '\n') {
                    at++;
                }
            } else if (redirectionStarts()) {
                redirection(heredocs);
            } else if (c == '(' || c == ')') {
                endCommand();
                commands.add(c == '(' ? SUBSHELL_START : SUBSHELL_END);
                at++;
            } else if (";&|".indexOf(c) >= 0) {
                endCommand();
                at++;
            } else {
                words.add(word());
            }
        }
        endCommand();
    }

    private void endCommand() {
        if (!words.isEmpty()) {
            commands.add(words);
            words = new ArrayList<>();
        }
    }

    private boolean redirectionStarts() {
        char c = text.charAt(at);
        if (c == '<' || c == '>' || c == '&' && at + 1 < text.length() && text.charAt(at + 1) == '>') {
            return true;
        }
        int end = at;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        return end > at && end < text.length() && (text.charAt(end) == '<' || text.charAt(end) == '>');
    }

    private void redirection(List<Heredoc> pending) {
        while (Character.isDigit(text.charAt(at))) {
            at++;
        }
        int start = at;
        while (at < text.length() && "<>&|-".indexOf(text.charAt(at)) >= 0) {
            at++;
        }
        String operator = text.substring(start, at);
        while (at < text.length() && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) {
            at++;
        }
        boolean hasTarget = at < text.length() && " \t\r\n;&|()<>".indexOf(text.charAt(at)) < 0;
        if (operator.equals("<<") || operator.equals("<<-")) {
            pending.add(new Heredoc(hasTarget ? word() : "", operator.equals("<<-")));
        } else if (hasTarget && !operator.endsWith("-")) {
            word();
        }
    }

    private String word() {
        StringBuilder word = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at);
            if (" \t\r\n;&|()<>".indexOf(c) >= 0) {
                break;
            }
            if (c == '\'') {
                int end = text.indexOf('\'', at + 1);
                end = end < 0 ? text.length() : end;
                word.append(text, at + 1, end);
                at = Math.min(end + 1, text.length());
            } else if (c == '"') {
                at++;
                doubleQuoted(word);
            } else if (c == '\\' && at + 1 < text.length()) {
                if (text.charAt(at + 1) != '\n') {
                    word.append(text.charAt(at + 1));
                }
                at += 2;
            } else if (c == '$' && at + 1 < text.length() && text.charAt(at + 1) == '(') {
                word.append(substitution());
            } else if (c == '`') {
                word.append(backticks());
            } else {
                word.append(c);
                at++;
            }
        }
        return word.toString();
    }

    private void doubleQuoted(StringBuilder word) {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == '"') {
                at++;
                return;
            }
            if (c == '\\' && at + 1 < text.length()) {
                word.append(text.charAt(at + 1));
                at += 2;
            } else if (c == '$' && at + 1 < text.length() && text.charAt(at + 1) == '(') {
                word.append(substitution());
            } else if (c == '`') {
                word.append(backticks());
            } else {
                word.append(c);
                at++;
            }
        }
    }

    /** From {@code $(} to its matching {@code )}, past nested quotes, substitutions and heredoc bodies. */
    private String substitution() {
        int start = at;
        at += 2;
        int depth = 1;
        List<Heredoc> pending = new ArrayList<>();
        while (at < text.length() && depth > 0) {
            char c = text.charAt(at);
            if (c == '\'') {
                int end = text.indexOf('\'', at + 1);
                at = end < 0 ? text.length() : end + 1;
            } else if (c == '"') {
                at++;
                doubleQuoted(new StringBuilder());
            } else if (c == '\\') {
                at += 2;
            } else if (c == '$' && at + 1 < text.length() && text.charAt(at + 1) == '(') {
                substitution();
            } else if (c == '<' && text.startsWith("<<", at) && !text.startsWith("<<<", at)) {
                redirection(pending);
            } else if (c == '\n') {
                at = skipBodies(pending, at + 1);
                pending.clear();
            } else {
                depth += c == '(' ? 1 : c == ')' ? -1 : 0;
                at++;
            }
        }
        return text.substring(start, Math.min(at, text.length()));
    }

    private String backticks() {
        int end = text.indexOf('`', at + 1);
        end = end < 0 ? text.length() : end + 1;
        String quoted = text.substring(at, end);
        at = end;
        return quoted;
    }

    /** Skips each pending heredoc's body, starting at {@code from}; returns where the text after them starts. */
    private int skipBodies(List<Heredoc> pending, int from) {
        int position = from;
        for (Heredoc heredoc : pending) {
            while (position < text.length()) {
                int end = text.indexOf('\n', position);
                end = end < 0 ? text.length() : end;
                String line = text.substring(position, end);
                position = Math.min(end + 1, text.length());
                String compared = heredoc.stripTabs() ? line.replaceFirst("^\t+", "") : line;
                if (compared.equals(heredoc.delimiter()) || compared.equals(heredoc.delimiter() + "\r")) {
                    break;
                }
            }
        }
        return position;
    }
}

/** Runs git in one directory. A failure, a timeout or a missing git reads as an empty result. */
final class Git {

    private static final long TIMEOUT_SECONDS = 30;

    private final Path dir;
    private final String executable;

    Git(Path dir) {
        this(dir, "git");
    }

    Git(Path dir, String executable) {
        this.dir = dir;
        this.executable = executable;
    }

    Git at(Path other) {
        return new Git(other, executable);
    }

    Optional<String> run(String... args) {
        return bytes(args).map(output -> new String(output, StandardCharsets.UTF_8));
    }

    Optional<byte[]> bytes(String... args) {
        return bytes(null, args);
    }

    /** Runs git with {@code input} on its stdin, or none when {@code input} is null. */
    Optional<byte[]> bytes(byte[] input, String... args) {
        List<String> command = new ArrayList<>(List.of(executable));
        command.addAll(Arrays.asList(args));
        Path output = null;
        try {
            output = Files.createTempFile("corral-commit-check-", ".out");
            ProcessBuilder builder = new ProcessBuilder(command)
                    .directory(dir.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(output.toFile());
            // Keeps read-only commands from taking the index lock the commit that follows needs.
            builder.environment().put("GIT_OPTIONAL_LOCKS", "0");
            Process process = builder.start();
            Thread writer = new Thread(() -> {
                try (var stdin = process.getOutputStream()) {
                    if (input != null) {
                        stdin.write(input);
                    }
                } catch (IOException e) {
                    process.destroy();
                }
            });
            writer.setDaemon(true);
            writer.start();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return Optional.empty();
            }
            return process.exitValue() == 0 ? Optional.of(Files.readAllBytes(output)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } finally {
            deleteQuietly(output);
        }
    }

    private static void deleteQuietly(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                file.toFile().deleteOnExit();
            }
        }
    }
}

/** What one commit would record. Paths are relative to the repository root, with {@code /} separators. */
final class CommitView {

    private final Git git;
    private final Path root;
    private final String base;
    private final Set<String> changed = new TreeSet<>();
    private final Set<String> fromWorktree = new TreeSet<>();
    private final Set<String> untracked = new TreeSet<>();
    private final Set<String> fromOtherParent = new TreeSet<>();
    private final Map<String, Optional<String>> contents = new HashMap<>();
    private boolean unchangedKeepBase;
    private boolean mayStageWorktree;

    private CommitView(Git git, Path root, String base) {
        this.git = git;
        this.root = root;
        this.base = base;
    }

    /** {@code git} runs in the command's directory. Empty when that is not inside a git repository. */
    static Optional<CommitView> of(Git git, CommitCommand command) {
        String top = git.run("rev-parse", "--show-toplevel").map(String::strip).orElse("");
        if (top.isEmpty()) {
            return Optional.empty();
        }
        Path root = Path.of(top);
        Git atRoot = git.at(root);
        Optional<String> base = atRoot.run("rev-parse", "--verify", "-q", command.amend() ? "HEAD^" : "HEAD")
                .or(() -> atRoot.run("hash-object", "-t", "tree", "--stdin"))
                .map(String::strip);
        if (base.isEmpty()) {
            return Optional.empty();
        }
        CommitView view = new CommitView(atRoot, root, base.get());
        List<String> pathspecs = new ArrayList<>(List.of("--"));
        pathspecs.addAll(command.paths());
        String[] diff = {"diff", "-z", "--name-only", "--no-renames", "--no-ext-diff"};
        if (command.mode() != CommitMode.ONLY) {
            view.changed.addAll(view.names(atRoot, concat(diff, "--cached", base.get())));
        }
        switch (command.mode()) {
            case INDEX -> {
                if (command.afterOtherCommand()) {
                    view.fromWorktree.addAll(view.names(atRoot, diff));
                    view.mayStageWorktree = true;
                }
            }
            case ALL -> view.fromWorktree.addAll(view.names(atRoot, diff));
            case ONLY -> {
                view.fromWorktree.addAll(view.names(git, concat(diff, base.get(), pathspecs)));
                view.unchangedKeepBase = true;
            }
            case INCLUDE -> view.fromWorktree.addAll(view.names(git, concat(diff, pathspecs)));
        }
        if (command.afterOtherCommand()) {
            String[] others = {"ls-files", "-z", "--full-name", "--others", "--exclude-standard"};
            view.untracked.addAll(command.paths().isEmpty()
                    ? view.names(atRoot, others)
                    : view.names(git, concat(others, pathspecs)));
        }
        view.changed.addAll(view.fromWorktree);
        view.changed.addAll(view.untracked);
        Optional<String> other = atRoot.run("rev-parse", "--verify", "-q", "MERGE_HEAD")
                .or(() -> atRoot.run("rev-parse", "--verify", "-q", "CHERRY_PICK_HEAD"))
                .or(() -> atRoot.run("rev-parse", "--verify", "-q", "REVERT_HEAD^"))
                .map(String::strip);
        view.prefetch(other);
        other.ifPresent(view::dropChangesAlreadyIn);
        return Optional.of(view);
    }

    private static String[] concat(String[] first, Object... rest) {
        List<String> all = new ArrayList<>(Arrays.asList(first));
        for (Object item : rest) {
            if (item instanceof List<?> list) {
                list.forEach(element -> all.add((String) element));
            } else {
                all.add((String) item);
            }
        }
        return all.toArray(String[]::new);
    }

    Path root() {
        return root;
    }

    Set<String> changedPaths() {
        return changed;
    }

    String before(String path) {
        return read(base + ":" + path);
    }

    String after(String path) {
        if (fromOtherParent.contains(path)) {
            return before(path);
        }
        if (untracked.contains(path) || fromWorktree.contains(path) && (unchangedKeepBase || read(":" + path) != null)) {
            return worktree(path);
        }
        return unchangedKeepBase ? before(path) : read(":" + path);
    }

    boolean isNew(String path) {
        return before(path) == null;
    }

    /**
     * The contents the commit may record. A plain commit after another command in the same call records the
     * index, or the working tree if that command staged it; both are checked.
     */
    List<UnaryOperator<String>> versions() {
        return mayStageWorktree ? List.of(this::after, this::afterInIndex) : List.of(this::after);
    }

    private String afterInIndex(String path) {
        return fromOtherParent.contains(path) ? before(path) : read(":" + path);
    }

    private void dropChangesAlreadyIn(String other) {
        for (String path : List.copyOf(changed)) {
            if (Objects.equals(after(path), read(other + ":" + path))) {
                changed.remove(path);
                fromOtherParent.add(path);
            }
        }
    }

    /** Reads every blob the check will ask for through one {@code git cat-file --batch}. */
    private void prefetch(Optional<String> other) {
        Set<String> specs = new LinkedHashSet<>();
        for (String path : changed) {
            specs.add(base + ":" + path);
            specs.add(":" + path);
            other.ifPresent(commit -> specs.add(commit + ":" + path));
            String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : "";
            specs.add(base + ":" + dir + "stored.rules");
            specs.add(":" + dir + "stored.rules");
        }
        List<String> batch = specs.stream().filter(spec -> spec.indexOf('\n') < 0).toList();
        if (batch.isEmpty()) {
            return;
        }
        byte[] input = (String.join("\n", batch) + "\n").getBytes(StandardCharsets.UTF_8);
        git.bytes(input, "cat-file", "--batch").ifPresent(output -> readBatch(batch, output));
    }

    private void readBatch(List<String> specs, byte[] output) {
        int position = 0;
        for (String spec : specs) {
            int lineEnd = indexOf(output, (byte) '\n', position);
            if (lineEnd < 0) {
                return;
            }
            String line = new String(output, position, lineEnd - position, StandardCharsets.UTF_8);
            position = lineEnd + 1;
            if (line.endsWith(" missing") || line.endsWith(" ambiguous")) {
                contents.put(spec, Optional.empty());
                continue;
            }
            String[] header = line.split(" ");
            if (header.length != 3 || !header[2].matches("\\d+")) {
                return;
            }
            int size = Integer.parseInt(header[2]);
            if (position + size > output.length) {
                return;
            }
            String content = new String(output, position, size, StandardCharsets.UTF_8);
            contents.put(spec, header[1].equals("blob") ? Optional.of(content) : Optional.empty());
            position += size + 1;
        }
    }

    private static int indexOf(byte[] bytes, byte wanted, int from) {
        for (int i = from; i < bytes.length; i++) {
            if (bytes[i] == wanted) {
                return i;
            }
        }
        return -1;
    }

    private String worktree(String path) {
        Path file = root.resolve(path);
        try {
            return Files.isRegularFile(file) ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private String read(String object) {
        return contents.computeIfAbsent(object, spec -> git.run("cat-file", "blob", spec)).orElse(null);
    }

    private Set<String> names(Git in, String... args) {
        Set<String> names = new TreeSet<>();
        in.run(args).ifPresent(output -> Arrays.stream(output.split("\0")).filter(name -> !name.isEmpty())
                .forEach(names::add));
        return names;
    }
}

final class Json {

    private final String text;
    private int at;

    private Json(String text) {
        this.text = text;
    }

    /** Objects as {@code Map<String, Object>}, arrays as {@code List<Object>}, numbers as {@code Double}. */
    static Object parse(String text) {
        Json json = new Json(text);
        Object value = json.value();
        json.space();
        if (json.at != text.length()) {
            throw json.error("trailing text");
        }
        return value;
    }

    static String quote(String value) {
        StringBuilder quoted = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> quoted.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
            }
        }
        return quoted.append('"').toString();
    }

    private Object value() {
        space();
        if (at >= text.length()) {
            throw error("unexpected end");
        }
        char c = text.charAt(at);
        return switch (c) {
            case '{' -> object();
            case '[' -> array();
            case '"' -> string();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> number();
        };
    }

    private Map<String, Object> object() {
        Map<String, Object> object = new LinkedHashMap<>();
        at++;
        space();
        if (peek('}')) {
            at++;
            return object;
        }
        while (true) {
            space();
            String key = string();
            space();
            expect(':');
            object.put(key, value());
            space();
            if (peek(',')) {
                at++;
            } else {
                expect('}');
                return object;
            }
        }
    }

    private List<Object> array() {
        List<Object> array = new ArrayList<>();
        at++;
        space();
        if (peek(']')) {
            at++;
            return array;
        }
        while (true) {
            array.add(value());
            space();
            if (peek(',')) {
                at++;
            } else {
                expect(']');
                return array;
            }
        }
    }

    private String string() {
        expect('"');
        StringBuilder value = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at++);
            if (c == '"') {
                return value.toString();
            }
            if (c != '\\') {
                value.append(c);
                continue;
            }
            if (at >= text.length()) {
                break;
            }
            char escaped = text.charAt(at++);
            switch (escaped) {
                case 'n' -> value.append('\n');
                case 'r' -> value.append('\r');
                case 't' -> value.append('\t');
                case 'b' -> value.append('\b');
                case 'f' -> value.append('\f');
                case 'u' -> {
                    if (at + 4 > text.length()) {
                        throw error("short \\u escape");
                    }
                    value.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                    at += 4;
                }
                default -> value.append(escaped);
            }
        }
        throw error("unterminated string");
    }

    private Object literal(String word, Object value) {
        if (!text.startsWith(word, at)) {
            throw error("expected " + word);
        }
        at += word.length();
        return value;
    }

    private Double number() {
        int start = at;
        while (at < text.length() && "+-0123456789.eE".indexOf(text.charAt(at)) >= 0) {
            at++;
        }
        if (start == at) {
            throw error("unexpected character");
        }
        return Double.valueOf(text.substring(start, at));
    }

    private void space() {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
    }

    private boolean peek(char c) {
        return at < text.length() && text.charAt(at) == c;
    }

    private void expect(char c) {
        if (!peek(c)) {
            throw error("expected '" + c + "'");
        }
        at++;
    }

    private IllegalArgumentException error(String problem) {
        return new IllegalArgumentException("hook input: " + problem + " at " + at);
    }
}

/** The parts of a {@code PreToolUse} hook input the check reads. Empty unless it is a Bash call. */
record HookInput(String command, Path cwd, String permissionMode) {

    static Optional<HookInput> from(String json) {
        if (!(Json.parse(json) instanceof Map<?, ?> input) || !"Bash".equals(input.get("tool_name"))
                || !(input.get("tool_input") instanceof Map<?, ?> toolInput)
                || !(toolInput.get("command") instanceof String command)
                || !(input.get("cwd") instanceof String cwd)) {
            return Optional.empty();
        }
        String mode = input.get("permission_mode") instanceof String given ? given : "default";
        return Optional.of(new HookInput(command, Path.of(cwd), mode));
    }
}

final class UsesCorral {

    private static final String[] BUILD_FILES = {":(glob)**/pom.xml", ":(glob)**/*.gradle", ":(glob)**/*.gradle.kts",
        ":(glob)**/*.versions.toml"};

    private UsesCorral() {
    }

    static boolean in(Git git, Path root) {
        List<String> args = new ArrayList<>(List.of("ls-files", "-z", "--"));
        args.addAll(Arrays.asList(BUILD_FILES));
        String files = git.run(args.toArray(String[]::new)).orElse("");
        for (String file : files.split("\0")) {
            if (!file.isEmpty() && mentionsCorral(root.resolve(file))) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentionsCorral(Path file) {
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            return text.contains("io.github.milczekt1") && text.contains("corral");
        } catch (IOException | UncheckedIOException e) {
            return false;
        }
    }
}

final class Answer {

    private static final int MAX_LINES = 10;
    private static final int MAX_FINDINGS = 6;
    private static final String HEADER = "Corral: this commit changes what the build accepts.";
    private static final String LEAVE_IT = "Leave this commit to the person and tell them what it contains. Do not"
            + " commit it another way, or split it to move these changes elsewhere.";

    private Answer() {
    }

    static String json(List<Finding> findings, String permissionMode) {
        boolean deny = "bypassPermissions".equals(permissionMode);
        List<String> policies = findings.stream().map(Finding::policy).distinct().toList();
        int room = MAX_LINES - 1 - policies.size() - (deny ? 1 : 0);
        List<String> lines = new ArrayList<>(List.of(HEADER));
        if (findings.size() <= Math.min(MAX_FINDINGS, room)) {
            findings.forEach(finding -> lines.add("- " + finding.line()));
        } else {
            int listed = Math.min(MAX_FINDINGS, room - 1);
            findings.subList(0, listed).forEach(finding -> lines.add("- " + finding.line()));
            lines.add("- … and " + (findings.size() - listed) + " more");
        }
        policies.forEach(policy -> lines.add("Policy: " + policy));
        if (deny) {
            lines.add(LEAVE_IT);
        }
        return "{\"hookSpecificOutput\":{\"hookEventName\":\"PreToolUse\",\"permissionDecision\":\""
                + (deny ? "deny" : "ask") + "\",\"permissionDecisionReason\":" + Json.quote(String.join("\n", lines))
                + "}}";
    }
}
