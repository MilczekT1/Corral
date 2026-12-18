import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
        Set<String> storeDirs = new TreeSet<>();
        List<Finding> settings = new ArrayList<>();
        for (String path : view.changedPaths()) {
            String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
            if (isStore(view, dir)) {
                storeDirs.add(dir);
            } else {
                settings.addAll(SettingFindings.of(path, view.isNew(path), view.addedLines(path)));
            }
        }
        List<Finding> findings = new ArrayList<>();
        for (String dir : storeDirs) {
            String prefix = dir.isEmpty() ? "" : dir + "/";
            Store before = Store.read(view.before(prefix + STORED_RULES), name -> view.before(prefix + name));
            Store after = Store.read(view.after(prefix + STORED_RULES), name -> view.after(prefix + name));
            findings.addAll(StoreDiff.compare(dir.isEmpty() ? "." : dir, before, after));
        }
        findings.addAll(settings);
        return findings;
    }

    private static boolean isStore(CommitView view, String dir) {
        String index = dir.isEmpty() ? STORED_RULES : dir + "/" + STORED_RULES;
        return view.before(index) != null || view.after(index) != null
                || Files.isRegularFile(view.root().resolve(index));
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

enum CommitMode { INDEX, ALL, ONLY, INCLUDE }

/** One {@code git commit}: where git runs, what it records, and the paths it names, as written. */
record CommitCommand(Path dir, CommitMode mode, List<String> paths, boolean amend) {
}

/** Finds each {@code git commit} in a shell command, reading quotes the way a shell does. */
final class CommitCommands {

    private static final Pattern ASSIGNMENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*=.*");
    private static final Set<String> LONG_OPTIONS_WITH_VALUE = Set.of("--message", "--file", "--reuse-message",
            "--reedit-message", "--template", "--author", "--date", "--fixup", "--squash", "--cleanup", "--trailer");
    private static final String SHORT_OPTIONS_WITH_VALUE = "mFCct";

    private CommitCommands() {
    }

    static List<CommitCommand> find(String command, Path cwd) {
        List<CommitCommand> commits = new ArrayList<>();
        for (List<String> words : simpleCommands(command)) {
            commit(words, cwd).ifPresent(commits::add);
        }
        return commits;
    }

    private static Optional<CommitCommand> commit(List<String> words, Path cwd) {
        int i = 0;
        while (i < words.size() && ASSIGNMENT.matcher(words.get(i)).matches()) {
            i++;
        }
        if (i >= words.size() || !(words.get(i).equals("git") || words.get(i).endsWith("/git"))) {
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
            if (word.startsWith("--")) {
                switch (word) {
                    case "--all" -> all = true;
                    case "--include" -> include = true;
                    case "--amend" -> amend = true;
                    default -> i += LONG_OPTIONS_WITH_VALUE.contains(word) ? 1 : 0;
                }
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
        if (all) {
            mode = CommitMode.ALL;
        } else if (paths.isEmpty()) {
            mode = CommitMode.INDEX;
        } else {
            mode = include ? CommitMode.INCLUDE : CommitMode.ONLY;
        }
        return Optional.of(new CommitCommand(dir, mode, List.copyOf(paths), amend));
    }

    /** The words of each simple command, split at {@code ; & | ( )} and newlines outside quotes. */
    private static List<List<String>> simpleCommands(String command) {
        List<List<String>> commands = new ArrayList<>();
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        boolean inWord = false;
        char quote = 0;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (quote == '\'') {
                if (c == '\'') {
                    quote = 0;
                } else {
                    word.append(c);
                }
            } else if (quote == '"') {
                if (c == '"') {
                    quote = 0;
                } else if (c == '\\' && i + 1 < command.length()) {
                    word.append(command.charAt(++i));
                } else {
                    word.append(c);
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
                inWord = true;
            } else if (c == '\\' && i + 1 < command.length()) {
                word.append(command.charAt(++i));
                inWord = true;
            } else if ("\n;&|()".indexOf(c) >= 0) {
                inWord = endWord(word, inWord, words);
                if (!words.isEmpty()) {
                    commands.add(words);
                    words = new ArrayList<>();
                }
            } else if (Character.isWhitespace(c)) {
                inWord = endWord(word, inWord, words);
            } else {
                word.append(c);
                inWord = true;
            }
        }
        endWord(word, inWord, words);
        if (!words.isEmpty()) {
            commands.add(words);
        }
        return commands;
    }

    private static boolean endWord(StringBuilder word, boolean inWord, List<String> words) {
        if (inWord) {
            words.add(word.toString());
            word.setLength(0);
        }
        return false;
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
            process.getOutputStream().close();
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

/**
 * What one commit would record, against the commit it would follow. Paths are relative to the repository
 * root, with {@code /} separators.
 */
final class CommitView {

    private final Git git;
    private final Path root;
    private final String base;
    private final Set<String> changed;
    private final Set<String> fromWorktree;
    private final Set<String> fromOtherParent = new TreeSet<>();
    private final boolean unchangedKeepBase;
    private final Map<String, Optional<String>> contents = new HashMap<>();

    private CommitView(Git git, Path root, String base, Set<String> changed, Set<String> fromWorktree,
            boolean unchangedKeepBase) {
        this.git = git;
        this.root = root;
        this.base = base;
        this.changed = changed;
        this.fromWorktree = fromWorktree;
        this.unchangedKeepBase = unchangedKeepBase;
    }

    /** {@code git} runs in the command's directory. Empty when that is not inside a git repository. */
    static Optional<CommitView> of(Git git, CommitCommand command) {
        String top = git.run("rev-parse", "--show-toplevel").map(String::strip).orElse("");
        Optional<String> prefix = git.run("rev-parse", "--show-prefix").map(String::strip);
        if (top.isEmpty() || prefix.isEmpty()) {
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
        List<String> paths = command.paths().stream().map(path -> fromRoot(prefix.get(), path)).toList();
        Set<String> changed = new TreeSet<>();
        Set<String> fromWorktree = new TreeSet<>();
        switch (command.mode()) {
            case INDEX -> changed.addAll(names(atRoot, List.of("--cached", base.get()), List.of()));
            case ALL -> fromWorktree.addAll(names(atRoot, List.of(base.get()), List.of()));
            case ONLY -> fromWorktree.addAll(names(atRoot, List.of(base.get()), paths));
            case INCLUDE -> {
                changed.addAll(names(atRoot, List.of("--cached", base.get()), List.of()));
                fromWorktree.addAll(names(atRoot, List.of(base.get()), paths));
            }
        }
        changed.addAll(fromWorktree);
        CommitView view = new CommitView(atRoot, root, base.get(), changed, fromWorktree,
                command.mode() == CommitMode.ONLY);
        view.dropOtherParentsChanges();
        return Optional.of(view);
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
        if (fromWorktree.contains(path)) {
            return worktree(path);
        }
        return unchangedKeepBase ? before(path) : read(":" + path);
    }

    boolean isNew(String path) {
        return before(path) == null;
    }

    /** The lines of the new content that the old content does not have, counting repeats; none for binary content. */
    List<String> addedLines(String path) {
        String after = after(path);
        if (after == null || after.indexOf('\0') >= 0) {
            return List.of();
        }
        Map<String, Integer> known = new HashMap<>();
        String before = before(path);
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

    /** A merge, cherry-pick or revert in progress brings changes already recorded elsewhere; only ours count. */
    private void dropOtherParentsChanges() {
        Optional<String> other = git.run("rev-parse", "--verify", "-q", "MERGE_HEAD")
                .or(() -> git.run("rev-parse", "--verify", "-q", "CHERRY_PICK_HEAD"))
                .or(() -> git.run("rev-parse", "--verify", "-q", "REVERT_HEAD^"))
                .map(String::strip);
        if (other.isEmpty()) {
            return;
        }
        for (String path : List.copyOf(changed)) {
            if (Objects.equals(after(path), read(other.get() + ":" + path))) {
                changed.remove(path);
                fromOtherParent.add(path);
            }
        }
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

    private static Set<String> names(Git git, List<String> revisions, List<String> paths) {
        List<String> args = new ArrayList<>(List.of("diff", "-z", "--name-only", "--no-renames", "--no-ext-diff"));
        args.addAll(revisions);
        if (!paths.isEmpty()) {
            args.add("--");
            args.addAll(paths);
        }
        Set<String> names = new TreeSet<>();
        git.run(args.toArray(String[]::new))
                .ifPresent(output -> Arrays.stream(output.split("\0")).filter(name -> !name.isEmpty()).forEach(names::add));
        return names;
    }

    private static String fromRoot(String prefix, String path) {
        Path relative = Path.of(prefix.isEmpty() ? "." : prefix).resolve(path).normalize();
        return relative.toString().replace('\\', '/');
    }
}

/** Reads the JSON Claude Code sends a hook, and quotes strings for the answer. */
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

/** Whether a repository's build depends on Corral; ArchUnit repositories without it are left alone. */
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

/** The permission answer: ask the person, or, where no prompt can appear, deny with the reason. */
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
