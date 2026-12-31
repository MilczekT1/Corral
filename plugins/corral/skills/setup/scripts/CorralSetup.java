import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

public final class CorralSetup {

    static final String VERSION = "0.7.6-SNAPSHOT";

    /** Refreshing the marketplace alone leaves an installed plugin at its old version. */
    static final String UPDATE_PLUGIN = "update the plugin: claude plugin marketplace update corral, then "
            + "claude plugin update corral@corral, then /reload-plugins";

    private static final String DOCS_BASE = "https://github.com/MilczekT1/Corral/blob/";

    private static final String USAGE = "usage: java CorralSetup.java <command> [repo] [options]\n"
            + "commands:\n"
            + "  version    print the Corral version and the documentation URL\n"
            + "  catalog    list every group and standalone rule, one TAB-separated line each;\n"
            + "             --canaries <dir> also writes each entry's canary files there\n"
            + "  detect     report the build tool, the modules and what each module's build resolves;\n"
            + "             --build maven|gradle picks the build tool, --timeout <minutes> stops a build that runs longer\n"
            + "  seed       run the Corral architecture tests once, creating each module's freeze store;\n"
            + "             --build maven|gradle picks the build tool, --timeout <minutes> stops a build that runs longer;\n"
            + "             --rule-id <id> [--modules <module,...>] also confirms each listed module's store holds that rule id\n"
            + "  debt-report  list each rule's frozen debt, fewest files first; --module <name>, --rule <key>,"
            + " --build maven|gradle\n"
            + "  debt-check   prove a paydown: no changed rule or setting, the store only shrank against HEAD,"
            + " the whole test build green with store writes forbidden; --build, --timeout\n"
            + "  debt-rename  after renaming or moving classes, carry their frozen violations to the new names;"
            + " --build\n"
            + "  rename-rule  move a team rule's freeze-store entries and corral.exclude entries to a new id;"
            + " --from <id> --to <id>, --build\n"
            + "  rename-check  prove a rename: only the id changed against HEAD, the whole test build green with"
            + " store writes forbidden, the new id run wherever a store holds it; --from, --to, --build, --timeout\n"
            + "  upgrade-check  prove the clean tree green with store writes forbidden before a Corral upgrade;\n"
            + "             --build, --timeout\n"
            + "  upgrade    after the version bump, re-freeze only what the release changed and prove the store;\n"
            + "             --build, --timeout\n"
            + "  rule-dry-run  wire one rule or group class for one test run against a throwaway store and print its hits;\n"
            + "             --rule <class> --modules <module,...> --build maven|gradle --timeout <minutes>\n"
            + "  prove      plant must-flag and must-ignore example files, run one rule on them and say whether it flags\n"
            + "             only the must-flag one; --rule <class> --id <rule id> --module <module>\n"
            + "             --flag main|test:<file> --ignore main|test:<file> (repeatable) --build maven|gradle --timeout <minutes>\n"
            + "  configure  write the architecture tests and the properties files;\n"
            + "             [--select <Name,...>] (default: the first-entry version prints)\n"
            + "             --shared <module> --shared-package <pkg> --package <module>=<pkg>\n"
            + "             --property-prefix <p> --store-path [<module>=]<path> --inherited-config [<module>=]extend|shadow\n"
            + "             --build maven|gradle --timeout <minutes>\n"
            + "  check      verify the wiring in [repo]; --only <n,...> selects lines, --strict fails on\n"
            + "             UNVERIFIED, --build maven|gradle picks the build tool,\n"
            + "             --timeout <minutes> stops a build that runs longer\n"
            + "  clean      delete the temporary files an interrupted command left behind";

    private CorralSetup() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out));
    }

    static int run(String[] args, PrintStream out) {
        try {
            Args parsed = Args.parse(args);
            Build.setTimeoutMinutes(parseTimeout(parsed.option("timeout")));
            switch (parsed.command()) {
                case "version" -> version(out);
                case "catalog" -> catalog(parsed, out);
                case "detect" -> {
                    return Detect.run(parsed.repo(), parsed.option("build"), out);
                }
                case "rule-dry-run" -> {
                    return RuleDryRun.run(parsed, out);
                }
                case "prove" -> {
                    return Prove.run(parsed, out);
                }
                case "seed" -> {
                    return Seed.run(parsed, out);
                }
                case "debt-report" -> {
                    return DebtReport.run(parsed, out);
                }
                case "debt-check" -> {
                    return DebtCheck.run(parsed, out);
                }
                case "debt-rename" -> {
                    return DebtRename.run(parsed, out);
                }
                case "rename-rule" -> {
                    return RenameRule.run(parsed, out);
                }
                case "rename-check" -> {
                    return RenameCheck.run(parsed, out);
                }
                case "upgrade-check" -> {
                    return UpgradeCheck.run(parsed, out);
                }
                case "upgrade" -> {
                    return Upgrade.run(parsed, out);
                }
                case "configure" -> {
                    return Configure.run(parsed, out);
                }
                case "check" -> {
                    return check(parsed, out);
                }
                case "clean" -> Clean.run(parsed.repo(), out);
                default -> throw new SetupException("unknown command: " + parsed.command() + "\n" + USAGE);
            }
            return 0;
        } catch (SetupException e) {
            out.println("error: " + e.getMessage());
            for (Throwable suppressed : e.getSuppressed()) {
                out.println("error: " + suppressed.getMessage());
            }
            return 2;
        }
    }

    private static long parseTimeout(String text) {
        if (text == null) {
            return Build.NO_TIMEOUT;
        }
        try {
            long minutes = Long.parseLong(text);
            if (minutes > 0) {
                return minutes;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new SetupException("--timeout takes a whole number of minutes greater than 0, not '" + text + "'");
    }

    private static int check(Args args, PrintStream out) {
        Set<Integer> only = new TreeSet<>();
        for (String value : args.options("only")) {
            for (String part : value.split(",")) {
                only.add(parseLine(part.trim()));
            }
        }
        Repo repo = Repo.load(args.repo(), args.option("build"));
        return Check.run(repo, only, args.flag("strict"), out);
    }

    private static int parseLine(String text) {
        try {
            int number = Integer.parseInt(text);
            if (!Check.implemented().contains(number)) {
                throw new SetupException("check line " + number + " is not available; lines: " + Check.implemented());
            }
            return number;
        } catch (NumberFormatException e) {
            throw new SetupException("--only takes line numbers, not '" + text + "'");
        }
    }

    private static void catalog(Args args, PrintStream out) {
        String canaryDir = args.option("canaries");
        for (CatalogEntry entry : Catalog.entries()) {
            out.println(entry.line());
            if (canaryDir != null) {
                writeCanaries(entry, Path.of(canaryDir));
            }
        }
    }

    private static void writeCanaries(CatalogEntry entry, Path dir) {
        try {
            for (CanaryFile file : entry.canary().files()) {
                Path target = dir.resolve(entry.simpleName()).resolve(file.path());
                Files.createDirectories(target.getParent());
                Files.writeString(target, Marker.line() + "\n" + file.content());
            }
        } catch (IOException e) {
            throw new SetupException("cannot write canaries under " + dir + ": " + e.getMessage());
        }
    }

    private static void version(PrintStream out) {
        String docs = VERSION.endsWith("-SNAPSHOT") ? DOCS_BASE + "main/" : DOCS_BASE + "v" + VERSION + "/";
        out.println("version: " + VERSION);
        out.println("docs: " + docs);
        out.println("first-entry: " + Catalog.FIRST_ENTRY);
    }
}

enum Kind { GROUP, STANDALONE }

enum SourceSet {
    MAIN("src/main/java"),
    TEST("src/test/java");

    private final String javaDir;

    SourceSet(String javaDir) {
        this.javaDir = javaDir;
    }

    String javaDir() {
        return javaDir;
    }
}

record CanaryFile(String path, String content) {
}

record Canary(String ruleId, SourceSet sourceSet, List<String> requires, List<CanaryFile> files) {

    List<String> missing(ModuleClasspath classpath) {
        return requires.stream()
                .filter(key -> sourceSet == SourceSet.MAIN ? !classpath.mainCompileHas(key)
                        : !classpath.testCompileHas(key))
                .toList();
    }
}

record CatalogEntry(Kind kind, String className, String nestedIn, List<String> ruleIds,
        List<String> requiredSettings, Canary canary, List<String> retiredIds) {

    CatalogEntry(Kind kind, String className, String nestedIn, List<String> ruleIds, List<String> requiredSettings,
            Canary canary) {
        this(kind, className, nestedIn, ruleIds, requiredSettings, canary, List.of());
    }

    List<String> liveRuleIds() {
        return ruleIds.stream().filter(id -> !retiredIds.contains(id)).toList();
    }

    String simpleName() {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    boolean experimental() {
        return className.contains(".experimental.");
    }

    String line() {
        return String.join("\t",
                kind == Kind.GROUP ? "group" : "standalone",
                className,
                nestedIn == null ? "-" : nestedIn,
                experimental() ? "yes" : "no",
                String.join(",", ruleIds),
                requiredSettings.isEmpty() ? "-" : String.join(",", requiredSettings),
                canary == null ? "-" : canary.ruleId(),
                canary == null ? "-" : canary.sourceSet().name().toLowerCase(Locale.ROOT),
                canary == null || canary.requires().isEmpty() ? "-" : String.join(",", canary.requires()),
                retiredIds.isEmpty() ? "-" : String.join(",", retiredIds));
    }
}

/** Must match corral-rules; SetupCatalogTest fails with the line to paste. */
final class Catalog {

    /** The one entry setup wires when the person names none. */
    static final String FIRST_ENTRY = "LoggingRulesGroup";

    private static final List<CatalogEntry> ENTRIES = build();

    private Catalog() {
    }

    static List<CatalogEntry> entries() {
        return ENTRIES;
    }

    static Set<String> retiredIds() {
        return ENTRIES.stream().flatMap(entry -> entry.retiredIds().stream())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    static CatalogEntry named(String simpleName) {
        return ENTRIES.stream()
                .filter(entry -> entry.simpleName().equals(simpleName))
                .findFirst()
                .orElseThrow(() -> new SetupException("unknown catalog entry: " + simpleName));
    }

    private static List<CatalogEntry> build() {
        List<CatalogEntry> list = new ArrayList<>();
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.TestingRulesGroup",
                null,
                List.of(
                    "corral.test.no-mocked-repository-in-integration-test",
                    "corral.test.no-thread-sleep",
                    "corral.test.junit.no-disabled-without-reason",
                    "corral.test.no-junit4",
                    "corral.test.mockito.no-static-mocking",
                    "corral.test.mockito.no-construction-mocking"),
                List.of(),
                Canaries.of("TestingRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.TestingJunitRulesGroup",
                "io.github.milczekt1.corral.groups.TestingRulesGroup",
                List.of(
                    "corral.test.junit.no-disabled-without-reason",
                    "corral.test.no-junit4"),
                List.of(),
                Canaries.of("TestingJunitRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.TestingMockitoRulesGroup",
                "io.github.milczekt1.corral.groups.TestingRulesGroup",
                List.of(
                    "corral.test.mockito.no-static-mocking",
                    "corral.test.mockito.no-construction-mocking"),
                List.of(),
                Canaries.of("TestingMockitoRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.LoggingRulesGroup",
                null,
                List.of(
                    "corral.logging.no-system-out",
                    "corral.logging.no-system-err",
                    "corral.logging.no-print-stack-trace"),
                List.of(),
                Canaries.of("LoggingRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.JakartaMigrationRulesGroup",
                null,
                List.of(
                    "corral.jakarta.no-javax-validation",
                    "corral.jakarta.no-javax-persistence",
                    "corral.jakarta.no-javax-servlet"),
                List.of(),
                Canaries.of("JakartaMigrationRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.JakartaPersistenceRulesGroup",
                null,
                List.of("corral.jakarta.persistent-class-must-have-no-arg-constructor"),
                List.of(),
                Canaries.of("JakartaPersistenceRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.SpringRulesGroup",
                null,
                List.of(
                    "corral.spring.no-field-injection",
                    "corral.spring.no-setter-injection",
                    "corral.spring.no-transactional-on-private-method",
                    "corral.spring.no-transactional-on-final-or-static",
                    "corral.spring.no-async-on-unproxyable-method",
                    "corral.spring.no-final-component",
                    "corral.spring.no-component-on-abstract-class",
                    "corral.spring.no-application-context-injection",
                    "corral.spring.constrained-configuration-properties-must-be-validated"),
                List.of(),
                Canaries.of("SpringRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.SecurityRulesGroup",
                null,
                List.of("corral.security.no-jdbc-statement"),
                List.of(),
                Canaries.of("SecurityRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.JavaCorrectnessRulesGroup",
                null,
                List.of(
                    "corral.java.no-bigdecimal-double-constructor",
                    "corral.java.public-static-fields-must-be-final",
                    "corral.java.no-public-static-array-fields",
                    "corral.java.no-class-new-instance",
                    "corral.java.no-finalize-override",
                    "corral.java.no-equals-without-hashcode"),
                List.of(),
                Canaries.of("JavaCorrectnessRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.ConcurrencyRulesGroup",
                null,
                List.of(
                    "corral.concurrency.no-object-monitor-methods",
                    "corral.concurrency.no-manual-thread-creation"),
                List.of(),
                Canaries.of("ConcurrencyRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.ExceptionRulesGroup",
                null,
                List.of("corral.exception.no-generic-exception-thrown"),
                List.of(),
                Canaries.of("ExceptionRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.JacksonRulesGroup",
                null,
                List.of("corral.jackson.static-object-mapper-must-be-final"),
                List.of(),
                Canaries.of("JacksonRulesGroup")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.nomutablestaticstate.NoMutableStaticStateRule",
                null,
                List.of("corral.test.no-mutable-static-state"),
                List.of(),
                Canaries.of("NoMutableStaticStateRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.dependencies.nojavax.NoJavaxRule",
                null,
                List.of("corral.dependencies.no-javax"),
                List.of(),
                Canaries.of("NoJavaxRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nointernalapi.NoInternalApiRule",
                null,
                List.of("corral.java.no-internal-api"),
                List.of(),
                Canaries.of("NoInternalApiRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nolegacydateapi.NoLegacyDateApiRule",
                null,
                List.of("corral.java.no-legacy-date-api"),
                List.of(),
                Canaries.of("NoLegacyDateApiRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nolegacysynchronizedcollections.NoLegacySynchronizedCollectionsRule",
                null,
                List.of("corral.java.no-legacy-synchronized-collections"),
                List.of(),
                Canaries.of("NoLegacySynchronizedCollectionsRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nooptionalfields.NoOptionalFieldsRule",
                null,
                List.of("corral.java.no-optional-fields"),
                List.of(),
                Canaries.of("NoOptionalFieldsRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nooptionalmethodparameters.NoOptionalMethodParametersRule",
                null,
                List.of("corral.java.no-optional-method-parameters"),
                List.of(),
                Canaries.of("NoOptionalMethodParametersRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.serializablemustdeclareserialversionuid.SerializableMustDeclareSerialVersionUidRule",
                null,
                List.of("corral.java.serializable-must-declare-serial-version-uid"),
                List.of(),
                Canaries.of("SerializableMustDeclareSerialVersionUidRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.nolegacymockbeanandspybean.NoLegacyMockBeanAndSpyBeanRule",
                null,
                List.of("corral.test.spring.no-legacy-mockbean-and-spybean"),
                List.of(),
                Canaries.of("NoLegacyMockBeanAndSpyBeanRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.novalueonfield.NoValueOnFieldRule",
                null,
                List.of("corral.spring.no-value-on-field"),
                List.of(),
                Canaries.of("NoValueOnFieldRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.norepositoryincontroller.NoRepositoryInControllerRule",
                null,
                List.of("corral.spring.no-repository-in-controller"),
                List.of(),
                Canaries.of("NoRepositoryInControllerRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.notransactionalincontroller.NoTransactionalInControllerRule",
                null,
                List.of("corral.spring.no-transactional-in-controller"),
                List.of(),
                Canaries.of("NoTransactionalInControllerRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.concurrency.nofuturegetwithouttimeout.NoFutureGetWithoutTimeoutRule",
                null,
                List.of("corral.concurrency.no-future-get-without-timeout"),
                List.of(),
                Canaries.of("NoFutureGetWithoutTimeoutRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.naming.lowercasepackages.LowercasePackagesRule",
                null,
                List.of("corral.naming.packages-must-be-lowercase"),
                List.of(),
                Canaries.of("LowercasePackagesRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jackson.noannotationsonentity.NoAnnotationsOnEntityRule",
                null,
                List.of("corral.jackson.no-annotations-on-entity"),
                List.of(),
                Canaries.of("NoAnnotationsOnEntityRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.layering.notestlibrariesinproduction.NoTestLibrariesInProductionRule",
                null,
                List.of("corral.layering.no-test-libraries-in-production"),
                List.of(),
                Canaries.of("NoTestLibrariesInProductionRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jakarta.noeagertooneassociation.NoEagerToOneAssociationRule",
                null,
                List.of("corral.jakarta.no-eager-to-one-association"),
                List.of(),
                Canaries.of("NoEagerToOneAssociationRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jakarta.noeagercollection.NoEagerCollectionRule",
                null,
                List.of("corral.jakarta.no-eager-collection"),
                List.of(),
                Canaries.of("NoEagerCollectionRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.shedlock.nolocknameover64chars.NoLockNameOver64CharsRule",
                null,
                List.of("corral.shedlock.no-lock-name-over-64-chars"),
                List.of(),
                Canaries.of("NoLockNameOver64CharsRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.configurationpropertiesmustuseprojectprefix.ConfigurationPropertiesMustUseProjectPrefixRule",
                null,
                List.of("corral.spring.configuration-properties-must-use-project-prefix"),
                List.of("corral.property-prefix"),
                Canaries.of("ConfigurationPropertiesMustUseProjectPrefixRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.testclassnamingconvention.TestClassNamingConventionRule",
                null,
                List.of("corral.test.class-names-must-end-with-test-or-it"),
                List.of(),
                Canaries.of("TestClassNamingConventionRule")));
        return List.copyOf(list);
    }
}

class SetupException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SetupException(String message) {
        super(message);
    }
}

final class NoClasspathAnswer extends SetupException {

    private static final long serialVersionUID = 1L;

    NoClasspathAnswer(String message) {
        super(message);
    }
}

record Args(String command, Path repo, Map<String, List<String>> options, Set<String> flags) {

    private static final Set<String> FLAG_NAMES = Set.of("strict");

    static Args parse(String[] args) {
        if (args.length == 0) {
            throw new SetupException("missing command");
        }
        Path repo = Path.of(".");
        Map<String, List<String>> options = new LinkedHashMap<>();
        Set<String> flags = new LinkedHashSet<>();
        boolean repoSeen = false;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                if (repoSeen) {
                    throw new SetupException("unexpected argument: " + arg);
                }
                repo = Path.of(arg);
                repoSeen = true;
            } else if (FLAG_NAMES.contains(arg.substring(2))) {
                flags.add(arg.substring(2));
            } else if (i + 1 < args.length) {
                options.computeIfAbsent(arg.substring(2), k -> new ArrayList<>()).add(args[++i]);
            } else {
                throw new SetupException("missing value for " + arg);
            }
        }
        return new Args(args[0], repo, options, flags);
    }

    String option(String name) {
        List<String> values = options(name);
        return values.isEmpty() ? null : values.get(values.size() - 1);
    }

    List<String> options(String name) {
        return options.getOrDefault(name, List.of());
    }

    boolean flag(String name) {
        return flags.contains(name);
    }
}

final class Marker {

    private static final String LINE = "// corral-setup:" + "temporary. Setup deletes this file; delete it if you find it.";
    private static final int HEAD_BYTES = LINE.getBytes(StandardCharsets.UTF_8).length + 2;
    static final Set<String> SKIPPED_DIRECTORIES =
            Set.of(".git", "target", "build", "out", ".gradle", "node_modules");

    private Marker() {
    }

    static String line() {
        return LINE;
    }

    /** Throws when an interrupted command left temporary files that the next build would compile. */
    static void refuseLeftovers(Path root) {
        leftovers(root).ifPresent(found -> {
            throw new SetupException("an interrupted run left setup's temporary files: " + found
                    + "; run clean first, then run this command again");
        });
    }

    /** The leftover files, relative to {@code root} and comma-separated; empty when there are none. */
    static Optional<String> leftovers(Path root) {
        Path absolute = root.toAbsolutePath().normalize();
        if (!Files.isDirectory(absolute)) {
            return Optional.empty();
        }
        List<Path> found = find(absolute);
        return found.isEmpty() ? Optional.empty() : Optional.of(found.stream()
                .map(file -> absolute.relativize(file).toString().replace('\\', '/'))
                .collect(Collectors.joining(", ")));
    }

    static List<Path> find(Path root) {
        return files(root, dir -> false, Marker::isMarked);
    }

    /** The regular files under {@code root} that {@code kept} accepts, in no build output and no {@code skipped} directory. */
    static List<Path> files(Path root, Predicate<Path> skipped, Predicate<Path> kept) {
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    boolean skip = !dir.equals(root)
                            && (SKIPPED_DIRECTORIES.contains(dir.getFileName().toString()) || skipped.test(dir));
                    return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && kept.test(file)) {
                        found.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new SetupException("cannot scan " + root + ": " + e.getMessage());
        }
        Collections.sort(found);
        return found;
    }

    /** Setup writes the marker as the first line; a file that quotes it further down is not setup's. */
    static boolean isMarked(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            String head = new String(in.readNBytes(HEAD_BYTES), StandardCharsets.UTF_8);
            int end = head.indexOf('\n');
            String first = end < 0 ? head : head.substring(0, end);
            return (first.endsWith("\r") ? first.substring(0, first.length() - 1) : first).equals(LINE);
        } catch (IOException e) {
            return false;
        }
    }
}

final class Canaries {

    private static final String PACKAGE = "corralsetup.canary";
    private static final String LONG_LOCK_NAME = "a".repeat(65);

    private Canaries() {
    }

    static Canary of(String simpleName) {
        String type = "CorralSetupCanary" + simpleName;
        return switch (simpleName) {
            case "TestingRulesGroup" -> test("corral.test.no-thread-sleep", List.of(), type, """
                    public final class @@ {
                        void run() throws InterruptedException {
                            Thread.sleep(1);
                        }
                    }
                    """);
            case "TestingJunitRulesGroup" -> test("corral.test.junit.no-disabled-without-reason",
                    List.of("org.junit.jupiter:junit-jupiter-api"), type, """
                    import org.junit.jupiter.api.Disabled;
                    import org.junit.jupiter.api.Test;

                    public final class @@ {
                        @Disabled
                        @Test
                        void canary() {
                        }
                    }
                    """);
            case "TestingMockitoRulesGroup" -> test("corral.test.mockito.no-static-mocking",
                    List.of("org.mockito:mockito-core"), type, """
                    import org.mockito.Mockito;

                    public final class @@ {
                        void run() {
                            Mockito.mockStatic(Thread.class);
                        }
                    }
                    """);
            case "LoggingRulesGroup" -> main("corral.logging.no-system-out", List.of(), type, """
                    public final class @@ {
                        void run() {
                            System.out.println("x");
                        }
                    }
                    """);
            case "JakartaMigrationRulesGroup" -> standIn("corral.jakarta.no-javax-validation", SourceSet.MAIN,
                    "javax.validation.corralsetupcanary", type);
            case "JakartaPersistenceRulesGroup" -> main("corral.jakarta.persistent-class-must-have-no-arg-constructor",
                    List.of("jakarta.persistence:jakarta.persistence-api"), type, """
                    import jakarta.persistence.Entity;

                    @Entity
                    public class @@ {
                        private final long id;

                        public @@(long id) {
                            this.id = id;
                        }
                    }
                    """);
            case "SpringRulesGroup" -> main("corral.spring.no-field-injection",
                    List.of("org.springframework:spring-beans"), type, """
                    import org.springframework.beans.factory.annotation.Autowired;

                    public class @@ {
                        @Autowired
                        private Object dependency;
                    }
                    """);
            case "SecurityRulesGroup" -> main("corral.security.no-jdbc-statement", List.of(), type, """
                    import java.sql.Connection;
                    import java.sql.SQLException;

                    public final class @@ {
                        void run(Connection connection) throws SQLException {
                            connection.createStatement();
                        }
                    }
                    """);
            case "JavaCorrectnessRulesGroup" -> main("corral.java.no-bigdecimal-double-constructor", List.of(), type, """
                    import java.math.BigDecimal;

                    public final class @@ {
                        BigDecimal run() {
                            return new BigDecimal(0.1);
                        }
                    }
                    """);
            case "ConcurrencyRulesGroup" -> main("corral.concurrency.no-manual-thread-creation", List.of(), type, """
                    public final class @@ {
                        Thread run() {
                            return new Thread(() -> { });
                        }
                    }
                    """);
            case "ExceptionRulesGroup" -> main("corral.exception.no-generic-exception-thrown", List.of(), type, """
                    public final class @@ {
                        void run() {
                            throw new RuntimeException("x");
                        }
                    }
                    """);
            case "JacksonRulesGroup" -> main("corral.jackson.static-object-mapper-must-be-final",
                    List.of("com.fasterxml.jackson.core:jackson-databind"), type, """
                    import com.fasterxml.jackson.databind.ObjectMapper;

                    public final class @@ {
                        static ObjectMapper mapper = new ObjectMapper();
                    }
                    """);
            case "NoMutableStaticStateRule" -> test("corral.test.no-mutable-static-state", List.of(), type, """
                    public final class @@ {
                        static int counter;
                    }
                    """);
            case "NoJavaxRule" -> main("corral.dependencies.no-javax", List.of(), type, """
                    public final class @@ {
                        javax.crypto.Cipher cipher;
                    }
                    """);
            case "NoInternalApiRule" -> standIn("corral.java.no-internal-api", SourceSet.MAIN,
                    "sun.corralsetupcanary", type);
            case "NoLegacyDateApiRule" -> main("corral.java.no-legacy-date-api", List.of(), type, """
                    public final class @@ {
                        java.util.Date date;
                    }
                    """);
            case "NoLegacySynchronizedCollectionsRule" -> main("corral.java.no-legacy-synchronized-collections",
                    List.of(), type, """
                    public final class @@ {
                        Object run() {
                            return new java.util.Vector<String>();
                        }
                    }
                    """);
            case "NoOptionalFieldsRule" -> main("corral.java.no-optional-fields", List.of(), type, """
                    import java.util.Optional;

                    public final class @@ {
                        private Optional<String> value;
                    }
                    """);
            case "NoOptionalMethodParametersRule" -> main("corral.java.no-optional-method-parameters",
                    List.of(), type, """
                    import java.util.Optional;

                    public final class @@ {
                        void run(Optional<String> value) {
                        }
                    }
                    """);
            case "SerializableMustDeclareSerialVersionUidRule" ->
                    main("corral.java.serializable-must-declare-serial-version-uid", List.of(), type, """
                    import java.io.Serializable;

                    @SuppressWarnings("serial")
                    public final class @@ implements Serializable {
                    }
                    """);
            case "NoLegacyMockBeanAndSpyBeanRule" -> standIn("corral.test.spring.no-legacy-mockbean-and-spybean",
                    SourceSet.TEST, "org.springframework.boot.test.mock.mockito", type);
            case "NoValueOnFieldRule" -> main("corral.spring.no-value-on-field",
                    List.of("org.springframework:spring-beans"), type, """
                    import org.springframework.beans.factory.annotation.Value;

                    public class @@ {
                        @Value("${x}")
                        private String value;
                    }
                    """);
            case "NoRepositoryInControllerRule" -> main("corral.spring.no-repository-in-controller",
                    List.of("org.springframework:spring-context"), type, """
                    import org.springframework.stereotype.Controller;
                    import org.springframework.stereotype.Repository;

                    @Controller
                    public class @@ {
                        private Store store;

                        @Repository
                        static class Store {
                        }
                    }
                    """);
            case "NoTransactionalInControllerRule" -> main("corral.spring.no-transactional-in-controller",
                    List.of("org.springframework:spring-context", "org.springframework:spring-tx"), type, """
                    import org.springframework.stereotype.Controller;
                    import org.springframework.transaction.annotation.Transactional;

                    @Controller
                    @Transactional
                    public class @@ {
                    }
                    """);
            case "NoFutureGetWithoutTimeoutRule" -> main("corral.concurrency.no-future-get-without-timeout",
                    List.of(), type, """
                    import java.util.concurrent.ExecutionException;
                    import java.util.concurrent.Future;

                    public final class @@ {
                        void run(Future<String> future) throws ExecutionException, InterruptedException {
                            future.get();
                        }
                    }
                    """);
            case "LowercasePackagesRule" -> new Canary("corral.naming.packages-must-be-lowercase", SourceSet.MAIN,
                    List.of(), List.of(new CanaryFile("corralsetup/canaryUpperCase/" + type + ".java", """
                    package corralsetup.canaryUpperCase;

                    public final class %s {
                    }
                    """.formatted(type))));
            case "NoAnnotationsOnEntityRule" -> main("corral.jackson.no-annotations-on-entity",
                    List.of("jakarta.persistence:jakarta.persistence-api",
                            "com.fasterxml.jackson.core:jackson-annotations"), type, """
                    import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
                    import jakarta.persistence.Entity;

                    @Entity
                    @JsonIgnoreProperties("x")
                    public class @@ {
                    }
                    """);
            case "NoTestLibrariesInProductionRule" -> standIn("corral.layering.no-test-libraries-in-production",
                    SourceSet.MAIN, "org.junit.jupiter.api", type);
            case "NoEagerToOneAssociationRule" -> main("corral.jakarta.no-eager-to-one-association",
                    List.of("jakarta.persistence:jakarta.persistence-api"), type, """
                    import jakarta.persistence.ManyToOne;

                    public class @@ {
                        @ManyToOne
                        private Object owner;
                    }
                    """);
            case "NoEagerCollectionRule" -> main("corral.jakarta.no-eager-collection",
                    List.of("jakarta.persistence:jakarta.persistence-api"), type, """
                    import jakarta.persistence.FetchType;
                    import jakarta.persistence.OneToMany;
                    import java.util.List;

                    public class @@ {
                        @OneToMany(fetch = FetchType.EAGER)
                        private List<Object> items;
                    }
                    """);
            case "NoLockNameOver64CharsRule" -> main("corral.shedlock.no-lock-name-over-64-chars",
                    List.of("net.javacrumbs.shedlock:shedlock-spring"), type, """
                    import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

                    public class @@ {
                        @SchedulerLock(name = "%s")
                        void run() {
                        }
                    }
                    """.formatted(LONG_LOCK_NAME));
            case "ConfigurationPropertiesMustUseProjectPrefixRule" ->
                    main("corral.spring.configuration-properties-must-use-project-prefix",
                    List.of("org.springframework.boot:spring-boot"), type, """
                    import org.springframework.boot.context.properties.ConfigurationProperties;

                    @ConfigurationProperties("corralsetupcanary")
                    public class @@ {
                    }
                    """);
            case "TestClassNamingConventionRule" -> test("corral.test.class-names-must-end-with-test-or-it",
                    List.of("org.junit.jupiter:junit-jupiter-api"), type, """
                    import org.junit.jupiter.api.Test;

                    public class @@ {
                        @Test
                        void canary() {
                        }
                    }
                    """);
            default -> throw new SetupException("no canary for " + simpleName);
        };
    }

    private static Canary main(String ruleId, List<String> requires, String type, String source) {
        return single(ruleId, SourceSet.MAIN, requires, type, source);
    }

    private static Canary test(String ruleId, List<String> requires, String type, String source) {
        return single(ruleId, SourceSet.TEST, requires, type, source);
    }

    private static Canary single(String ruleId, SourceSet set, List<String> requires, String type, String source) {
        String content = "package " + PACKAGE + ";\n\n" + source.replace("@@", type);
        return new Canary(ruleId, set, requires,
                List.of(new CanaryFile(PACKAGE.replace('.', '/') + "/" + type + ".java", content)));
    }

    private static Canary standIn(String ruleId, SourceSet set, String standInPackage, String type) {
        String standIn = "CorralSetupCanaryStandIn";
        String directory = standInPackage.replace('.', '/');
        String user = "package " + PACKAGE + ";\n\npublic final class " + type + " {\n    "
                + standInPackage + "." + standIn + " standIn;\n}\n";
        String stub = "package " + standInPackage + ";\n\npublic final class " + standIn + " {\n}\n";
        return new Canary(ruleId, set, List.of(), List.of(
                new CanaryFile(PACKAGE.replace('.', '/') + "/" + type + ".java", user),
                new CanaryFile(directory + "/" + standIn + ".java", stub)));
    }
}

enum BuildTool { MAVEN, GRADLE }

record Module(String name, Path dir, boolean hasMainCode, boolean hasTestCode, boolean rulesModule) {
}

record Repo(Path root, BuildTool tool, List<String> wrapper, List<Module> modules) {

    static Repo load(Path root, String buildOption) {
        Path absolute = root.toAbsolutePath().normalize();
        BuildTool tool = toolOf(absolute, buildOption);
        if (tool == BuildTool.GRADLE) {
            List<String> wrapper = wrapper(absolute, "gradlew", "gradlew.bat", "gradle", "gradle.bat");
            return new Repo(absolute, tool, wrapper, Build.gradleProjects(absolute, wrapper));
        }
        List<String> wrapper = wrapper(absolute, "mvnw", "mvnw.cmd", "mvn", "mvn.cmd");
        return new Repo(absolute, tool, wrapper, new MavenModules(absolute).load());
    }

    static BuildTool toolOf(Path root, String buildOption) {
        Path absolute = root.toAbsolutePath().normalize();
        return chooseTool(absolute, buildOption, Files.isRegularFile(absolute.resolve("pom.xml")),
                Files.isRegularFile(absolute.resolve("settings.gradle"))
                        || Files.isRegularFile(absolute.resolve("settings.gradle.kts")));
    }

    static Optional<String> stopReason(Path root, String buildOption) {
        Path absolute = root.toAbsolutePath().normalize();
        boolean pom = Files.isRegularFile(absolute.resolve("pom.xml"));
        boolean gradle = Files.isRegularFile(absolute.resolve("settings.gradle"))
                || Files.isRegularFile(absolute.resolve("settings.gradle.kts"));
        if (buildOption == null && pom && gradle) {
            return Optional.of("both pom.xml and Gradle settings exist. To continue: pass --build maven or"
                    + " --build gradle.");
        }
        BuildTool tool = chooseTool(absolute, buildOption, pom, gradle);
        String name = tool == BuildTool.GRADLE ? "gradle" : "mvn";
        boolean hasWrapper = Files.isRegularFile(absolute.resolve(name + "w"))
                || Files.isRegularFile(absolute.resolve(name + "w.cmd"));
        if (hasWrapper || onPath(name)) {
            return Optional.empty();
        }
        return Optional.of("there is no " + name + "w wrapper and no " + name + " on PATH. To continue: add the "
                + (tool == BuildTool.GRADLE ? "Gradle" : "Maven") + " wrapper or install the build tool.");
    }

    private static boolean onPath(String tool) {
        String path = System.getenv("PATH");
        if (path == null) {
            return false;
        }
        for (String directory : path.split(File.pathSeparator)) {
            if (!directory.isEmpty() && (Files.isRegularFile(Path.of(directory, tool))
                    || Files.isRegularFile(Path.of(directory, tool + ".cmd")))) {
                return true;
            }
        }
        return false;
    }

    private static BuildTool chooseTool(Path root, String buildOption, boolean pom, boolean gradle) {
        if (buildOption != null) {
            return switch (buildOption) {
                case "maven" -> BuildTool.MAVEN;
                case "gradle" -> BuildTool.GRADLE;
                default -> throw new SetupException("--build takes maven or gradle, not '" + buildOption + "'");
            };
        }
        if (pom && gradle) {
            throw new SetupException(root + " has both pom.xml and Gradle settings; pass --build maven or --build gradle");
        }
        if (pom) {
            return BuildTool.MAVEN;
        }
        if (gradle) {
            return BuildTool.GRADLE;
        }
        throw new SetupException(root + " has neither pom.xml nor settings.gradle(.kts)");
    }

    private static List<String> wrapper(Path root, String unixWrapper, String windowsWrapper, String unixTool,
            String windowsTool) {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            Path script = root.resolve(windowsWrapper);
            return List.of(Files.isRegularFile(script) ? script.toString() : windowsTool);
        }
        Path script = root.resolve(unixWrapper);
        if (!Files.isRegularFile(script)) {
            return List.of(unixTool);
        }
        return Files.isExecutable(script) ? List.of(script.toString()) : List.of("sh", script.toString());
    }

    String wrapperDisplay() {
        List<String> shown = wrapper.size() == 2 && wrapper.get(0).equals("sh") ? wrapper.subList(1, 2) : wrapper;
        return shown.stream().map(part -> {
            Path path = Path.of(part);
            return path.isAbsolute() && path.startsWith(root) ? "./" + relative(path) : part;
        }).collect(Collectors.joining(" "));
    }

    List<Module> modulesWithCode() {
        return modules.stream().filter(module -> module.hasMainCode() && !module.rulesModule()).toList();
    }

    String relative(Path path) {
        return root.relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }
}

final class MavenModules {

    private final Path root;
    private final List<Module> modules = new ArrayList<>();
    private final Set<Path> seen = new LinkedHashSet<>();
    private final Set<Path> seenDirs = new LinkedHashSet<>();

    MavenModules(Path root) {
        this.root = root;
    }

    List<Module> load() {
        visit(root.resolve("pom.xml"));
        return List.copyOf(modules);
    }

    private void visit(Path pom) {
        Path normalized = pom.toAbsolutePath().normalize();
        if (!seen.add(normalized)) {
            return;
        }
        if (!Files.isRegularFile(normalized)) {
            throw new SetupException("module POM not found: " + root.relativize(normalized).toString().replace('\\', '/'));
        }
        Path dir = normalized.getParent();
        if (seenDirs.add(dir)) {
            modules.add(ModuleScan.scan(name(dir), dir));
        }
        for (String child : children(normalized)) {
            Path target = dir.resolve(child.trim());
            visit(child.trim().endsWith(".xml") ? target : target.resolve("pom.xml"));
        }
    }

    private String name(Path dir) {
        String relative = root.relativize(dir).toString().replace('\\', '/');
        return relative.isEmpty() ? "." : relative;
    }

    private static List<String> children(Path pom) {
        List<String> names = new ArrayList<>();
        Element project = Xml.parse(pom);
        for (Node group = project.getFirstChild(); group != null; group = group.getNextSibling()) {
            String groupName = group.getNodeName();
            if (groupName.equals("modules") || groupName.equals("subprojects")) {
                String itemName = groupName.equals("modules") ? "module" : "subproject";
                for (Node item = group.getFirstChild(); item != null; item = item.getNextSibling()) {
                    if (item.getNodeName().equals(itemName) && !item.getTextContent().isBlank()) {
                        names.add(item.getTextContent());
                    }
                }
            }
        }
        return names;
    }
}

final class Xml {

    private Xml() {
    }

    static Element parse(Path file) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(file.toFile()).getDocumentElement();
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new SetupException("cannot parse " + file + ": " + e.getMessage());
        }
    }

    static List<Element> children(Element parent, String name) {
        List<Element> found = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && element.getNodeName().equals(name)) {
                found.add(element);
            }
        }
        return found;
    }

    /** Empty when {@code parent} has no child element named {@code name}. */
    static String childText(Element parent, String name) {
        List<Element> found = children(parent, name);
        return found.isEmpty() ? "" : found.get(0).getTextContent().strip();
    }
}

final class ModuleScan {

    private ModuleScan() {
    }

    static Module scan(String name, Path dir) {
        List<Path> mainJava = sources(dir, "src/main/java", ".java");
        List<Path> mainKotlin = sources(dir, "src/main/kotlin", ".kt");
        boolean hasMain = !mainJava.isEmpty() || !mainKotlin.isEmpty();
        boolean hasTest = !sources(dir, "src/test/java", ".java").isEmpty()
                || !sources(dir, "src/test/kotlin", ".kt").isEmpty()
                || !sources(dir, "src/test/java", ".kt").isEmpty();
        boolean rules = hasMain && mainKotlin.isEmpty() && mainJava.stream().anyMatch(ModuleScan::usesArchUnitOrCorral);
        return new Module(name, dir, hasMain, hasTest, rules);
    }

    private static boolean usesArchUnitOrCorral(Path file) {
        String text = Wiring.withoutComments(read(file));
        return text.contains("com.tngtech.archunit.") || text.contains("io.github.milczekt1.corral.");
    }

    static List<Path> sources(Path moduleDir, String sourceDir, String extension) {
        Path base = moduleDir.resolve(sourceDir);
        if (!Files.isDirectory(base)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(base)) {
            return walk.filter(file -> Files.isRegularFile(file) && file.getFileName().toString().endsWith(extension))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new SetupException("cannot read " + base + ": " + e.getMessage());
        }
    }

    /** Replaces bytes that are not UTF-8; never write the result back to {@code file}. */
    static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + ": " + e.getMessage());
        }
    }

    /** For a file that is rewritten: refuses one that is not UTF-8 instead of replacing its bytes. */
    static String readToRewrite(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + " as UTF-8: " + e.getMessage()
                    + "; convert it to UTF-8, then run this command again");
        }
    }
}

record Coordinate(String group, String artifact, String version) {

    String key() {
        return group + ":" + artifact;
    }
}

record ModuleClasspath(Set<Coordinate> mainCompile, Set<Coordinate> testCompile, Set<Coordinate> testRuntime) {

    static final ModuleClasspath EMPTY = new ModuleClasspath(Set.of(), Set.of(), Set.of());

    /** The version on the test runtime classpath. */
    Optional<String> version(String key) {
        return testRuntime.stream().filter(coordinate -> coordinate.key().equals(key))
                .map(Coordinate::version).findFirst();
    }

    boolean testCompileHas(String key) {
        return testCompile.stream().anyMatch(coordinate -> coordinate.key().equals(key));
    }

    boolean mainCompileHas(String key) {
        return mainCompile.stream().anyMatch(coordinate -> coordinate.key().equals(key));
    }

    Optional<String> corralVersion() {
        return version("io.github.milczekt1:corral-rules").or(() -> version("io.github.milczekt1:corral-sdk"));
    }
}

/**
 * One element of a module's test classpath that can hold a resource. {@code processed} is the directory or jar the
 * test JVM reads, or null, or absent when not yet built; {@code locations}, each a directory or a jar, hold the file
 * a person edits.
 */
record ResourceRoot(String owner, boolean own, Path processed, List<Path> locations) {

    /** The content is the processed file's when there is one, so a filtered or excluded resource reads as the JVM's. */
    Optional<FoundFile> find(String name) {
        boolean jar = processed != null && Files.isRegularFile(processed);
        boolean checked = jar || processed != null && Files.isDirectory(processed);
        Path output = checked && !jar ? processed.resolve(name) : null;
        byte[] read = jar ? readEntry(processed, name).orElse(null)
                : output != null && Files.isRegularFile(output) ? bytes(output) : null;
        if (checked && read == null) {
            return Optional.empty();
        }
        for (Path location : locations) {
            if (Files.isDirectory(location)) {
                Path file = location.resolve(name);
                if (Files.isRegularFile(file)) {
                    return Optional.of(new FoundFile(file, false, true, owner, own, read != null ? read : bytes(file)));
                }
            } else if (Files.isRegularFile(location)) {
                Optional<byte[]> entry = readEntry(location, name);
                if (entry.isPresent()) {
                    return Optional.of(new FoundFile(location, true, false, owner, own, entry.get()));
                }
            }
        }
        if (jar) {
            return Optional.of(new FoundFile(processed, true, false, owner, own, read));
        }
        return output == null ? Optional.empty() : Optional.of(new FoundFile(output, false, false, owner, own, read));
    }

    private static byte[] bytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + ": " + e.getMessage());
        }
    }

    private static Optional<byte[]> readEntry(Path jar, String name) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return Optional.of(in.readAllBytes());
            }
        } catch (IOException e) {
            return Optional.empty();
        }
    }
}

/**
 * {@code inJar} means {@code path} is the jar that holds the file; {@code source} means {@code path} is the file a
 * person edits rather than a build output.
 */
record FoundFile(Path path, boolean inJar, boolean source, String owner, boolean own, byte[] bytes) {

    String display(Repo repo) {
        String shown = path.toAbsolutePath().normalize().startsWith(repo.root()) ? repo.relative(path)
                : path.toString().replace('\\', '/');
        return inJar ? shown + "!/" + EffectiveConfig.ARCHUNIT_FILE : shown;
    }

    boolean editable(Repo repo) {
        return source && !inJar && path.toAbsolutePath().normalize().startsWith(repo.root());
    }

    /** Decoded as ArchUnit loads the file, with {@code Properties.load(InputStream)}: ISO 8859-1. */
    Map<String, String> values() {
        return PropertiesText.values(new String(bytes, StandardCharsets.ISO_8859_1), path.toString());
    }

    String text() {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new SetupException("cannot read " + path + " as UTF-8; convert it to UTF-8, then run this command"
                    + " again");
        }
    }
}

record TestRuntime(Path workingDir, Path buildDir, List<ResourceRoot> roots) {
}

final class Versions {

    private Versions() {
    }

    /** Compares the numeric parts; a {@code -SNAPSHOT} sorts below its release. */
    static boolean below(String version, String other) {
        int[] have = numbers(version);
        int[] need = numbers(other);
        for (int i = 0; i < Math.max(have.length, need.length); i++) {
            int actual = i < have.length ? have[i] : 0;
            int wanted = i < need.length ? need[i] : 0;
            if (actual != wanted) {
                return actual < wanted;
            }
        }
        return snapshot(version) && !snapshot(other);
    }

    /** Why a module's Corral cannot be checked against this plugin's settings keys and canaries; empty when it can. */
    static Optional<String> mismatch(String corralVersion) {
        if (below(corralVersion, CorralSetup.VERSION)) {
            return Optional.of("Corral " + corralVersion + " is older than this plugin's " + CorralSetup.VERSION
                    + "; upgrade first");
        }
        if (below(CorralSetup.VERSION, corralVersion)) {
            return Optional.of("Corral " + corralVersion + " is newer than this plugin's " + CorralSetup.VERSION
                    + "; " + CorralSetup.UPDATE_PLUGIN);
        }
        return Optional.empty();
    }

    private static boolean snapshot(String version) {
        return version.endsWith("-SNAPSHOT");
    }

    private static int[] numbers(String version) {
        return Stream.of(version.split("[^0-9]+")).filter(part -> !part.isEmpty()).mapToInt(part -> {
            try {
                return Integer.parseInt(part);
            } catch (NumberFormatException e) {
                return Integer.MAX_VALUE;
            }
        }).toArray();
    }
}

/** {@code exitCode} is {@link #NOT_STARTED} or {@link #TIMED_OUT} when the build did not finish; the log then says why. */
record BuildResult(int exitCode, Path log) {

    static final int NOT_STARTED = -1;
    static final int TIMED_OUT = -2;

    Optional<String> failure() {
        return switch (exitCode) {
            case 0 -> Optional.empty();
            case NOT_STARTED -> Optional.of("the build could not start");
            case TIMED_OUT -> Optional.of("the build timed out after " + Build.timeoutMinutes() + " minutes (--timeout)");
            default -> Optional.of("the build exited " + exitCode);
        };
    }
}

/**
 * {@code sourceSetsByModule} is filled by Gradle only, {@code surefireVersionByModule} by Maven only. A module the build
 * did not answer for has no {@code runtimeByModule} entry.
 */
record ClasspathQuery(BuildResult result, Map<String, ModuleClasspath> byModule,
        Map<String, List<String>> sourceSetsByModule, Map<String, String> surefireVersionByModule,
        Map<String, TestRuntime> runtimeByModule) {

    /** Runs ArchUnit's {@code @ArchTest} fields but drops their results: 0 tests reported, and a violation passes. */
    static final String SUREFIRE_DROPPING_FIELD_TESTS = "3.5.3";

    boolean dropsArchTestFields(Module module) {
        return SUREFIRE_DROPPING_FIELD_TESTS.equals(surefireVersionByModule.get(module.name()));
    }
}

final class Build {

    private static final String DEPENDENCY_LIST = "org.apache.maven.plugins:maven-dependency-plugin:3.8.1:list";
    private static final String DEPENDENCY_FILE = "corral-setup-dependencies-%s.txt";
    private static final String BUILD_CLASSPATH = "org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath";
    private static final String CLASSPATH_FILE = "corral-setup-classpath-%s.txt";
    private static final String EFFECTIVE_POM = "org.apache.maven.plugins:maven-help-plugin:3.5.1:effective-pom";
    private static final String EFFECTIVE_POM_FILE = "corral-setup-effective-pom.xml";
    private static final Set<String> MAIN_SCOPES = Set.of("compile", "provided", "system");
    private static final Set<String> SCOPES = Set.of("compile", "provided", "system", "test", "runtime");
    /** Linters bound to an early phase would fail a build on setup's temporary files. */
    private static final List<String> MAVEN_LINT_SKIPS = List.of("-Dcheckstyle.skip", "-Dpmd.skip", "-Dspotbugs.skip",
            "-Dspotless.check.skip", "-Denforcer.skip");
    static final long NO_TIMEOUT = 0;
    private static volatile long timeoutMinutes = NO_TIMEOUT;
    private static final long STOP_GRACE_SECONDS = 10;
    private static final List<Process> RUNNING = new ArrayList<>();
    private static final String PROJECT_LINE = "corral-setup|project|";
    private static final String DEPENDENCY_LINE = "corral-setup|dep|";
    private static final String QUERY_SCRIPT = """
            allprojects { p ->
                def describe = {
                    def sourceSets = p.extensions.findByName('sourceSets')
                    def names = sourceSets == null ? '' : sourceSets.collect { it.name }.join(',')
                    println "corral-setup|project|${p.path}|${p.projectDir.absolutePath}|${names}"
                }
                p.tasks.register('corralSetupProjects') {
                    doLast {
                        describe()
                    }
                }
                p.tasks.register('corralSetupQuery') {
                    dependsOn {
                        def test = p.tasks.findByName('test')
                        test instanceof org.gradle.api.tasks.testing.Test ? test.classpath : []
                    }
                    doLast {
                        describe()
                        ['compileClasspath', 'testCompileClasspath', 'testRuntimeClasspath'].each { name ->
                            def configuration = p.configurations.findByName(name)
                            if (configuration != null && configuration.canBeResolved) {
                                configuration.incoming.resolutionResult.allComponents.each { component ->
                                    def id = component.id
                                    if (id instanceof org.gradle.api.artifacts.component.ModuleComponentIdentifier) {
                                        println "corral-setup|dep|${p.path}|${name}|${id.group}:${id.module}:${id.version}"
                                    }
                                }
                            }
                        }
                        def sourceSets = p.extensions.findByName('sourceSets')
                        if (sourceSets != null) {
                            sourceSets.each { set ->
                                def output = set.output.resourcesDir
                                set.resources.srcDirs.each { dir ->
                                    println "corral-setup|resources|${p.path}|${set.name}|${output == null ? '' : output.absolutePath}|${dir.absolutePath}"
                                }
                            }
                        }
                        println "corral-setup|build-dir|${p.path}|${p.layout.buildDirectory.get().asFile.absolutePath}"
                        def test = p.tasks.findByName('test')
                        if (test instanceof org.gradle.api.tasks.testing.Test) {
                            println "corral-setup|cwd|${p.path}|${test.workingDir.absolutePath}"
                            test.classpath.files.each { file ->
                                println "corral-setup|cp|${p.path}|${file.absolutePath}"
                            }
                        }
                        def runtime = p.configurations.findByName('testRuntimeClasspath')
                        if (runtime != null && runtime.canBeResolved) {
                            runtime.incoming.artifacts.artifacts.each { artifact ->
                                def id = artifact.id.componentIdentifier
                                def thisBuild = id instanceof org.gradle.api.artifacts.component.ProjectComponentIdentifier
                                        && (id.build.hasProperty('buildPath') ? id.build.buildPath == ':' : id.build.isCurrentBuild())
                                if (thisBuild) {
                                    def fixtures = artifact.variant.capabilities.any { it.name.endsWith('-test-fixtures') }
                                    println "corral-setup|project-artifact|${p.path}|${id.projectPath}|${fixtures ? 'testFixtures' : 'main'}|${artifact.file.absolutePath}"
                                } else {
                                    println "corral-setup|artifact|${p.path}|${id.displayName}|${artifact.file.absolutePath}"
                                }
                            }
                        }
                    }
                }
            }
            """;

    private static boolean shuttingDown;

    static {
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(Build::stopForShutdown, "corral-setup-stop-build"));
        } catch (IllegalStateException e) {
            shuttingDown = true;
        }
    }

    private Build() {
    }

    /** Stops the running builds and refuses to start another. */
    static void stopForShutdown() {
        List<Process> running;
        synchronized (RUNNING) {
            shuttingDown = true;
            running = List.copyOf(RUNNING);
        }
        running.forEach(process -> stop(process, STOP_GRACE_SECONDS));
    }

    static ClasspathQuery compileAndQuery(Repo repo) {
        if (repo.tool() == BuildTool.MAVEN) {
            return mavenQuery(repo, List.of("test-compile"));
        }
        return gradleOutput(repo, runGradle(repo.root(), repo.wrapper(), QUERY_SCRIPT, List.of(),
                List.of("testClasses", "corralSetupQuery")));
    }

    static ClasspathQuery runTestsAndQuery(Repo repo, List<String> testClasses, Map<String, String> systemProperties) {
        if (testClasses.isEmpty()) {
            throw new SetupException("no test classes to run");
        }
        if (repo.tool() == BuildTool.MAVEN) {
            List<String> args = new ArrayList<>(mavenTestArgs(testClasses));
            systemProperties.forEach((key, value) -> args.add("-D" + key + "=" + value));
            return mavenQuery(repo, args);
        }
        return gradleTestsAndQuery(repo, testScript(testClasses, systemProperties, true));
    }

    /** Fails on any failing test: reports are read only from {@code target/} and {@code build/}, wherever the build writes them. */
    static ClasspathQuery runAllTestsAndQuery(Repo repo, Map<String, String> systemProperties) {
        if (repo.tool() == BuildTool.MAVEN) {
            List<String> args = new ArrayList<>(List.of("test"));
            systemProperties.forEach((key, value) -> args.add("-D" + key + "=" + value));
            return mavenQuery(repo, args);
        }
        return gradleTestsAndQuery(repo, testScript(List.of(), systemProperties, false));
    }

    private static ClasspathQuery gradleTestsAndQuery(Repo repo, String testScript) {
        return gradleOutput(repo, runGradle(repo.root(), repo.wrapper(), testScript + QUERY_SCRIPT,
                List.of("--no-build-cache", "--continue"), List.of("test", "corralSetupQuery")));
    }

    static BuildResult runTests(Repo repo, List<String> testClasses, Map<String, String> systemProperties) {
        return runTests(repo, testClasses, systemProperties, List.of());
    }

    static BuildResult runTestsWithTemporaryFiles(Repo repo, List<String> testClasses,
            Map<String, String> systemProperties) {
        return runTests(repo, testClasses, systemProperties, MAVEN_LINT_SKIPS);
    }

    private static BuildResult runTests(Repo repo, List<String> testClasses, Map<String, String> systemProperties,
            List<String> mavenOptions) {
        if (testClasses.isEmpty()) {
            throw new SetupException("no test classes to run");
        }
        if (repo.tool() == BuildTool.GRADLE) {
            return runGradle(repo.root(), repo.wrapper(), testScript(testClasses, systemProperties, true),
                    List.of("--no-build-cache", "--continue"), List.of("test"));
        }
        List<String> args = new ArrayList<>(List.of("-B", "-fae"));
        args.addAll(mavenTestArgs(testClasses));
        args.addAll(mavenOptions);
        systemProperties.forEach((key, value) -> args.add("-D" + key + "=" + value));
        return run(repo.root(), command(repo.wrapper(), args));
    }

    private static List<String> mavenTestArgs(List<String> testClasses) {
        return List.of("test", "-Dtest=" + String.join(",", testClasses), "-Dsurefire.failIfNoSpecifiedTests=false",
                "-Dmaven.test.failure.ignore=true");
    }

    static List<Module> gradleProjects(Path root, List<String> wrapper) {
        BuildResult result = runGradle(root, wrapper, QUERY_SCRIPT, List.of(), List.of("corralSetupProjects"));
        Path realRoot = realPath(root);
        List<Module> modules = new ArrayList<>();
        for (String line : logLines(result.log())) {
            if (line.startsWith(PROJECT_LINE)) {
                String rest = line.substring(PROJECT_LINE.length());
                int first = rest.indexOf('|');
                int last = rest.lastIndexOf('|');
                if (first > 0 && last > first) {
                    Path dir = Path.of(rest.substring(first + 1, last)).normalize();
                    modules.add(ModuleScan.scan(rest.substring(0, first), dir.startsWith(realRoot)
                            ? root.resolve(realRoot.relativize(dir).toString()) : dir));
                }
            }
        }
        if (result.exitCode() != 0 || modules.isEmpty()) {
            throw new SetupException("Gradle could not list the projects (exit " + result.exitCode() + "); see "
                    + result.log());
        }
        modules.sort(Comparator.comparing(Module::name));
        return List.copyOf(modules);
    }

    private static ClasspathQuery mavenQuery(Repo repo, List<String> phase) {
        Path effectivePom;
        try {
            effectivePom = Files.createTempFile("corral-setup-", "-" + EFFECTIVE_POM_FILE);
            Files.delete(effectivePom);
        } catch (IOException e) {
            throw new SetupException("cannot create a file for the effective POM: " + e.getMessage());
        }
        String invocation = UUID.randomUUID().toString();
        String dependencyFile = DEPENDENCY_FILE.formatted(invocation);
        String classpathFile = CLASSPATH_FILE.formatted(invocation);
        // Keep the effective POM first: the build directories must be known when a later goal fails or times out.
        // Pass ${project.build.directory} literally; Maven expands it per module.
        List<String> args = new ArrayList<>(List.of("-B", "-fae", EFFECTIVE_POM, "-Doutput=" + effectivePom));
        args.addAll(phase);
        args.addAll(List.of(DEPENDENCY_LIST, "-DincludeScope=test",
                "-DoutputFile=${project.build.directory}/" + dependencyFile, "-DappendOutput=false",
                BUILD_CLASSPATH, "-Dmdep.outputFile=${project.build.directory}/" + classpathFile));
        BuildResult result = run(repo.root(), command(repo.wrapper(), args));
        Map<String, MavenLayout> layouts = Map.of();
        try {
            layouts = Files.isRegularFile(effectivePom) ? mavenLayouts(repo, effectivePom) : Map.of();
        } catch (SetupException e) {
            if (result.failure().isEmpty()) {
                throw e;
            }
        } finally {
            deleteIfExists(effectivePom);
        }
        Map<String, ModuleClasspath> byModule = new LinkedHashMap<>();
        Map<String, String> surefire = new LinkedHashMap<>();
        for (Module module : repo.modules()) {
            MavenLayout layout = layouts.getOrDefault(module.name(), MavenLayout.defaults(module));
            consume(layout.directory().resolve(dependencyFile))
                    .ifPresent(listing -> byModule.put(module.name(), mavenClasspath(listing)));
            if (layout.surefire() != null) {
                surefire.put(module.name(), layout.surefire());
            }
        }
        return new ClasspathQuery(result, byModule, Map.of(), surefire, mavenRuntimes(repo, layouts, classpathFile));
    }

    /** The answer file's text, deleted once read; empty when this invocation's build did not write it. */
    private static Optional<String> consume(Path answer) {
        if (!Files.isRegularFile(answer)) {
            return Optional.empty();
        }
        String text = ModuleScan.read(answer);
        deleteIfExists(answer);
        return Optional.of(text);
    }

    /** {@code surefire} is null when the build declares no Surefire; {@code testWorkingDir} is the forked JVM's. */
    private record MavenLayout(String surefire, Path testWorkingDir, Path directory, Path classes, Path testClasses,
            List<Path> resources, List<Path> testResources) {

        static MavenLayout defaults(Module module) {
            Path target = module.dir().resolve("target");
            return new MavenLayout(null, module.dir(), target, target.resolve("classes"),
                    target.resolve("test-classes"), List.of(module.dir().resolve("src/main/resources")),
                    List.of(module.dir().resolve("src/test/resources")));
        }
    }

    /** A project's build directory belongs to the module whose directory is its longest prefix. */
    private static Map<String, MavenLayout> mavenLayouts(Repo repo, Path effectivePom) {
        Element root = Xml.parse(effectivePom);
        List<Element> projects = root.getNodeName().equals("projects") ? Xml.children(root, "project") : List.of(root);
        Map<String, MavenLayout> byModule = new LinkedHashMap<>();
        for (Element project : projects) {
            for (Element build : Xml.children(project, "build")) {
                String directory = Xml.childText(build, "directory");
                Optional<Module> owner = directory.isEmpty() ? Optional.empty() : repo.modules().stream()
                        .filter(module -> realPath(Path.of(directory)).startsWith(realPath(module.dir())))
                        .max(Comparator.comparingInt(module -> realPath(module.dir()).getNameCount()));
                if (owner.isEmpty()) {
                    continue;
                }
                MavenLayout defaults = MavenLayout.defaults(owner.get());
                String surefire = null;
                Path testWorkingDir = defaults.testWorkingDir();
                for (Element plugins : Xml.children(build, "plugins")) {
                    for (Element plugin : Xml.children(plugins, "plugin")) {
                        if (Xml.childText(plugin, "artifactId").equals("maven-surefire-plugin")) {
                            surefire = Xml.childText(plugin, "version");
                            List<Element> configurations = new ArrayList<>(Xml.children(plugin, "configuration"));
                            for (Element executions : Xml.children(plugin, "executions")) {
                                for (Element execution : Xml.children(executions, "execution")) {
                                    if (Xml.childText(execution, "id").equals("default-test")) {
                                        configurations.addAll(Xml.children(execution, "configuration"));
                                    }
                                }
                            }
                            for (Element configuration : configurations) {
                                String workingDirectory = Xml.childText(configuration, "workingDirectory");
                                if (!workingDirectory.isEmpty()) {
                                    testWorkingDir = inRepo(repo.root(), owner.get().dir().resolve(workingDirectory));
                                }
                            }
                        }
                    }
                }
                byModule.put(owner.get().name(), new MavenLayout(surefire, testWorkingDir,
                        Build.inRepo(repo.root(), Path.of(directory)),
                        pathOr(repo, Xml.childText(build, "outputDirectory"), defaults.classes()),
                        pathOr(repo, Xml.childText(build, "testOutputDirectory"), defaults.testClasses()),
                        directories(repo, build, "resources", "resource", defaults.resources()),
                        directories(repo, build, "testResources", "testResource", defaults.testResources())));
            }
        }
        return byModule;
    }

    private static Path pathOr(Repo repo, String text, Path fallback) {
        return text.isEmpty() ? fallback : inRepo(repo.root(), Path.of(text));
    }

    private static List<Path> directories(Repo repo, Element build, String group, String item, List<Path> fallback) {
        List<Path> found = new ArrayList<>();
        for (Element list : Xml.children(build, group)) {
            for (Element resource : Xml.children(list, item)) {
                String directory = Xml.childText(resource, "directory");
                if (!directory.isEmpty()) {
                    found.add(inRepo(repo.root(), Path.of(directory)));
                }
            }
        }
        return found.isEmpty() ? fallback : List.copyOf(found);
    }

    /**
     * A reactor module on the classpath appears as its output directory once {@code test-compile} ran in the same
     * build; it is read from its resource source directories instead.
     */
    private static Map<String, TestRuntime> mavenRuntimes(Repo repo, Map<String, MavenLayout> layouts,
            String classpathFile) {
        Map<Path, ResourceRoot> outputs = new LinkedHashMap<>();
        for (Module module : repo.modules()) {
            MavenLayout layout = layouts.getOrDefault(module.name(), MavenLayout.defaults(module));
            outputs.put(realPath(layout.classes()),
                    new ResourceRoot(module.name(), false, layout.classes(), layout.resources()));
            outputs.put(realPath(layout.testClasses()),
                    new ResourceRoot(module.name(), false, layout.testClasses(), layout.testResources()));
        }
        Map<String, TestRuntime> runtimes = new LinkedHashMap<>();
        for (Module module : repo.modules()) {
            MavenLayout layout = layouts.getOrDefault(module.name(), MavenLayout.defaults(module));
            Optional<String> answer = consume(layout.directory().resolve(classpathFile));
            if (answer.isEmpty()) {
                continue;
            }
            List<ResourceRoot> roots = new ArrayList<>(List.of(
                    new ResourceRoot(module.name(), true, layout.testClasses(), layout.testResources()),
                    new ResourceRoot(module.name(), true, layout.classes(), layout.resources())));
            for (String entry : answer.get().strip().split(Pattern.quote(File.pathSeparator))) {
                if (entry.isBlank()) {
                    continue;
                }
                Path path = inRepo(repo.root(), Path.of(entry.strip()));
                ResourceRoot sibling = outputs.get(realPath(path));
                roots.add(sibling != null ? sibling
                        : new ResourceRoot(String.valueOf(path.getFileName()), false, null, List.of(path)));
            }
            runtimes.put(module.name(),
                    new TestRuntime(layout.testWorkingDir(), layout.directory(), List.copyOf(roots)));
        }
        return runtimes;
    }

    /** Maps a path the build printed, which may go through the repository's real path, into {@code root}. */
    static Path inRepo(Path root, Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        Path realRoot = realPath(root);
        return normalized.startsWith(realRoot) && !normalized.startsWith(root)
                ? root.resolve(realRoot.relativize(normalized).toString()) : normalized;
    }

    private static ModuleClasspath mavenClasspath(String listing) {
        Set<Coordinate> main = new LinkedHashSet<>();
        Set<Coordinate> test = new LinkedHashSet<>();
        Set<Coordinate> runtime = new LinkedHashSet<>();
        for (String raw : listing.split("\\R")) {
            String line = raw.strip();
            int cut = line.indexOf(" -- ");
            String[] tokens = (cut < 0 ? line : line.substring(0, cut)).strip().split("\\s+");
            String[] parts = tokens[0].split(":");
            if ((parts.length != 5 && parts.length != 6) || !SCOPES.contains(parts[parts.length - 1])) {
                continue;
            }
            String scope = parts[parts.length - 1];
            Coordinate coordinate = new Coordinate(parts[0], parts[1], parts[parts.length - 2]);
            runtime.add(coordinate);
            if (MAIN_SCOPES.contains(scope)) {
                main.add(coordinate);
            }
            if (MAIN_SCOPES.contains(scope) || scope.equals("test")) {
                test.add(coordinate);
            }
        }
        return classpath(main, test, runtime);
    }

    private static ClasspathQuery gradleOutput(Repo repo, BuildResult result) {
        Map<String, Map<String, Set<Coordinate>>> found = new LinkedHashMap<>();
        Map<String, List<String>> sourceSets = new LinkedHashMap<>();
        List<String> lines = logLines(result.log());
        for (String line : lines) {
            int bar = line.indexOf('|', PROJECT_LINE.length());
            if (line.startsWith(PROJECT_LINE) && bar > PROJECT_LINE.length()) {
                String path = line.substring(PROJECT_LINE.length(), bar);
                found.computeIfAbsent(path, key -> new LinkedHashMap<>());
                String names = line.substring(line.lastIndexOf('|') + 1);
                sourceSets.put(path, names.isEmpty() ? List.of() : List.of(names.split(",")));
            } else if (line.startsWith(DEPENDENCY_LINE)) {
                String[] fields = line.substring(DEPENDENCY_LINE.length()).split("\\|", 3);
                String[] gav = fields.length == 3 ? fields[2].split(":") : new String[0];
                if (gav.length == 3) {
                    found.computeIfAbsent(fields[0], path -> new LinkedHashMap<>())
                            .computeIfAbsent(fields[1], name -> new LinkedHashSet<>())
                            .add(new Coordinate(gav[0], gav[1], gav[2]));
                }
            }
        }
        Map<String, ModuleClasspath> byModule = new LinkedHashMap<>();
        found.forEach((path, configurations) -> byModule.put(path, classpath(
                configurations.getOrDefault("compileClasspath", Set.of()),
                configurations.getOrDefault("testCompileClasspath", Set.of()),
                configurations.getOrDefault("testRuntimeClasspath", Set.of()))));
        return new ClasspathQuery(result, byModule, sourceSets, Map.of(), GradleRuntimes.parse(repo.root(), lines));
    }

    private static ModuleClasspath classpath(Set<Coordinate> main, Set<Coordinate> test, Set<Coordinate> runtime) {
        return new ModuleClasspath(Collections.unmodifiableSet(new LinkedHashSet<>(main)),
                Collections.unmodifiableSet(new LinkedHashSet<>(test)),
                Collections.unmodifiableSet(new LinkedHashSet<>(runtime)));
    }

    private static String testScript(List<String> testClasses, Map<String, String> systemProperties,
            boolean ignoreFailures) {
        StringBuilder script = new StringBuilder("""
                allprojects { p ->
                    p.tasks.withType(Test).configureEach { t ->
                        if (t.name == 'test') {
                            t.outputs.upToDateWhen { false }
                            t.outputs.cacheIf { false }
                            t.ignoreFailures = %s
                            t.filter.failOnNoMatchingTests = false
                            if (t.hasProperty('failOnNoDiscoveredTests')) {
                                t.failOnNoDiscoveredTests.set(false)
                            }
                """.formatted(ignoreFailures));
        for (String testClass : testClasses) {
            script.append("            t.filter.includeTestsMatching(").append(groovyString(testClass)).append(")\n");
        }
        systemProperties.forEach((key, value) -> script.append("            t.systemProperty(")
                .append(groovyString(key)).append(", ").append(groovyString(value)).append(")\n"));
        return script.append("        }\n    }\n}\n").toString();
    }

    private static String groovyString(String value) {
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n").replace("\r", "\\r") + "'";
    }

    private static BuildResult runGradle(Path root, List<String> wrapper, String initScript, List<String> options,
            List<String> tasks) {
        Path script;
        try {
            script = Files.createTempFile("corral-setup-", ".gradle");
            Files.writeString(script, initScript, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot write a Gradle init script: " + e.getMessage());
        }
        try {
            List<String> args = new ArrayList<>(List.of("--console=plain", "--no-configuration-cache"));
            args.addAll(options);
            args.addAll(List.of("--init-script", script.toString()));
            args.addAll(tasks);
            return run(root, command(wrapper, args));
        } finally {
            try {
                Files.deleteIfExists(script);
            } catch (IOException e) {
                script.toFile().deleteOnExit();
            }
        }
    }

    private static List<String> command(List<String> wrapper, List<String> args) {
        List<String> command = new ArrayList<>(wrapper);
        command.addAll(args);
        return command;
    }

    /** Set on every run of the program: the value must not outlive the run that gave it. */
    static void setTimeoutMinutes(long minutes) {
        timeoutMinutes = minutes;
    }

    static long timeoutMinutes() {
        return timeoutMinutes;
    }

    private static BuildResult run(Path root, List<String> command) {
        long limit = timeoutMinutes;
        Path log;
        try {
            log = Files.createTempFile("corral-setup-", ".log");
        } catch (IOException e) {
            throw new SetupException("cannot create a build log: " + e.getMessage());
        }
        Process process;
        try {
            process = start(root, command, log);
        } catch (IOException e) {
            String reason = "cannot start " + String.join(" ", command) + ": " + e.getMessage();
            try {
                Files.writeString(log, reason + "\n");
            } catch (IOException writeFailure) {
                throw new SetupException(reason);
            }
            return new BuildResult(BuildResult.NOT_STARTED, log);
        }
        try {
            process.getOutputStream().close();
            if (limit == NO_TIMEOUT) {
                return new BuildResult(process.waitFor(), log);
            }
            if (process.waitFor(limit, TimeUnit.MINUTES)) {
                return new BuildResult(process.exitValue(), log);
            }
            stop(process, 0);
            try {
                Files.writeString(log, "\ncorral-setup: stopped the build after " + limit + " minutes (--timeout)\n",
                        StandardOpenOption.APPEND);
            } catch (IOException e) {
                throw new SetupException("the build ran longer than " + limit + " minutes; see " + log);
            }
            return new BuildResult(BuildResult.TIMED_OUT, log);
        } catch (IOException e) {
            stop(process, 0);
            throw new SetupException("cannot run " + String.join(" ", command) + ": " + e.getMessage());
        } catch (InterruptedException e) {
            stop(process, 0);
            Thread.currentThread().interrupt();
            throw new SetupException("interrupted while running " + String.join(" ", command));
        } finally {
            synchronized (RUNNING) {
                RUNNING.remove(process);
            }
        }
    }

    private static Process start(Path root, List<String> command, Path log) throws IOException {
        synchronized (RUNNING) {
            if (shuttingDown) {
                throw new IOException("the program is shutting down");
            }
            Process process = new ProcessBuilder(command).directory(root.toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            RUNNING.add(process);
            return process;
        }
    }

    private static void stop(Process process, long graceSeconds) {
        List<ProcessHandle> tree = Stream.concat(Stream.of(process.toHandle()), process.descendants()).toList();
        if (graceSeconds > 0) {
            tree.forEach(ProcessHandle::destroy);
            try {
                process.waitFor(graceSeconds, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        tree.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
    }

    private static List<String> logLines(Path log) {
        try {
            return new String(Files.readAllBytes(log), StandardCharsets.UTF_8).lines().map(String::strip).toList();
        } catch (IOException e) {
            throw new SetupException("cannot read " + log + ": " + e.getMessage());
        }
    }

    static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path;
        }
    }

    private static void deleteIfExists(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new SetupException("cannot delete " + file + ": " + e.getMessage());
        }
    }
}

final class GradleRuntimes {

    private static final String PROJECT = "corral-setup|project|";
    private static final String RESOURCES = "corral-setup|resources|";
    private static final String WORKING_DIR = "corral-setup|cwd|";
    private static final String BUILD_DIR = "corral-setup|build-dir|";
    private static final String CLASSPATH = "corral-setup|cp|";
    private static final String PROJECT_ARTIFACT = "corral-setup|project-artifact|";
    private static final String ARTIFACT = "corral-setup|artifact|";

    private static final Set<String> OWN_SOURCE_SETS = Set.of("main", "test");

    private record ProjectSet(String project, String name) {
    }

    private static final class QueryOutput {

        private final Map<String, Path> projectDirs = new LinkedHashMap<>();
        private final Map<ProjectSet, List<Path>> sourceDirs = new LinkedHashMap<>();
        private final Map<Path, ProjectSet> outputs = new LinkedHashMap<>();
        private final Map<String, Path> workingDirs = new LinkedHashMap<>();
        private final Map<String, Path> buildDirs = new LinkedHashMap<>();
        private final Map<String, List<Path>> classpaths = new LinkedHashMap<>();
        private final Map<String, Map<Path, ProjectSet>> projectArtifacts = new LinkedHashMap<>();
        private final Map<String, Map<Path, String>> artifacts = new LinkedHashMap<>();

        static QueryOutput read(List<String> lines) {
            QueryOutput output = new QueryOutput();
            for (String line : lines) {
                if (line.startsWith(PROJECT)) {
                    String rest = line.substring(PROJECT.length());
                    int first = rest.indexOf('|');
                    int last = rest.lastIndexOf('|');
                    if (first > 0 && last > first) {
                        output.projectDirs.put(rest.substring(0, first), path(rest.substring(first + 1, last)));
                    }
                } else if (line.startsWith(RESOURCES)) {
                    String[] fields = line.substring(RESOURCES.length()).split("\\|", 4);
                    if (fields.length == 4) {
                        ProjectSet set = new ProjectSet(fields[0], fields[1]);
                        output.sourceDirs.computeIfAbsent(set, key -> new ArrayList<>()).add(path(fields[3]));
                        if (!fields[2].isEmpty()) {
                            output.outputs.put(path(fields[2]), set);
                        }
                    }
                } else if (line.startsWith(WORKING_DIR)) {
                    String[] fields = line.substring(WORKING_DIR.length()).split("\\|", 2);
                    if (fields.length == 2) {
                        output.workingDirs.put(fields[0], path(fields[1]));
                    }
                } else if (line.startsWith(BUILD_DIR)) {
                    String[] fields = line.substring(BUILD_DIR.length()).split("\\|", 2);
                    if (fields.length == 2) {
                        output.buildDirs.put(fields[0], path(fields[1]));
                    }
                } else if (line.startsWith(CLASSPATH)) {
                    String[] fields = line.substring(CLASSPATH.length()).split("\\|", 2);
                    if (fields.length == 2) {
                        output.classpaths.computeIfAbsent(fields[0], key -> new ArrayList<>()).add(path(fields[1]));
                    }
                } else if (line.startsWith(PROJECT_ARTIFACT)) {
                    String[] fields = line.substring(PROJECT_ARTIFACT.length()).split("\\|", 4);
                    if (fields.length == 4) {
                        output.projectArtifacts.computeIfAbsent(fields[0], key -> new LinkedHashMap<>())
                                .put(path(fields[3]), new ProjectSet(fields[1], fields[2]));
                    }
                } else if (line.startsWith(ARTIFACT)) {
                    String[] fields = line.substring(ARTIFACT.length()).split("\\|", 3);
                    if (fields.length == 3) {
                        output.artifacts.computeIfAbsent(fields[0], key -> new LinkedHashMap<>())
                                .put(path(fields[2]), fields[1]);
                    }
                }
            }
            return output;
        }

        Optional<TestRuntime> runtime(Path root, String project, List<Path> classpath) {
            Path projectDir = projectDirs.get(project);
            Path workingDir = workingDirs.getOrDefault(project, projectDir);
            Path buildDir = buildDirs.getOrDefault(project, projectDir == null ? null : projectDir.resolve("build"));
            if (workingDir == null || buildDir == null) {
                return Optional.empty();
            }
            List<ResourceRoot> roots = classpath.stream().map(file -> classify(root, project, file)).toList();
            return Optional.of(new TestRuntime(Build.inRepo(root, workingDir), Build.inRepo(root, buildDir), roots));
        }

        private ResourceRoot classify(Path root, String project, Path file) {
            ProjectSet output = outputs.get(file);
            ProjectSet artifact = projectArtifacts.getOrDefault(project, Map.of()).get(file);
            if (output != null) {
                boolean own = output.project().equals(project) && OWN_SOURCE_SETS.contains(output.name());
                return new ResourceRoot(output.project(), own, Build.inRepo(root, file),
                        inRepo(root, sourceDirs.getOrDefault(output, List.of())));
            }
            if (artifact != null && sourceDirs.containsKey(artifact)) {
                return new ResourceRoot(artifact.project(), false, Build.inRepo(root, file),
                        inRepo(root, sourceDirs.get(artifact)));
            }
            String owner = artifact != null ? artifact.project()
                    : artifacts.getOrDefault(project, Map.of()).getOrDefault(file, String.valueOf(file.getFileName()));
            return new ResourceRoot(owner, false, null, List.of(file));
        }
    }

    private GradleRuntimes() {
    }

    /**
     * {@code root} is the repository as setup sees it; the build may print it through its real path. A project's own
     * {@code test} and {@code main} resources are {@code own}; a sibling project or a jar is not, and neither is the
     * project's own {@code testFixtures}, which reaches its tests as a dependency.
     */
    static Map<String, TestRuntime> parse(Path root, List<String> lines) {
        QueryOutput output = QueryOutput.read(lines);
        Map<String, TestRuntime> runtimes = new LinkedHashMap<>();
        output.classpaths.forEach((project, classpath) -> output.runtime(root, project, classpath)
                .ifPresent(runtime -> runtimes.put(project, runtime)));
        return runtimes;
    }

    private static Path path(String text) {
        return Path.of(text).normalize();
    }

    private static List<Path> inRepo(Path root, List<Path> paths) {
        return paths.stream().map(path -> Build.inRepo(root, path)).toList();
    }
}

record ArchitectureTest(Module module, Path source, String className, boolean onCurrentModuleLocations,
        List<String> forbiddenAttributes, Set<String> wiredCatalogClasses) {
}

final class Wiring {

    private static final int MAX_DEPTH = 5;
    private static final List<String> FORBIDDEN = List.of("packages", "packagesOf", "importOptions");
    private static final String CORRAL_PACKAGE = "io.github.milczekt1.corral.";
    private static final Pattern ANALYZE = Pattern.compile("@AnalyzeClasses(?!\\w)");
    private static final Pattern REFERENCE = Pattern.compile("ArchTests\\s*\\.\\s*in\\s*\\(\\s*([\\w.]+?)\\s*\\.\\s*class\\s*\\)");
    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern IMPORT = Pattern.compile("^\\s*import\\s+([\\w.]+?)(\\.\\*)?\\s*;", Pattern.MULTILINE);
    private static final Pattern CURRENT_MODULE_IMPORT = Pattern.compile(
            "^\\s*import\\s+io\\.github\\.milczekt1\\.corral\\.scope\\.CurrentModuleLocations\\s*;", Pattern.MULTILINE);
    private static final Pattern ATTRIBUTE = Pattern.compile("^\\s*(\\w+)\\s*=(?!=)\\s*(.*)$", Pattern.DOTALL);

    private final Map<String, Path> projectSources = new LinkedHashMap<>();
    private final Map<String, CatalogEntry> catalog = new LinkedHashMap<>();

    private Wiring(Repo repo) {
        for (CatalogEntry entry : Catalog.entries()) {
            catalog.put(entry.className(), entry);
        }
        for (Module module : repo.modules()) {
            for (SourceSet set : SourceSet.values()) {
                Path base = module.dir().resolve(set.javaDir());
                for (Path file : ModuleScan.sources(module.dir(), set.javaDir(), ".java")) {
                    String name = base.relativize(file).toString().replace('\\', '.').replace('/', '.');
                    projectSources.putIfAbsent(name.substring(0, name.length() - ".java".length()), file);
                }
            }
        }
    }

    static Set<String> liveIds(List<ArchitectureTest> tests, Module module, List<CatalogEntry> catalog) {
        Set<String> live = new TreeSet<>();
        for (ArchitectureTest test : tests) {
            if (test.module().equals(module)) {
                for (String className : test.wiredCatalogClasses()) {
                    catalog.stream().filter(entry -> entry.className().equals(className))
                            .forEach(entry -> live.addAll(entry.liveRuleIds()));
                }
            }
        }
        return live;
    }

    static List<ArchitectureTest> find(Repo repo) {
        Wiring wiring = new Wiring(repo);
        List<ArchitectureTest> found = new ArrayList<>();
        for (Module module : repo.modules()) {
            for (Path file : ModuleScan.sources(module.dir(), "src/test/java", ".java")) {
                if (Marker.isMarked(file)) {
                    continue;
                }
                String text = withoutComments(ModuleScan.read(file));
                if (ANALYZE.matcher(text).find()) {
                    wiring.candidate(module, file, text).ifPresent(found::add);
                }
            }
        }
        return found;
    }

    static List<Path> javaAnalyzeClasses(Module module) {
        return ModuleScan.sources(module.dir(), "src/test/java", ".java").stream()
                .filter(file -> ANALYZE.matcher(withoutComments(ModuleScan.read(file))).find()).toList();
    }

    static List<Path> kotlinAnalyzeClasses(Module module) {
        List<Path> files = new ArrayList<>(ModuleScan.sources(module.dir(), "src/test/kotlin", ".kt"));
        files.addAll(ModuleScan.sources(module.dir(), "src/test/java", ".kt"));
        return files.stream().filter(file -> ANALYZE.matcher(withoutComments(ModuleScan.read(file))).find())
                .sorted().toList();
    }

    private Optional<ArchitectureTest> candidate(Module module, Path file, String text) {
        boolean currentModule = true;
        Set<String> present = new LinkedHashSet<>();
        Matcher analyze = ANALYZE.matcher(text);
        while (analyze.find()) {
            boolean locations = false;
            for (String attribute : splitTopLevel(arguments(text, analyze.end()))) {
                Matcher named = ATTRIBUTE.matcher(attribute);
                boolean isNamed = named.matches();
                String name = isNamed ? named.group(1) : "value";
                String value = isNamed ? named.group(2) : attribute;
                present.add(name.equals("value") ? "packages" : name);
                if (name.equals("locations") && value.contains("CurrentModuleLocations.class")) {
                    locations = true;
                }
            }
            currentModule &= locations;
        }
        List<String> forbidden = FORBIDDEN.stream().filter(present::contains).toList();
        Walk walk = new Walk();
        follow(file, 0, walk);
        if (!walk.mentionsCorral) {
            return Optional.empty();
        }
        Matcher pkg = PACKAGE.matcher(text);
        String simple = file.getFileName().toString().replaceFirst("\\.java$", "");
        String className = pkg.find() ? pkg.group(1) + "." + simple : simple;
        return Optional.of(new ArchitectureTest(module, file, className, currentModule,
                forbidden, Collections.unmodifiableSet(walk.wired)));
    }

    private static final class Walk {
        final Set<Path> visited = new LinkedHashSet<>();
        final Set<String> wired = new LinkedHashSet<>();
        boolean mentionsCorral;
    }

    private void follow(Path file, int depth, Walk walk) {
        if (!walk.visited.add(file)) {
            return;
        }
        String text = withoutComments(ModuleScan.read(file));
        if (CURRENT_MODULE_IMPORT.matcher(text).replaceAll("").contains(CORRAL_PACKAGE)) {
            walk.mentionsCorral = true;
        }
        Matcher references = REFERENCE.matcher(text);
        while (references.find()) {
            for (String candidate : candidates(text, references.group(1))) {
                if (catalog.containsKey(candidate)) {
                    walk.wired.add(candidate);
                } else if (depth < MAX_DEPTH) {
                    projectSource(candidate).ifPresent(next -> follow(next, depth + 1, walk));
                }
            }
        }
    }

    private static List<String> candidates(String text, String name) {
        int dot = name.indexOf('.');
        String head = dot < 0 ? name : name.substring(0, dot);
        String tail = dot < 0 ? "" : name.substring(dot);
        List<String> result = new ArrayList<>();
        List<String> wildcards = new ArrayList<>();
        Matcher imports = IMPORT.matcher(text);
        while (imports.find()) {
            if (imports.group(2) != null) {
                wildcards.add(imports.group(1) + "." + head + tail);
            } else if (imports.group(1).endsWith("." + head)) {
                result.add(imports.group(1) + tail);
            }
        }
        result.addAll(wildcards);
        Matcher pkg = PACKAGE.matcher(text);
        result.add((pkg.find() ? pkg.group(1) + "." : "") + head + tail);
        if (dot >= 0) {
            result.add(name);
        }
        return result;
    }

    private Optional<Path> projectSource(String qualifiedName) {
        String name = qualifiedName;
        while (true) {
            Path file = projectSources.get(name);
            if (file != null) {
                return Optional.of(file);
            }
            int dot = name.lastIndexOf('.');
            if (dot < 0) {
                return Optional.empty();
            }
            name = name.substring(0, dot);
        }
    }

    static String withoutComments(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (text.startsWith("//", i)) {
                while (i < text.length() && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (text.startsWith("/*", i)) {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? text.length() : end + 2;
                out.append(' ');
            } else if (c == '"' || c == '\'') {
                int end = literalEnd(text, i);
                out.append(text, i, end);
                i = end;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static int literalEnd(String text, int start) {
        char quote = text.charAt(start);
        boolean block = quote == '"' && text.startsWith("\"\"\"", start);
        int i = start + (block ? 3 : 1);
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (block ? text.startsWith("\"\"\"", i) : c == quote) {
                return i + (block ? 3 : 1);
            } else if (!block && c == '\n') {
                return i;
            } else {
                i++;
            }
        }
        return text.length();
    }

    private static String arguments(String text, int from) {
        int start = from;
        while (start < text.length() && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        if (start >= text.length() || text.charAt(start) != '(') {
            return "";
        }
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return text.substring(start + 1, i);
            }
        }
        return text.substring(start + 1);
    }

    private static List<String> splitTopLevel(String arguments) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        boolean inString = false;
        int last = 0;
        for (int i = 0; i < arguments.length(); i++) {
            char c = arguments.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '(' || c == '{' || c == '[') {
                depth++;
            } else if (c == ')' || c == '}' || c == ']') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(arguments.substring(last, i));
                last = i + 1;
            }
        }
        parts.add(arguments.substring(last));
        return parts.stream().filter(part -> !part.isBlank()).toList();
    }
}

enum Status { PASS, FAIL, UNVERIFIED }

record LineResult(int number, Status status, String summary, List<String> details) {
}

final class PropertiesText {

    private PropertiesText() {
    }

    static Map<String, String> values(String text, String file) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(text.startsWith("﻿") ? text.substring(1) : text));
        } catch (IOException | IllegalArgumentException e) {
            throw new SetupException("cannot parse " + file + ": " + e.getMessage());
        }
        Map<String, String> values = new TreeMap<>();
        properties.stringPropertyNames().forEach(key -> values.put(key, properties.getProperty(key).strip()));
        return values;
    }

    /** {@code value} as a properties value that reads back the same from bytes in any ASCII-compatible encoding. */
    static String escape(String value) {
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || (i == 0 && c == ' ')) {
                escaped.append('\\').append(c);
            } else if (c < 0x20 || c > 0x7E) {
                escaped.append(String.format("\\u%04x", (int) c));
            } else {
                escaped.append(c);
            }
        }
        return escaped.toString();
    }
}

final class CorralSettings {

    private CorralSettings() {
    }

    static final String EXCLUDE_PREFIX = "corral.exclude.";

    static Path file(Module module) {
        return module.dir().resolve("src/test/resources/corral.properties");
    }

    static Map<String, String> read(Module module) {
        Path file = file(module);
        return Files.isRegularFile(file) ? PropertiesText.values(ModuleScan.read(file), file.toString()) : Map.of();
    }
}

/**
 * {@code copies} holds every archunit.properties on the module's test classpath in classpath order; ArchUnit reads
 * only the first. A store path is resolved against {@code workingDir}, the test JVM's working directory.
 */
record EffectiveConfig(Module module, List<FoundFile> copies, Map<String, String> archunit, Path workingDir,
        Path buildDir) {

    static final String ARCHUNIT_FILE = "archunit.properties";
    static final String STORE_PATH_KEY = "freeze.store.default.path";
    static final String DEFAULT_STORE = "archunit_store";

    Optional<FoundFile> effective() {
        return copies.isEmpty() ? Optional.empty() : Optional.of(copies.get(0));
    }

    boolean inherited() {
        return effective().isPresent() && !effective().get().own();
    }

    /** The first inherited copy that the module's own copy hides; empty unless the module reads its own copy. */
    Optional<FoundFile> shadowed() {
        if (effective().isEmpty() || !effective().get().own()) {
            return Optional.empty();
        }
        return copies.stream().filter(copy -> !copy.own()).findFirst();
    }

    /** The path the effective copy names; blank when it names none and ArchUnit's default applies. */
    String configuredStorePath() {
        return archunit.getOrDefault(STORE_PATH_KEY, "");
    }

    String storePath() {
        return configuredStorePath().isBlank() ? DEFAULT_STORE : configuredStorePath();
    }

    Path storeDir() {
        return storeDirFor(storePath());
    }

    Path ownFile() {
        return module.dir().resolve("src/test/resources").resolve(ARCHUNIT_FILE);
    }

    Path storeDirFor(String storePath) {
        return workingDir.resolve(storePath).normalize();
    }

    String storePathOf(Path dir) {
        return workingDir.relativize(dir).toString().replace('\\', '/');
    }

    /** A store directory in the build output is a copy the build made, unless the module reads it. */
    boolean buildCopy(Path dir) {
        return dir.startsWith(buildDir) && !dir.equals(storeDir());
    }
}

final class EffectiveConfigs {

    private final ClasspathQuery query;
    private final Map<Module, EffectiveConfig> resolved = new LinkedHashMap<>();

    private EffectiveConfigs(ClasspathQuery query) {
        this.query = query;
    }

    static EffectiveConfigs of(ClasspathQuery query) {
        return new EffectiveConfigs(query);
    }

    /** Throws {@link NoClasspathAnswer} when the build reported no test classpath for {@code module}. */
    EffectiveConfig of(Module module) {
        EffectiveConfig known = resolved.get(module);
        if (known != null) {
            return known;
        }
        TestRuntime runtime = query.runtimeByModule().get(module.name());
        if (runtime == null) {
            throw new NoClasspathAnswer(module.name() + ": the build did not report its test classpath"
                    + query.result().failure().map(failure -> " (" + failure + ")").orElse("") + "; see "
                    + query.result().log());
        }
        List<FoundFile> copies = runtime.roots().stream()
                .map(root -> root.find(EffectiveConfig.ARCHUNIT_FILE)).flatMap(Optional::stream).toList();
        EffectiveConfig config = new EffectiveConfig(module, copies,
                copies.isEmpty() ? Map.of() : copies.get(0).values(), runtime.workingDir(), runtime.buildDir());
        resolved.put(module, config);
        return config;
    }

    /**
     * The stores the other modules' tests read: a module the build reported a test runtime for, or one with test
     * sources. {@code unknown} gets why the store of such a module is unknown.
     */
    Set<Path> storesOfOthers(Repo repo, Module module, List<String> unknown) {
        Set<Path> stores = new LinkedHashSet<>();
        for (Module other : repo.modules()) {
            if (other.equals(module)
                    || !(query.runtimeByModule().containsKey(other.name()) || other.hasTestCode())) {
                continue;
            }
            try {
                stores.add(of(other).storeDir());
            } catch (NoClasspathAnswer e) {
                unknown.add(e.getMessage());
            } catch (SetupException e) {
                unknown.add(other.name() + ": " + e.getMessage());
            }
        }
        return stores;
    }
}

/** {@code entries} maps each stored.rules key to its violation lines; {@code files} names every file in the directory. */
record StoreState(String index, Map<String, List<String>> entries, Set<String> files) {
}

final class FreezeStores {

    static final String INDEX = "stored.rules";

    private FreezeStores() {
    }

    /** Every directory in the module that holds a stored.rules, outside build outputs, nested modules and checkouts. */
    static List<Path> find(Repo repo, Module module) {
        Path top = module.dir();
        Set<Path> nested = nested(repo, module);
        List<Path> found = new ArrayList<>();
        if (!Files.isDirectory(top)) {
            return found;
        }
        try {
            Files.walkFileTree(top, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (dir.equals(top)) {
                        return FileVisitResult.CONTINUE;
                    }
                    return skipped(dir, nested) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && file.getFileName().toString().equals(INDEX)) {
                        found.add(file.getParent());
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new SetupException("cannot scan " + top + ": " + e.getMessage());
        }
        Collections.sort(found);
        return found;
    }

    /** The stores {@link #find} sees in any module: the ones upgrade snapshots before it re-freezes. */
    static Set<Path> findAll(Repo repo) {
        Set<Path> found = new LinkedHashSet<>();
        for (Module module : repo.modules()) {
            found.addAll(find(repo, module));
        }
        return found;
    }

    /** Whether {@link #find} looks in {@code dir}. */
    static boolean scanned(Repo repo, Module module, Path dir) {
        if (!dir.startsWith(module.dir())) {
            return false;
        }
        Set<Path> nested = nested(repo, module);
        for (Path step = dir; !step.equals(module.dir()); step = step.getParent()) {
            if (skipped(step, nested)) {
                return false;
            }
        }
        return true;
    }

    private static Set<Path> nested(Repo repo, Module module) {
        return repo.modules().stream().map(Module::dir)
                .filter(dir -> !dir.equals(module.dir()) && dir.startsWith(module.dir())).collect(Collectors.toSet());
    }

    private static boolean skipped(Path dir, Set<Path> nested) {
        return Marker.SKIPPED_DIRECTORIES.contains(dir.getFileName().toString()) || nested.contains(dir)
                || Files.exists(dir.resolve(".git"));
    }

    static Map<Path, StoreState> snapshot(Repo repo, Module module) {
        Map<Path, StoreState> states = new TreeMap<>();
        for (Path dir : find(repo, module)) {
            states.put(dir, state(dir));
        }
        return states;
    }

    static StoreState state(Path dir) {
        Set<String> files = new TreeSet<>();
        try (Stream<Path> list = Files.list(dir)) {
            list.filter(Files::isRegularFile).forEach(file -> files.add(file.getFileName().toString()));
        } catch (IOException e) {
            throw new SetupException("cannot list " + dir + ": " + e.getMessage());
        }
        return new StoreState(ModuleScan.read(dir.resolve(INDEX)), Store.violations(dir).orElse(Map.of()), files);
    }

    static long nonCorral(Collection<String> keys) {
        return keys.stream().filter(key -> !key.startsWith("corral.")).count();
    }
}

/** {@code directory} is relative to the repository root; null is the root itself. */
record RunStep(List<String> lines, String directory) {
}

final class Ci {

    private static final List<String> OTHER = List.of("Jenkinsfile", ".gitlab-ci.yml", ".circleci/config.yml",
            "azure-pipelines.yml", "bitbucket-pipelines.yml", ".travis.yml");
    private static final Pattern BUILD = Pattern.compile("\\b(?:mvnw|mvn|gradlew|gradle)(?:\\.cmd|\\.bat)?\\b.*"
            + "(?:^|[\\s:])(?:test|verify|install|package|build|check|deploy)(?=[\\s;&|)\"']|$)");
    private static final Pattern SKIPS_TESTS = Pattern.compile("(?:^|\\s)(?:-DskipTests|-Dmaven\\.test\\.skip)"
            + "(?:=true)?(?=[\\s\"']|$)|(?:^|\\s)(?:-x|--exclude-task)(?:\\s+|=):?test(?=[\\s\"']|$)");
    private static final Pattern RUN = Pattern.compile("^\\s*(?:-\\s+)?(run):(.*)$");
    private static final Pattern BLOCK_SCALAR = Pattern.compile("^[|>][-+0-9]*$");
    private static final Pattern WORKING_DIRECTORY = Pattern.compile("^\\s*(?:-\\s+)?working-directory:\\s*(.*)$");

    private Ci() {
    }

    static List<Path> githubWorkflows(Path root) {
        Path directory = root.resolve(".github/workflows");
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> Files.isRegularFile(file)
                            && (file.getFileName().toString().endsWith(".yml")
                                    || file.getFileName().toString().endsWith(".yaml")))
                    .sorted().toList();
        } catch (IOException e) {
            throw new SetupException("cannot read " + directory + ": " + e.getMessage());
        }
    }

    static boolean runsBuild(String workflow) {
        return runLines(workflow.lines().toList()).stream().anyMatch(Ci::runsTests);
    }

    static boolean guardsStore(String workflow) {
        return runLines(workflow.lines().toList()).stream().anyMatch(line -> line.contains("git status --porcelain")
                || line.contains(FilesChecks.ALLOW_STORE_UPDATE_OFF));
    }

    static boolean runsTests(String command) {
        return BUILD.matcher(command).find() && !SKIPS_TESTS.matcher(command).find();
    }

    /** The shell lines of the {@code run:} steps in {@code lines}, in order; step names and other keys are left out. */
    static List<String> runLines(List<String> lines) {
        return runSteps(lines, null).stream().flatMap(step -> step.lines().stream()).toList();
    }

    /**
     * The {@code run:} steps in {@code lines}, with backslash continuations joined, each in the
     * {@code working-directory} it or its job's defaults set, else {@code inherited}; null means the repository root.
     */
    static List<RunStep> runSteps(List<String> lines, String inherited) {
        List<List<String>> commands = new ArrayList<>();
        List<String> directories = new ArrayList<>();
        String jobDirectory = inherited;
        List<String> step = null;
        String stepDirectory = null;
        boolean inItem = false;
        int stepsIndent = -1;
        int itemIndent = -1;
        int blockKeyColumn = -1;
        for (String raw : lines) {
            String trimmed = raw.strip();
            int indent = raw.length() - raw.stripLeading().length();
            if (blockKeyColumn >= 0 && (trimmed.isEmpty() || indent > blockKeyColumn)) {
                if (!trimmed.isEmpty()) {
                    addLine(step, trimmed);
                }
                continue;
            }
            blockKeyColumn = -1;
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (stepsIndent >= 0 && (indent < stepsIndent || indent == stepsIndent && !trimmed.startsWith("-"))) {
                stepsIndent = -1;
                inItem = false;
            }
            if (trimmed.equals("steps:")) {
                stepsIndent = indent;
                itemIndent = -1;
                continue;
            }
            if (stepsIndent >= 0 && trimmed.startsWith("-") && (itemIndent < 0 || indent == itemIndent)) {
                itemIndent = indent;
                inItem = true;
                step = null;
                stepDirectory = null;
            }
            Matcher directory = WORKING_DIRECTORY.matcher(raw);
            if (directory.matches()) {
                String value = unquoted(directory.group(1).strip());
                if (inItem) {
                    stepDirectory = value;
                    if (step != null) {
                        directories.set(directories.size() - 1, value);
                    }
                } else {
                    jobDirectory = value;
                }
                continue;
            }
            Matcher run = RUN.matcher(raw);
            if (inItem && run.matches()) {
                step = new ArrayList<>();
                commands.add(step);
                directories.add(stepDirectory);
                String value = run.group(2).strip();
                if (BLOCK_SCALAR.matcher(value).matches()) {
                    blockKeyColumn = run.start(1);
                } else if (!value.isEmpty()) {
                    step.add(value);
                }
            }
        }
        List<RunStep> steps = new ArrayList<>();
        for (int i = 0; i < commands.size(); i++) {
            steps.add(new RunStep(commands.get(i), directories.get(i) != null ? directories.get(i) : jobDirectory));
        }
        return steps;
    }

    /** The {@code working-directory} that a workflow's own {@code defaults} set for every job, or null. */
    static String workflowDirectory(String workflow) {
        for (String raw : workflow.split("\\R")) {
            if (raw.strip().equals("jobs:")) {
                break;
            }
            Matcher directory = WORKING_DIRECTORY.matcher(raw);
            if (directory.matches()) {
                return unquoted(directory.group(1).strip());
            }
        }
        return null;
    }

    private static String unquoted(String value) {
        return value.length() > 1 && (value.startsWith("'") && value.endsWith("'")
                || value.startsWith("\"") && value.endsWith("\"")) ? value.substring(1, value.length() - 1) : value;
    }

    private static void addLine(List<String> step, String line) {
        int last = step.size() - 1;
        if (last >= 0 && step.get(last).endsWith("\\")) {
            String continued = step.get(last);
            step.set(last, continued.substring(0, continued.length() - 1) + " " + line);
        } else {
            step.add(line);
        }
    }

    static List<Path> otherCiFiles(Path root) {
        return OTHER.stream().map(root::resolve).filter(Files::isRegularFile).toList();
    }
}

/**
 * The step forms that fail when {@code git status --porcelain} prints a change: {@code test -z "$(git status ...)"},
 * {@code if [ -n "$(git status ...)" ]; then ... exit 1}, or either test on a variable assigned the output.
 */
final class GuardStep {

    static final String GIT_STATUS = "git status --porcelain";
    private static final String GIT = "git status";
    private static final String SHELL_OPERATORS = ")|;&<>";
    private static final String TEST = "(?:test|\\[|\\[\\[)\\s+";
    private static final String TEST_END = "\"?\\s*(?:\\]|\\]\\])?\\s*";
    private static final String THEN = "(?:;\\s*then)?\\s*";
    private static final Pattern EMPTY_OUTPUT = Pattern.compile("\\s*" + TEST + "-z\\s+\"?\\$\\(");
    private static final Pattern IF_OUTPUT = Pattern.compile("\\s*if\\s+" + TEST + "-n\\s+\"?\\$\\(");
    private static final Pattern ASSIGNED = Pattern.compile("\\s*(?:export\\s+|local\\s+)?([A-Za-z_]\\w*)=\"?\\$\\(");
    private static final Pattern TEST_ENDS = Pattern.compile("\\)" + TEST_END);
    private static final Pattern IF_ENDS = Pattern.compile("\\)" + TEST_END + THEN);
    private static final Pattern ASSIGNMENT_ENDS = Pattern.compile("\\)\"?\\s*");
    private static final Pattern EXIT_NON_ZERO = Pattern.compile("\\s*exit\\s+[1-9]\\d*\\s*");
    private static final Pattern BRANCH_ENDS = Pattern.compile("\\s*(?:fi|else|elif)\\b.*");

    private GuardStep() {
    }

    /** Whether {@code step} fails when the status command at {@code status} on its line {@code index} prints. */
    static boolean failsOnOutput(List<String> step, int index, int status) {
        String line = step.get(index);
        String before = line.substring(0, status);
        String after = line.substring(end(line, status));
        if (EMPTY_OUTPUT.matcher(before).matches()) {
            return TEST_ENDS.matcher(after).matches();
        }
        if (IF_OUTPUT.matcher(before).matches()) {
            return IF_ENDS.matcher(after).matches() && exitsInBranch(step, index + 1);
        }
        Matcher assigned = ASSIGNED.matcher(before);
        if (!assigned.matches() || !ASSIGNMENT_ENDS.matcher(after).matches()) {
            return false;
        }
        String variable = Pattern.quote(assigned.group(1));
        String reference = "\"?\\$(?:" + variable + "|\\{" + variable + "\\})";
        Pattern empty = Pattern.compile("\\s*" + TEST + "-z\\s+" + reference + TEST_END);
        Pattern nonEmpty = Pattern.compile("\\s*if\\s+" + TEST + "-n\\s+" + reference + TEST_END + THEN);
        for (int next = index + 1; next < step.size(); next++) {
            if (empty.matcher(step.get(next)).matches()) {
                return true;
            }
            if (nonEmpty.matcher(step.get(next)).matches()) {
                return exitsInBranch(step, next + 1);
            }
        }
        return false;
    }

    private static boolean exitsInBranch(List<String> step, int from) {
        for (int i = from; i < step.size(); i++) {
            if (BRANCH_ENDS.matcher(step.get(i)).matches()) {
                return false;
            }
            if (EXIT_NON_ZERO.matcher(step.get(i)).matches()) {
                return true;
            }
        }
        return false;
    }

    /** The words after {@code git status} in the command at {@code status}, quotes removed. */
    static List<String> arguments(String line, int status) {
        List<String> words = new ArrayList<>();
        StringBuilder word = null;
        char quote = 0;
        for (char c : line.substring(status + GIT.length(), end(line, status)).toCharArray()) {
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    word.append(c);
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
                word = word == null ? new StringBuilder() : word;
            } else if (Character.isWhitespace(c)) {
                if (word != null) {
                    words.add(word.toString());
                    word = null;
                }
            } else {
                word = word == null ? new StringBuilder() : word;
                word.append(c);
            }
        }
        if (word != null) {
            words.add(word.toString());
        }
        return words;
    }

    /** Where the command at {@code from} ends: its first unquoted operator, less a redirect's descriptor number. */
    private static int end(String line, int from) {
        char quote = 0;
        for (int i = from; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (SHELL_OPERATORS.indexOf(c) >= 0) {
                int descriptor = i;
                while ((c == '<' || c == '>') && descriptor > from && Character.isDigit(line.charAt(descriptor - 1))) {
                    descriptor--;
                }
                return Character.isWhitespace(line.charAt(descriptor - 1)) ? descriptor : i;
            }
        }
        return line.length();
    }
}

/**
 * Runs a workflow's {@code git status} arguments in a scratch repository that holds each store as a build leaves it:
 * stored.rules and the store's existing files changed, new violation files under ArchUnit's and Corral's names
 * added. Git itself decides what the command lists.
 */
final class StatusProbe implements AutoCloseable {

    enum Coverage { LISTS_EVERY_FILE, MISSES_A_FILE, UNKNOWN }

    /** ArchUnit names a new violation file with a random UUID, Corral's store with the rule's id. */
    private static final List<String> NEW_VIOLATION_FILES =
            List.of("00000000-0000-0000-0000-000000000000", "corral.logging.no-system-out");
    private static final int GIT_TIMEOUT_SECONDS = 30;

    private record Invocation(List<String> arguments, String directory) {
    }

    private final Path root;
    private final List<String> stores;
    private final List<String> tracked = new ArrayList<>();
    private final List<String> untracked = new ArrayList<>();
    private final Map<Invocation, Coverage> results = new LinkedHashMap<>();
    private Path scratch;

    /** {@code stores} are the repository-relative store directories of the repository at {@code root}. */
    StatusProbe(Path root, Collection<String> stores) {
        this.root = root;
        this.stores = List.copyOf(stores);
    }

    /** {@code directory} is the repository-relative directory the command runs in; null is the root. */
    Coverage covers(List<String> arguments, String directory) {
        if (Stream.concat(arguments.stream(), Stream.ofNullable(directory))
                .anyMatch(word -> word.contains("$") || word.contains("`"))) {
            return Coverage.UNKNOWN;
        }
        return results.computeIfAbsent(new Invocation(List.copyOf(arguments), directory), this::run);
    }

    private Coverage run(Invocation invocation) {
        Path repo = repository();
        Path directory = repo.resolve(invocation.directory() == null ? "" : invocation.directory()).normalize();
        if (!directory.startsWith(repo)) {
            return Coverage.UNKNOWN;
        }
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            return Coverage.UNKNOWN;
        }
        List<String> command = new ArrayList<>(List.of("-c", "core.quotePath=false", "-c", "status.relativePaths=false",
                "status"));
        command.addAll(invocation.arguments());
        Optional<String> output = git(directory, command);
        if (output.isEmpty()) {
            return Coverage.UNKNOWN;
        }
        List<String> records = List.of(output.get().split("[\\n\\x00]"));
        boolean every = Stream.concat(tracked.stream(), untracked.stream())
                .allMatch(file -> records.stream().anyMatch(record -> record.equals(file)
                        || record.endsWith(" " + file) || record.endsWith("\t" + file)));
        return every ? Coverage.LISTS_EVERY_FILE : Coverage.MISSES_A_FILE;
    }

    private Path repository() {
        if (scratch != null) {
            return scratch.resolve("repo");
        }
        try {
            scratch = Files.createTempDirectory("corral-setup-guard-");
            Files.createFile(scratch.resolve("gitconfig"));
            Path repo = Files.createDirectory(scratch.resolve("repo"));
            for (String store : stores) {
                Path dir = repo.resolve(store).normalize();
                if (!dir.startsWith(repo) || dir.equals(repo)) {
                    throw new SetupException("the freeze store " + store + " lies outside the repository");
                }
                tracked.add(store + "/" + FreezeStores.INDEX);
                if (Files.isDirectory(root.resolve(store))) {
                    FreezeStores.state(root.resolve(store)).files().stream()
                            .filter(name -> !name.equals(FreezeStores.INDEX))
                            .forEach(name -> tracked.add(store + "/" + name));
                }
                NEW_VIOLATION_FILES.forEach(name -> untracked.add(store + "/" + name));
            }
            for (String file : tracked) {
                Files.createDirectories(repo.resolve(file).getParent());
                Files.writeString(repo.resolve(file), "recorded\n");
            }
            List<String> add = new ArrayList<>(List.of("add", "--"));
            add.addAll(tracked);
            if (git(repo, List.of("init", "-q")).isEmpty() || git(repo, add).isEmpty()) {
                throw new SetupException("git could not set up a scratch repository in " + scratch);
            }
            for (String file : tracked) {
                Files.writeString(repo.resolve(file), "changed\n");
            }
            for (String file : untracked) {
                Files.createDirectories(repo.resolve(file).getParent());
                Files.writeString(repo.resolve(file), "a violation\n");
            }
            return repo;
        } catch (IOException e) {
            throw new SetupException("cannot create a scratch repository: " + e.getMessage());
        }
    }

    /** Git's standard output, or empty when it fails or times out; the person's own git configuration is not read. */
    private Optional<String> git(Path directory, List<String> arguments) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(arguments);
        Path output = scratch.resolve("git-output");
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
                .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().put("GIT_CONFIG_GLOBAL", scratch.resolve("gitconfig").toString());
        builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
        try {
            Process process = builder.start();
            if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return Optional.empty();
            }
            return process.exitValue() == 0 ? Optional.of(Files.readString(output)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    @Override
    public void close() {
        if (scratch != null) {
            try {
                TemporaryFiles.deleteTree(scratch);
            } catch (IOException e) {
                // a scratch directory left in the temporary directory changes nothing
            }
        }
    }
}

final class FilesChecks {

    static final String FORMAT_KEY = "failureDisplayFormat";
    static final String FORMAT_CLASS = "io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat";
    static final List<String> STORE_WRITE_SWITCHES = List.of("freeze.store.default.allowStoreCreation",
            "freeze.store.default.allowStoreUpdate", "freeze.refreeze");
    private static final Set<String> CORRAL_KEYS = Set.of("corral.base-package", "corral.property-prefix",
            "corral.ignore-patterns.fail", "corral.generated-sources");
    static final Pattern PACKAGE_NAME =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*+(?:\\.[A-Za-z_$][A-Za-z0-9_$]*+)*+$");
    private static final Pattern PROPERTY_NAME = Pattern.compile("^[a-z0-9][a-z0-9-]*+(?:\\.[a-z0-9][a-z0-9-]*+)*+$");
    static final String ALLOW_STORE_UPDATE_OFF = "-Darchunit.freeze.store.default.allowStoreUpdate=false";
    private static final int GIT_TIMEOUT_SECONDS = 30;

    private FilesChecks() {
    }

    /** A store-write switch set to anything but {@code false} lets the build write the store. */
    static boolean unlocks(String value) {
        return !value.strip().equalsIgnoreCase("false");
    }

    private static final String NO_CLASSPATH = " module(s) have no known test classpath";

    /**
     * Empty when the module's configuration cannot be read: a module the build did not answer for goes to
     * {@code unknown}, a file that does not parse to {@code unreadable}.
     */
    private static Optional<EffectiveConfig> config(EffectiveConfigs configs, Module module, List<String> unknown,
            List<String> unreadable) {
        try {
            return Optional.of(configs.of(module));
        } catch (NoClasspathAnswer e) {
            unknown.add(e.getMessage());
        } catch (SetupException e) {
            unreadable.add(module.name() + ": " + e.getMessage());
        }
        return Optional.empty();
    }

    static LineResult line2(Repo repo, EffectiveConfigs configs) {
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            String name = module.name();
            Optional<EffectiveConfig> read = config(configs, module, unverified, failures);
            if (read.isEmpty()) {
                continue;
            }
            EffectiveConfig config = read.get();
            Map<String, String> values = config.archunit();
            if (config.effective().isEmpty()) {
                failures.add(name + ": no " + EffectiveConfig.ARCHUNIT_FILE + " on the test classpath");
                continue;
            }
            String where = name + ": " + config.effective().get().display(repo) + ": ";
            if (values.getOrDefault(EffectiveConfig.STORE_PATH_KEY, "").isBlank()) {
                failures.add(where + EffectiveConfig.STORE_PATH_KEY + " is missing or blank");
            }
            if (!FORMAT_CLASS.equals(values.get(FORMAT_KEY))) {
                failures.add(where + FORMAT_KEY + " must be " + FORMAT_CLASS);
            }
            if (!values.containsKey("freeze.store")) {
                failures.add(where + "freeze.store is missing");
            }
            for (String key : STORE_WRITE_SWITCHES) {
                if (values.containsKey(key) && unlocks(values.get(key))) {
                    failures.add(where + key + " is set; remove it so the store stays read-only in CI");
                }
            }
        }
        return result(2, failures, unverified, "archunit.properties is complete and does not unlock the store",
                " problem(s) in archunit.properties", NO_CLASSPATH);
    }

    /** {@code mismatchedCorral} maps a module to the reason its Corral version cannot be checked against. */
    static LineResult line3(Repo repo, List<ArchitectureTest> tests, Map<Module, String> mismatchedCorral) {
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            if (mismatchedCorral.containsKey(module)) {
                unverified.add(module.name() + ": " + mismatchedCorral.get(module));
                continue;
            }
            Map<String, String> corralSettings;
            try {
                corralSettings = CorralSettings.read(module);
            } catch (SetupException e) {
                failures.add(module.name() + ": " + e.getMessage());
                continue;
            }
            Set<String> required = new TreeSet<>();
            for (ArchitectureTest test : tests) {
                if (test.module().equals(module)) {
                    for (String className : test.wiredCatalogClasses()) {
                        Catalog.entries().stream().filter(entry -> entry.className().equals(className))
                                .forEach(entry -> required.addAll(entry.requiredSettings()));
                    }
                }
            }
            for (String key : required) {
                if (corralSettings.getOrDefault(key, "").isBlank()) {
                    failures.add(module.name() + ": " + key + " is required by a wired rule and is missing or blank in "
                            + repo.relative(CorralSettings.file(module)));
                }
            }
            corralSettings.forEach((key, value) -> problemWith(key, value)
                    .ifPresent(problem -> failures.add(module.name() + ": " + key + " " + problem)));
        }
        List<String> details = new ArrayList<>(failures);
        details.addAll(unverified);
        if (!failures.isEmpty()) {
            return new LineResult(3, Status.FAIL, failures.size() + " problem(s) in corral.properties", details);
        }
        if (!unverified.isEmpty()) {
            return new LineResult(3, Status.UNVERIFIED,
                    unverified.size() + " module(s) use a Corral version other than this plugin's", details);
        }
        return new LineResult(3, Status.PASS, "corral.properties holds every required setting and only valid keys",
                details);
    }

    static Optional<String> problemWith(String key, String value) {
        if (!key.startsWith("corral.")) {
            return Optional.empty();
        }
        if (key.equals("corral.base-package")) {
            return PACKAGE_NAME.matcher(value).matches() ? Optional.empty()
                    : Optional.of("'" + value + "' is not a Java package name");
        }
        if (key.equals("corral.property-prefix")) {
            return PROPERTY_NAME.matcher(value).matches() ? Optional.empty()
                    : Optional.of("'" + value + "' is not a Spring Boot property name: dot-separated elements of"
                            + " lower-case letters, digits and '-'");
        }
        if (key.equals("corral.generated-sources")) {
            return value.isBlank() ? Optional.of("lists no directory") : Optional.empty();
        }
        if (key.startsWith(CorralSettings.EXCLUDE_PREFIX)) {
            String id = key.substring(CorralSettings.EXCLUDE_PREFIX.length());
            if (!RuleIds.SHAPE.matcher(id).matches()) {
                return Optional.of("is not the shape of an exclusion; '" + id + "' is not a rule id");
            }
            return value.isBlank() ? Optional.of("needs a reason as the value") : Optional.empty();
        }
        return CORRAL_KEYS.contains(key) ? Optional.empty() : Optional.of("is not a key Corral defines");
    }

    static LineResult line7(Repo repo, EffectiveConfigs configs) {
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            Optional<EffectiveConfig> config = config(configs, module, unverified, unverified);
            if (config.isEmpty()) {
                continue;
            }
            String stored = repo.relative(config.get().storeDir()) + "/" + FreezeStores.INDEX;
            int exit = gitCheckIgnore(repo.root(), stored);
            if (exit == 0) {
                failures.add(module.name() + ": git ignores " + stored + "; remove the matching .gitignore rule");
            } else if (exit != 1) {
                unverified.add(module.name() + ": git cannot check " + stored + " (not a git work tree?)");
            }
        }
        List<String> details = new ArrayList<>(failures);
        details.addAll(unverified);
        if (!failures.isEmpty()) {
            return new LineResult(7, Status.FAIL, failures.size() + " freeze store(s) ignored by git", details);
        }
        if (!unverified.isEmpty()) {
            return new LineResult(7, Status.UNVERIFIED, "git could not check the freeze store", details);
        }
        return new LineResult(7, Status.PASS, "no freeze store is ignored by git", details);
    }

    private static int gitCheckIgnore(Path root, String path) {
        try {
            Process process = new ProcessBuilder("git", "-C", root.toString(), "check-ignore", "-q", "--", path)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return -1;
            }
            return process.exitValue();
        } catch (IOException e) {
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    static LineResult line8(Repo repo) {
        List<String> found = new ArrayList<>();
        for (Module module : repo.modules()) {
            Path src = module.dir().resolve("src");
            if (!Files.isDirectory(src)) {
                continue;
            }
            try (Stream<Path> sets = Files.list(src)) {
                for (Path resources : (Iterable<Path>) sets.map(set -> set.resolve("resources")).sorted()::iterator) {
                    if (Files.isDirectory(resources)) {
                        try (Stream<Path> walk = Files.walk(resources)) {
                            walk.filter(file -> file.getFileName().toString().equals("archunit_ignore_patterns.txt"))
                                    .forEach(file -> found.add(repo.relative(file)));
                        }
                    }
                }
            } catch (IOException | UncheckedIOException e) {
                return new LineResult(8, Status.UNVERIFIED, "cannot scan for archunit_ignore_patterns.txt",
                        List.of("cannot scan " + src + ": " + e.getMessage()));
            }
        }
        Collections.sort(found);
        return result(8, found, "no archunit_ignore_patterns.txt", " archunit_ignore_patterns.txt file(s)");
    }

    static LineResult line10(Repo repo, EffectiveConfigs configs) {
        try {
            return guardedStore(repo, configs);
        } catch (SetupException e) {
            return new LineResult(10, Status.UNVERIFIED, "the CI guard could not be checked", List.of(e.getMessage()));
        }
    }

    static String pathspec(String storePath) {
        return "':(top,glob)**/" + storePath + "/**'";
    }

    private static LineResult guardedStore(Repo repo, EffectiveConfigs configs) {
        List<Path> workflows = Ci.githubWorkflows(repo.root());
        if (workflows.isEmpty()) {
            List<Path> others = Ci.otherCiFiles(repo.root());
            if (others.isEmpty()) {
                return new LineResult(10, Status.UNVERIFIED, "no CI found", List.of());
            }
            return new LineResult(10, Status.UNVERIFIED, "CI is not GitHub Actions; read it to confirm the store guard",
                    others.stream().map(repo::relative).toList());
        }
        Set<String> pathspecs = new LinkedHashSet<>();
        Set<String> stores = new LinkedHashSet<>();
        for (Module module : repo.modulesWithCode()) {
            Path store = configs.of(module).storeDir();
            String inModule = module.dir().relativize(store).toString().replace('\\', '/');
            pathspecs.add(inModule.startsWith("..") ? "':(top,literal)" + repo.relative(store) + "'"
                    : pathspec(inModule));
            stores.add(repo.relative(store));
        }
        List<String> unconfirmed = new ArrayList<>();
        try (StatusProbe probe = new StatusProbe(repo.root(), stores)) {
            for (Path workflow : workflows) {
                String text = ModuleScan.read(workflow);
                for (List<String> job : jobs(text)) {
                    Guard guard = guard(Ci.runSteps(job, Ci.workflowDirectory(text)), probe,
                            repo.tool() == BuildTool.MAVEN);
                    if (guard == Guard.FAILS_ON_CHANGE) {
                        return new LineResult(10, Status.PASS, "CI fails when the build changes a freeze store ("
                                + repo.relative(workflow) + ")", List.of());
                    }
                    if (guard == Guard.LISTS_CHANGES) {
                        unconfirmed.add(repo.relative(workflow));
                    }
                }
            }
        }
        if (!unconfirmed.isEmpty()) {
            return new LineResult(10, Status.UNVERIFIED, "a job runs git status after the build, but setup cannot"
                    + " confirm that it fails when a freeze store changes", unconfirmed.stream().distinct()
                            .map(workflow -> workflow + ": write the step as Corral documents it, or confirm by hand"
                                    + " that it exits non-zero when git status --porcelain prints anything")
                            .toList());
        }
        return new LineResult(10, Status.FAIL, "no GitHub workflow job fails when the build changes a freeze store",
                List.of("after the step that runs the tests (not one that skips them), fail on the output of git status"
                        + " --porcelain -- " + String.join(" ", pathspecs) + ", in the same job"));
    }

    private static Guard guard(List<RunStep> steps, StatusProbe probe, boolean maven) {
        Guard found = Guard.NONE;
        boolean built = false;
        for (RunStep step : steps) {
            for (int line = 0; line < step.lines().size(); line++) {
                String command = step.lines().get(line);
                if (Ci.runsTests(command)) {
                    if (maven && command.contains(ALLOW_STORE_UPDATE_OFF)) {
                        return Guard.FAILS_ON_CHANGE;
                    }
                    built = true;
                    continue;
                }
                int status = command.indexOf(GuardStep.GIT_STATUS);
                if (!built || status < 0) {
                    continue;
                }
                StatusProbe.Coverage coverage = probe.covers(GuardStep.arguments(command, status), step.directory());
                if (coverage == StatusProbe.Coverage.LISTS_EVERY_FILE
                        && GuardStep.failsOnOutput(step.lines(), line, status)) {
                    return Guard.FAILS_ON_CHANGE;
                }
                if (coverage != StatusProbe.Coverage.MISSES_A_FILE) {
                    found = Guard.LISTS_CHANGES;
                }
            }
        }
        return found;
    }

    private static List<List<String>> jobs(String workflow) {
        List<List<String>> jobs = new ArrayList<>();
        List<String> current = null;
        boolean inJobs = false;
        int jobIndent = -1;
        for (String raw : workflow.split("\\R", -1)) {
            String trimmed = raw.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int indent = raw.length() - raw.stripLeading().length();
            if (indent == 0) {
                inJobs = trimmed.equals("jobs:");
                current = null;
                jobIndent = -1;
            } else if (inJobs) {
                if (jobIndent < 0) {
                    jobIndent = indent;
                }
                if (indent == jobIndent) {
                    current = new ArrayList<>();
                    jobs.add(current);
                }
                if (current != null) {
                    current.add(raw);
                }
            }
        }
        return jobs;
    }

    private enum Guard { NONE, LISTS_CHANGES, FAILS_ON_CHANGE }

    static LineResult line11(Repo repo) {
        List<String> found = Marker.find(repo.root()).stream().map(repo::relative).toList();
        return result(11, found, "no temporary setup file is left behind", " leftover setup file(s); delete them");
    }

    static LineResult line12(Repo repo, EffectiveConfigs configs) {
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            List<Path> stores = FreezeStores.find(repo, module);
            if (stores.isEmpty()) {
                continue;
            }
            Optional<EffectiveConfig> config = config(configs, module, unverified, unverified);
            if (config.isEmpty()) {
                continue;
            }
            Path effective = config.get().storeDir();
            List<String> unknown = new ArrayList<>();
            Set<Path> others = configs.storesOfOthers(repo, module, unknown);
            for (Path store : stores) {
                if (store.equals(effective) || others.contains(store) || config.get().buildCopy(store)) {
                    continue;
                }
                if (!unknown.isEmpty()) {
                    unverified.add(module.name() + ": " + repo.relative(store) + " holds a freeze store that "
                            + module.name() + " does not read, and setup cannot tell whether another module does: "
                            + String.join("; ", unknown));
                } else {
                    failures.add(module.name() + ": " + repo.relative(store) + " holds a freeze store ("
                            + Store.count(store).map(Map::size).orElse(0) + " rules) that the build does not read;"
                            + " the module's store is " + repo.relative(effective) + ". Point "
                            + EffectiveConfig.STORE_PATH_KEY + " back at it, or delete it once "
                            + repo.relative(effective) + " holds its entries");
                }
            }
        }
        return result(12, failures, unverified, "no freeze store is orphaned", " orphaned freeze store(s)",
                " module(s) or store(s) could not be checked");
    }

    /** An own file hides an inherited one deliberately only when it carries every inherited key with its value. */
    static LineResult line13(Repo repo, EffectiveConfigs configs) {
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            Optional<EffectiveConfig> config = config(configs, module, unverified, unverified);
            Optional<FoundFile> hidden = config.flatMap(EffectiveConfig::shadowed);
            if (hidden.isEmpty()) {
                continue;
            }
            Map<String, String> inherited;
            try {
                inherited = hidden.get().values();
            } catch (SetupException e) {
                unverified.add(module.name() + ": " + e.getMessage());
                continue;
            }
            List<String> dropped = dropped(config.get().archunit(), inherited);
            if (!dropped.isEmpty()) {
                failures.add(module.name() + ": " + config.get().effective().orElseThrow().display(repo) + " hides "
                        + hidden.get().display(repo) + " and does not carry over " + String.join(", ", dropped)
                        + ". Copy them over, or delete it and add Corral's keys to " + hidden.get().display(repo));
            }
        }
        return result(13, failures, unverified, "no inherited archunit.properties is hidden without its keys",
                " archunit.properties file(s) hide an inherited one", NO_CLASSPATH);
    }

    /** The inherited keys the own file lacks or sets differently, except those configure replaces. */
    private static List<String> dropped(Map<String, String> own, Map<String, String> inherited) {
        List<String> dropped = new ArrayList<>();
        inherited.forEach((key, value) -> {
            boolean replacedByConfigure = key.equals(FORMAT_KEY) || (STORE_WRITE_SWITCHES.contains(key) && unlocks(value));
            if (!replacedByConfigure && !value.equals(own.get(key))) {
                dropped.add(own.containsKey(key) ? key + " (different value)" : key);
            }
        });
        return dropped;
    }

    private static LineResult result(int number, List<String> failures, String passSummary, String failSuffix) {
        return result(number, failures, List.of(), passSummary, failSuffix, "");
    }

    private static LineResult result(int number, List<String> failures, List<String> unverified, String passSummary,
            String failSuffix, String unverifiedSuffix) {
        List<String> details = new ArrayList<>(failures);
        details.addAll(unverified);
        if (!failures.isEmpty()) {
            return new LineResult(number, Status.FAIL, failures.size() + failSuffix, details);
        }
        if (!unverified.isEmpty()) {
            return new LineResult(number, Status.UNVERIFIED, unverified.size() + unverifiedSuffix, details);
        }
        return new LineResult(number, Status.PASS, passSummary, List.of());
    }
}

final class Check {

    private static final List<Integer> IMPLEMENTED = List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13);
    private static final Set<Integer> BUILD_LINES = Set.of(4, 5, 6);
    private static final Set<Integer> CONFIG_LINES = Set.of(2, 7, 10, 12, 13);
    private static final Set<Integer> AFTER_QUERY = Set.of(2, 3, 4, 5, 6, 7, 10, 12, 13);

    private Check() {
    }

    static List<Integer> implemented() {
        return IMPLEMENTED;
    }

    static int run(Repo repo, Set<Integer> only, boolean strict, PrintStream out) {
        List<ArchitectureTest> tests = Wiring.find(repo);
        List<Integer> selected = IMPLEMENTED.stream().filter(number -> only.isEmpty() || only.contains(number)).toList();
        Map<Integer, LineResult> results = new TreeMap<>();
        for (int number : selected) {
            if (!AFTER_QUERY.contains(number)) {
                results.put(number, line(number, repo, tests, Map.of(), null, null));
            }
        }
        boolean queried = selected.stream().anyMatch(number -> BUILD_LINES.contains(number) || CONFIG_LINES.contains(number));
        List<Path> leftovers = queried ? Marker.find(repo.root()) : List.of();
        ClasspathQuery query = queried && leftovers.isEmpty() ? Build.compileAndQuery(repo) : null;
        Map<Module, String> mismatchedCorral = query == null ? Map.of() : BuildChecks.mismatchedCorral(repo, query);
        BuildChecks.Outcome built = null;
        if (selected.stream().anyMatch(BUILD_LINES::contains)) {
            built = BuildChecks.run(repo, tests, selected.contains(6), query, mismatchedCorral, leftovers);
        }
        EffectiveConfigs configs = query == null ? null : EffectiveConfigs.of(query);
        for (int number : selected) {
            if (AFTER_QUERY.contains(number)) {
                results.put(number, configs == null && CONFIG_LINES.contains(number)
                        ? new LineResult(number, Status.UNVERIFIED, BuildChecks.LEFTOVERS,
                                leftovers.stream().map(repo::relative).toList())
                        : line(number, repo, tests, mismatchedCorral, built, configs));
            }
        }
        int[] counts = new int[Status.values().length];
        for (LineResult result : results.values()) {
            counts[result.status().ordinal()]++;
            out.println("[" + result.number() + "] " + result.status() + " " + result.summary());
            result.details().forEach(detail -> out.println("    " + detail));
        }
        if (query != null) {
            out.println("log: " + query.result().log());
        }
        if (built != null) {
            built.logs().forEach(log -> out.println("log: " + log));
        }
        int failed = counts[Status.FAIL.ordinal()];
        int unverified = counts[Status.UNVERIFIED.ordinal()];
        out.println("result: " + failed + " failed, " + unverified + " unverified, "
                + counts[Status.PASS.ordinal()] + " passed");
        return failed > 0 || strict && unverified > 0 ? 1 : 0;
    }

    /**
     * {@code built} is null unless a line in {@link #BUILD_LINES} is selected; {@code configs} is null unless a line in
     * {@link #CONFIG_LINES} is.
     */
    private static LineResult line(int number, Repo repo, List<ArchitectureTest> tests,
            Map<Module, String> mismatchedCorral, BuildChecks.Outcome built, EffectiveConfigs configs) {
        return switch (number) {
            case 1 -> line1(repo, tests);
            case 2 -> FilesChecks.line2(repo, configs);
            case 3 -> FilesChecks.line3(repo, tests, mismatchedCorral);
            case 4, 5, 6 -> built.lines().get(number);
            case 7 -> FilesChecks.line7(repo, configs);
            case 8 -> FilesChecks.line8(repo);
            case 9 -> line9(repo, tests);
            case 10 -> FilesChecks.line10(repo, configs);
            case 11 -> FilesChecks.line11(repo);
            case 12 -> FilesChecks.line12(repo, configs);
            case 13 -> FilesChecks.line13(repo, configs);
            default -> throw new IllegalStateException("no check line " + number);
        };
    }

    private static LineResult line1(Repo repo, List<ArchitectureTest> tests) {
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            List<ArchitectureTest> own = tests.stream().filter(test -> test.module().equals(module)).toList();
            if (own.isEmpty()) {
                List<Path> kotlin = Wiring.kotlinAnalyzeClasses(module);
                if (kotlin.isEmpty()) {
                    failures.add(module.name() + ": no architecture test wires Corral");
                } else {
                    unverified.add(module.name() + ": " + repo.relative(kotlin.get(0))
                            + " is Kotlin; read it to confirm it wires Corral with locations = CurrentModuleLocations.class");
                }
            }
            for (ArchitectureTest test : own) {
                String where = module.name() + ": " + repo.relative(test.source());
                if (!test.onCurrentModuleLocations()) {
                    failures.add(where + " does not use locations = CurrentModuleLocations.class");
                }
                if (!test.forbiddenAttributes().isEmpty()) {
                    failures.add(where + " sets " + String.join(", ", test.forbiddenAttributes())
                            + " beside CurrentModuleLocations; remove it");
                }
            }
        }
        List<String> details = new ArrayList<>(failures);
        details.addAll(unverified);
        if (!failures.isEmpty()) {
            return new LineResult(1, Status.FAIL,
                    failures.size() + " problem(s) wiring Corral on each module's own classes", details);
        }
        if (!unverified.isEmpty()) {
            return new LineResult(1, Status.UNVERIFIED,
                    unverified.size() + " module(s) wired in Kotlin cannot be read", details);
        }
        return new LineResult(1, Status.PASS,
                "every module with code wires Corral on its own classes (" + repo.modulesWithCode().size() + ")", details);
    }

    private static LineResult line9(Repo repo, List<ArchitectureTest> tests) {
        List<String> details = new ArrayList<>();
        Map<Module, List<ArchitectureTest>> byModule = new LinkedHashMap<>();
        for (ArchitectureTest test : tests) {
            byModule.computeIfAbsent(test.module(), module -> new ArrayList<>()).add(test);
        }
        for (Map.Entry<Module, List<ArchitectureTest>> module : byModule.entrySet()) {
            details.addAll(overlaps(repo, module.getKey(), module.getValue()));
        }
        if (!details.isEmpty()) {
            return new LineResult(9, Status.FAIL, details.size() + " group(s) run the same rules twice", details);
        }
        return new LineResult(9, Status.PASS, "no rule is wired twice in one module", details);
    }

    private static List<String> overlaps(Repo repo, Module module, List<ArchitectureTest> tests) {
        Map<String, List<String>> carriers = new LinkedHashMap<>();
        for (ArchitectureTest test : tests) {
            for (String className : test.wiredCatalogClasses()) {
                CatalogEntry entry = Catalog.entries().stream()
                        .filter(candidate -> candidate.className().equals(className)).findFirst().orElseThrow();
                for (String ruleId : entry.ruleIds()) {
                    carriers.computeIfAbsent(ruleId, id -> new ArrayList<>())
                            .add(entry.simpleName() + " in " + repo.relative(test.source()));
                }
            }
        }
        Map<String, String> reported = new LinkedHashMap<>();
        carriers.forEach((ruleId, from) -> {
            if (from.size() > 1) {
                reported.putIfAbsent(String.join(" and ", from), ruleId);
            }
        });
        List<String> details = new ArrayList<>();
        reported.forEach((pair, ruleId) -> details.add(module.name() + ": " + pair + " both run " + ruleId));
        return details;
    }
}

/** Lines 4, 5 and 6, read from builds of the Corral architecture tests with store writes forbidden. */
final class BuildChecks {

    private static final String STORE_UPDATE_DISABLED = "Updating frozen violations is disabled";
    private static final String STORE_CREATION_DISABLED = "Creating new violation store is disabled";
    private static final Pattern SUREFIRE_DEFAULT_INCLUDES = Pattern.compile("Test.*|.*Test|.*Tests|.*TestCase");
    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern PLUGIN = Pattern.compile("<plugin(?:\\s[^>]*)?>(.*?)</plugin>", Pattern.DOTALL);
    private static final Pattern SUREFIRE = Pattern.compile("<artifactId>\\s*maven-surefire-plugin\\s*</artifactId>");
    private static final Pattern SUREFIRE_FILTER =
            Pattern.compile("<(?:includes|excludes|includesFile|excludesFile|test)(?:\\s[^>]*)?>");
    private static final Map<String, String> STORE_WRITES_FORBIDDEN =
            Map.of("archunit.freeze.store.default.allowStoreUpdate", "false");
    private static final Pattern CORRAL_FAILURE = Pattern.compile("Architecture Violation \\[([^\\]\\s]+)\\] \\[Priority:");

    static final String LEFTOVERS = "a temporary file from an earlier run is in the way; run clean, then check again";

    /** {@code lines} holds 4 and 5, and 6 when the canaries were asked for. */
    record Outcome(Map<Integer, LineResult> lines, List<Path> logs) {
    }

    private record Planted(Module module, CatalogEntry entry) {

        Canary canary() {
            return entry.canary();
        }
    }

    private record Plan(List<Planted> planted, List<String> unproven) {
    }

    /** {@code build} is null when nothing was planted. */
    private record CanaryRun(Plan plan, BuildResult build, Map<Module, List<String>> messages) {
    }

    private BuildChecks() {
    }

    /** {@code query} is null when {@code leftovers} kept the build from running. */
    static Outcome run(Repo repo, List<ArchitectureTest> tests, boolean withCanaries, ClasspathQuery query,
            Map<Module, String> mismatchedCorral, List<Path> leftovers) {
        List<Integer> numbers = withCanaries ? List.of(4, 5, 6) : List.of(4, 5);
        if (query == null) {
            return new Outcome(unverified(numbers, LEFTOVERS, leftovers.stream().map(repo::relative).toList()),
                    List.of());
        }
        List<Path> logs = new ArrayList<>();
        if (tests.isEmpty()) {
            return new Outcome(unverified(numbers, "no Corral architecture test to run", List.of("see line 1")), logs);
        }
        Map<Integer, LineResult> lines = new TreeMap<>();
        List<String> classes = tests.stream().map(ArchitectureTest::className).distinct().toList();
        CanaryRun canaries = null;
        if (withCanaries) {
            canaries = plantAndBuild(repo, tests, classes, query, mismatchedCorral);
            if (canaries.build() != null) {
                logs.add(canaries.build().log());
            }
        }
        deleteReports(repo, tests);
        BuildResult build = Build.runTests(repo, classes, STORE_WRITES_FORBIDDEN);
        logs.add(build.log());
        lines.put(4, line4(repo, tests, build));
        lines.put(5, line5(repo, tests, build, query));
        if (canaries != null) {
            lines.put(6, line6(canaries, query.result(), build, lines.get(4)));
        }
        return new Outcome(lines, logs);
    }

    static Map<Module, String> mismatchedCorral(Repo repo, ClasspathQuery query) {
        Map<Module, String> mismatched = new LinkedHashMap<>();
        for (Module module : repo.modulesWithCode()) {
            query.byModule().getOrDefault(module.name(), ModuleClasspath.EMPTY).corralVersion()
                    .flatMap(Versions::mismatch).ifPresent(reason -> mismatched.put(module, reason));
        }
        return mismatched;
    }

    private static Map<Integer, LineResult> unverified(List<Integer> numbers, String summary, List<String> details) {
        Map<Integer, LineResult> lines = new TreeMap<>();
        numbers.forEach(number -> lines.put(number, new LineResult(number, Status.UNVERIFIED, summary, details)));
        return lines;
    }

    private static CanaryRun plantAndBuild(Repo repo, List<ArchitectureTest> tests, List<String> classes,
            ClasspathQuery query, Map<Module, String> mismatchedCorral) {
        if (query.result().failure().isPresent()) {
            return new CanaryRun(new Plan(List.of(), List.of()), null, Map.of());
        }
        Plan plan = plan(repo, tests, query, mismatchedCorral);
        if (plan.planted().isEmpty()) {
            return new CanaryRun(plan, null, Map.of());
        }
        try (TemporaryFiles files = new TemporaryFiles(repo)) {
            for (Planted planted : plan.planted()) {
                for (CanaryFile file : planted.canary().files()) {
                    files.write(planted.module(), planted.canary().sourceSet(), file.path(), file.content());
                }
            }
            deleteReports(repo, tests);
            BuildResult build = Build.runTestsWithTemporaryFiles(repo, classes, STORE_WRITES_FORBIDDEN);
            return new CanaryRun(plan, build, failureMessages(repo, tests));
        }
    }

    private static Plan plan(Repo repo, List<ArchitectureTest> tests, ClasspathQuery query,
            Map<Module, String> mismatchedCorral) {
        List<Planted> planted = new ArrayList<>();
        List<String> unproven = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            if (mismatchedCorral.containsKey(module)) {
                unproven.add(module.name() + ": " + mismatchedCorral.get(module));
                continue;
            }
            Map<String, String> corralSettings;
            try {
                corralSettings = CorralSettings.read(module);
            } catch (SetupException e) {
                unproven.add(module.name() + ": " + e.getMessage());
                continue;
            }
            Set<String> wired = tests.stream().filter(test -> test.module().equals(module))
                    .flatMap(test -> test.wiredCatalogClasses().stream()).collect(Collectors.toSet());
            List<CatalogEntry> entries = Catalog.entries().stream()
                    .filter(entry -> wired.contains(entry.className())).toList();
            if (entries.isEmpty()) {
                unproven.add(module.name() + ": nothing planted; no Corral architecture test wires a catalog entry");
            }
            ModuleClasspath classpath = query.byModule().getOrDefault(module.name(), ModuleClasspath.EMPTY);
            for (CatalogEntry entry : entries) {
                unplantable(module, entry.canary(), classpath, corralSettings).ifPresentOrElse(
                        reason -> unproven.add("unproven: " + entry.simpleName() + " in " + module.name()
                                + " (" + reason + ")"),
                        () -> planted.add(new Planted(module, entry)));
            }
        }
        return new Plan(planted, unproven);
    }

    private static Optional<String> unplantable(Module module, Canary canary, ModuleClasspath classpath,
            Map<String, String> corralSettings) {
        if (!Files.isDirectory(module.dir().resolve(canary.sourceSet().javaDir()))) {
            return Optional.of("Kotlin-only sources");
        }
        List<String> missing = canary.missing(classpath);
        if (!missing.isEmpty()) {
            return Optional.of("missing " + String.join(", ", missing));
        }
        if (corralSettings.containsKey(CorralSettings.EXCLUDE_PREFIX + canary.ruleId())) {
            return Optional.of("target rule excluded");
        }
        return Optional.empty();
    }

    private static LineResult line4(Repo repo, List<ArchitectureTest> tests, BuildResult build) {
        if (build.exitCode() == BuildResult.NOT_STARTED) {
            return notStarted(4, build);
        }
        Set<String> failures = new LinkedHashSet<>();
        build.failure().ifPresent(failure -> failures.add(failure + "; see " + build.log()));
        for (ArchitectureTest test : tests) {
            for (Reports.Failure failure : Reports.failures(repo, test.module(), test.className())) {
                failures.add(test.module().name() + ": " + describe(failure));
            }
        }
        if (failures.isEmpty()) {
            return new LineResult(4, Status.PASS, "the architecture tests pass with store writes forbidden", List.of());
        }
        return new LineResult(4, Status.FAIL, failures.size() + " failure(s) with store writes forbidden",
                List.copyOf(failures));
    }

    /** Never echo ArchUnit's store messages: they name the switch that unlocks the store, the wrong fix. */
    private static String describe(Reports.Failure failure) {
        String message = failure.message();
        Matcher corralFailure = CORRAL_FAILURE.matcher(message);
        boolean corralFormat = corralFailure.find();
        String rule = corralFormat ? corralFailure.group(1) : failure.testName();
        if (message.contains(STORE_CREATION_DISABLED)) {
            return "no store: run seed (during setup) or build locally and commit the store";
        }
        if (message.contains(STORE_UPDATE_DISABLED)) {
            return rule + ": the store does not match the code; run the build locally and commit the store";
        }
        if (corralFormat) {
            return rule + ": violations the store does not hold";
        }
        return rule + ": " + message.lines().findFirst().orElse("").strip();
    }

    private static LineResult line5(Repo repo, List<ArchitectureTest> tests, BuildResult build, ClasspathQuery query) {
        if (build.exitCode() == BuildResult.NOT_STARTED) {
            return notStarted(5, build);
        }
        List<String> failures = new ArrayList<>();
        Set<String> causes = new LinkedHashSet<>();
        List<String> unverified = new ArrayList<>();
        for (ArchitectureTest test : tests) {
            Optional<TestClassResult> report = Reports.read(repo, test.module(), test.className());
            String where = test.module().name() + " " + test.className() + ": ";
            if (report.isEmpty() && build.failure().isPresent()) {
                unverified.add(where + "no report, " + build.failure().get() + "; see line 4");
            } else if (report.isEmpty() || report.get().tests() < 1) {
                failures.add(where + "0 tests ran");
                if (query.dropsArchTestFields(test.module())) {
                    causes.add(test.module().name() + ": maven-surefire-plugin "
                            + ClasspathQuery.SUREFIRE_DROPPING_FIELD_TESTS + " runs ArchUnit's @ArchTest fields but drops"
                            + " their results; upgrade it to 3.5.4 or later");
                }
            } else if (report.get().skipped() > 0) {
                failures.add(where + report.get().skipped() + " skipped");
            }
            // Build.runTests names the class with -Dtest, which overrides the Surefire includes and excludes.
            if (repo.tool() == BuildTool.MAVEN) {
                String simpleName = test.className().substring(test.className().lastIndexOf('.') + 1);
                if (configuresSurefireFilters(repo, test.module())) {
                    unverified.add(where + "the project configures its own Surefire includes/excludes; confirm they run "
                            + simpleName);
                } else if (!SUREFIRE_DEFAULT_INCLUDES.matcher(simpleName).matches()) {
                    failures.add(where + "Surefire's default includes would not run " + simpleName
                            + " in the project's own build; rename it to end in Test");
                }
            }
        }
        List<String> details = new ArrayList<>(failures);
        details.addAll(causes);
        details.addAll(unverified);
        if (!failures.isEmpty()) {
            return new LineResult(5, Status.FAIL, failures.size() + " architecture test(s) do not run every rule",
                    details);
        }
        if (!unverified.isEmpty()) {
            return new LineResult(5, Status.UNVERIFIED,
                    unverified.size() + " architecture test(s) not confirmed to run every rule", details);
        }
        return new LineResult(5, Status.PASS,
                "every Corral architecture test ran with no rule skipped (" + tests.size() + ")", details);
    }

    /** True when the module's POM or a POM above it in the repository sets Surefire's includes, excludes or test. */
    private static boolean configuresSurefireFilters(Repo repo, Module module) {
        for (Path dir = module.dir(); dir != null && dir.startsWith(repo.root()); dir = dir.getParent()) {
            Path pom = dir.resolve("pom.xml");
            if (Files.isRegularFile(pom)) {
                Matcher plugins = PLUGIN.matcher(XML_COMMENT.matcher(ModuleScan.read(pom)).replaceAll(""));
                while (plugins.find()) {
                    if (SUREFIRE.matcher(plugins.group(1)).find() && SUREFIRE_FILTER.matcher(plugins.group(1)).find()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static LineResult line6(CanaryRun canaries, BuildResult query, BuildResult build, LineResult line4) {
        if (build.exitCode() == BuildResult.NOT_STARTED) {
            return notStarted(6, build);
        }
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>(canaries.plan().unproven());
        if (line4.status() == Status.FAIL) {
            failures.add("the build is not green without the canaries; see line 4");
        }
        query.failure().ifPresent(failure -> unverified.add("no canary was planted: " + failure
                + " while resolving the classpaths; see " + query.log()));
        BuildResult canaryBuild = canaries.build();
        if (canaryBuild != null && canaryBuild.exitCode() == BuildResult.NOT_STARTED) {
            unverified.add("the canary build could not start; see " + canaryBuild.log());
        } else if (canaryBuild != null) {
            canaryBuild.failure().ifPresent(failure -> failures.add("with the canaries planted, " + failure + "; see "
                    + canaryBuild.log()));
            for (Planted planted : canaries.plan().planted()) {
                if (!fired(planted, canaries.messages())) {
                    failures.add(planted.module().name() + ": the " + planted.entry().simpleName()
                            + " canary did not fail with Architecture Violation [" + planted.canary().ruleId()
                            + "] and WHY:");
                }
            }
        }
        if (canaries.plan().planted().isEmpty() && unverified.isEmpty()) {
            unverified.add("no canary was planted");
        }
        List<String> details = new ArrayList<>(failures);
        details.addAll(unverified);
        if (!failures.isEmpty()) {
            return new LineResult(6, Status.FAIL, failures.size() + " problem(s) proving the rules fire", details);
        }
        if (!unverified.isEmpty()) {
            return new LineResult(6, Status.UNVERIFIED, unverified.size() + " item(s) not proven by a canary", details);
        }
        return new LineResult(6, Status.PASS, "every planted canary failed its module in Corral's format ("
                + canaries.plan().planted().size() + ")", details);
    }

    private static boolean fired(Planted planted, Map<Module, List<String>> messages) {
        String header = "Architecture Violation [" + planted.canary().ruleId() + "]";
        return messages.getOrDefault(planted.module(), List.of()).stream()
                .anyMatch(message -> message.contains(header) && message.contains("WHY:"));
    }

    private static Map<Module, List<String>> failureMessages(Repo repo, List<ArchitectureTest> tests) {
        Map<Module, List<String>> messages = new LinkedHashMap<>();
        for (ArchitectureTest test : tests) {
            List<String> own = messages.computeIfAbsent(test.module(), module -> new ArrayList<>());
            Reports.failures(repo, test.module(), test.className()).forEach(failure -> own.add(failure.message()));
        }
        return messages;
    }

    private static void deleteReports(Repo repo, List<ArchitectureTest> tests) {
        tests.forEach(test -> Reports.delete(repo, test.module(), test.className()));
    }

    private static LineResult notStarted(int number, BuildResult build) {
        return new LineResult(number, Status.UNVERIFIED, "the build could not start", List.of("see " + build.log()));
    }
}

/** A null field was not found. */
record ModuleFacts(Module module, Integer java, boolean junitPlatform, String archunit, String corral,
        String basePackage) {

    String line() {
        return "module: " + module.name()
                + " code=" + yesNo(module.hasMainCode())
                + " tests=" + yesNo(module.hasTestCode())
                + " rules-module=" + yesNo(module.rulesModule())
                + " java=" + orDash(java)
                + " junit-platform=" + yesNo(junitPlatform)
                + " archunit=" + orDash(archunit)
                + " corral=" + orDash(corral)
                + " base-package=" + orDash(basePackage);
    }

    static String orDash(Object value) {
        return value == null ? "-" : value.toString();
    }

    private static String yesNo(boolean value) {
        return value ? "yes" : "no";
    }
}

final class Detect {

    private static final String JUNIT_PLATFORM_ENGINE = "org.junit.platform:junit-platform-engine";
    /** Surefire picks its JUnit Platform provider for any of these, and adds the Jupiter engine itself. */
    private static final Set<String> SUREFIRE_PLATFORM = Set.of(JUNIT_PLATFORM_ENGINE,
            "org.junit.platform:junit-platform-commons", "org.junit.jupiter:junit-jupiter-api");
    static final String ARCHUNIT = "com.tngtech.archunit:archunit";
    static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)", Pattern.MULTILINE);
    private static final int MIN_JAVA = 17;
    private static final String MIN_ARCHUNIT = "1.5.0";
    private static final String IGNORE_PATTERNS = "archunit_ignore_patterns.txt";
    private static final int MAX_ERROR_LINES = 10;
    private static final int CLASS_FILE_MAGIC = 0xCAFEBABE;
    private static final int FIRST_CLASS_FILE_MAJOR = 44;

    private Detect() {
    }

    static int run(Path root, String buildOption, PrintStream out) {
        Optional<String> stop = Repo.stopReason(root, buildOption).or(() -> Marker.leftovers(root).map(found ->
                "an interrupted run left setup's temporary files: " + found + ". To continue: run clean, then run"
                        + " detect again."));
        if (stop.isPresent()) {
            out.println("STOP: " + stop.get());
            return 3;
        }
        return run(Repo.load(root, buildOption), out);
    }

    private static int run(Repo repo, PrintStream out) {
        ClasspathQuery query = Build.compileAndQuery(repo);
        List<ModuleFacts> facts = repo.modules().stream()
                .map(module -> facts(repo, module, query.byModule().getOrDefault(module.name(), ModuleClasspath.EMPTY)))
                .toList();
        List<ArchitectureTest> corralTests = Wiring.find(repo);
        out.println("build: " + build(repo));
        facts.forEach(fact -> out.println(fact.line()));
        out.println("base-package: " + ModuleFacts.orDash(commonPackage(
                facts.stream().map(ModuleFacts::basePackage).filter(Objects::nonNull).toList())));
        existing(repo, corralTests, EffectiveConfigs.of(query)).forEach(out::println);
        corralTests.forEach(test -> out.println("corral-tests: " + test.module().name() + " " + test.className()));
        ci(repo).forEach(out::println);
        out.println("mode: " + (corralTests.isEmpty() ? "setup" : "audit"));
        List<String> stops = stops(repo, query, facts);
        stops.forEach(out::println);
        unchecked(repo, query).forEach(out::println);
        notes(repo, facts).forEach(out::println);
        out.println("log: " + query.result().log());
        return stops.stream().anyMatch(line -> line.startsWith("STOP:")) ? 3 : 0;
    }

    private static List<String> stops(Repo repo, ClasspathQuery query, List<ModuleFacts> facts) {
        List<String> lines = new ArrayList<>();
        boolean built = query.result().exitCode() == 0;
        if (!built) {
            lines.addAll(buildFailure(query.result()));
        }
        List<String> droppingFieldTests = new ArrayList<>();
        for (ModuleFacts fact : facts) {
            String module = fact.module().name();
            if (fact.module().hasMainCode() && fact.java() != null && fact.java() < MIN_JAVA) {
                lines.add("STOP: module " + module + " compiles for Java " + fact.java() + ", below " + MIN_JAVA
                        + ". To continue: raise the module's release to " + MIN_JAVA + " or higher.");
            }
            if (fact.archunit() != null && Versions.below(fact.archunit(), MIN_ARCHUNIT)) {
                lines.add("STOP: module " + module + " uses ArchUnit " + fact.archunit() + ", below "
                        + MIN_ARCHUNIT + ". To continue: upgrade ArchUnit to " + MIN_ARCHUNIT + " or higher.");
            }
            if (built && fact.module().hasTestCode() && !fact.junitPlatform()) {
                lines.add(offThePlatform(repo.tool(), module));
            }
            if (fact.module().hasMainCode() && !fact.module().rulesModule() && query.dropsArchTestFields(fact.module())) {
                droppingFieldTests.add(module);
            }
        }
        if (!droppingFieldTests.isEmpty()) {
            lines.add("STOP: maven-surefire-plugin " + ClasspathQuery.SUREFIRE_DROPPING_FIELD_TESTS + " runs the tests of "
                    + (droppingFieldTests.size() == 1 ? "module " : "modules ") + String.join(", ", droppingFieldTests)
                    + ". It runs ArchUnit's @ArchTest fields but drops their results: Corral's tests would report 0"
                    + " tests run, and a violation would pass the build. To continue: upgrade maven-surefire-plugin to"
                    + " 3.5.4 or later, then run detect again.");
        }
        if (built && facts.stream().noneMatch(fact -> fact.junitPlatform() || fact.module().hasTestCode())) {
            lines.add("STOP: no module runs on the JUnit Platform. To continue: move the tests to JUnit Jupiter"
                    + " (JUnit 4 tests need the Vintage engine), or add the JUnit Platform to the build.");
        }
        for (Module module : repo.modules()) {
            for (String directory : List.of("src/main/resources", "src/test/resources")) {
                Path file = module.dir().resolve(directory).resolve(IGNORE_PATTERNS);
                if (Files.isRegularFile(file)) {
                    lines.add("STOP: " + repo.relative(file) + " exists and ArchUnit then ignores matching violations."
                            + " To continue: a person decides; the only way past it is"
                            + " corral.ignore-patterns.fail=false, which Corral failures tell agents never to touch.");
                }
            }
        }
        return lines;
    }

    private static String offThePlatform(BuildTool tool, String module) {
        String engines = "add junit-vintage-engine (JUnit 4) or the TestNG engine to its test dependencies";
        if (tool == BuildTool.MAVEN) {
            return "STOP: module " + module + " has tests that do not run on the JUnit Platform. Adding Corral moves"
                    + " its tests to the JUnit Platform, and its JUnit 4 or TestNG tests then stop running without"
                    + " failing the build. To continue: with the person's agreement, " + engines
                    + ", then run detect again.";
        }
        return "STOP: module " + module + " has tests that do not run on the JUnit Platform, the only one Corral's"
                + " architecture tests run on. To continue: with the person's agreement, " + engines
                + " and switch its test task to useJUnitPlatform(), then run detect again.";
    }

    private static List<String> buildFailure(BuildResult result) {
        List<String> lines = new ArrayList<>();
        if (result.exitCode() == BuildResult.NOT_STARTED) {
            lines.add("STOP: the build could not be started. To continue: fix what the log says, then run detect"
                    + " again.");
        } else if (result.exitCode() == BuildResult.TIMED_OUT) {
            lines.add("STOP: the build ran longer than --timeout " + Build.timeoutMinutes() + " minutes and was"
                    + " stopped. To continue: raise or drop --timeout, or make the project build faster, then run"
                    + " detect again.");
        } else {
            lines.add("STOP: the project does not build up to test-compile (the build exited " + result.exitCode()
                    + "). To continue: make the project build, then run detect again.");
        }
        try (Stream<String> log = Files.lines(result.log(), StandardCharsets.UTF_8)) {
            log.filter(line -> line.contains("ERROR") || line.contains("error:")).limit(MAX_ERROR_LINES)
                    .forEach(line -> lines.add("  " + line.strip()));
        } catch (IOException | UncheckedIOException e) {
            lines.add("  cannot read " + result.log());
        }
        return lines;
    }

    private static List<String> existing(Repo repo, List<ArchitectureTest> corralTests, EffectiveConfigs configs) {
        Set<Path> corralSources = corralTests.stream().map(ArchitectureTest::source).collect(Collectors.toSet());
        Set<Module> withCode = new LinkedHashSet<>(repo.modulesWithCode());
        List<String> lines = new ArrayList<>();
        for (Module module : repo.modules()) {
            if (withCode.contains(module)) {
                Optional<EffectiveConfig> config = knownConfig(configs, module);
                config.ifPresent(known -> lines.addAll(configLines(repo, module, known)));
                List<Path> stores = new ArrayList<>(FreezeStores.find(repo, module));
                config.ifPresent(known -> stores.removeIf(known::buildCopy));
                config.map(EffectiveConfig::storeDir)
                        .filter(dir -> !stores.contains(dir) && Files.isRegularFile(dir.resolve(FreezeStores.INDEX)))
                        .ifPresent(stores::add);
                for (Path store : stores) {
                    Map<String, Integer> counts = Store.count(store).orElse(Map.of());
                    lines.add("existing: " + module.name() + " freeze-store " + repo.relative(store) + " rules="
                            + counts.size() + " non-corral=" + FreezeStores.nonCorral(counts.keySet()));
                }
            }
            Map<String, String> settings = CorralSettings.read(module);
            if (!settings.isEmpty()) {
                lines.add("existing: " + module.name() + " corral.properties keys=" + String.join(",", settings.keySet()));
            }
            List<Path> analyze = new ArrayList<>(Wiring.javaAnalyzeClasses(module));
            analyze.addAll(Wiring.kotlinAnalyzeClasses(module));
            for (Path file : analyze) {
                if (!corralSources.contains(file)) {
                    lines.add("existing: " + module.name() + " non-corral-test " + repo.relative(file));
                }
            }
        }
        return lines;
    }

    /** Empty when the build did not report the module's test classpath; the build failure is reported as a stop. */
    private static Optional<EffectiveConfig> knownConfig(EffectiveConfigs configs, Module module) {
        try {
            return Optional.of(configs.of(module));
        } catch (NoClasspathAnswer e) {
            return Optional.empty();
        }
    }

    private static List<String> configLines(Repo repo, Module module, EffectiveConfig config) {
        List<String> lines = new ArrayList<>();
        config.effective().ifPresent(copy -> lines.add("existing: " + module.name() + " " + EffectiveConfig.ARCHUNIT_FILE
                + " " + copy.display(repo) + (copy.own() ? " own" : " inherited-from " + copy.owner()) + " keys="
                + String.join(",", config.archunit().keySet())));
        lines.add("existing: " + module.name() + " store-path " + repo.relative(config.storeDir())
                + (config.configuredStorePath().isBlank() ? " default" : " configured"));
        return lines;
    }

    private static List<String> ci(Repo repo) {
        List<Path> workflows = Ci.githubWorkflows(repo.root());
        List<String> lines = new ArrayList<>();
        for (Path workflow : workflows) {
            String text = ModuleScan.read(workflow);
            lines.add("ci: github-actions " + repo.relative(workflow) + " build=" + yesNo(Ci.runsBuild(text))
                    + " store-diff=" + yesNo(Ci.guardsStore(text)));
        }
        Ci.otherCiFiles(repo.root()).forEach(file -> lines.add("ci: other " + repo.relative(file)));
        if (lines.isEmpty()) {
            lines.add("ci: none");
        }
        return lines;
    }

    private static String yesNo(boolean value) {
        return value ? "yes" : "no";
    }

    private static List<String> unchecked(Repo repo, ClasspathQuery query) {
        List<String> lines = new ArrayList<>();
        for (Module module : repo.modules()) {
            for (String set : query.sourceSetsByModule().getOrDefault(module.name(), List.of())) {
                if (!set.equals("main") && !set.equals("test") && hasSources(module, set)) {
                    lines.add("UNCHECKED: module " + module.name() + " has the source set " + set
                            + "; setup wires and checks main and test only.");
                }
            }
            boolean javaTests = !ModuleScan.sources(module.dir(), "src/test/java", ".java").isEmpty();
            if (module.hasTestCode() && !javaTests) {
                lines.add("UNCHECKED: module " + module.name() + " has Kotlin test sources only; setup writes a Java"
                        + " test and cannot check Kotlin ones.");
            }
        }
        return lines;
    }

    private static boolean hasSources(Module module, String set) {
        return Stream.of(".java", ".kt", ".groovy").anyMatch(extension -> Stream.of("java", "kotlin", "groovy")
                .anyMatch(language -> !ModuleScan.sources(module.dir(), "src/" + set + "/" + language, extension)
                        .isEmpty()));
    }

    private static List<String> notes(Repo repo, List<ModuleFacts> facts) {
        List<String> lines = new ArrayList<>(repo.modules().stream().filter(module -> module.hasMainCode()
                        && !module.hasTestCode() && !module.rulesModule())
                .map(module -> "NOTE: module " + module.name() + " has code and no tests; it gets the JUnit Platform"
                        + " test dependencies the other modules use.")
                .toList());
        for (ModuleFacts fact : facts) {
            Optional.ofNullable(fact.corral()).flatMap(Versions::mismatch)
                    .ifPresent(reason -> lines.add("NOTE: module " + fact.module().name() + ": " + reason + "."));
        }
        return lines;
    }

    static ModuleFacts facts(Repo repo, Module module, ModuleClasspath classpath) {
        Set<String> platform = repo.tool() == BuildTool.MAVEN ? SUREFIRE_PLATFORM : Set.of(JUNIT_PLATFORM_ENGINE);
        return new ModuleFacts(module,
                javaVersion(repo.tool(), module),
                classpath.testRuntime().stream().anyMatch(coordinate -> platform.contains(coordinate.key())),
                classpath.version(ARCHUNIT).orElse(null),
                classpath.corralVersion().orElse(null),
                basePackage(module));
    }

    private static String build(Repo repo) {
        if (repo.tool() == BuildTool.MAVEN) {
            return "maven " + repo.wrapperDisplay();
        }
        Path root = repo.root();
        boolean kotlin = Files.isRegularFile(root.resolve("settings.gradle.kts"))
                || !Files.isRegularFile(root.resolve("settings.gradle"))
                        && Files.isRegularFile(root.resolve("build.gradle.kts"));
        return "gradle " + repo.wrapperDisplay() + (kotlin ? " kotlin-dsl" : " groovy-dsl");
    }

    private static Integer javaVersion(BuildTool tool, Module module) {
        List<String> outputs = tool == BuildTool.MAVEN
                ? List.of("target/test-classes", "target/classes")
                : List.of("build/classes/java/test", "build/classes/kotlin/test",
                        "build/classes/java/main", "build/classes/kotlin/main");
        for (String output : outputs) {
            Optional<Path> first = firstClass(module.dir().resolve(output));
            if (first.isPresent()) {
                return classFileJava(first.get());
            }
        }
        return null;
    }

    private static Optional<Path> firstClass(Path dir) {
        if (!Files.isDirectory(dir)) {
            return Optional.empty();
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(file -> Files.isRegularFile(file) && file.getFileName().toString().endsWith(".class"))
                    .sorted().findFirst();
        } catch (IOException | UncheckedIOException e) {
            return Optional.empty();
        }
    }

    private static Integer classFileJava(Path classFile) {
        try (InputStream in = Files.newInputStream(classFile)) {
            ByteBuffer header = ByteBuffer.wrap(in.readNBytes(8));
            if (header.limit() < 8 || header.getInt(0) != CLASS_FILE_MAGIC) {
                return null;
            }
            return Short.toUnsignedInt(header.getShort(6)) - FIRST_CLASS_FILE_MAJOR;
        } catch (IOException e) {
            return null;
        }
    }

    static String basePackage(Module module) {
        List<Path> files = new ArrayList<>(ModuleScan.sources(module.dir(), "src/main/java", ".java"));
        files.addAll(ModuleScan.sources(module.dir(), "src/main/java", ".kt"));
        files.addAll(ModuleScan.sources(module.dir(), "src/main/kotlin", ".kt"));
        List<String> packages = new ArrayList<>();
        for (Path file : files) {
            try {
                Matcher declaration = PACKAGE.matcher(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                if (declaration.find()) {
                    packages.add(declaration.group(1));
                }
            } catch (IOException e) {
                throw new SetupException("cannot read " + file + ": " + e.getMessage());
            }
        }
        return commonPackage(packages);
    }

    static String commonPackage(List<String> packages) {
        List<String> common = null;
        for (String name : packages) {
            List<String> segments = List.of(name.split("\\."));
            if (common == null) {
                common = segments;
            } else {
                int shared = 0;
                int limit = Math.min(common.size(), segments.size());
                while (shared < limit && common.get(shared).equals(segments.get(shared))) {
                    shared++;
                }
                common = common.subList(0, shared);
            }
        }
        return common == null || common.isEmpty() ? null : String.join(".", common);
    }
}

final class PropertiesFile {

    private static final Pattern LINE = Pattern.compile("[^\\r\\n]*(?:\\r\\n|\\r|\\n|$)");

    private record Entry(String key, String text) {

        String terminator() {
            int end = text.length();
            int start = end;
            while (start > 0 && (text.charAt(start - 1) == '\r' || text.charAt(start - 1) == '\n')) {
                start--;
            }
            return text.substring(start);
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final String separator;

    private PropertiesFile(String text) {
        List<String> physical = new ArrayList<>();
        Matcher matcher = LINE.matcher(text);
        while (matcher.find() && matcher.end() > matcher.start()) {
            physical.add(matcher.group());
        }
        String first = physical.stream().map(line -> new Entry(null, line).terminator())
                .filter(terminator -> !terminator.isEmpty()).findFirst().orElse("\n");
        separator = first;
        for (int i = 0; i < physical.size(); i++) {
            StringBuilder logical = new StringBuilder(physical.get(i));
            while (continues(logical.toString()) && i + 1 < physical.size()) {
                logical.append(physical.get(++i));
            }
            entries.add(new Entry(keyOf(logical.toString()), logical.toString()));
        }
    }

    static PropertiesFile parse(String text) {
        return new PropertiesFile(text);
    }

    private static boolean continues(String logical) {
        String body = logical.substring(0, logical.length() - new Entry(null, logical).terminator().length());
        String stripped = body.stripLeading();
        if (stripped.startsWith("#") || stripped.startsWith("!")) {
            return false;
        }
        int slashes = 0;
        for (int i = body.length() - 1; i >= 0 && body.charAt(i) == '\\'; i--) {
            slashes++;
        }
        return slashes % 2 == 1;
    }

    private static String keyOf(String logical) {
        Properties properties = loaded(logical);
        return properties.isEmpty() ? null : properties.stringPropertyNames().iterator().next();
    }

    private static Properties loaded(String text) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(text));
        } catch (IOException | IllegalArgumentException e) {
            throw new SetupException("cannot parse properties: " + e.getMessage());
        }
        return properties;
    }

    boolean has(String key) {
        return entries.stream().anyMatch(entry -> key.equals(entry.key()));
    }

    String get(String key) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (key.equals(entries.get(i).key())) {
                return loaded(entries.get(i).text()).getProperty(key).strip();
            }
        }
        return null;
    }

    void set(String key, String value) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (key.equals(entries.get(i).key())) {
                entries.set(i, new Entry(key, key + "=" + PropertiesText.escape(value) + entries.get(i).terminator()));
                return;
            }
        }
        if (!entries.isEmpty() && entries.get(entries.size() - 1).terminator().isEmpty()) {
            Entry last = entries.remove(entries.size() - 1);
            entries.add(new Entry(last.key(), last.text() + separator));
        }
        entries.add(new Entry(key, key + "=" + PropertiesText.escape(value) + separator));
    }

    boolean remove(String key) {
        return entries.removeIf(entry -> key.equals(entry.key()));
    }

    String text() {
        return entries.stream().map(Entry::text).collect(Collectors.joining());
    }
}

record PlannedFile(Path path, String content, List<String> messages) {
}

final class Configure {

    private static final String PREFIX_KEY = "corral.property-prefix";
    private static final String STORE_KEY = "freeze.store";
    private static final String STORE_CLASS = "io.github.milczekt1.corral.store.EmptyOmittingViolationStore";
    private static final String RULES_CLASS = "ArchitectureRules";
    private static final String TEST_FILE = "ArchitectureTest.java";
    private static final String ARCH_TEST = "com.tngtech.archunit.junit.ArchTest";
    private static final String ARCH_TESTS = "com.tngtech.archunit.junit.ArchTests";

    private enum Inherited { EXTEND, SHADOW }

    private record PerModule<T>(T global, Map<String, T> byModule) {

        T of(Module module) {
            return byModule.getOrDefault(module.name(), global);
        }
    }

    private record PlannedMove(Module module, Path from, Path to) {
    }

    /** One archunit.properties file and the store path it must end up naming; a shared file is edited once. */
    private record PropertiesEdit(Path path, boolean exists, PropertiesFile file, String storePath, String module) {
    }

    private record Changes(Map<Path, PropertiesEdit> edits, List<PlannedMove> moves, List<String> shadows) {

        Changes() {
            this(new LinkedHashMap<>(), new ArrayList<>(), new ArrayList<>());
        }
    }

    private Configure() {
    }

    static int run(Args args, PrintStream out) {
        List<CatalogEntry> selection = selection(args);
        Marker.refuseLeftovers(args.repo());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        String sharedModule = args.option("shared");
        if (sharedModule != null && repo.modules().stream().noneMatch(module -> module.name().equals(sharedModule))) {
            throw new SetupException("--shared " + sharedModule + " is not a module of the build; modules: "
                    + repo.modules().stream().map(Module::name).toList());
        }
        String prefix = prefix(args, selection);
        PerModule<String> storePaths = perModule(args, repo, "store-path", Configure::storePath);
        PerModule<Inherited> inheritedChoices = perModule(args, repo, "inherited-config", Configure::inherited);
        List<Module> modules = repo.modulesWithCode().stream()
                .filter(module -> !module.name().equals(sharedModule)).toList();
        if (modules.isEmpty()) {
            throw new SetupException("no module with main code to configure");
        }
        Map<Module, String> packages = basePackages(args, repo, modules);
        List<PlannedFile> plan = new ArrayList<>();
        String sharedPackage = null;
        if (sharedModule != null) {
            sharedPackage = sharedPackage(args, packages);
            plan.add(sharedRules(repo, sharedModule, sharedPackage, selection));
        }
        for (Module module : modules) {
            plan.add(architectureTest(repo, module, packages.get(module), selection, sharedPackage));
        }
        ClasspathQuery query = Build.compileAndQuery(repo);
        query.result().failure().ifPresent(failure -> {
            throw new SetupException("the project does not build up to test-compile (" + failure + "), so configure"
                    + " cannot read each module's archunit.properties; run detect for the errors, see "
                    + query.result().log());
        });
        EffectiveConfigs configs = EffectiveConfigs.of(query);
        Changes changes = new Changes();
        List<String> errors = new ArrayList<>();
        for (Module module : modules) {
            try {
                String storePath = planStore(repo, module, configs, storePaths.of(module), changes);
                planProperties(repo, module, configs.of(module), storePath, inheritedChoices.of(module), changes);
            } catch (SetupException e) {
                errors.add(e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            throw new SetupException(String.join("\nerror: ", errors));
        }
        changes.edits().values().forEach(edit -> plan.add(planned(repo, edit)));
        if (prefix != null) {
            modules.forEach(module -> plan.add(corralProperties(repo, module, prefix)));
        }
        for (PlannedMove move : changes.moves()) {
            plan.stream().map(PlannedFile::path).filter(path -> path.startsWith(move.from())).findFirst()
                    .ifPresent(path -> errors.add(move.module().name() + " cannot move its store from "
                            + repo.relative(move.from()) + ": it holds " + repo.relative(path) + ", which configure"
                            + " writes; move the store by hand"));
        }
        if (!errors.isEmpty()) {
            throw new SetupException(String.join("\nerror: ", errors));
        }
        apply(repo, plan, changes.moves(), out);
        changes.shadows().forEach(out::println);
        changes.moves().forEach(move -> out.println("moved: " + move.module().name() + " "
                + repo.relative(move.from()) + " -> " + repo.relative(move.to())));
        unprovable(selection, modules, query).forEach(out::println);
        return 0;
    }

    /** Do not refuse these entries: a rule can apply where its canary cannot be planted, as on Jackson 3 code. */
    private static List<String> unprovable(List<CatalogEntry> selection, List<Module> modules, ClasspathQuery query) {
        List<String> notes = new ArrayList<>();
        for (CatalogEntry entry : selection) {
            Canary canary = entry.canary();
            if (canary == null || canary.requires().isEmpty()) {
                continue;
            }
            List<List<String>> missingByModule = modules.stream()
                    .map(module -> canary.missing(query.byModule().getOrDefault(module.name(), ModuleClasspath.EMPTY)))
                    .toList();
            if (missingByModule.stream().noneMatch(List::isEmpty)) {
                List<String> missingEverywhere = canary.requires().stream()
                        .filter(key -> missingByModule.stream().allMatch(missing -> missing.contains(key)))
                        .toList();
                String libraries = missingEverywhere.isEmpty()
                        ? String.join(" and ", canary.requires()) + " together"
                        : String.join(", ", missingEverywhere);
                notes.add("note: setup cannot prove " + entry.simpleName() + " fires here: its check plants code that"
                        + " uses " + libraries + ", which no module's build has");
            }
        }
        return notes;
    }

    private static <T> PerModule<T> perModule(Args args, Repo repo, String option, Function<String, T> parse) {
        T global = null;
        Map<String, T> byModule = new LinkedHashMap<>();
        for (String value : args.options(option)) {
            int equals = value.indexOf('=');
            String module = equals < 0 ? null : value.substring(0, equals);
            if (module != null && repo.modules().stream().anyMatch(candidate -> candidate.name().equals(module))) {
                byModule.put(module, parse.apply(value.substring(equals + 1)));
            } else if (module != null) {
                throw new SetupException("--" + option + " " + value + ": '" + module + "' is not a module of the build;"
                        + " modules: " + repo.modules().stream().map(Module::name).toList());
            } else {
                global = parse.apply(value);
            }
        }
        return new PerModule<>(global, byModule);
    }

    /** Seed and check look for a module's stores only inside the module; {@link #refuseStoreDir} checks that. */
    private static String storePath(String value) {
        String path = value.strip().replace('\\', '/');
        if (path.isEmpty() || Path.of(path).isAbsolute() || path.startsWith("/")) {
            throw new SetupException("--store-path takes a path relative to the module's test working directory, not '"
                    + value + "'");
        }
        for (Path segment : Path.of(path).normalize()) {
            if (Marker.SKIPPED_DIRECTORIES.contains(segment.toString())) {
                throw new SetupException("--store-path '" + value + "' lies under " + segment + "/, which builds and"
                        + " clean may delete and where seed and check do not look for stores");
            }
        }
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    private static Inherited inherited(String value) {
        return switch (value.strip()) {
            case "extend" -> Inherited.EXTEND;
            case "shadow" -> Inherited.SHADOW;
            default -> throw new SetupException("--inherited-config takes extend or shadow, not '" + value + "'");
        };
    }

    /**
     * A store with entries is never left behind: it is reused, or moved to {@code explicitPath}. Returns the store path
     * the module's archunit.properties must name.
     */
    private static String planStore(Repo repo, Module module, EffectiveConfigs configs, String explicitPath,
            Changes changes) {
        EffectiveConfig config = configs.of(module);
        Set<Path> others = configs.storesOfOthers(repo, module, new ArrayList<>());
        boolean shared = others.remove(config.storeDir());
        String configured = config.configuredStorePath();
        String target = config.storePath();
        Path targetDir = config.storeDir();
        if (explicitPath != null) {
            targetDir = config.storeDirFor(explicitPath);
            refuseStoreDir(repo, module, config, explicitPath, targetDir);
            target = config.storePathOf(targetDir);
        }
        List<Path> stores = FreezeStores.find(repo, module).stream()
                .filter(dir -> !others.contains(dir) && !config.buildCopy(dir)
                        && !Store.count(dir).orElse(Map.of()).isEmpty())
                .toList();
        Path current = config.storeDir();
        int currentRules = Store.count(current).map(Map::size).orElse(0);
        if (!targetDir.equals(current) && currentRules > 0 && (shared || !stores.contains(current))) {
            String keep = shared ? "pass --store-path " + module.name() + "=" + config.storePath() + " to keep it"
                    : "leave out --store-path for " + module.name() + " to keep it, giving the modules to move"
                            + " --store-path <module>=<path>";
            throw new SetupException(module.name() + " reads the freeze store at " + repo.relative(current) + " ("
                    + currentRules + " rules), which "
                    + (shared ? "another module reads too" : "lies outside the module")
                    + ", so configure cannot move it; " + keep + ", or move it by hand and point "
                    + EffectiveConfig.STORE_PATH_KEY + " at the new place");
        }
        if (stores.size() > 1) {
            throw new SetupException(module.name() + " has freeze stores at " + stores.stream()
                    .map(dir -> config.storePathOf(dir) + " (" + Store.count(dir).orElseThrow().size() + " rules)")
                    .collect(Collectors.joining(", ")) + "; keep one of them, then run configure again");
        }
        if (stores.size() == 1) {
            Path existing = stores.get(0);
            String existingPath = config.storePathOf(existing);
            boolean named = !configured.isBlank() && existing.equals(config.storeDir());
            if (explicitPath == null && !named) {
                int rules = Store.count(existing).orElseThrow().size();
                throw new SetupException(module.name() + " already has a freeze store at " + existingPath + " (" + rules
                        + " rules); pass --store-path " + existingPath + " to reuse it, or --store-path "
                        + (existingPath.equals(EffectiveConfig.DEFAULT_STORE) ? "<path>"
                                : EffectiveConfig.DEFAULT_STORE) + " to move it");
            }
            if (!existing.equals(targetDir)) {
                refuseMoveTarget(repo, module, existing, targetDir);
                changes.moves().add(new PlannedMove(module, existing, targetDir));
            }
        }
        return target;
    }

    private static void planProperties(Repo repo, Module module, EffectiveConfig config, String storePath,
            Inherited choice, Changes changes) {
        Optional<FoundFile> effective = config.effective();
        if (effective.isPresent() && config.inherited()) {
            planInherited(repo, module, config, effective.get(), storePath, choice, changes);
        } else {
            if (effective.isEmpty()) {
                refuseUnreadOwnFile(repo, module, config);
            }
            addEdit(repo, changes.edits(), effective.map(FoundFile::path).orElse(config.ownFile()),
                    effective.isPresent(), storePath, module);
            config.shadowed().ifPresent(hidden -> changes.shadows().add("shadows: " + module.name() + " "
                    + hidden.display(repo)));
        }
    }

    private static void planInherited(Repo repo, Module module, EffectiveConfig config, FoundFile inherited,
            String storePath, Inherited choice, Changes changes) {
        if (choice == null) {
            throw new SetupException(module.name() + " reads " + inherited.display(repo) + " from " + inherited.owner()
                    + "; pass --inherited-config extend to add Corral's keys to that file, or --inherited-config"
                    + " shadow to write " + repo.relative(config.ownFile()) + ", which hides it");
        }
        if (choice == Inherited.EXTEND) {
            if (!inherited.editable(repo)) {
                throw new SetupException(module.name() + " reads " + inherited.display(repo) + ", which configure"
                        + " cannot edit; pass --inherited-config shadow");
            }
            addEdit(repo, changes.edits(), inherited.path(), true, storePath, module);
        } else {
            String configured = config.configuredStorePath();
            if (!configured.isBlank() && !configured.equals(storePath)) {
                throw new SetupException(module.name() + ": a shadow copy keeps the store path "
                        + inherited.display(repo) + " names, " + configured + "; to change it, pass --inherited-config"
                        + " extend with --store-path");
            }
            refuseUnreadOwnFile(repo, module, config);
            changes.edits().put(config.ownFile(), new PropertiesEdit(config.ownFile(), false,
                    PropertiesFile.parse(inherited.text()), storePath, module.name()));
            changes.shadows().add("shadows: " + module.name() + " " + inherited.display(repo));
        }
    }

    /** A file that several modules read, such as a test-jar's, is edited once and must name one store path. */
    private static void addEdit(Repo repo, Map<Path, PropertiesEdit> edits, Path file, boolean exists, String storePath,
            Module module) {
        PropertiesEdit other = edits.get(file);
        if (other == null) {
            edits.put(file, new PropertiesEdit(file, exists,
                    PropertiesFile.parse(exists ? ModuleScan.readToRewrite(file) : ""), storePath, module.name()));
        } else if (!other.storePath().equals(storePath)) {
            throw new SetupException(module.name() + " and " + other.module() + " both read " + repo.relative(file)
                    + " but would store at " + storePath + " and " + other.storePath()
                    + "; give the modules that share it one --store-path");
        }
    }

    /** A file at the module's own path that the test run does not read would stay unread after configure rewrote it. */
    private static void refuseUnreadOwnFile(Repo repo, Module module, EffectiveConfig config) {
        if (Files.exists(config.ownFile())) {
            throw new SetupException(module.name() + ": " + repo.relative(config.ownFile()) + " exists, but the test"
                    + " run does not read it"
                    + config.effective().map(copy -> "; it reads " + copy.display(repo)).orElse("")
                    + ". Make the build read that file, or pass --inherited-config extend, then run configure again");
        }
    }

    private static void refuseStoreDir(Repo repo, Module module, EffectiveConfig config, String explicitPath,
            Path targetDir) {
        Path real = realTarget(targetDir);
        boolean inModule = FreezeStores.scanned(repo, module, targetDir)
                && real.startsWith(Build.realPath(module.dir()));
        boolean inBuildOutput = targetDir.startsWith(config.buildDir())
                || real.startsWith(realTarget(config.buildDir()));
        if (inModule && !inBuildOutput && !targetDir.equals(config.workingDir())) {
            return;
        }
        String workingDir = repo.relative(config.workingDir());
        throw new SetupException("--store-path " + explicitPath + " resolves to " + repo.relative(targetDir)
                + " against " + module.name() + "'s test working directory " + (workingDir.isEmpty() ? "." : workingDir)
                + ", outside the module or in a build output, nested module or checkout, where seed and check do not"
                + " look for stores");
    }

    /** {@code path} with the links in its longest existing ancestor resolved. */
    static Path realTarget(Path path) {
        Path existing = path;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        return existing == null ? path : Build.realPath(existing).resolve(existing.relativize(path).toString());
    }

    private static void refuseMoveTarget(Repo repo, Module module, Path from, Path to) {
        if (to.startsWith(from) || from.startsWith(to)) {
            throw new SetupException(module.name() + " cannot move its store from " + repo.relative(from) + " to "
                    + repo.relative(to) + ": one is inside the other");
        }
        if (Files.exists(to.resolve(FreezeStores.INDEX))) {
            throw new SetupException(module.name() + " cannot move its store to " + repo.relative(to)
                    + ": it already holds a " + FreezeStores.INDEX);
        }
        if (Files.exists(to) && !isEmptyDirectory(to)) {
            throw new SetupException(module.name() + " cannot move its store to " + repo.relative(to)
                    + ": it exists and is not empty");
        }
    }

    private static boolean isEmptyDirectory(Path dir) {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    /** Moves the stores and writes the files; when one fails, it puts back every store and file it changed. */
    private static void apply(Repo repo, List<PlannedFile> plan, List<PlannedMove> moves, PrintStream out) {
        Map<Path, byte[]> originals = new LinkedHashMap<>();
        for (PlannedFile file : plan) {
            originals.put(file.path(), Files.isRegularFile(file.path()) ? bytes(file.path()) : null);
        }
        List<PlannedMove> moved = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        try {
            for (PlannedMove move : moves) {
                move(move.from(), move.to());
                moved.add(move);
            }
            for (PlannedFile file : plan) {
                messages.addAll(write(repo, file));
            }
        } catch (IOException | SetupException e) {
            List<String> stuck = restore(repo, originals);
            for (int i = moved.size() - 1; i >= 0; i--) {
                PlannedMove back = moved.get(i);
                try {
                    move(back.to(), back.from());
                } catch (IOException undo) {
                    stuck.add("move " + repo.relative(back.to()) + " back to " + repo.relative(back.from()));
                }
            }
            String cause = e instanceof IOException ? "cannot move a freeze store: " + e.getMessage() : e.getMessage();
            throw new SetupException(cause + (stuck.isEmpty() ? "; configure put back every store and file it changed"
                    : "; configure put back the rest, but " + String.join(", ", stuck) + " by hand"));
        }
        for (PlannedMove move : moved) {
            try {
                TemporaryFiles.deleteEmptyDirectories(move.from().getParent(), move.module().dir());
            } catch (IOException e) {
                // an empty directory left behind changes nothing
            }
        }
        messages.forEach(out::println);
    }

    /** Puts back each changed file's bytes and deletes the files that did not exist; returns what it could not. */
    private static List<String> restore(Repo repo, Map<Path, byte[]> originals) {
        List<String> stuck = new ArrayList<>();
        originals.forEach((path, original) -> {
            try {
                if (original == null) {
                    if (Files.isRegularFile(path)) {
                        Files.delete(path);
                    }
                } else if (!Arrays.equals(Files.readAllBytes(path), original)) {
                    Files.write(path, original);
                }
            } catch (IOException e) {
                stuck.add("restore " + repo.relative(path));
            }
        });
        return stuck;
    }

    private static byte[] bytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + ": " + e.getMessage());
        }
    }

    /** {@code to} is absent or an empty directory, as {@link #refuseMoveTarget} checked. */
    private static void move(Path from, Path to) throws IOException {
        if (Files.isDirectory(to)) {
            Files.delete(to);
        }
        Files.createDirectories(to.getParent());
        Files.move(from, to);
    }

    private static List<CatalogEntry> selection(Args args) {
        Set<String> names = new LinkedHashSet<>();
        for (String value : args.options("select")) {
            for (String name : value.split(",")) {
                if (!name.isBlank()) {
                    names.add(standaloneById(name.strip()));
                }
            }
        }
        if (names.isEmpty()) {
            if (!args.options("select").isEmpty()) {
                throw new SetupException("--select names nothing; leave it out to wire " + Catalog.FIRST_ENTRY);
            }
            return List.of(Catalog.named(Catalog.FIRST_ENTRY));
        }
        for (String name : names) {
            if (Catalog.entries().stream().noneMatch(entry -> entry.simpleName().equals(name))) {
                Optional<CatalogEntry> group = Catalog.entries().stream()
                        .filter(entry -> entry.kind() == Kind.GROUP && entry.ruleIds().contains(name))
                        .min(Comparator.comparingInt(entry -> entry.ruleIds().size()));
                throw new SetupException(group.isPresent()
                        ? "--select names " + name + ", a rule of " + group.get().simpleName() + "; select the group"
                        : "--select names an unknown rule or group: " + name + "; run 'catalog' for the names");
            }
        }
        List<CatalogEntry> selected = Catalog.entries().stream()
                .filter(entry -> names.contains(entry.simpleName())).toList();
        for (CatalogEntry entry : selected) {
            for (CatalogEntry parent : selected) {
                if (parent.className().equals(entry.nestedIn())) {
                    throw new SetupException("--select names " + parent.simpleName() + " together with "
                            + entry.simpleName() + ", which it contains; select one of them");
                }
            }
        }
        return selected;
    }

    /** A standalone rule's id names its entry; any other name is returned as it is. */
    private static String standaloneById(String name) {
        return Catalog.entries().stream()
                .filter(entry -> entry.kind() == Kind.STANDALONE && entry.ruleIds().contains(name))
                .map(CatalogEntry::simpleName)
                .findFirst()
                .orElse(name);
    }

    private static String prefix(Args args, List<CatalogEntry> selection) {
        String prefix = args.option("property-prefix");
        boolean required = selection.stream().anyMatch(entry -> entry.requiredSettings().contains(PREFIX_KEY));
        if (required && prefix == null) {
            throw new SetupException("the selection needs " + PREFIX_KEY + "; pass --property-prefix <prefix>");
        }
        if (!required) {
            return null;
        }
        FilesChecks.problemWith(PREFIX_KEY, prefix).ifPresent(problem -> {
            throw new SetupException("--property-prefix '" + prefix + "' " + problem);
        });
        return prefix;
    }

    private static Map<Module, String> basePackages(Args args, Repo repo, List<Module> modules) {
        Map<String, String> overrides = new LinkedHashMap<>();
        for (String value : args.options("package")) {
            int equals = value.indexOf('=');
            if (equals <= 0 || equals == value.length() - 1) {
                throw new SetupException("--package takes <module>=<package>, not '" + value + "'");
            }
            String module = value.substring(0, equals);
            String name = value.substring(equals + 1);
            if (repo.modules().stream().noneMatch(candidate -> candidate.name().equals(module))) {
                throw new SetupException("--package names a module that is not in the build: " + module);
            }
            if (!FilesChecks.PACKAGE_NAME.matcher(name).matches()) {
                throw new SetupException("--package " + value + ": '" + name + "' is not a Java package name");
            }
            overrides.put(module, name);
        }
        Map<Module, String> packages = new LinkedHashMap<>();
        for (Module module : modules) {
            String base = overrides.getOrDefault(module.name(), Detect.basePackage(module));
            if (base == null) {
                throw new SetupException("module " + module.name() + " has no common base package; pass --package "
                        + module.name() + "=<package>");
            }
            packages.put(module, base);
        }
        return packages;
    }

    private static String sharedPackage(Args args, Map<Module, String> packages) {
        String name = args.option("shared-package");
        if (name == null) {
            String common = Detect.commonPackage(new ArrayList<>(packages.values()));
            if (common == null) {
                throw new SetupException("the modules share no base package; pass --shared-package <package>");
            }
            return common + ".architecture";
        }
        if (!FilesChecks.PACKAGE_NAME.matcher(name).matches()) {
            throw new SetupException("--shared-package '" + name + "' is not a Java package name");
        }
        return name;
    }

    private static PlannedFile sharedRules(Repo repo, String sharedModule, String packageName,
            List<CatalogEntry> selection) {
        Module module = repo.modules().stream().filter(candidate -> candidate.name().equals(sharedModule))
                .findFirst().orElseThrow();
        Path path = sourceFile(repo, module, "src/main/java", packageName, RULES_CLASS + ".java");
        Set<String> imports = new TreeSet<>(List.of(ARCH_TEST, ARCH_TESTS));
        selection.forEach(entry -> imports.add(entry.className()));
        StringBuilder text = new StringBuilder("package " + packageName + ";\n\n");
        imports.forEach(line -> text.append("import ").append(line).append(";\n"));
        text.append("\npublic final class ").append(RULES_CLASS).append(" {\n");
        selection.forEach(entry -> text.append(field("public static final", entry)));
        text.append("\n    private ").append(RULES_CLASS).append("() {\n    }\n}\n");
        return new PlannedFile(path, text.toString(), List.of());
    }

    private static PlannedFile architectureTest(Repo repo, Module module, String base, List<CatalogEntry> selection,
            String sharedPackage) {
        String packageName = base + ".architecture";
        Path path = sourceFile(repo, module, "src/test/java", packageName, TEST_FILE);
        Set<String> imports = new TreeSet<>(List.of("com.tngtech.archunit.junit.AnalyzeClasses", ARCH_TEST, ARCH_TESTS,
                "io.github.milczekt1.corral.scope.CurrentModuleLocations"));
        StringBuilder body = new StringBuilder();
        if (sharedPackage != null) {
            if (!sharedPackage.equals(packageName)) {
                imports.add(sharedPackage + "." + RULES_CLASS);
            }
            body.append("\n    @ArchTest\n    static final ArchTests rules = ArchTests.in(").append(RULES_CLASS)
                    .append(".class);\n");
        } else {
            selection.forEach(entry -> imports.add(entry.className()));
            selection.forEach(entry -> body.append(field("static final", entry)));
        }
        StringBuilder text = new StringBuilder("package " + packageName + ";\n\n");
        imports.forEach(line -> text.append("import ").append(line).append(";\n"));
        text.append("\n@AnalyzeClasses(locations = CurrentModuleLocations.class)\nclass ArchitectureTest {\n")
                .append(body).append("}\n");
        return new PlannedFile(path, text.toString(), List.of());
    }

    private static Path sourceFile(Repo repo, Module module, String sourceDir, String packageName, String file) {
        Path path = module.dir().resolve(sourceDir).resolve(packageName.replace('.', '/')).resolve(file);
        if (Files.exists(path)) {
            throw new SetupException(repo.relative(path) + " already exists; configure does not overwrite it."
                    + " Delete it or wire the rules by hand");
        }
        return path;
    }

    private static String field(String modifiers, CatalogEntry entry) {
        return "\n    @ArchTest\n    " + modifiers + " ArchTests " + fieldName(entry) + " = ArchTests.in("
                + entry.simpleName() + ".class);\n";
    }

    private static String fieldName(CatalogEntry entry) {
        String name = entry.simpleName();
        for (String suffix : List.of("RulesGroup", "Rule")) {
            if (name.endsWith(suffix) && name.length() > suffix.length()) {
                name = name.substring(0, name.length() - suffix.length());
                break;
            }
        }
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    /** Adds Corral's keys and the store path; the file's other keys and its comments stay. */
    private static PlannedFile planned(Repo repo, PropertiesEdit edit) {
        PropertiesFile file = edit.file();
        List<String> changed = new ArrayList<>();
        if (!edit.storePath().equals(file.get(EffectiveConfig.STORE_PATH_KEY))) {
            file.set(EffectiveConfig.STORE_PATH_KEY, edit.storePath());
            changed.add(EffectiveConfig.STORE_PATH_KEY);
        }
        if (!FilesChecks.FORMAT_CLASS.equals(file.get(FilesChecks.FORMAT_KEY))) {
            file.set(FilesChecks.FORMAT_KEY, FilesChecks.FORMAT_CLASS);
            changed.add(FilesChecks.FORMAT_KEY);
        }
        if (!file.has(STORE_KEY)) {
            file.set(STORE_KEY, STORE_CLASS);
            changed.add(STORE_KEY);
        }
        List<String> removed = new ArrayList<>();
        for (String key : FilesChecks.STORE_WRITE_SWITCHES) {
            String value = file.get(key);
            if (value != null && FilesChecks.unlocks(value)) {
                file.remove(key);
                removed.add(key);
            }
        }
        String relative = repo.relative(edit.path());
        List<String> messages = new ArrayList<>();
        if (!edit.exists()) {
            messages.add("wrote: " + relative);
        } else if (!changed.isEmpty()) {
            messages.add("updated: " + relative + " (" + String.join(", ", changed) + ")");
        }
        removed.forEach(key -> messages.add("removed: " + relative + " " + key));
        return new PlannedFile(edit.path(), file.text(), messages);
    }

    private static PlannedFile corralProperties(Repo repo, Module module, String prefix) {
        Path path = module.dir().resolve("src/test/resources/corral.properties");
        if (!Files.isRegularFile(path)) {
            return new PlannedFile(path, PREFIX_KEY + "=" + PropertiesText.escape(prefix) + "\n",
                    List.of("wrote: " + repo.relative(path)));
        }
        PropertiesFile file = PropertiesFile.parse(ModuleScan.readToRewrite(path));
        if (prefix.equals(file.get(PREFIX_KEY))) {
            return new PlannedFile(path, file.text(), List.of());
        }
        file.set(PREFIX_KEY, prefix);
        return new PlannedFile(path, file.text(), List.of("updated: " + repo.relative(path) + " (" + PREFIX_KEY + ")"));
    }

    private static List<String> write(Repo repo, PlannedFile file) {
        List<String> messages = file.messages().isEmpty() && !Files.exists(file.path())
                ? List.of("wrote: " + repo.relative(file.path())) : file.messages();
        try {
            if (Files.isRegularFile(file.path()) && ModuleScan.read(file.path()).equals(file.content())) {
                return List.of();
            }
            Files.createDirectories(file.path().getParent());
            Files.writeString(file.path(), file.content(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot write " + repo.relative(file.path()) + ": " + e.getMessage());
        }
        return messages;
    }
}

final class TemporaryFiles implements AutoCloseable {

    private static final Map<SourceSet, List<String>> OUTPUTS = Map.of(
            SourceSet.MAIN, List.of("target/classes", "build/classes/java/main"),
            SourceSet.TEST, List.of("target/test-classes", "build/classes/java/test"));

    private record Planted(Path moduleDir, SourceSet set, String path, List<Path> createdDirectories) {

        Path file() {
            return moduleDir.resolve(set.javaDir()).resolve(path);
        }
    }

    private final Repo repo;
    private final List<Planted> planted = new ArrayList<>();
    private final Thread hook = new Thread(this::shutdown, "corral-setup-delete-temporary-files");

    TemporaryFiles(Repo repo) {
        this.repo = repo;
        Runtime.getRuntime().addShutdownHook(hook);
    }

    synchronized Path write(Module module, SourceSet set, String path, String content) {
        Planted file = new Planted(module.dir(), set, path, new ArrayList<>());
        Path target = file.file();
        if (Files.exists(target)) {
            throw new SetupException(repo.relative(target) + " already exists; run clean if setup left it behind,"
                    + " otherwise move it");
        }
        for (Path dir = target.getParent(); dir != null && !Files.isDirectory(dir); dir = dir.getParent()) {
            file.createdDirectories().add(dir);
        }
        planted.add(file);
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, Marker.line() + "\n" + content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot write " + repo.relative(target) + ": " + e.getMessage());
        }
        return target;
    }

    @Override
    public void close() {
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException e) {
            // The JVM is shutting down; the hook deletes the files.
        }
        delete();
    }

    private void shutdown() {
        Build.stopForShutdown();
        delete();
    }

    private synchronized void delete() {
        List<String> failed = new ArrayList<>();
        for (int i = planted.size() - 1; i >= 0; i--) {
            Planted file = planted.get(i);
            try {
                Files.deleteIfExists(file.file());
                deleteCompiled(file.moduleDir(), file.set(), file.path());
                for (Path dir : file.createdDirectories()) {
                    if (isEmptyDirectory(dir)) {
                        Files.delete(dir);
                    }
                }
            } catch (IOException | UncheckedIOException e) {
                failed.add(repo.relative(file.file()));
            }
        }
        planted.clear();
        if (!failed.isEmpty()) {
            throw new SetupException("cannot delete " + String.join(", ", failed) + "; delete them and their compiled"
                    + " classes by hand");
        }
    }

    /** Maven's compiler keeps the classes of a deleted source, and a stale canary class keeps failing the build. */
    static void deleteCompiled(Path moduleDir, SourceSet set, String path) throws IOException {
        Path source = Path.of(path);
        String name = source.getFileName().toString();
        String type = name.endsWith(".java") ? name.substring(0, name.length() - ".java".length()) : name;
        for (String output : OUTPUTS.get(set)) {
            Path root = moduleDir.resolve(output);
            Path dir = source.getParent() == null ? root : root.resolve(source.getParent().toString());
            if (!Files.isDirectory(dir)) {
                continue;
            }
            List<Path> classes;
            try (Stream<Path> files = Files.list(dir)) {
                classes = files.filter(file -> {
                    String fileName = file.getFileName().toString();
                    return fileName.equals(type + ".class") || fileName.startsWith(type + "$") && fileName.endsWith(".class");
                }).toList();
            }
            for (Path file : classes) {
                Files.deleteIfExists(file);
            }
            deleteEmptyDirectories(dir, root);
        }
    }

    static void deleteTree(Path dir) throws IOException {
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    static void deleteEmptyDirectories(Path from, Path stopAt) throws IOException {
        for (Path dir = from; dir != null && dir.startsWith(stopAt) && !dir.equals(stopAt); dir = dir.getParent()) {
            if (!isEmptyDirectory(dir)) {
                return;
            }
            Files.delete(dir);
        }
    }

    private static boolean isEmptyDirectory(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        }
    }
}

final class Violations {

    private Violations() {
    }

    /** ArchUnit's freeze store ends a violation at a line break not preceded by a backslash. */
    static List<String> split(String fileText) {
        return Arrays.stream(fileText.replace("\r\n", "\n").split("(?<!\\\\)\n"))
                .filter(violation -> !violation.isBlank()).toList();
    }

    static String count(int violations) {
        return violations + (violations == 1 ? " violation" : " violations");
    }
}

enum DebtKind { UNCHANGED, PAID, GAINED, KEY_ADDED, KEY_REMOVED }

record DebtChange(String key, DebtKind kind, int before, int after, int moved) { }

final class DebtComparison {

    private DebtComparison() {
    }

    /** One change per key of either store, ordered by key. */
    static List<DebtChange> of(StoreSnapshot head, StoreSnapshot now, Map<String, String> classRenames) {
        Map<String, List<String>> headViolations = head.violations();
        Map<String, List<String>> nowViolations = now.violations();
        Set<String> keys = new TreeSet<>(headViolations.keySet());
        keys.addAll(nowViolations.keySet());
        List<DebtChange> changes = new ArrayList<>();
        for (String key : keys) {
            List<String> before = headViolations.get(key);
            List<String> after = nowViolations.get(key);
            if (before == null) {
                changes.add(new DebtChange(key, DebtKind.KEY_ADDED, 0, after.size(), 0));
            } else if (after == null) {
                changes.add(new DebtChange(key, DebtKind.KEY_REMOVED, before.size(), 0, 0));
            } else {
                changes.add(compare(key, before, after, classRenames));
            }
        }
        return changes;
    }

    private static DebtChange compare(String key, List<String> head, List<String> now,
            Map<String, String> classRenames) {
        List<String> renamed = new ArrayList<>();
        List<String> changedByRenames = new ArrayList<>();
        for (String violation : head) {
            String renamedViolation = DebtLines.renamed(violation, classRenames);
            renamed.add(renamedViolation);
            if (!renamedViolation.equals(violation)) {
                changedByRenames.add(renamedViolation);
            }
        }
        Map<String, Long> renamedHead = StoreChanges.multiset(renamed);
        Map<String, Long> changedHead = StoreChanges.multiset(changedByRenames);
        boolean gained = false;
        long moved = 0;
        for (Map.Entry<String, Long> entry : StoreChanges.multiset(now).entrySet()) {
            long held = renamedHead.getOrDefault(entry.getKey(), 0L);
            gained |= entry.getValue() > held;
            moved += Math.min(Math.min(entry.getValue(), held), changedHead.getOrDefault(entry.getKey(), 0L));
        }
        DebtKind kind = gained ? DebtKind.GAINED : now.size() < head.size() ? DebtKind.PAID : DebtKind.UNCHANGED;
        return new DebtChange(key, kind, head.size(), now.size(), (int) moved);
    }
}

final class DebtPaths {

    private static final Set<String> RULE_FILES =
            Set.of("archunit.properties", "corral.properties", "archunit_ignore_patterns.txt");
    private static final Pattern RULE_REFERENCE = Pattern.compile("(com\\.tngtech\\.archunit|io\\.github\\.milczekt1\\.corral)\\.");

    private DebtPaths() {
    }

    /** The changed paths a paydown may not touch, in input order; {@code architectureTests} are relative to the git top level. */
    static List<String> forbidden(List<ChangedFile> changed, Set<String> architectureTests) {
        return changed.stream().filter(file -> isForbidden(file, architectureTests)).map(ChangedFile::path).toList();
    }

    private static boolean isForbidden(ChangedFile file, Set<String> architectureTests) {
        String path = file.path();
        if (RULE_FILES.contains(path.substring(path.lastIndexOf('/') + 1)) || architectureTests.contains(path)) {
            return true;
        }
        return (path.endsWith(".java") || path.endsWith(".kt"))
                && (referencesRules(file.before()) || referencesRules(file.after()));
    }

    private static boolean referencesRules(String source) {
        return source != null && RULE_REFERENCE.matcher(source).find();
    }
}

final class DebtLines {

    private static final Pattern SOURCE_LOCATION = Pattern.compile("\\(([^():\\s]+\\.(?:java|kt)):");

    private DebtLines() {
    }

    /** The source file a violation belongs to, as a path; a violation with no source location gives its top-level class. */
    static String fileOf(String violation) {
        String element = firstElement(violation);
        int parameters = element.indexOf('(');
        String[] segments = (parameters < 0 ? element : element.substring(0, parameters)).split("\\.");
        Matcher source = SOURCE_LOCATION.matcher(violation);
        if (source.find()) {
            String file = source.group(1);
            String className = file.substring(0, file.lastIndexOf('.'));
            for (int i = 0; i < segments.length; i++) {
                if (segments[i].equals(className) || segments[i].startsWith(className + "$")) {
                    return String.join("/", Arrays.asList(segments).subList(0, i)) + (i > 0 ? "/" : "") + file;
                }
            }
        }
        StringBuilder path = new StringBuilder();
        for (String segment : segments) {
            if (!segment.isEmpty() && Character.isUpperCase(segment.charAt(0))) {
                Matcher location = SOURCE_LOCATION.matcher(violation);
                if (location.find()) {
                    return path + location.group(1);
                }
                int nested = segment.indexOf('$');
                return path + (nested < 0 ? segment : segment.substring(0, nested));
            }
            path.append(segment).append('/');
        }
        return String.join("/", segments);
    }

    /** Applying it again to its own result changes nothing. */
    static String renamed(String violation, Map<String, String> classRenames) {
        if (classRenames.isEmpty()) {
            return violation;
        }
        StringBuilder result = new StringBuilder();
        Matcher source = SOURCE_LOCATION.matcher(violation);
        int detail = 0;
        while (source.find()) {
            String owner = firstElement(violation.substring(detail, source.start()));
            result.append(violation, detail, source.start())
                    .append('(').append(renamedFile(owner, source.group(1), classRenames)).append(':');
            detail = source.end();
        }
        result.append(violation, detail, violation.length());
        String alternatives = classRenames.keySet().stream()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote).collect(Collectors.joining("|"));
        Matcher names = Pattern.compile("(?<![\\p{L}\\p{N}_.$])(" + alternatives + ")(?![\\p{L}\\p{N}_])").matcher(result);
        return names.replaceAll(match -> Matcher.quoteReplacement(classRenames.get(match.group(1))));
    }

    /** A source location belongs to the first element of its own detail, the text since the previous location. */
    private static String renamedFile(String owner, String file, Map<String, String> classRenames) {
        String extension = file.substring(file.lastIndexOf('.'));
        for (Map.Entry<String, String> rename : classRenames.entrySet()) {
            if (isClassOrNestedIn(owner, rename.getKey()) && file.equals(simpleName(rename.getKey()) + extension)) {
                return simpleName(rename.getValue()) + extension;
            }
        }
        return file;
    }

    private static boolean isClassOrNestedIn(String element, String className) {
        if (!element.startsWith(className)) {
            return false;
        }
        return element.length() == className.length() || "$.(".indexOf(element.charAt(className.length())) >= 0;
    }

    private static String simpleName(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    private static String firstElement(String violation) {
        int start = violation.indexOf('<');
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = start; i < violation.length(); i++) {
            char c = violation.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>' && --depth == 0) {
                return violation.substring(start + 1, i);
            }
        }
        return violation.substring(start + 1);
    }
}

final class Store {

    private Store() {
    }

    static Optional<Map<String, Integer>> count(Path storeDir) {
        return violations(storeDir).map(stored -> {
            Map<String, Integer> counts = new TreeMap<>();
            stored.forEach((id, lines) -> counts.put(id, lines.size()));
            return counts;
        });
    }

    /** An id whose violation file is missing has no lines. */
    static Optional<Map<String, List<String>>> violations(Path storeDir) {
        Path index = storeDir.resolve("stored.rules");
        if (!Files.isRegularFile(index)) {
            return Optional.empty();
        }
        Properties fileNames = new Properties();
        try (InputStream in = Files.newInputStream(index)) {
            fileNames.load(in);
        } catch (IOException | IllegalArgumentException e) {
            throw new SetupException("cannot parse " + index + ": " + e.getMessage());
        }
        Map<String, List<String>> stored = new TreeMap<>();
        for (String id : fileNames.stringPropertyNames()) {
            Path file = storeDir.resolve(fileNames.getProperty(id).strip());
            stored.put(id, Files.isRegularFile(file) ? violationsIn(file) : List.of());
        }
        return Optional.of(stored);
    }

    private static List<String> violationsIn(Path file) {
        try {
            return Violations.split(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + ": " + e.getMessage());
        }
    }
}

record TestClassResult(String className, int tests, int skipped, int failures, int errors,
        List<String> failureMessages) {
}

final class Reports {

    record Failure(String testName, String message) {

        String firstLine() {
            return message.lines().findFirst().orElse("").strip();
        }
    }

    private record TestCase(String name, boolean skipped, int failures, int errors, List<String> messages) {
    }

    private Reports() {
    }

    static Optional<TestClassResult> read(Repo repo, Module module, String testClass) {
        List<TestCase> cases = cases(repo, module, testClass);
        if (cases.isEmpty()) {
            return Optional.empty();
        }
        List<String> messages = cases.stream().flatMap(testCase -> testCase.messages().stream()).toList();
        return Optional.of(new TestClassResult(testClass, cases.size(),
                (int) cases.stream().filter(TestCase::skipped).count(),
                cases.stream().mapToInt(TestCase::failures).sum(),
                cases.stream().mapToInt(TestCase::errors).sum(),
                messages));
    }

    static List<Failure> failures(Repo repo, Module module, String testClass) {
        return cases(repo, module, testClass).stream()
                .flatMap(testCase -> testCase.messages().stream().map(message -> new Failure(testCase.name(), message)))
                .toList();
    }

    static Optional<String> notRun(Repo repo, ArchitectureTest test) {
        Optional<TestClassResult> report = Reports.read(repo, test.module(), test.className());
        if (report.isEmpty() || report.get().tests() < 1) {
            return Optional.of("no report after the build");
        }
        if (report.get().skipped() > 0) {
            return Optional.of(report.get().skipped() + " of " + report.get().tests() + " tests skipped");
        }
        return Optional.empty();
    }

    static void delete(Repo repo, Module module, String testClass) {
        deleteFiles(repo, reports(repo, module, testClass));
    }

    static void deleteAll(Repo repo, Module module) {
        deleteFiles(repo, allReports(repo, module));
    }

    /**
     * ArchUnit names a test case {@code <class> > ... > <field>}. {@code testClass} is the suite's, fully qualified:
     * Surefire's {@code classname} attribute holds a simple name.
     */
    record ReportedCase(String name, String testClass) {
    }

    static List<ReportedCase> testCases(Repo repo, Module module) {
        List<ReportedCase> cases = new ArrayList<>();
        for (Path report : allReports(repo, module)) {
            NodeList testcases = Xml.parse(report).getElementsByTagName("testcase");
            for (int i = 0; i < testcases.getLength(); i++) {
                Element testcase = (Element) testcases.item(i);
                cases.add(new ReportedCase(testcase.getAttribute("name"), suite(testcase)));
            }
        }
        return cases;
    }

    /** Each failure is named by its suite, then its test case: {@code <suite> > <test case>}. */
    static List<Failure> allFailures(Repo repo, Module module) {
        List<Failure> failures = new ArrayList<>();
        for (Path report : allReports(repo, module)) {
            NodeList testcases = Xml.parse(report).getElementsByTagName("testcase");
            for (int i = 0; i < testcases.getLength(); i++) {
                Element testcase = (Element) testcases.item(i);
                TestCase testCase = testCase(testcase);
                String name = suite(testcase) + " > " + testCase.name();
                testCase.messages().forEach(message -> failures.add(new Failure(name, message)));
            }
        }
        return failures;
    }

    private static void deleteFiles(Repo repo, List<Path> reports) {
        for (Path report : reports) {
            try {
                Files.deleteIfExists(report);
            } catch (IOException e) {
                throw new SetupException("cannot delete " + repo.relative(report) + ": " + e.getMessage());
            }
        }
    }

    private static List<Path> reports(Repo repo, Module module, String testClass) {
        String name = "TEST-" + testClass + ".xml";
        return reportFiles(repo, module, name::equals, "the report of " + testClass);
    }

    private static List<Path> allReports(Repo repo, Module module) {
        return reportFiles(repo, module, Reports::isReport, "test reports");
    }

    private static boolean isReport(String name) {
        return name.startsWith("TEST-") && name.endsWith(".xml");
    }

    /**
     * Surefire's {@code reportsDirectory} and Gradle's {@code reports.junitXml.outputLocation} move the report out of
     * its default folder. Search only the build directory: across the whole module, {@link #delete} would remove
     * committed files.
     */
    private static List<Path> reportFiles(Repo repo, Module module, Predicate<String> fileName, String sought) {
        Path buildDirectory = module.dir().resolve(repo.tool() == BuildTool.MAVEN ? "target" : "build");
        if (!Files.isDirectory(buildDirectory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(buildDirectory)) {
            return files.filter(file -> fileName.test(file.getFileName().toString()) && Files.isRegularFile(file))
                    .sorted().toList();
        } catch (IOException | UncheckedIOException e) {
            throw new SetupException("cannot search " + repo.relative(buildDirectory) + " for " + sought + ": "
                    + e.getMessage());
        }
    }

    /** Surefire and Gradle both write a class's results to {@code TEST-<fully qualified name>.xml}. */
    private static List<TestCase> cases(Repo repo, Module module, String testClass) {
        List<TestCase> cases = new ArrayList<>();
        for (Path report : reports(repo, module, testClass)) {
            NodeList testcases = Xml.parse(report).getElementsByTagName("testcase");
            for (int i = 0; i < testcases.getLength(); i++) {
                Element testcase = (Element) testcases.item(i);
                if (belongs(testcase, testClass)) {
                    cases.add(testCase(testcase));
                }
            }
        }
        return cases;
    }

    /**
     * Surefire names an ArchUnit test case after the simple name of the class that declares its parent: the
     * rules class, not the test class, for a skipped {@code ArchTests} field. Only the suite carries the test class.
     */
    private static boolean belongs(Element testcase, String testClass) {
        return isClass(suite(testcase), testClass) || isClass(testcase.getAttribute("classname"), testClass);
    }

    private static String suite(Element testcase) {
        return testcase.getParentNode() instanceof Element parent ? parent.getAttribute("name") : "";
    }

    private static boolean isClass(String name, String className) {
        return name.equals(className) || name.startsWith(className + "$");
    }

    private static TestCase testCase(Element testcase) {
        boolean skipped = false;
        int failures = 0;
        int errors = 0;
        List<String> messages = new ArrayList<>();
        for (Node child = testcase.getFirstChild(); child != null; child = child.getNextSibling()) {
            switch (child.getNodeName()) {
                case "skipped" -> skipped = true;
                case "failure" -> {
                    failures++;
                    messages.add(message((Element) child));
                }
                case "error" -> {
                    errors++;
                    messages.add(message((Element) child));
                }
                default -> {
                }
            }
        }
        return new TestCase(testcase.getAttribute("name"), skipped, failures, errors, List.copyOf(messages));
    }

    /** Gradle prefixes the message attribute with the exception type; Surefire does not. */
    private static String message(Element failure) {
        String type = failure.getAttribute("type");
        String message = failure.getAttribute("message");
        if (!type.isEmpty() && message.startsWith(type + ": ")) {
            message = message.substring(type.length() + 2);
        }
        String text = failure.getTextContent().strip();
        return message.isBlank() ? text : message + "\n" + text;
    }
}

record RuleClass(String name, Optional<Path> source) {

    static RuleClass find(Repo repo, String name, String command) {
        if (name == null) {
            throw new SetupException(command + " needs --rule <fully-qualified class>");
        }
        String path = name.replace('.', '/') + ".java";
        for (Module module : repo.modules()) {
            for (SourceSet set : SourceSet.values()) {
                Path file = module.dir().resolve(set.javaDir()).resolve(path);
                if (Files.isRegularFile(file)) {
                    return new RuleClass(name, Optional.of(file));
                }
            }
        }
        if (Catalog.entries().stream().anyMatch(entry -> entry.className().equals(name))) {
            return new RuleClass(name, Optional.empty());
        }
        throw new SetupException(name + " is neither a source file in this repository nor a Corral catalog class;"
                + " pass the fully-qualified class name");
    }
}

record Example(SourceSet set, String packageName, String simpleName, String content, Path file) {

    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);

    static Example parse(String tagged) {
        int colon = tagged.indexOf(':');
        String tag = colon < 0 ? tagged : tagged.substring(0, colon);
        SourceSet set = switch (tag) {
            case "main" -> SourceSet.MAIN;
            case "test" -> SourceSet.TEST;
            default -> throw new SetupException("an example is main:<file> or test:<file>, not '" + tagged + "'");
        };
        Path file = Path.of(tagged.substring(colon + 1));
        String fileName = String.valueOf(file.getFileName());
        if (!fileName.endsWith(".java") || !Files.isRegularFile(file)) {
            throw new SetupException("example " + tagged + " is not an existing .java file");
        }
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + ": " + e.getMessage());
        }
        Matcher declaration = PACKAGE.matcher(content);
        if (!declaration.find()) {
            throw new SetupException("example " + tagged + " has no package declaration");
        }
        return new Example(set, declaration.group(1), fileName.substring(0, fileName.length() - ".java".length()),
                content, file);
    }

    String path() {
        return packageName.replace('.', '/') + "/" + simpleName + ".java";
    }

    String location() {
        return "(" + simpleName + ".java:";
    }
}

final class Trial {

    static final String TEST_CLASS = "corralsetup.trial.CorralSetupTrialTest";
    static final String TEST_NAME = "CorralSetupTrialTest";
    private static final String STORE_CLASS = "io.github.milczekt1.corral.store.EmptyOmittingViolationStore";
    static final String STORE_DIR = "corral-setup-trial";

    record Outcome(BuildResult build, Map<Module, Map<String, List<String>>> stores, Map<Module, String> noStore,
            List<String> failures) {
    }

    private Trial() {
    }

    static List<Module> modules(Repo repo, List<String> values) {
        List<Module> withCode = repo.modulesWithCode();
        if (values.isEmpty()) {
            if (withCode.isEmpty()) {
                throw new SetupException("no module with main code to run the rule on");
            }
            return withCode;
        }
        Set<Module> chosen = new LinkedHashSet<>();
        for (String value : values) {
            for (String part : value.split(",")) {
                String name = part.strip();
                chosen.add(withCode.stream().filter(module -> module.name().equals(name)).findFirst()
                        .orElseThrow(() -> new SetupException("unknown module '" + name + "'; modules with code: "
                                + withCode.stream().map(Module::name).collect(Collectors.joining(", ")))));
            }
        }
        return List.copyOf(chosen);
    }

    static String testSource(RuleClass rule) {
        return "package " + TEST_CLASS.substring(0, TEST_CLASS.lastIndexOf('.')) + ";\n\n"
                + "import com.tngtech.archunit.junit.AnalyzeClasses;\n"
                + "import com.tngtech.archunit.junit.ArchTest;\n"
                + "import com.tngtech.archunit.junit.ArchTests;\n"
                + "import io.github.milczekt1.corral.scope.CurrentModuleLocations;\n\n"
                + "@AnalyzeClasses(locations = CurrentModuleLocations.class)\n"
                + "class " + TEST_NAME + " {\n\n"
                + "    @ArchTest\n    static final ArchTests rule = ArchTests.in(" + rule.name() + ".class);\n"
                + "}\n";
    }

    private static Map<String, String> throwawayStore(String storePath) {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("archunit.freeze.store.default.path", storePath);
        properties.put("archunit.freeze.store.default.allowStoreCreation", "true");
        properties.put("archunit.freeze.store.default.allowStoreUpdate", "true");
        properties.put("archunit.freeze.store", STORE_CLASS);
        return properties;
    }

    static Outcome run(Repo repo, List<Module> modules, RuleClass rule, Map<Module, List<Example>> examples) {
        String storePath = (repo.tool() == BuildTool.MAVEN ? "target/" : "build/") + STORE_DIR;
        Map<Module, Map<String, List<String>>> stores = new LinkedHashMap<>();
        Map<Module, String> noStore = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        BuildResult result;
        try {
            try (TemporaryFiles files = new TemporaryFiles(repo)) {
                for (Module module : modules) {
                    discard(repo, module, storePath);
                    files.write(module, SourceSet.TEST, TEST_CLASS.replace('.', '/') + ".java", testSource(rule));
                    for (Example example : examples.getOrDefault(module, List.of())) {
                        files.write(module, example.set(), example.path(), example.content());
                    }
                }
                result = Build.runTestsWithTemporaryFiles(repo, List.of(TEST_CLASS), throwawayStore(storePath));
            }
            for (Module module : modules) {
                List<Reports.Failure> own = Reports.failures(repo, module, TEST_CLASS);
                own.forEach(failure -> failures.add("failed: " + module.name() + " " + failure.firstLine()));
                Optional<Map<String, List<String>>> store = Store.violations(module.dir().resolve(storePath));
                if (store.isPresent()) {
                    stores.put(module, withoutTrialTest(store.get()));
                } else {
                    noStore.put(module, noStoreReason(repo, module, result, own));
                }
            }
        } finally {
            for (Module module : modules) {
                discard(repo, module, storePath);
            }
        }
        return new Outcome(result, stores, noStore, failures);
    }

    private static String noStoreReason(Repo repo, Module module, BuildResult result, List<Reports.Failure> own) {
        List<String> reasons = new ArrayList<>();
        if (Reports.read(repo, module, TEST_CLASS).isEmpty()) {
            reasons.add("the trial test did not run");
        } else {
            reasons.add(own.isEmpty() ? "the trial test wrote no store" : "failed: " + own.get(0).firstLine());
        }
        result.failure().ifPresent(reasons::add);
        return String.join("; ", reasons);
    }

    private static void discard(Repo repo, Module module, String storePath) {
        Reports.delete(repo, module, TEST_CLASS);
        Path store = module.dir().resolve(storePath);
        if (!Files.exists(store)) {
            return;
        }
        try {
            TemporaryFiles.deleteTree(store);
        } catch (IOException | UncheckedIOException e) {
            throw new SetupException("cannot delete " + repo.relative(store) + ": " + e.getMessage());
        }
    }

    private static Map<String, List<String>> withoutTrialTest(Map<String, List<String>> stored) {
        Map<String, List<String>> kept = new TreeMap<>();
        stored.forEach((id, lines) -> kept.put(id,
                lines.stream().filter(line -> !line.contains("(" + TEST_NAME + ".java:")).toList()));
        return kept;
    }
}

final class RuleDryRun {

    private static final int HIT_LINES = 10;

    private RuleDryRun() {
    }

    static int run(Args args, PrintStream out) {
        Marker.refuseLeftovers(args.repo());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        RuleClass rule = RuleClass.find(repo, args.option("rule"), args.command());
        List<Module> modules = Trial.modules(repo, args.options("modules"));
        Trial.Outcome outcome = Trial.run(repo, modules, rule, Map.of());
        String ownLocation = rule.source().isPresent() ? "(" + simpleName(rule) + ".java:" : null;
        for (Module module : modules) {
            Map<String, List<String>> store = outcome.stores().get(module);
            if (store == null) {
                continue;
            }
            store.forEach((id, lines) -> {
                out.println("hits: " + module.name() + " " + id + "=" + lines.size());
                List<String> others = lines.stream()
                        .filter(line -> ownLocation == null || !line.contains(ownLocation)).toList();
                others.stream().limit(HIT_LINES)
                        .forEach(line -> out.println("hit: " + module.name() + " " + id + " " + line));
                lines.stream().filter(line -> ownLocation != null && line.contains(ownLocation))
                        .forEach(line -> out.println("self-hit: " + module.name() + " " + id + " " + line));
            });
        }
        outcome.failures().forEach(out::println);
        outcome.noStore().forEach((module, reason) -> out.println("no-store: " + module.name() + " (" + reason + ")"));
        out.println("log: " + outcome.build().log());
        return outcome.failures().isEmpty() && outcome.noStore().isEmpty() ? 0 : 1;
    }

    private static String simpleName(RuleClass rule) {
        return rule.name().substring(rule.name().lastIndexOf('.') + 1);
    }
}

final class Prove {

    private static final int RECORDED_LINES = 10;

    private Prove() {
    }

    static int run(Args args, PrintStream out) {
        Marker.refuseLeftovers(args.repo());
        String id = required(args, "id");
        String moduleName = required(args, "module");
        if (args.options("flag").size() != 1) {
            throw new SetupException(args.command() + " needs exactly one --flag main|test:<file>");
        }
        if (args.options("ignore").isEmpty()) {
            throw new SetupException(args.command() + " needs at least one --ignore main|test:<file>");
        }
        Repo repo = Repo.load(args.repo(), args.option("build"));
        RuleClass rule = RuleClass.find(repo, args.option("rule"), args.command());
        if (rule.source().isPresent() && id.startsWith("corral.")) {
            throw new SetupException("--id " + id + ": a team rule's id never uses Corral's namespace; give it the"
                    + " team's prefix");
        }
        List<Module> chosen = Trial.modules(repo, List.of(moduleName));
        if (chosen.size() != 1) {
            throw new SetupException(args.command() + " takes exactly one --module, not '" + moduleName + "'");
        }
        Module module = chosen.get(0);
        Example flag = Example.parse(args.options("flag").get(0));
        List<Example> ignored = args.options("ignore").stream().map(Example::parse).toList();
        List<Example> all = new ArrayList<>();
        all.add(flag);
        all.addAll(ignored);
        refuseSharedNames(all);
        refuseFilesInRepository(repo, all);
        refuseExistingClasses(repo, module, all);

        Trial.Outcome outcome = Trial.run(repo, chosen, rule, Map.of(module, all));
        List<String> reasons = new ArrayList<>();
        Map<String, List<String>> store = outcome.stores().get(module);
        List<String> recorded = List.of();
        String flagged = null;
        outcome.failures().forEach(failure -> reasons.add("the trial test failed: "
                + failure.substring(("failed: " + module.name() + " ").length())));
        if (store == null) {
            if (outcome.failures().isEmpty()) {
                reasons.add("the trial test did not run (" + outcome.noStore().get(module) + ")");
            }
        } else {
            recorded = store.getOrDefault(id, List.of());
            if (!store.containsKey(id)) {
                reasons.add("no store entry for " + id + "; recorded: "
                        + (store.isEmpty() ? "none" : String.join(", ", store.keySet())));
            }
            flagged = firstWith(recorded, flag);
            if (flagged == null) {
                reasons.add(flag.simpleName() + ".java (must flag) was not reported under " + id);
            }
            for (Example example : ignored) {
                String hit = firstWith(recorded, example);
                if (hit != null) {
                    reasons.add(example.simpleName() + ".java (must ignore) was reported: " + hit);
                }
            }
        }
        if (reasons.isEmpty()) {
            out.println("proof: PASS " + id + " in " + module.name());
            out.println("flagged: " + flag.simpleName() + ".java " + flagged);
        } else {
            out.println("proof: FAIL " + id + " in " + module.name());
            reasons.forEach(reason -> out.println("reason: " + reason));
            recorded.stream().limit(RECORDED_LINES).forEach(line -> out.println("recorded: " + line));
        }
        out.println("log: " + outcome.build().log());
        return reasons.isEmpty() ? 0 : 1;
    }

    private static String required(Args args, String name) {
        String value = args.option(name);
        if (value == null) {
            throw new SetupException(args.command() + " needs --" + name);
        }
        return value;
    }

    private static String firstWith(List<String> lines, Example example) {
        return lines.stream().filter(line -> line.contains(example.location())).findFirst().orElse(null);
    }

    private static void refuseSharedNames(List<Example> examples) {
        Set<String> names = new LinkedHashSet<>();
        for (Example example : examples) {
            if (example.simpleName().equals(Trial.TEST_NAME)) {
                throw new SetupException("example " + Trial.TEST_NAME + ".java has the name of the trial test, whose"
                        + " lines the proof drops, so rename the example");
            }
            if (!names.add(example.simpleName())) {
                throw new SetupException("two examples are named " + example.simpleName()
                        + ".java; the report finds an example by its file name, so give each its own");
            }
        }
    }

    private static void refuseFilesInRepository(Repo repo, List<Example> examples) {
        try {
            Path root = repo.root().toRealPath();
            for (Example example : examples) {
                Path file = example.file().toRealPath();
                if (file.startsWith(root)) {
                    throw new SetupException("example " + root.relativize(file).toString().replace('\\', '/')
                            + " is inside the repository, where it could be committed or frozen; write the examples"
                            + " to a directory outside it");
                }
            }
        } catch (IOException e) {
            throw new SetupException("cannot resolve an example's path: " + e.getMessage());
        }
    }

    private static void refuseExistingClasses(Repo repo, Module module, List<Example> examples) {
        for (Example example : examples) {
            for (SourceSet set : SourceSet.values()) {
                Path sources = module.dir().resolve(set.javaDir());
                if (!Files.isDirectory(sources)) {
                    continue;
                }
                try (Stream<Path> files = Files.walk(sources)) {
                    Optional<Path> same = files.filter(file -> file.getFileName().toString()
                            .equals(example.simpleName() + ".java")).findFirst();
                    if (same.isPresent()) {
                        throw new SetupException("example " + example.simpleName() + ".java has the name of "
                                + repo.relative(same.get()) + "; the report would count that class as the example,"
                                + " so rename the example");
                    }
                } catch (IOException | UncheckedIOException e) {
                    throw new SetupException("cannot read " + repo.relative(sources) + ": " + e.getMessage());
                }
            }
        }
    }
}

final class Seed {

    /** Seed's lines after its {@code store:} lines; a problem makes seed exit 1, a frozen entry or a note does not. */
    private static final class Report {

        private final List<String> frozen = new ArrayList<>();
        private final List<String> notes = new ArrayList<>();
        private final List<String> problems = new ArrayList<>();

        void frozen(String line) {
            frozen.add(line);
        }

        void note(String line) {
            notes.add(line);
        }

        void problem(String line) {
            problems.add(line);
        }

        boolean failed() {
            return !problems.isEmpty();
        }

        void print(PrintStream out) {
            frozen.forEach(out::println);
            notes.forEach(out::println);
            problems.forEach(out::println);
        }
    }

    private Seed() {
    }

    static int run(Args args, PrintStream out) {
        String ruleId = args.option("rule-id");
        if (ruleId == null && !args.options("modules").isEmpty()) {
            throw new SetupException("--modules needs --rule-id <id>");
        }
        Marker.refuseLeftovers(args.repo());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        List<Module> wiring = ruleId == null ? List.of() : Trial.modules(repo, args.options("modules"));
        List<ArchitectureTest> tests = Wiring.find(repo);
        if (tests.isEmpty()) {
            throw new SetupException("no Corral architecture test found; run configure first");
        }
        for (ArchitectureTest test : tests) {
            Reports.delete(repo, test.module(), test.className());
        }
        Map<Module, Map<Path, StoreState>> before = new LinkedHashMap<>();
        for (Module module : repo.modules()) {
            before.put(module, FreezeStores.snapshot(repo, module));
        }
        ClasspathQuery query = Build.runTestsAndQuery(repo,
                tests.stream().map(ArchitectureTest::className).distinct().toList(),
                Map.of("archunit.freeze.store.default.allowStoreCreation", "true"));
        BuildResult result = query.result();
        EffectiveConfigs configs = EffectiveConfigs.of(query);
        Report report = new Report();
        result.failure().ifPresent(failure -> report.problem("failed: " + failure));
        Set<Module> seen = new LinkedHashSet<>();
        for (ArchitectureTest test : tests) {
            Module module = test.module();
            if (seen.add(module)) {
                seed(repo, module, tests, configs, before.getOrDefault(module, Map.of()), out, report);
            }
            Reports.notRun(repo, test).ifPresentOrElse(
                    reason -> report.problem("not-run: " + module.name() + " " + test.className()
                            + " (" + reason + ")"),
                    () -> Reports.failures(repo, module, test.className()).forEach(failure -> report.problem(
                            "failed: " + module.name() + " " + failure.testName() + ": "
                                    + failure.message().lines().findFirst().orElse("").strip())));
        }
        for (Module module : repo.modulesWithCode()) {
            if (!seen.contains(module)) {
                report.problem("no-test: " + module.name());
            }
        }
        report.print(out);
        boolean ruleConfirmed = ruleId == null || confirmRule(repo, ruleId, wiring, configs, out);
        out.println("log: " + result.log());
        return !report.failed() && ruleConfirmed ? 0 : 1;
    }

    private static boolean confirmRule(Repo repo, String ruleId, List<Module> wiring, EffectiveConfigs configs,
            PrintStream out) {
        boolean confirmed = true;
        for (Module module : repo.modulesWithCode()) {
            Integer count;
            try {
                count = Store.count(configs.of(module).storeDir()).map(store -> store.get(ruleId)).orElse(null);
            } catch (SetupException e) {
                count = null;
            }
            if (wiring.contains(module) && count != null) {
                out.println("rule: " + module.name() + " " + ruleId + "=" + count);
            } else if (wiring.contains(module)) {
                out.println("missing: " + module.name() + " " + ruleId);
                confirmed = false;
            } else if (count != null) {
                out.println("unexpected: " + module.name() + " " + ruleId);
                confirmed = false;
            }
        }
        return confirmed;
    }

    private static void seed(Repo repo, Module module, List<ArchitectureTest> tests, EffectiveConfigs configs,
            Map<Path, StoreState> before, PrintStream out, Report report) {
        EffectiveConfig config;
        try {
            config = configs.of(module);
        } catch (SetupException e) {
            report.problem("failed: " + e.getMessage());
            return;
        }
        Optional<Map<String, Integer>> store = Store.count(config.storeDir());
        Set<Path> others = configs.storesOfOthers(repo, module, new ArrayList<>());
        others.remove(config.storeDir());
        Map<Path, StoreState> mine = new TreeMap<>(before);
        mine.keySet().removeAll(others);
        mine.keySet().removeIf(config::buildCopy);
        Map<Path, StoreState> after = new TreeMap<>(FreezeStores.snapshot(repo, module));
        after.keySet().removeAll(others);
        after.keySet().removeIf(config::buildCopy);
        if (store.isPresent()) {
            after.putIfAbsent(config.storeDir(), FreezeStores.state(config.storeDir()));
            if (!before.containsKey(config.storeDir()) && !FreezeStores.scanned(repo, module, config.storeDir())) {
                report.note("unscanned: " + module.name() + " " + repo.relative(config.storeDir()) + " (seed did not"
                        + " see it before the run, so frozen: lists every entry with debt)");
            }
        }
        changes(repo, module, mine, after, report);
        if (store.isEmpty()) {
            report.problem("no-store: " + module.name() + " (no stored.rules in " + repo.relative(config.storeDir())
                    + ")");
            return;
        }
        out.println("store: " + module.name() + " " + repo.relative(config.storeDir()) + " (" + store.get().size()
                + " rules)");
        Set<String> wired = Wiring.liveIds(tests, module, Catalog.entries());
        Map<String, String> corralSettings = CorralSettings.read(module);
        for (String id : wired) {
            if (!store.get().containsKey(id) && !corralSettings.containsKey(CorralSettings.EXCLUDE_PREFIX + id)) {
                report.problem("missing: " + module.name() + " " + id);
            }
        }
    }

    /** A new entry whose key another store of the module held before the run is a re-freeze. */
    private static void changes(Repo repo, Module module, Map<Path, StoreState> before, Map<Path, StoreState> after,
            Report report) {
        Set<Path> dirs = new TreeSet<>(before.keySet());
        dirs.addAll(after.keySet());
        for (Path dir : dirs) {
            StoreState then = before.get(dir);
            StoreState now = after.get(dir);
            Map<String, List<String>> previous = then == null ? Map.of() : then.entries();
            Map<String, List<String>> current = now == null ? Map.of() : now.entries();
            current.forEach((key, lines) -> {
                boolean added = !previous.containsKey(key);
                Optional<Path> elsewhere = added ? before.entrySet().stream()
                        .filter(other -> !other.getKey().equals(dir) && other.getValue().entries().containsKey(key))
                        .map(Map.Entry::getKey).findFirst() : Optional.empty();
                boolean changed = added ? !lines.isEmpty() : !lines.equals(previous.get(key));
                if (elsewhere.isPresent()) {
                    report.problem("refrozen: " + module.name() + " " + key + "=" + lines.size()
                            + " (already recorded in " + repo.relative(elsewhere.get()) + ")");
                } else if (changed) {
                    report.frozen("frozen: " + module.name() + " " + key + "=" + lines.size());
                }
            });
            if (then == null) {
                continue;
            }
            if (now != null && !then.index().equals(now.index())
                    && then.index().lines().anyMatch(line -> line.startsWith("#"))) {
                report.note("rewritten: " + module.name() + " " + repo.relative(dir.resolve(FreezeStores.INDEX))
                        + " (sorted by rule, date header dropped)");
            }
            for (String file : then.files()) {
                if (now == null || !now.files().contains(file)) {
                    report.note("deleted: " + module.name() + " " + repo.relative(dir.resolve(file))
                            + (now == null ? " (its store was removed)" : " (no violations)"));
                }
            }
        }
    }
}

final class Clean {

    private static final Set<String> OUTPUT_DIRECTORIES = Set.of("target", "build");
    private static final String DRY_RUN_STORE_BEFORE_0_7_4 = "corral-setup-dry-run";
    private static final List<String> THROWAWAY_STORES = List.of(Trial.STORE_DIR, DRY_RUN_STORE_BEFORE_0_7_4);

    private Clean() {
    }

    static void run(Path repo, PrintStream out) {
        Path root = repo.toAbsolutePath().normalize();
        deleteUpgradeProof(root);
        for (Path file : Marker.find(root)) {
            String relative = root.relativize(file).toString().replace('\\', '/');
            try {
                Files.delete(file);
                deleteCompiled(root, file);
            } catch (IOException | UncheckedIOException e) {
                throw new SetupException("cannot delete " + relative + ": " + e.getMessage());
            }
            out.println("deleted: " + relative);
        }
        for (Path store : throwawayStores(root)) {
            String relative = root.relativize(store).toString().replace('\\', '/');
            try {
                TemporaryFiles.deleteTree(store);
            } catch (IOException | UncheckedIOException e) {
                throw new SetupException("cannot delete " + relative + ": " + e.getMessage());
            }
            out.println("deleted: " + relative);
        }
    }

    private static void deleteUpgradeProof(Path root) {
        Path gitDir;
        try {
            gitDir = RepoGit.gitDir(RepoGit.topLevel(root));
        } catch (SetupException notInGit) {
            return;
        }
        UpgradeProof.delete(gitDir);
    }

    private static List<Path> throwawayStores(Path root) {
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (dir.equals(root)) {
                        return FileVisitResult.CONTINUE;
                    }
                    String name = dir.getFileName().toString();
                    if (OUTPUT_DIRECTORIES.contains(name)) {
                        THROWAWAY_STORES.stream().map(dir::resolve).filter(Files::isDirectory).forEach(found::add);
                    }
                    return Marker.SKIPPED_DIRECTORIES.contains(name) ? FileVisitResult.SKIP_SUBTREE
                            : FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new SetupException("cannot scan " + root + ": " + e.getMessage());
        }
        Collections.sort(found);
        return found;
    }

    private static void deleteCompiled(Path root, Path file) throws IOException {
        Path relative = root.relativize(file);
        for (int i = relative.getNameCount() - 4; i >= 0; i--) {
            for (SourceSet set : SourceSet.values()) {
                if (relative.subpath(i, i + 3).equals(Path.of(set.javaDir()))) {
                    Path moduleDir = i == 0 ? root : root.resolve(relative.subpath(0, i));
                    Path sourceRoot = moduleDir.resolve(set.javaDir());
                    TemporaryFiles.deleteCompiled(moduleDir, set, sourceRoot.relativize(file).toString());
                    TemporaryFiles.deleteEmptyDirectories(file.getParent(), sourceRoot);
                    return;
                }
            }
        }
    }
}

record StoreSnapshot(Path dir, Map<String, byte[]> files) {

    static StoreSnapshot of(Path dir) {
        Map<String, byte[]> files = new TreeMap<>();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> entries = Files.list(dir)) {
                for (Path file : (Iterable<Path>) entries.filter(Files::isRegularFile)::iterator) {
                    files.put(file.getFileName().toString(), Files.readAllBytes(file));
                }
            } catch (IOException e) {
                throw new SetupException("cannot read the freeze store " + dir + ": " + e.getMessage());
            }
        }
        return new StoreSnapshot(dir, files);
    }

    /** HEAD's store in {@code dir}; empty when HEAD has no stored.rules there, whatever the working tree holds. */
    static StoreSnapshot atHead(Path top, Path dir) {
        String prefix = RepoGit.relative(top, dir);
        prefix = prefix.equals(".") ? "" : prefix + "/";
        Map<String, byte[]> files = new TreeMap<>();
        byte[] index = RepoGit.showAtHead(top, prefix + FreezeStores.INDEX);
        if (index != null) {
            files.put(FreezeStores.INDEX, index);
            for (String name : new StoreSnapshot(dir, files).index().values()) {
                byte[] content = RepoGit.showAtHead(top, prefix + name);
                if (content != null) {
                    files.put(name, content);
                }
            }
        }
        return new StoreSnapshot(dir, files);
    }

    Map<String, String> index() {
        byte[] stored = files.get(FreezeStores.INDEX);
        return stored == null ? new TreeMap<>() : parseIndex(new String(stored, StandardCharsets.ISO_8859_1));
    }

    /** Each key of a stored.rules text with its value stripped. */
    static Map<String, String> parseIndex(String text) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(text));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, String> index = new TreeMap<>();
        properties.forEach((key, value) -> index.put((String) key, ((String) value).strip()));
        return index;
    }

    boolean sameBytes(StoreSnapshot other) {
        if (!files.keySet().equals(other.files.keySet())) {
            return false;
        }
        return files.entrySet().stream()
                .allMatch(entry -> Arrays.equals(entry.getValue(), other.files.get(entry.getKey())));
    }

    int violationCount(String key) {
        byte[] content = files.get(index().get(key));
        return content == null ? 0 : Violations.split(new String(content, StandardCharsets.UTF_8)).size();
    }

    /** Every key of the index with its violations; a key whose file is missing has none. */
    Map<String, List<String>> violations() {
        Map<String, List<String>> violations = new TreeMap<>();
        index().forEach((key, file) -> {
            byte[] content = files.get(file);
            violations.put(key, content == null ? List.of()
                    : Violations.split(new String(content, StandardCharsets.UTF_8)));
        });
        return violations;
    }
}

enum ChangeKind { UNCHANGED, REFROZEN, SEEDED, REMOVED, UNWIRED }

record RuleChange(String id, ChangeKind kind, int before, int after) { }

final class StoreChanges {

    private static final Pattern LINE_NUMBER = Pattern.compile(":\\d+\\)");
    private static final Pattern INDEX = Pattern.compile("\\$\\d+");

    private StoreChanges() { }

    static List<RuleChange> of(StoreSnapshot before, StoreSnapshot after, Set<String> retired,
            Set<String> wiredLive, Set<String> excluded) {
        Map<String, List<String>> inBefore = before.violations();
        Map<String, List<String>> inAfter = after.violations();
        Set<String> keys = new TreeSet<>(inBefore.keySet());
        keys.addAll(inAfter.keySet());
        List<RuleChange> changes = new ArrayList<>();
        for (String key : keys) {
            List<String> was = inBefore.getOrDefault(key, List.of());
            List<String> now = inAfter.getOrDefault(key, List.of());
            ChangeKind kind;
            if (inBefore.containsKey(key) && retired.contains(key)) {
                kind = ChangeKind.REMOVED;
            } else if (!inBefore.containsKey(key)) {
                kind = ChangeKind.SEEDED;
            } else if (!multiset(was).equals(multiset(now))) {
                kind = ChangeKind.REFROZEN;
            } else if (key.startsWith("corral.") && !wiredLive.contains(key) && !excluded.contains(key)) {
                kind = ChangeKind.UNWIRED;
            } else {
                kind = ChangeKind.UNCHANGED;
            }
            changes.add(new RuleChange(key, kind, was.size(), now.size()));
        }
        return changes;
    }

    static String normalize(String violation) {
        String withoutLines = LINE_NUMBER.matcher(violation).replaceAll(")");
        return INDEX.matcher(withoutLines).replaceAll(Matcher.quoteReplacement("$"));
    }

    static Map<String, Long> multiset(List<String> violations) {
        return violations.stream().map(StoreChanges::normalize)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }
}

final class StoreRewrite {

    private StoreRewrite() { }

    static void apply(StoreSnapshot before, List<RuleChange> changes) {
        Path dir = before.dir();
        Map<String, String> was = before.index();
        Set<String> seeded = idsOf(changes, ChangeKind.SEEDED);
        Set<String> removed = idsOf(changes, ChangeKind.REMOVED);
        Set<String> keptFiles = new TreeSet<>();
        was.forEach((key, file) -> {
            if (!removed.contains(key)) {
                keptFiles.add(file);
            }
        });
        try {
            for (RuleChange change : changes) {
                String file = was.get(change.id());
                switch (change.kind()) {
                    case UNCHANGED, UNWIRED -> {
                        byte[] old = file == null ? null : before.files().get(file);
                        if (old != null) {
                            Files.write(dir.resolve(file), old);
                        } else if (file != null) {
                            Files.deleteIfExists(dir.resolve(file));
                        }
                    }
                    case REMOVED -> {
                        if (file != null && !keptFiles.contains(file)) {
                            Files.deleteIfExists(dir.resolve(file));
                        }
                    }
                    case SEEDED, REFROZEN -> { }
                }
            }
            Path indexFile = dir.resolve(FreezeStores.INDEX);
            byte[] after = Files.isRegularFile(indexFile) ? Files.readAllBytes(indexFile) : new byte[0];
            byte[] result = index(before.files().getOrDefault(FreezeStores.INDEX, new byte[0]), after, seeded, removed);
            if (result.length > 0 || before.files().containsKey(FreezeStores.INDEX)) {
                Files.write(indexFile, result);
            } else {
                Files.deleteIfExists(indexFile);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Set<String> idsOf(List<RuleChange> changes, ChangeKind kind) {
        return changes.stream().filter(change -> change.kind() == kind).map(RuleChange::id)
                .collect(Collectors.toSet());
    }

    static byte[] index(byte[] before, byte[] after, Set<String> seeded, Set<String> removed) {
        if (seeded.isEmpty() && removed.isEmpty()) {
            return before;
        }
        String old = new String(before, StandardCharsets.ISO_8859_1);
        String separator = old.contains("\r\n") ? "\r\n" : "\n";
        List<String> kept = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (String line : old.lines().toList()) {
            String key = keyOf(line);
            if (key == null || !removed.contains(key)) {
                kept.add(line);
                keys.add(key);
            }
        }
        List<String> present = keys.stream().filter(Objects::nonNull).toList();
        boolean sorted = present.equals(present.stream().sorted().toList());
        Map<String, String> added = new TreeMap<>();
        for (String line : new String(after, StandardCharsets.ISO_8859_1).lines().toList()) {
            String key = keyOf(line);
            if (key != null && seeded.contains(key)) {
                added.put(key, line);
            }
        }
        for (Map.Entry<String, String> entry : added.entrySet()) {
            int at = kept.size();
            if (sorted) {
                for (int i = 0; i < kept.size(); i++) {
                    if (keys.get(i) != null && keys.get(i).compareTo(entry.getKey()) > 0) {
                        at = i;
                        break;
                    }
                }
            }
            kept.add(at, entry.getValue());
            keys.add(at, entry.getKey());
        }
        return kept.isEmpty() ? new byte[0]
                : (String.join(separator, kept) + separator).getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Tries every snapshot, then throws for the first that could not be put back, with the others suppressed. */
    static void restoreAll(Collection<StoreSnapshot> snapshots) {
        SetupException first = null;
        for (StoreSnapshot snapshot : snapshots) {
            try {
                restore(snapshot);
            } catch (RuntimeException e) {
                SetupException failure = new SetupException("cannot put back the freeze store " + snapshot.dir() + ": "
                        + e.getMessage() + "; run upgrade again for the command that puts it back");
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }

    static void restore(StoreSnapshot snapshot) {
        try {
            Files.createDirectories(snapshot.dir());
            try (Stream<Path> entries = Files.list(snapshot.dir())) {
                for (Path file : (Iterable<Path>) entries.filter(Files::isRegularFile)::iterator) {
                    if (!snapshot.files().containsKey(file.getFileName().toString())) {
                        Files.delete(file);
                    }
                }
            }
            for (Map.Entry<String, byte[]> entry : snapshot.files().entrySet()) {
                Files.write(snapshot.dir().resolve(entry.getKey()), entry.getValue());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String keyOf(String line) {
        return StoreSnapshot.parseIndex(line).keySet().stream().findFirst().orElse(null);
    }
}

record ChangedFile(String path, String before, String after) { }

final class RepoGit {

    private static final int GIT_TIMEOUT_SECONDS = 30;
    private static final List<String> REPOSITORY_OVERRIDES = List.of("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE");

    private RepoGit() {
    }

    private record Output(int exitCode, byte[] bytes, String error) {

        String text() {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    static Path topLevel(Path dir) {
        if (!Files.isDirectory(dir)) {
            throw notInGit(dir);
        }
        Output output = git(dir, "rev-parse", "--show-toplevel");
        if (output.exitCode() == 0) {
            return Path.of(output.text().strip());
        }
        throw output.error().contains("not a git repository") ? notInGit(dir)
                : failed(dir, output, "rev-parse", "--show-toplevel");
    }

    static String head(Path top) {
        return required(top, "rev-parse", "HEAD").strip();
    }

    static Path gitDir(Path top) {
        return Path.of(required(top, "rev-parse", "--absolute-git-dir").strip());
    }

    /** {@code path} relative to {@code top}, with symbolic links resolved and {@code .} for the top level itself. */
    static String relative(Path top, Path path) {
        String relative = Configure.realTarget(top)
                .relativize(Configure.realTarget(path.toAbsolutePath().normalize())).toString().replace('\\', '/');
        return relative.isEmpty() ? "." : relative;
    }

    static List<String> changedPaths(Path top) {
        Set<String> paths = new LinkedHashSet<>();
        String[] fields = required(top, "status", "--porcelain=v1", "-z", "--untracked-files=all").split("\0");
        for (int i = 0; i < fields.length; i++) {
            String entry = fields[i];
            if (entry.length() < 4) {
                continue;
            }
            paths.add(entry.substring(3));
            if ((entry.charAt(0) == 'R' || entry.charAt(0) == 'C' || entry.charAt(1) == 'R' || entry.charAt(1) == 'C')
                    && i + 1 < fields.length) {
                paths.add(fields[++i]);
            }
        }
        return List.copyOf(paths);
    }

    static List<ChangedFile> changedFiles(Path top) {
        List<ChangedFile> files = new ArrayList<>();
        for (String path : changedPaths(top)) {
            Output before = git(top, "show", "HEAD:" + path);
            Path file = top.resolve(path);
            files.add(new ChangedFile(path, before.exitCode() == 0 ? before.text() : null,
                    Files.isRegularFile(file) ? ModuleScan.read(file) : null));
        }
        return files;
    }

    /** The paths that are a stored.rules, or a file one names, in HEAD or the working tree. */
    static List<String> storeFiles(Path top, List<String> paths) {
        Map<String, Set<String>> namesByDir = new HashMap<>();
        List<String> stores = new ArrayList<>();
        for (String path : paths) {
            int slash = path.lastIndexOf('/');
            Set<String> names = namesByDir.computeIfAbsent(path.substring(0, slash + 1), dir -> storeNames(top, dir));
            if (names.contains(path.substring(slash + 1))) {
                stores.add(path);
            }
        }
        return stores;
    }

    /** The directories of every stored.rules that HEAD tracks. */
    static Set<Path> storeDirsAtHead(Path top) {
        Set<Path> dirs = new TreeSet<>();
        for (String path : required(top, "ls-tree", "-r", "-z", "--name-only", "HEAD").split("\0")) {
            if (path.equals(FreezeStores.INDEX) || path.endsWith("/" + FreezeStores.INDEX)) {
                dirs.add(top.resolve(path).getParent().normalize());
            }
        }
        return dirs;
    }

    /**
     * The bytes of {@code path} in HEAD as a checkout writes them, with line-ending conversion such as
     * {@code core.autocrlf} applied, so they compare byte for byte with the working tree; null when git cannot show
     * them, whether HEAD lacks the file or git failed.
     */
    static byte[] showAtHead(Path top, String path) {
        Output output = git(top, "cat-file", "--filters", "HEAD:" + path);
        return output.exitCode() == 0 ? output.bytes() : null;
    }

    /**
     * Old class name to new for each .java or .kt file git's rename detection pairs between HEAD and the working tree,
     * untracked files included; the person's index is left as it is.
     */
    static Map<String, String> classRenames(Path top) {
        Map<String, String> renames = new TreeMap<>();
        sourceRenames(top).forEach((newPath, oldPath) -> {
            byte[] before = showAtHead(top, oldPath);
            String oldName = className(oldPath, before == null ? "" : new String(before, StandardCharsets.UTF_8));
            String newName = className(newPath, ModuleScan.read(top.resolve(newPath)));
            String other = oldName.equals(newName) ? null : renames.putIfAbsent(oldName, newName);
            if (other != null && !other.equals(newName)) {
                Set<String> both = new TreeSet<>(List.of(other, newName));
                throw new SetupException(oldName + " was renamed to both " + String.join(" and ", both)
                        + "; rename one of them in a separate paydown");
            }
        });
        return renames;
    }

    /** New path to HEAD's path for each .java or .kt file git's rename detection pairs, as {@link #classRenames}. */
    static Map<String, String> sourceRenames(Path top) {
        if (changedPaths(top).stream().noneMatch(path -> isSource(path) && deletedSinceHead(top, path))) {
            return Map.of();
        }
        Path index = null;
        try {
            index = Files.createTempFile("corral-renames-", ".index").toAbsolutePath();
            required(top, index, "read-tree", "HEAD");
            required(top, index, "add", "-A");
            String[] fields = required(top, index, "diff", "--cached", "-M", "--name-status", "-z", "HEAD").split("\0");
            Map<String, String> renames = new LinkedHashMap<>();
            for (int i = 0; i < fields.length; ) {
                String status = fields[i];
                if (status.startsWith("R") && i + 2 < fields.length && isSource(fields[i + 1])
                        && isSource(fields[i + 2])) {
                    renames.put(fields[i + 2], fields[i + 1]);
                }
                i += status.startsWith("R") || status.startsWith("C") ? 3 : 2;
            }
            return renames;
        } catch (IOException e) {
            throw new SetupException("cannot create a temporary git index: " + e.getMessage());
        } finally {
            deleteQuietly(index);
        }
    }

    static boolean isSource(String path) {
        return path.endsWith(".java") || path.endsWith(".kt");
    }

    private static boolean deletedSinceHead(Path top, String path) {
        return !Files.exists(top.resolve(path)) && git(top, "cat-file", "-e", "HEAD:" + path).exitCode() == 0;
    }

    static String simpleName(String path) {
        String file = path.substring(path.lastIndexOf('/') + 1);
        return file.substring(0, file.lastIndexOf('.'));
    }

    private static String className(String path, String source) {
        String simpleName = simpleName(path);
        Matcher declaration = Detect.PACKAGE.matcher(source);
        return declaration.find() ? declaration.group(1) + "." + simpleName : simpleName;
    }

    static boolean ignored(Path top, String path) {
        return git(top, "check-ignore", "-q", "--", path).exitCode() == 0;
    }

    static boolean knownToGit(Path top, String path) {
        return git(top, "ls-files", "--error-unmatch", "--", path).exitCode() == 0
                || git(top, "cat-file", "-e", "HEAD:" + path).exitCode() == 0;
    }

    /** Empty when {@code dir} holds no stored.rules in HEAD or the working tree. */
    private static Set<String> storeNames(Path top, String dir) {
        String index = dir + FreezeStores.INDEX;
        Set<String> names = new TreeSet<>();
        Output committed = git(top, "show", "HEAD:" + index);
        if (committed.exitCode() == 0) {
            names.add(FreezeStores.INDEX);
            names.addAll(StoreSnapshot.parseIndex(committed.text()).values());
        }
        Path current = top.resolve(index);
        if (Files.isRegularFile(current)) {
            names.add(FreezeStores.INDEX);
            names.addAll(StoreSnapshot.parseIndex(ModuleScan.read(current)).values());
        }
        return names;
    }

    private static String required(Path dir, String... arguments) {
        return required(dir, null, arguments);
    }

    private static String required(Path dir, Path indexFile, String... arguments) {
        Output output = git(dir, indexFile, arguments);
        if (output.exitCode() != 0) {
            throw failed(dir, output, arguments);
        }
        return output.text();
    }

    private static SetupException notInGit(Path dir) {
        return new SetupException(dir + " is not in a git repository; this command needs one");
    }

    private static SetupException failed(Path dir, Output output, String... arguments) {
        return new SetupException("git " + String.join(" ", arguments) + " failed in " + dir
                + (output.error().isEmpty() ? "" : ": " + output.error()));
    }

    private static Output git(Path dir, String... arguments) {
        return git(dir, null, arguments);
    }

    /** {@code indexFile}, when not null, is the index git reads and writes in place of the repository's own. */
    private static Output git(Path dir, Path indexFile, String... arguments) {
        List<String> command = new ArrayList<>(List.of("git", "-c", "core.quotePath=false"));
        command.addAll(List.of(arguments));
        Path output = null;
        Path errors = null;
        try {
            output = Files.createTempFile("corral-upgrade-git-", ".out");
            errors = Files.createTempFile("corral-upgrade-git-", ".err");
            ProcessBuilder builder = new ProcessBuilder(command).directory(dir.toFile())
                    .redirectOutput(output.toFile()).redirectError(errors.toFile());
            builder.environment().keySet().removeAll(REPOSITORY_OVERRIDES);
            if (indexFile != null) {
                builder.environment().put("GIT_INDEX_FILE", indexFile.toString());
            }
            Process process = builder.start();
            if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new SetupException("git " + String.join(" ", arguments) + " timed out in " + dir);
            }
            String error = new String(Files.readAllBytes(errors), StandardCharsets.UTF_8).lines().findFirst()
                    .orElse("").strip();
            return new Output(process.exitValue(), Files.readAllBytes(output), error);
        } catch (IOException e) {
            throw new SetupException("cannot run git in " + dir + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SetupException("interrupted while running git in " + dir);
        } finally {
            deleteQuietly(output);
            deleteQuietly(errors);
        }
    }

    private static void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }
}

final class ChangedStore {

    private ChangedStore() {
    }

    static Optional<String> refusal(Path top, List<String> changedPaths) {
        List<String> storePaths = RepoGit.storeFiles(top, changedPaths);
        return storePaths.isEmpty() ? Optional.empty()
                : Optional.of(refusal(top.toString(), storePaths, path -> RepoGit.knownToGit(top, path)));
    }

    static String refusal(String top, List<String> storePaths, Predicate<String> knownToGit) {
        Set<String> stores = new LinkedHashSet<>();
        for (String path : storePaths) {
            int slash = path.lastIndexOf('/');
            stores.add(slash < 0 ? FreezeStores.INDEX : path.substring(0, slash));
        }
        return String.join(", ", stores) + ": the freeze store changed since HEAD; if an upgrade was interrupted,"
                + " run: " + restoreCommands(top, storePaths, knownToGit);
    }

    /** The git commands that put {@code paths}, relative to {@code top}, back as HEAD has them. */
    static String restoreCommands(String top, List<String> paths, Predicate<String> knownToGit) {
        String git = "git -C " + quoted(top);
        Map<Boolean, List<String>> byKnown = paths.stream().collect(Collectors.partitioningBy(knownToGit));
        List<String> commands = new ArrayList<>();
        if (!byKnown.get(true).isEmpty()) {
            commands.add(git + " restore --staged --worktree -- " + quoted(byKnown.get(true)));
        }
        if (!byKnown.get(false).isEmpty()) {
            commands.add(git + " clean -fq -- " + quoted(byKnown.get(false)));
        }
        return String.join("; ", commands);
    }

    private static String quoted(Collection<String> paths) {
        return paths.stream().map(ChangedStore::quoted).collect(Collectors.joining(" "));
    }

    private static String quoted(String text) {
        return "'" + text.replace("'", "'\\''") + "'";
    }
}

record UpgradeProof(String head, String root, String build, Set<String> fromVersions,
        Map<String, String> archunitByModule) {

    private static final String FILE = "corral-upgrade";
    private static final String ARCHUNIT = "archunit.";

    static Optional<UpgradeProof> read(Path gitDir) {
        Path file = gitDir.resolve(FILE);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        Map<String, String> fields = new HashMap<>();
        Set<String> from = new TreeSet<>();
        Map<String, String> archunit = new TreeMap<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int equals = line.indexOf('=');
                if (equals < 0) {
                    continue;
                }
                String key = line.substring(0, equals);
                String value = line.substring(equals + 1);
                if (key.equals("from")) {
                    Arrays.stream(value.split(",")).filter(version -> !version.isBlank()).forEach(from::add);
                } else if (key.startsWith(ARCHUNIT)) {
                    archunit.put(key.substring(ARCHUNIT.length()), value);
                } else {
                    fields.put(key, value);
                }
            }
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + ": " + e.getMessage());
        }
        if (!fields.keySet().containsAll(List.of("head", "root", "build"))) {
            return Optional.empty();
        }
        return Optional.of(new UpgradeProof(fields.get("head"), fields.get("root"), fields.get("build"), from,
                archunit));
    }

    void write(Path gitDir) {
        List<String> lines = new ArrayList<>();
        lines.add("head=" + head);
        lines.add("root=" + root);
        lines.add("build=" + build);
        lines.add("from=" + String.join(",", new TreeSet<>(fromVersions)));
        new TreeMap<>(archunitByModule).forEach((module, version) -> lines.add(ARCHUNIT + module + "=" + version));
        try {
            Files.write(gitDir.resolve(FILE), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot write " + gitDir.resolve(FILE) + ": " + e.getMessage());
        }
    }

    static void delete(Path gitDir) {
        try {
            Files.deleteIfExists(gitDir.resolve(FILE));
        } catch (IOException e) {
            throw new SetupException("cannot delete " + gitDir.resolve(FILE) + ": " + e.getMessage());
        }
    }
}

final class UpgradeVersions {

    private UpgradeVersions() {
    }

    static Optional<String> refusal(Map<String, String> corralByModule, String pluginVersion) {
        for (Map.Entry<String, String> entry : new TreeMap<>(corralByModule).entrySet()) {
            if (Versions.below(pluginVersion, entry.getValue())) {
                return Optional.of("Corral " + entry.getValue() + " in " + entry.getKey()
                        + " is newer than this plugin's " + pluginVersion
                        + "; " + CorralSetup.UPDATE_PLUGIN);
            }
        }
        if (from(corralByModule, pluginVersion).isEmpty()) {
            return Optional.of("already on Corral " + pluginVersion + "; upgrade runs before the bump, on your own branch");
        }
        return Optional.empty();
    }

    static Set<String> from(Map<String, String> corralByModule, String pluginVersion) {
        return corralByModule.values().stream().filter(version -> Versions.below(version, pluginVersion))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    static Map<String, String> corralByModule(ClasspathQuery query) {
        Map<String, String> corralByModule = new TreeMap<>();
        query.byModule().forEach((name, classpath) -> classpath.corralVersion()
                .ifPresent(version -> corralByModule.put(name, version)));
        return corralByModule;
    }

    static Optional<String> oldest(Set<String> versions) {
        return versions.stream().reduce((a, b) -> Versions.below(b, a) ? b : a);
    }
}

final class ArchitectureTestRun {

    static final Map<String, String> WRITES_FORBIDDEN = Map.of(
            "archunit.freeze.store.default.allowStoreUpdate", "false",
            "archunit.freeze.store.default.allowStoreCreation", "false");

    record Outcome(ClasspathQuery query, List<String> failures) {
    }

    private ArchitectureTestRun() {
    }

    static Outcome run(Repo repo, List<ArchitectureTest> tests, Map<String, String> systemProperties) {
        for (ArchitectureTest test : tests) {
            Reports.delete(repo, test.module(), test.className());
        }
        ClasspathQuery query = Build.runTestsAndQuery(repo,
                tests.stream().map(ArchitectureTest::className).distinct().toList(), systemProperties);
        List<String> failures = new ArrayList<>();
        query.result().failure().ifPresent(failure -> failures.add("failed: " + failure));
        Set<Module> dropping = new LinkedHashSet<>();
        for (ArchitectureTest test : tests) {
            Module module = test.module();
            if (query.dropsArchTestFields(module) && dropping.add(module)) {
                failures.add(droppedResults(module));
            }
            Reports.notRun(repo, test).ifPresentOrElse(
                    reason -> failures.add(notRun(test, reason)),
                    () -> Reports.failures(repo, module, test.className()).forEach(failure -> failures.add(
                            failed(module, failure))));
        }
        return new Outcome(query, failures);
    }

    static String droppedResults(Module module) {
        return "failed: " + module.name() + " maven-surefire-plugin " + ClasspathQuery.SUREFIRE_DROPPING_FIELD_TESTS
                + " drops Corral's test results; use another version";
    }

    static String notRun(ArchitectureTest test, String reason) {
        return "not-run: " + test.module().name() + " " + test.className() + " (" + reason + ")";
    }

    static String failed(Module module, Reports.Failure failure) {
        return "failed: " + module.name() + " " + failure.testName() + ": " + failure.firstLine();
    }
}

final class WholeTestRun {

    private static final String STORE_UPDATE_DISABLED = "Updating frozen violations is disabled";

    private WholeTestRun() {
    }

    /** A failure that refused a store write adds {@code storeWriteNote}'s line after the failures. */
    static ArchitectureTestRun.Outcome run(Repo repo, List<ArchitectureTest> tests,
            Map<String, String> systemProperties, Supplier<String> storeWriteNote) {
        for (Module module : repo.modules()) {
            Reports.deleteAll(repo, module);
        }
        ClasspathQuery query = Build.runAllTestsAndQuery(repo, systemProperties);
        List<String> failures = new ArrayList<>();
        query.result().failure().ifPresent(failure -> failures.add("failed: " + failure));
        Set<Module> dropping = new LinkedHashSet<>();
        for (ArchitectureTest test : tests) {
            if (query.dropsArchTestFields(test.module()) && dropping.add(test.module())) {
                failures.add(ArchitectureTestRun.droppedResults(test.module()));
            }
            Reports.notRun(repo, test).ifPresent(reason -> failures.add(ArchitectureTestRun.notRun(test, reason)));
        }
        for (Module module : repo.modules()) {
            if (!FreezeStores.find(repo, module).isEmpty() && query.dropsArchTestFields(module)
                    && dropping.add(module)) {
                failures.add(ArchitectureTestRun.droppedResults(module));
            }
        }
        boolean storeUpdateRefused = false;
        for (Module module : repo.modules()) {
            for (Reports.Failure failure : Reports.allFailures(repo, module)) {
                failures.add(ArchitectureTestRun.failed(module, failure));
                storeUpdateRefused |= failure.message().contains(STORE_UPDATE_DISABLED);
            }
        }
        if (storeUpdateRefused) {
            failures.add(storeWriteNote.get());
        }
        return new ArchitectureTestRun.Outcome(query, failures);
    }
}

record DebtRow(String key, int violations, int files, Map<String, Integer> byModule) {
}

final class DebtReport {

    private DebtReport() {
    }

    static int run(Args args, PrintStream out) {
        Marker.refuseLeftovers(args.repo());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        String moduleName = args.option("module");
        List<Module> scope = repo.modules();
        if (moduleName != null) {
            scope = repo.modules().stream().filter(module -> module.name().equals(moduleName)).toList();
            if (scope.isEmpty()) {
                throw new SetupException("unknown module '" + moduleName + "'; modules: "
                        + repo.modules().stream().map(Module::name).collect(Collectors.joining(", ")));
            }
        }
        Map<String, Map<String, List<String>>> byModule = new TreeMap<>();
        Set<String> keys = new TreeSet<>();
        for (Module module : scope) {
            Map<String, List<String>> violations = new TreeMap<>();
            for (Path dir : FreezeStores.find(repo, module)) {
                StoreSnapshot.of(dir).violations().forEach((key, found) -> {
                    keys.add(key);
                    violations.computeIfAbsent(key, k -> new ArrayList<>()).addAll(found);
                });
            }
            byModule.put(module.name(), violations);
        }
        String rule = args.option("rule");
        if (rule != null) {
            List<String> files = files(byModule, rule);
            if (files.isEmpty()) {
                throw new SetupException("no debt for " + rule + (moduleName == null ? "" : " in module " + moduleName)
                        + "; run debt-report to list the rules with debt");
            }
            files.forEach(out::println);
            return 0;
        }
        List<DebtRow> rows = rows(byModule);
        Set<String> withDebt = rows.stream().map(DebtRow::key).collect(Collectors.toSet());
        lines(rows, (int) keys.stream().filter(key -> !withDebt.contains(key)).count()).forEach(out::println);
        return 0;
    }

    static List<DebtRow> rows(Map<String, Map<String, List<String>>> byModule) {
        Map<String, Map<String, List<String>>> byKey = new TreeMap<>();
        byModule.forEach((module, keys) -> keys.forEach((key, violations) -> {
            if (!violations.isEmpty()) {
                byKey.computeIfAbsent(key, k -> new TreeMap<>()).put(module, violations);
            }
        }));
        List<DebtRow> rows = new ArrayList<>();
        byKey.forEach((key, modules) -> {
            Map<String, Integer> counts = new HashMap<>();
            Set<String> files = new LinkedHashSet<>();
            modules.forEach((module, violations) -> {
                counts.put(module, violations.size());
                violations.forEach(violation -> files.add(module + " " + DebtLines.fileOf(violation)));
            });
            Map<String, Integer> ordered = new LinkedHashMap<>();
            counts.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                    .forEach(entry -> ordered.put(entry.getKey(), entry.getValue()));
            rows.add(new DebtRow(key, counts.values().stream().mapToInt(Integer::intValue).sum(), files.size(), ordered));
        });
        rows.sort(Comparator.comparingInt(DebtRow::files).thenComparingInt(DebtRow::violations)
                .thenComparing(DebtRow::key));
        return rows;
    }

    static List<String> lines(List<DebtRow> rows, int clean) {
        if (rows.isEmpty()) {
            return List.of("debt: none");
        }
        List<String> lines = new ArrayList<>();
        for (DebtRow row : rows) {
            String modules = row.byModule().entrySet().stream()
                    .map(entry -> entry.getKey() + " " + entry.getValue()).collect(Collectors.joining(", "));
            lines.add("debt: " + row.key() + " " + row.violations() + " in " + row.files()
                    + (row.files() == 1 ? " file (" : " files (") + modules + ")");
        }
        lines.add("clean: " + clean + (clean == 1 ? " rule" : " rules"));
        return lines;
    }

    static List<String> files(Map<String, Map<String, List<String>>> byModule, String key) {
        Map<String, Integer> counts = new TreeMap<>();
        byModule.forEach((module, keys) -> keys.getOrDefault(key, List.of())
                .forEach(violation -> counts.merge(module + " " + DebtLines.fileOf(violation), 1, Integer::sum)));
        return counts.entrySet().stream().map(entry -> "file: " + entry.getKey() + " " + entry.getValue()).toList();
    }
}

/** {@code path} is relative to the git top level; {@code owner} is null for a directory outside every module. */
record StoreDir(String path, Module owner) {

    String label() {
        return owner == null ? path : owner.name();
    }

    String labelAndPath() {
        return owner == null ? path : owner.name() + " " + path;
    }

    Path dir(Path top) {
        return top.resolve(path).normalize();
    }

    String file(String name) {
        return path.equals(".") ? name : path + "/" + name;
    }

    /**
     * Every store directory in a module or in HEAD. Its owner is the module whose {@link FreezeStores#find} returns
     * it, else the deepest module containing it, else none.
     */
    static List<StoreDir> all(Repo repo, Path top) {
        Map<String, Module> owners = new LinkedHashMap<>();
        for (Module module : repo.modules()) {
            for (Path dir : FreezeStores.find(repo, module)) {
                owners.putIfAbsent(RepoGit.relative(top, dir), module);
            }
        }
        List<StoreDir> dirs = new ArrayList<>();
        owners.forEach((path, owner) -> dirs.add(new StoreDir(path, owner)));
        for (Path dir : RepoGit.storeDirsAtHead(top)) {
            String path = RepoGit.relative(top, dir);
            if (!owners.containsKey(path)) {
                dirs.add(new StoreDir(path, repo.modules().stream()
                        .filter(module -> contains(RepoGit.relative(top, module.dir()), path))
                        .max(Comparator.comparingInt(module -> depth(RepoGit.relative(top, module.dir()))))
                        .orElse(null)));
            }
        }
        return dirs;
    }

    private static boolean contains(String dir, String path) {
        return dir.equals(".") || path.equals(dir) || path.startsWith(dir + "/");
    }

    private static int depth(String dir) {
        return dir.equals(".") ? 0 : dir.split("/").length;
    }
}

final class DebtCheck {

    private static final String STORE_WRITE_NOTE = "note: the store needed a write; run the build with store writes"
            + " allowed. If that adds a rule to stored.rules, commit that entry and its store file on their own first;"
            + " otherwise run debt-check again";

    private DebtCheck() {
    }

    static int run(Args args, PrintStream out) {
        Marker.refuseLeftovers(args.repo());
        Path top = RepoGit.topLevel(args.repo().toAbsolutePath().normalize());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        List<ArchitectureTest> tests = UpgradeCheck.wiredTests(repo);
        Predicate<String> knownToGit = path -> RepoGit.knownToGit(top, path);
        List<ChangedFile> changed = RepoGit.changedFiles(top);
        Set<String> architectureTests = tests.stream().map(test -> RepoGit.relative(top, test.source()))
                .collect(Collectors.toSet());
        List<String> forbidden = DebtPaths.forbidden(changed, architectureTests).stream()
                .map(path -> "error: " + path + " changed since HEAD; a paydown changes no rule or setting; run: "
                        + ChangedStore.restoreCommands(top.toString(), List.of(path), knownToGit))
                .toList();
        if (!forbidden.isEmpty()) {
            return Upgrade.finish(forbidden, List.of(), 2, out);
        }
        Set<String> changedPaths = changed.stream().map(ChangedFile::path).collect(Collectors.toSet());
        List<StoreDir> dirs = StoreDir.all(repo, top);
        Map<String, String> classRenames = RepoGit.classRenames(top);
        Map<StoreDir, StoreSnapshot> beforeBuild = new LinkedHashMap<>();
        List<String> paid = new ArrayList<>();
        List<String> moved = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        for (StoreDir store : dirs) {
            String label = store.label();
            StoreSnapshot head = StoreSnapshot.atHead(top, store.dir(top));
            StoreSnapshot now = StoreSnapshot.of(head.dir());
            beforeBuild.put(store, now);
            if (!head.index().isEmpty() && !Files.isDirectory(now.dir())) {
                List<String> files = Stream.concat(Stream.of(FreezeStores.INDEX), head.index().values().stream())
                        .sorted().distinct().map(store::file).filter(changedPaths::contains).toList();
                refused.add("error: " + label + ": the freeze store " + store.path() + " was deleted since HEAD; run: "
                        + ChangedStore.restoreCommands(top.toString(), files, knownToGit));
                continue;
            }
            for (DebtChange change : DebtComparison.of(head, now, classRenames)) {
                String key = change.key();
                refusal(change.kind()).ifPresent(what -> {
                    List<String> files = keyFiles(store, key, head, now, changedPaths);
                    String remedy;
                    if (!files.isEmpty()) {
                        remedy = what + "; run: " + ChangedStore.restoreCommands(top.toString(), files, knownToGit);
                    } else if (change.kind() == DebtKind.GAINED) {
                        remedy = "the freeze store still names a renamed class; run debt-rename, then the build";
                    } else {
                        remedy = what;
                    }
                    refused.add("error: " + label + " " + key + ": " + remedy);
                });
                if (change.kind() == DebtKind.PAID) {
                    paid.add("paid: " + label + " " + key + " " + change.before() + " -> " + change.after());
                }
                if (change.moved() > 0) {
                    moved.add("moved: " + label + " " + key + " " + change.moved());
                }
            }
        }
        if (!refused.isEmpty()) {
            return Upgrade.finish(refused, List.of(), 2, out);
        }
        ArchitectureTestRun.Outcome outcome = WholeTestRun.run(repo, tests, ArchitectureTestRun.WRITES_FORBIDDEN,
                () -> STORE_WRITE_NOTE);
        List<String> logs = List.of("log: " + outcome.query().result().log());
        List<String> failures = new ArrayList<>(outcome.failures());
        // A build file's own test task settings override WRITES_FORBIDDEN, so the build can still write a store.
        beforeBuild.forEach((store, snapshot) -> {
            List<String> written = writtenFiles(store, snapshot);
            if (!written.isEmpty()) {
                failures.add("failed: " + store.label() + " the build wrote to the freeze store " + store.path()
                        + "; run: " + ChangedStore.restoreCommands(top.toString(), written, knownToGit));
            }
        });
        if (!failures.isEmpty()) {
            return Upgrade.finish(failures, logs, 1, out);
        }
        List<String> report = new ArrayList<>();
        dirs.forEach(store -> report.add("store: " + store.label() + " " + store.path()));
        report.addAll(paid);
        report.addAll(moved);
        report.addAll(verifiedLines(repo, dirs, tests));
        return Upgrade.finish(report, logs, 0, out);
    }

    /** A {@code verified:} line, in module order, for each module that owns a store or has a wired test. */
    static List<String> verifiedLines(Repo repo, List<StoreDir> dirs, List<ArchitectureTest> tests) {
        Set<Module> verified = dirs.stream().map(StoreDir::owner).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        tests.forEach(test -> verified.add(test.module()));
        return repo.modules().stream().filter(verified::contains).map(module -> "verified: " + module.name()).toList();
    }

    private static Optional<String> refusal(DebtKind kind) {
        return switch (kind) {
            case GAINED -> Optional.of("a violation was added to the freeze store since HEAD");
            case KEY_ADDED -> Optional.of("the key was added to the freeze store since HEAD");
            case KEY_REMOVED -> Optional.of("the key was removed from the freeze store since HEAD");
            case UNCHANGED, PAID -> Optional.empty();
        };
    }

    /** The changed paths among {@code key}'s file in HEAD and now, plus stored.rules when its entry changed. */
    private static List<String> keyFiles(StoreDir store, String key, StoreSnapshot head, StoreSnapshot now,
            Set<String> changedPaths) {
        Set<String> names = new TreeSet<>();
        String before = head.index().get(key);
        String after = now.index().get(key);
        if (!Objects.equals(before, after)) {
            names.add(FreezeStores.INDEX);
        }
        Stream.of(before, after).filter(Objects::nonNull).forEach(names::add);
        return names.stream().map(store::file).filter(changedPaths::contains).toList();
    }

    static List<String> writtenFiles(StoreDir store, StoreSnapshot beforeBuild) {
        Map<String, byte[]> before = beforeBuild.files();
        Map<String, byte[]> after = StoreSnapshot.of(beforeBuild.dir()).files();
        Set<String> names = new TreeSet<>(before.keySet());
        names.addAll(after.keySet());
        return names.stream().filter(name -> !Arrays.equals(before.get(name), after.get(name))).map(store::file)
                .toList();
    }
}

final class DebtRename {

    private DebtRename() {
    }

    static int run(Args args, PrintStream out) {
        Marker.refuseLeftovers(args.repo());
        Path top = RepoGit.topLevel(args.repo().toAbsolutePath().normalize());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        Map<String, String> classRenames = RepoGit.classRenames(top);
        if (classRenames.isEmpty()) {
            out.println("renamed: none");
            return 0;
        }
        Optional<String> chain = chain(classRenames);
        if (chain.isPresent()) {
            throw new SetupException(chain.get() + ": a second run would rename the moved lines again;"
                    + " rename these classes in separate paydowns");
        }
        List<String> moved = new ArrayList<>();
        for (StoreDir store : StoreDir.all(repo, top)) {
            Path dir = store.dir(top);
            Path index = dir.resolve(FreezeStores.INDEX);
            if (Files.isRegularFile(index)) {
                StoreSnapshot.parseIndex(ModuleScan.read(index)).forEach((key, name) -> {
                    int changed = rename(dir.resolve(name), classRenames);
                    if (changed > 0) {
                        moved.add("moved: " + store.label() + " " + key + " " + changed);
                    }
                });
            }
        }
        classRenames.forEach((from, to) -> out.println("renamed: " + from + " -> " + to));
        moved.forEach(out::println);
        return 0;
    }

    static Optional<String> chain(Map<String, String> classRenames) {
        return new TreeMap<>(classRenames).entrySet().stream()
                .filter(rename -> classRenames.containsKey(rename.getValue()))
                .map(rename -> rename.getKey() + " -> " + rename.getValue() + " and " + rename.getValue() + " -> "
                        + classRenames.get(rename.getValue()))
                .findFirst();
    }

    /** The number of violations the renames change; writes {@code file} only then, keeping its line ending. */
    private static int rename(Path file, Map<String, String> classRenames) {
        if (!Files.isRegularFile(file)) {
            return 0;
        }
        String text = ModuleScan.readToRewrite(file);
        List<String> violations = Violations.split(text);
        List<String> renamed = violations.stream().map(violation -> DebtLines.renamed(violation, classRenames))
                .toList();
        int changed = 0;
        for (int i = 0; i < violations.size(); i++) {
            if (!violations.get(i).equals(renamed.get(i))) {
                changed++;
            }
        }
        if (changed > 0) {
            String joined = String.join("\n", renamed) + (text.endsWith("\n") ? "\n" : "");
            try {
                Files.writeString(file, text.contains("\r\n") ? joined.replace("\n", "\r\n") : joined,
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new SetupException("cannot write " + file + ": " + e.getMessage());
            }
        }
        return changed;
    }
}

final class RuleIds {

    /** RuleDoc's id shape; RuleDoc's constructor enforces the same at run time. */
    static final Pattern SHAPE = Pattern.compile("^[a-z0-9]++(?:\\.[a-z0-9-]++)++$");
    private static final int MAX_LENGTH = 72;
    private static final int MAX_SEGMENTS = 4;

    private RuleIds() {
    }

    static Optional<String> shapeProblem(String id) {
        if (!SHAPE.matcher(id).matches()) {
            return Optional.of("'" + id + "' is not lower-case dot-separated kebab-case");
        }
        if (id.length() > MAX_LENGTH) {
            return Optional.of("'" + id + "' is " + id.length() + " characters; at most " + MAX_LENGTH);
        }
        int segments = id.split("\\.").length;
        if (segments > MAX_SEGMENTS) {
            return Optional.of("'" + id + "' has " + segments + " segments; at most " + MAX_SEGMENTS);
        }
        return Optional.empty();
    }
}

final class RenameText {

    /** One properties line: byte order mark and indent, key, separator, value, trailing blanks. Comments never match. */
    private static final Pattern ENTRY = Pattern.compile(
            "^(\\uFEFF?[ \\t\\f]*)([^\\s=:#!][^\\s=:]*)((?:[ \\t\\f]*[=:][ \\t\\f]*|[ \\t\\f]+)?)(.*?)([ \\t\\f]*)$",
            Pattern.MULTILINE);

    private RenameText() {
    }

    /** {@code from}'s line keyed {@code to}, and valued {@code to} when its file was named {@code from}. */
    static String storedRules(String text, String from, String to) {
        return rewrite(text, from, to, value -> value.equals(from) ? to : value);
    }

    static String exclusions(String text, String from, String to) {
        return rewrite(text, CorralSettings.EXCLUDE_PREFIX + from, CorralSettings.EXCLUDE_PREFIX + to,
                UnaryOperator.identity());
    }

    private static String rewrite(String text, String key, String newKey, UnaryOperator<String> value) {
        return ENTRY.matcher(text).replaceAll(entry -> Matcher.quoteReplacement(!entry.group(2).equals(key)
                ? entry.group()
                : entry.group(1) + newKey + entry.group(3) + value.apply(entry.group(4)) + entry.group(5)));
    }
}

record RenameIds(String from, String to) {

    static RenameIds of(Args args) {
        String from = args.option("from");
        String to = args.option("to");
        if (from == null || to == null) {
            throw new SetupException("--from <id> and --to <id> are required");
        }
        for (String id : List.of(from, to)) {
            if (id.startsWith("corral.")) {
                throw new SetupException(id + " is a Corral catalog id; rename-rule renames a team's own rules");
            }
        }
        if (from.equals(to)) {
            throw new SetupException("--from and --to are both " + from + "; a rename needs a new id");
        }
        RuleIds.shapeProblem(to).ifPresent(problem -> {
            throw new SetupException("--to: " + problem);
        });
        return new RenameIds(from, to);
    }
}

final class RenameMove {

    private RenameMove() {
    }

    /** {@code store}'s files as rename-rule leaves them: the entry keyed {@code to}, a file named {@code from} renamed. */
    static Map<String, byte[]> renamed(StoreSnapshot store, String from, String to) {
        Map<String, byte[]> files = new TreeMap<>(store.files());
        String name = store.index().get(from);
        if (name != null) {
            String index = new String(files.get(FreezeStores.INDEX), StandardCharsets.ISO_8859_1);
            files.put(FreezeStores.INDEX, RenameText.storedRules(index, from, to).getBytes(StandardCharsets.ISO_8859_1));
            if (name.equals(from) && files.containsKey(from)) {
                files.put(to, files.remove(from));
            }
        }
        return files;
    }

    /** The store and corral.properties files, and any other file in a store directory, that differ from HEAD. */
    static List<String> changedStoreAndSettingsFiles(Path top, Repo repo) {
        List<String> changed = RepoGit.changedPaths(top);
        Set<String> owned = new HashSet<>(RepoGit.storeFiles(top, changed));
        repo.modules().forEach(module -> owned.add(RepoGit.relative(top, CorralSettings.file(module))));
        Set<String> storeDirs = StoreDir.all(repo, top).stream().map(StoreDir::path).collect(Collectors.toSet());
        return changed.stream().filter(path -> owned.contains(path)
                || storeDirs.contains(path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : ".")).toList();
    }
}

final class RenameRule {

    /** The stores that hold the old id, and each module's corral.properties text that excludes it. */
    private record Move(Map<StoreDir, StoreSnapshot> stores, Map<Module, String> settings, List<String> refusals) {
    }

    private RenameRule() {
    }

    static int run(Args args, PrintStream out) {
        RenameIds ids = RenameIds.of(args);
        Marker.refuseLeftovers(args.repo());
        Path top = RepoGit.topLevel(args.repo().toAbsolutePath().normalize());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        List<String> changed = RenameMove.changedStoreAndSettingsFiles(top, repo);
        if (!changed.isEmpty()) {
            return Upgrade.finish(changed.stream().map(path -> "error: " + path + " changed since HEAD; commit it first,"
                    + " or, if a rename-rule run stopped part-way, run: " + ChangedStore.restoreCommands(top.toString(),
                    List.of(path), known -> RepoGit.knownToGit(top, known))).toList(), List.of(), 2, out);
        }
        Move move = plan(top, repo, ids.from(), ids.to());
        if (!move.refusals().isEmpty()) {
            return Upgrade.finish(move.refusals(), List.of(), 2, out);
        }
        write(top, move, ids.from(), ids.to(), out);
        return 0;
    }

    /** Reads everything {@link #write} writes: a read that failed part-way through the writes would lose their undo. */
    private static Move plan(Path top, Repo repo, String from, String to) {
        Map<StoreDir, StoreSnapshot> stores = new LinkedHashMap<>();
        List<String> refusals = new ArrayList<>();
        for (StoreDir store : StoreDir.all(repo, top)) {
            StoreSnapshot snapshot = StoreSnapshot.of(store.dir(top));
            Map<String, String> index = snapshot.index();
            if (index.containsKey(to)) {
                refusals.add("error: " + to + " is already in the freeze store " + store.path());
            }
            if (index.containsKey(from)) {
                stores.put(store, snapshot);
                Map<String, byte[]> after = RenameMove.renamed(snapshot, from, to);
                Map<String, String> renamedIndex = StoreSnapshot.parseIndex(
                        new String(after.get(FreezeStores.INDEX), StandardCharsets.ISO_8859_1));
                if (Files.exists(top.resolve(store.file(to)))) {
                    refusals.add("error: " + store.file(to) + " already exists");
                } else if (renamedIndex.containsKey(from) || !renamedIndex.containsKey(to)
                        || index.get(from).equals(from) && !to.equals(renamedIndex.get(to))) {
                    refusals.add("error: " + store.file(FreezeStores.INDEX) + " writes " + from + " in a form"
                            + " rename-rule cannot rewrite; write the line as " + from + "=<file>, commit it, and run"
                            + " rename-rule again");
                } else if (after.containsKey(to) && RepoGit.ignored(top, store.file(to))) {
                    refusals.add("error: " + store.file(to) + " is ignored by git, so the moved violations would not"
                            + " be committed; change the ignore rule that matches it, commit, and run rename-rule again");
                }
            }
        }
        Map<Module, String> settings = new LinkedHashMap<>();
        for (Module module : repo.modules()) {
            Path file = CorralSettings.file(module);
            if (Files.isRegularFile(file)) {
                String path = RepoGit.relative(top, file);
                String text = ModuleScan.readToRewrite(file);
                Map<String, String> values = PropertiesText.values(text, path);
                if (values.containsKey(CorralSettings.EXCLUDE_PREFIX + to)) {
                    refusals.add("error: " + to + " is already excluded in " + path);
                }
                if (values.containsKey(CorralSettings.EXCLUDE_PREFIX + from)) {
                    settings.put(module, text);
                    Map<String, String> renamed = PropertiesText.values(RenameText.exclusions(text, from, to), path);
                    if (renamed.containsKey(CorralSettings.EXCLUDE_PREFIX + from)) {
                        refusals.add("error: " + path + " writes " + CorralSettings.EXCLUDE_PREFIX + from + " in a form"
                                + " rename-rule cannot rewrite; write the line as " + CorralSettings.EXCLUDE_PREFIX
                                + from + "=<reason>, commit it, and run rename-rule again");
                    }
                }
            }
        }
        if (stores.isEmpty() && settings.isEmpty()) {
            refusals.add(0, "error: " + from + " is in no freeze store and in no corral.exclude entry");
        }
        return new Move(stores, settings, refusals);
    }

    private static void write(Path top, Move move, String from, String to, PrintStream out) {
        List<String> written = new ArrayList<>();
        try {
            for (Map.Entry<StoreDir, StoreSnapshot> entry : move.stores().entrySet()) {
                StoreDir store = entry.getKey();
                StoreSnapshot before = entry.getValue();
                Map<String, byte[]> after = RenameMove.renamed(before, from, to);
                written.add(store.file(FreezeStores.INDEX));
                Files.write(before.dir().resolve(FreezeStores.INDEX), after.get(FreezeStores.INDEX));
                if (after.containsKey(to)) {
                    written.add(store.file(from));
                    written.add(store.file(to));
                    Files.move(before.dir().resolve(from), before.dir().resolve(to));
                }
                out.println("moved: " + store.labelAndPath() + " " + from + " -> " + to + " ("
                        + Violations.count(before.violationCount(from)) + ")");
            }
            for (Map.Entry<Module, String> exclusion : move.settings().entrySet()) {
                String path = RepoGit.relative(top, CorralSettings.file(exclusion.getKey()));
                written.add(path);
                Files.writeString(top.resolve(path), RenameText.exclusions(exclusion.getValue(), from, to),
                        StandardCharsets.UTF_8);
                out.println("excluded: " + exclusion.getKey().name() + " " + path);
            }
        } catch (IOException e) {
            throw new SetupException("cannot finish the rename: " + e.getMessage() + "; run: "
                    + ChangedStore.restoreCommands(top.toString(), written, path -> RepoGit.knownToGit(top, path)));
        }
    }
}

final class RenameCheck {

    private static final Pattern ID_CALL = Pattern.compile("\\.id\\(\\s*\"([^\"]+)\"\\s*\\)");
    private static final String RULE_DOC_BUILDER = "RuleDoc.builder()";
    private static final Pattern IMPORT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+?)(\\.\\*)?\\s*;?\\s*$",
            Pattern.MULTILINE);

    private record SourceFile(Path path, String packageName, String text) {
    }

    private record DeclaredRule(String packageName, String simpleName) {
    }

    private RenameCheck() {
    }

    static int run(Args args, PrintStream out) {
        RenameIds ids = RenameIds.of(args);
        String from = ids.from();
        String to = ids.to();
        Marker.refuseLeftovers(args.repo());
        Path top = RepoGit.topLevel(args.repo().toAbsolutePath().normalize());
        Repo repo = Repo.load(args.repo(), args.option("build"));
        List<String> refusals = refusals(top, repo, from, to);
        if (!refusals.isEmpty()) {
            return Upgrade.finish(refusals, List.of(), 2, out);
        }
        List<ArchitectureTest> tests = UpgradeCheck.wiredTests(repo);
        List<StoreDir> dirs = StoreDir.all(repo, top);
        Map<StoreDir, StoreSnapshot> beforeBuild = new LinkedHashMap<>();
        dirs.forEach(store -> beforeBuild.put(store, StoreSnapshot.of(store.dir(top))));
        ArchitectureTestRun.Outcome outcome = WholeTestRun.run(repo, tests, ArchitectureTestRun.WRITES_FORBIDDEN,
                () -> "note: " + to + "'s violation text changed with the rename, so rename-rule cannot carry its"
                        + " frozen violations; to undo the rename, run: " + undoCommands(top, repo) + ", and put "
                        + from + " back as the id in the sources");
        List<String> logs = List.of("log: " + outcome.query().result().log());
        List<String> failures = new ArrayList<>(outcome.failures());
        List<StoreDir> written = beforeBuild.entrySet().stream()
                .filter(entry -> !DebtCheck.writtenFiles(entry.getKey(), entry.getValue()).isEmpty())
                .map(Map.Entry::getKey).toList();
        if (!written.isEmpty()) {
            String undo = undoCommands(top, repo);
            written.forEach(store -> failures.add("failed: " + store.label() + " the build wrote to the freeze store "
                    + store.path() + "; run: " + undo + ", then rename-rule"));
        }
        if (outcome.query().result().failure().isEmpty()) {
            failures.addAll(unenforced(top, repo, tests, outcome.query(), beforeBuild, to));
        }
        if (!failures.isEmpty()) {
            return Upgrade.finish(failures, logs, 1, out);
        }
        List<String> report = new ArrayList<>();
        dirs.forEach(store -> report.add("store: " + store.label() + " " + store.path()));
        report.add("renamed: " + from + " -> " + to);
        report.addAll(DebtCheck.verifiedLines(repo, dirs, tests));
        return Upgrade.finish(report, logs, 0, out);
    }

    private static String undoCommands(Path top, Repo repo) {
        return ChangedStore.restoreCommands(top.toString(), RenameMove.changedStoreAndSettingsFiles(top, repo),
                path -> RepoGit.knownToGit(top, path));
    }

    /**
     * Every store that holds {@code to} needs a module that reads it and has a test case that ran a class declaring
     * {@code to}. Do not accept the SDK's unclaimed-entry warning's silence instead: anything that initialises the
     * rule's class registers its id without running it, such as Gradle's test discovery, a test of the rule, or a
     * plain reference to one of its fields.
     */
    private static List<String> unenforced(Path top, Repo repo, List<ArchitectureTest> tests, ClasspathQuery query,
            Map<StoreDir, StoreSnapshot> stores, String to) {
        List<StoreDir> holding = stores.entrySet().stream().filter(entry -> entry.getValue().index().containsKey(to))
                .map(Map.Entry::getKey).toList();
        if (holding.isEmpty()) {
            return List.of();
        }
        Map<String, List<SourceFile>> sources = new HashMap<>();
        List<DeclaredRule> rules = new ArrayList<>();
        for (Path file : sourceFiles(repo.root())) {
            String text = ModuleScan.read(file);
            String simpleName = RepoGit.simpleName(file.getFileName().toString());
            SourceFile source = new SourceFile(file, packageOf(text), text);
            sources.computeIfAbsent(simpleName, name -> new ArrayList<>()).add(source);
            if (declaresRule(text, to)) {
                rules.add(new DeclaredRule(source.packageName(), simpleName));
            }
        }
        Set<String> holdingPaths = holding.stream().map(StoreDir::path).collect(Collectors.toSet());
        EffectiveConfigs configs = EffectiveConfigs.of(query);
        List<String> failures = new ArrayList<>();
        Set<String> run = new HashSet<>();
        for (Module module : tests.stream().map(ArchitectureTest::module).distinct().toList()) {
            try {
                String store = RepoGit.relative(top, configs.of(module).storeDir());
                if (holdingPaths.contains(store) && !run.contains(store)) {
                    List<Reports.ReportedCase> testCases = Reports.testCases(repo, module);
                    if (rules.stream().anyMatch(rule -> ranRule(testCases, rule, sources, module))) {
                        run.add(store);
                    }
                }
            } catch (SetupException e) {
                failures.add("failed: " + e.getMessage());
            }
        }
        String rule = rules.isEmpty() ? "the rule" : rules.get(0).simpleName();
        holding.stream().filter(store -> !run.contains(store.path())).forEach(store -> failures.add("failed: "
                + store.labelAndPath() + " " + to + " is in the freeze store but no test case of this module ran "
                + rule + "; wire the rule with ArchTests.in(" + rule + ".class)"));
        return failures;
    }

    /**
     * Whether a test case of {@code module} ran {@code rule}: a segment of its name is the rule's class, and the class
     * that wires it there is a source of this repository that refers to the rule; the test class, when that is the
     * wiring class, among the module's own sources. Names carry no package: a catalog rule of the same name must not
     * count.
     */
    private static boolean ranRule(List<Reports.ReportedCase> testCases, DeclaredRule rule,
            Map<String, List<SourceFile>> sources, Module module) {
        for (Reports.ReportedCase testCase : testCases) {
            for (String wiring : wiringClasses(testCase.name(), testCase.testClass(), rule.simpleName())) {
                boolean testClass = wiring.equals(testCase.testClass());
                int dot = wiring.lastIndexOf('.');
                for (SourceFile source : sources.getOrDefault(wiring.substring(dot + 1), List.of())) {
                    boolean place = !testClass || source.path().startsWith(module.dir())
                            && source.packageName().equals(dot < 0 ? "" : wiring.substring(0, dot));
                    if (place && wires(source.text(), rule.packageName(), rule.simpleName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The class that wires each run of {@code ruleClass} in a test case: the class named before it, or the test class. */
    static List<String> wiringClasses(String testCase, String testClass, String ruleClass) {
        String[] segments = testCase.split(" > ");
        List<String> wiring = new ArrayList<>();
        for (int i = 0; i < segments.length; i++) {
            if (segments[i].equals(ruleClass)) {
                wiring.add(i == 0 ? testClass : segments[i - 1]);
            }
        }
        return wiring;
    }

    /** Whether {@code ruleClass} in {@code source} means the class in {@code rulePackage}, as Java resolves the name. */
    static boolean wires(String source, String rulePackage, String ruleClass) {
        boolean wildcard = false;
        Matcher imports = IMPORT.matcher(source);
        while (imports.find()) {
            if (imports.group(2) == null && imports.group(1).endsWith("." + ruleClass)) {
                return imports.group(1).equals(rulePackage + "." + ruleClass);
            }
            wildcard |= imports.group(2) != null && imports.group(1).equals(rulePackage);
        }
        return wildcard || rulePackage.equals(packageOf(source)) || source.contains(rulePackage + "." + ruleClass);
    }

    private static String packageOf(String source) {
        Matcher declaration = Detect.PACKAGE.matcher(source);
        return declaration.find() ? declaration.group(1) : "";
    }

    /** Every way the working tree differs from HEAD by more than renaming {@code from} to {@code to}. */
    static List<String> refusals(Path top, Repo repo, String from, String to) {
        Predicate<String> knownToGit = path -> RepoGit.knownToGit(top, path);
        List<String> unmoved = new ArrayList<>();
        List<String> beyond = new ArrayList<>();
        for (StoreDir store : StoreDir.all(repo, top)) {
            StoreSnapshot head = StoreSnapshot.atHead(top, store.dir(top));
            StoreSnapshot now = StoreSnapshot.of(head.dir());
            if (now.index().containsKey(from)) {
                unmoved.add("error: " + from + " is still in the freeze store " + store.path()
                        + "; run rename-rule first");
                continue;
            }
            Map<String, byte[]> expected = RenameMove.renamed(head, from, to);
            Set<String> names = new TreeSet<>(List.of(FreezeStores.INDEX, from, to));
            names.addAll(expected.keySet());
            names.addAll(now.index().values());
            List<String> extra = names.stream().filter(name -> !Arrays.equals(expected.get(name), now.files().get(name)))
                    .map(store::file).toList();
            if (!extra.isEmpty()) {
                beyond.add("error: " + store.label() + ": the freeze store changed beyond renaming " + from + " to "
                        + to + "; run: " + ChangedStore.restoreCommands(top.toString(), extra, knownToGit));
            }
        }
        for (Module module : repo.modules()) {
            Path file = CorralSettings.file(module);
            String path = RepoGit.relative(top, file);
            byte[] head = RepoGit.showAtHead(top, path);
            String now = Files.isRegularFile(file) ? ModuleScan.readToRewrite(file) : null;
            if (now != null && PropertiesText.values(now, path).containsKey(CorralSettings.EXCLUDE_PREFIX + from)) {
                unmoved.add("error: " + from + " is still excluded in " + path + "; run rename-rule first");
            } else if (!Objects.equals(head == null ? null
                    : RenameText.exclusions(new String(head, StandardCharsets.UTF_8), from, to), now)) {
                beyond.add("error: " + path + " changed beyond renaming " + CorralSettings.EXCLUDE_PREFIX + from
                        + "; run: " + ChangedStore.restoreCommands(top.toString(), List.of(path), knownToGit));
            }
        }
        List<String> refusals = new ArrayList<>(unmoved);
        List<String> changed = unmoved.isEmpty() ? List.of() : RenameMove.changedStoreAndSettingsFiles(top, repo);
        if (!changed.isEmpty()) {
            refusals.add("error: rename-rule's move is half done; run: "
                    + ChangedStore.restoreCommands(top.toString(), changed, knownToGit) + ", then rename-rule");
        }
        refusals.addAll(beyond);
        refusals.addAll(sources(top, repo, from, to, knownToGit));
        return refusals;
    }

    private static List<String> sources(Path top, Repo repo, String from, String to, Predicate<String> knownToGit) {
        String quotedFrom = "\"" + from + "\"";
        String quotedTo = "\"" + to + "\"";
        Pattern signpost = Pattern.compile("DeprecatedRule\\s*\\.\\s*supersededBy\\(\\s*" + Pattern.quote(quotedFrom)
                + "\\s*,\\s*" + Pattern.quote(quotedTo));
        Map<String, String> renamedFrom = RepoGit.sourceRenames(top);
        List<String> refusals = new ArrayList<>();
        boolean found = false;
        for (Path file : sourceFiles(repo.root())) {
            String text = ModuleScan.read(file);
            if (!text.contains(quotedFrom) && !text.contains(quotedTo)) {
                continue;
            }
            String path = RepoGit.relative(top, file);
            String unsignposted = signpost.matcher(text).replaceAll("");
            if (declaresRule(text, to)) {
                found = true;
                ruleChange(top, path, text, renamedFrom.getOrDefault(path, path), from, to, knownToGit)
                        .ifPresent(refusals::add);
            }
            if (declaresRule(unsignposted, from)) {
                refusals.add("error: " + from + " is still the id of a RuleDoc in " + path);
            } else if (unsignposted.contains(quotedFrom)) {
                refusals.add("error: " + from + " is still named in " + path
                        + "; only a DeprecatedRule.supersededBy signpost may name it");
            }
        }
        if (!found) {
            refusals.add("error: no RuleDoc in the sources has the id " + to);
        }
        return refusals;
    }

    /** Inline, as {@code .id("<id>")}, or through a constant the RuleDoc's file holds. */
    private static boolean declaresRule(String text, String id) {
        return ID_CALL.matcher(text).results().anyMatch(call -> call.group(1).equals(id))
                || text.contains(RULE_DOC_BUILDER) && text.contains("\"" + id + "\"");
    }

    /** Empty when {@code now} is HEAD's {@code headPath} with only the id, and the class name a rename gave, changed. */
    private static Optional<String> ruleChange(Path top, String path, String now, String headPath, String from,
            String to, Predicate<String> knownToGit) {
        byte[] committed = RepoGit.showAtHead(top, headPath);
        if (committed == null) {
            return Optional.of("error: " + path + ": the rule's source is new since HEAD; rename-rule renames an"
                    + " existing rule, so put its class back where HEAD has it and change only the id");
        }
        String head = new String(committed, StandardCharsets.UTF_8);
        if (!declaresRule(head, from)) {
            return Optional.of("error: " + path + ": HEAD's version has no RuleDoc with the id " + from
                    + "; a rename changes one rule's id, not which rule holds it");
        }
        String expected = head.replace("\"" + from + "\"", "\"" + to + "\"");
        if (!headPath.equals(path)) {
            Matcher oldPackage = Detect.PACKAGE.matcher(expected);
            Matcher newPackage = Detect.PACKAGE.matcher(now);
            if (oldPackage.find() && newPackage.find()) {
                expected = expected.substring(0, oldPackage.start(1)) + newPackage.group(1)
                        + expected.substring(oldPackage.end(1));
            }
            expected = Pattern.compile("\\b" + Pattern.quote(RepoGit.simpleName(headPath)) + "\\b").matcher(expected)
                    .replaceAll(Matcher.quoteReplacement(RepoGit.simpleName(path)));
        }
        if (expected.equals(now)) {
            return Optional.empty();
        }
        List<String> restore = headPath.equals(path) ? List.of(path) : List.of(headPath, path);
        return Optional.of("error: " + path + ": the rule's source changed beyond its id; run: "
                + ChangedStore.restoreCommands(top.toString(), restore, knownToGit));
    }

    private static List<Path> sourceFiles(Path root) {
        return Marker.files(root, dir -> Files.exists(dir.resolve(".git")),
                file -> RepoGit.isSource(file.getFileName().toString()));
    }
}

final class UpgradeCheck {

    private static final int SHOWN_PATHS = 5;

    private UpgradeCheck() {
    }

    static int run(Args args, PrintStream out) {
        Marker.refuseLeftovers(args.repo());
        Path top = RepoGit.topLevel(args.repo().toAbsolutePath().normalize());
        List<String> changed = RepoGit.changedPaths(top);
        if (!changed.isEmpty()) {
            throw new SetupException("commit or stash your changes first: "
                    + String.join(", ", changed.subList(0, Math.min(SHOWN_PATHS, changed.size())))
                    + ChangedStore.refusal(top, changed).map(store -> "; " + store).orElse(""));
        }
        Repo repo = Repo.load(args.repo(), args.option("build"));
        List<ArchitectureTest> tests = wiredTests(repo);
        Path gitDir = RepoGit.gitDir(top);
        UpgradeProof.delete(gitDir);
        String head = RepoGit.head(top);
        ArchitectureTestRun.Outcome outcome = ArchitectureTestRun.run(repo, tests, ArchitectureTestRun.WRITES_FORBIDDEN);
        ClasspathQuery query = outcome.query();
        String log = "log: " + query.result().log();
        Map<String, String> corralByModule = UpgradeVersions.corralByModule(query);
        List<Module> modules = tests.stream().map(ArchitectureTest::module).distinct().toList();
        List<String> failures = new ArrayList<>(outcome.failures());
        for (Module module : modules) {
            if (!corralByModule.containsKey(module.name())) {
                failures.add("failed: " + module.name() + " the build did not report its Corral version");
            }
        }
        Optional<String> refusal = failures.isEmpty()
                ? UpgradeVersions.refusal(corralByModule, CorralSetup.VERSION) : Optional.empty();
        if (refusal.isPresent()) {
            return Upgrade.finish(List.of("error: " + refusal.get()), List.of(log), 2, out);
        }
        Set<String> from = UpgradeVersions.from(corralByModule, CorralSetup.VERSION);
        UpgradeVersions.oldest(from).ifPresent(version -> out.println("from: " + version));
        if (new LinkedHashSet<>(corralByModule.values()).size() > 1) {
            corralByModule.forEach((name, version) -> out.println("module: " + name + " " + version));
        }
        out.println("to: " + CorralSetup.VERSION);
        EffectiveConfigs configs = EffectiveConfigs.of(query);
        Set<Path> snapshotted = FreezeStores.findAll(repo);
        List<String> unsnapshotted = new ArrayList<>();
        for (Module module : modules) {
            try {
                Path store = configs.of(module).storeDir();
                String path = RepoGit.relative(top, store);
                out.println("store: " + module.name() + " " + path);
                if (!snapshotted.contains(store)) {
                    unsnapshotted.add("error: " + module.name() + "'s store " + path + " is in build output or"
                            + " outside every module directory, so upgrade could not put it back after a failed"
                            + " re-freeze; move it into the module's directory and point freeze.store.default.path"
                            + " in archunit.properties at it");
                }
            } catch (SetupException e) {
                failures.add("failed: " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            return Upgrade.finish(failures, List.of(log), 1, out);
        }
        if (!unsnapshotted.isEmpty()) {
            return Upgrade.finish(unsnapshotted, List.of(log), 2, out);
        }
        Map<String, String> archunit = new TreeMap<>();
        for (Module module : modules) {
            out.println("verified: " + module.name());
            query.byModule().getOrDefault(module.name(), ModuleClasspath.EMPTY).version(Detect.ARCHUNIT)
                    .ifPresent(version -> archunit.put(module.name(), version));
        }
        new UpgradeProof(head, RepoGit.relative(top, repo.root()), Upgrade.buildName(repo.tool()), from, archunit)
                .write(gitDir);
        out.println(log);
        return 0;
    }

    static List<ArchitectureTest> wiredTests(Repo repo) {
        List<ArchitectureTest> tests = Wiring.find(repo);
        if (tests.isEmpty()) {
            throw new SetupException("no Corral architecture test found; run setup first");
        }
        return tests;
    }
}

final class Upgrade {

    private static final Map<String, String> REFREEZE = Map.of(
            "archunit.freeze.refreeze", "true",
            "archunit.freeze.store.default.allowStoreUpdate", "true");

    private Upgrade() {
    }

    static int run(Args args, PrintStream out) {
        Marker.refuseLeftovers(args.repo());
        Path top = RepoGit.topLevel(args.repo().toAbsolutePath().normalize());
        Path gitDir = RepoGit.gitDir(top);
        String head = RepoGit.head(top);
        List<ChangedFile> changed = RepoGit.changedFiles(top);
        List<String> changedPaths = changed.stream().map(ChangedFile::path).toList();
        Optional<String> store = ChangedStore.refusal(top, changedPaths);
        if (store.isPresent()) {
            throw new SetupException(store.get());
        }
        UpgradeProof proof = UpgradeProof.read(gitDir).filter(read -> read.head().equals(head)).orElseThrow(
                () -> new SetupException("run upgrade-check first; upgrade runs only on the commit it proved"));
        String root = RepoGit.relative(top, args.repo());
        String build = buildName(Repo.toolOf(args.repo(), args.option("build")));
        if (!proof.root().equals(root) || !proof.build().equals(build)) {
            throw new SetupException("upgrade-check proved the " + proof.build() + " build in " + proof.root()
                    + ", not the " + build + " build in " + root + "; run upgrade with the directory and --build"
                    + " upgrade-check ran with, or run upgrade-check again");
        }
        List<String> refused = UpgradeGate.problems(changed, proof.fromVersions(), CorralSetup.VERSION);
        if (!refused.isEmpty()) {
            refused.forEach(problem -> out.println("error: " + problem));
            return 2;
        }
        Repo repo = Repo.load(args.repo(), args.option("build"));
        List<ArchitectureTest> tests = UpgradeCheck.wiredTests(repo);
        Map<Path, StoreSnapshot> snapshots = new LinkedHashMap<>();
        for (Path dir : FreezeStores.findAll(repo)) {
            snapshots.put(dir, StoreSnapshot.of(dir));
        }
        int exit;
        try {
            exit = refreezeAndVerify(repo, top, tests, snapshots, proof, changedPaths, gitDir, out);
        } catch (RuntimeException | Error e) {
            try {
                StoreRewrite.restoreAll(snapshots.values());
            } catch (SetupException restoreFailure) {
                e.addSuppressed(restoreFailure);
            }
            throw e;
        }
        if (exit != 0) {
            StoreRewrite.restoreAll(snapshots.values());
        }
        return exit;
    }

    /** Any exit but 0, thrown ones included, may leave the stores re-frozen: the caller must restore every snapshot. */
    private static int refreezeAndVerify(Repo repo, Path top, List<ArchitectureTest> tests,
            Map<Path, StoreSnapshot> snapshots, UpgradeProof proof, List<String> changed, Path gitDir,
            PrintStream out) {
        ArchitectureTestRun.Outcome refreeze = ArchitectureTestRun.run(repo, tests, REFREEZE);
        List<String> logs = new ArrayList<>(List.of("log: " + refreeze.query().result().log()));
        List<String> behind = new ArrayList<>();
        UpgradeVersions.corralByModule(refreeze.query()).forEach((module, version) -> {
            if (!version.equals(CorralSetup.VERSION)) {
                behind.add("error: " + module + " resolves Corral " + version + ", not " + CorralSetup.VERSION
                        + "; bump it too");
            }
        });
        if (!behind.isEmpty()) {
            return finish(behind, logs, 2, out);
        }
        if (!refreeze.failures().isEmpty()) {
            return finish(refreeze.failures(), logs, 1, out);
        }
        EffectiveConfigs configs = EffectiveConfigs.of(refreeze.query());
        Map<Module, StoreSnapshot> stores = new LinkedHashMap<>();
        for (Module module : tests.stream().map(ArchitectureTest::module).distinct().toList()) {
            Path dir = configs.of(module).storeDir();
            if (!snapshots.containsKey(dir)) {
                return finish(List.of("error: " + module.name() + "'s store " + RepoGit.relative(top, dir)
                        + " was not found before the run"), logs, 2, out);
            }
            stores.put(module, snapshots.get(dir));
        }
        Map<Path, Set<String>> wiredLive =
                idsByStore(stores, module -> Wiring.liveIds(tests, module, Catalog.entries()));
        Map<Path, Set<String>> excluded = idsByStore(stores, Upgrade::excludedIds);
        Map<Module, List<RuleChange>> changes = new LinkedHashMap<>();
        stores.forEach((module, before) -> {
            List<RuleChange> moduleChanges = StoreChanges.of(before, StoreSnapshot.of(before.dir()),
                    Catalog.retiredIds(), wiredLive.get(before.dir()), excluded.get(before.dir()));
            StoreRewrite.apply(before, moduleChanges);
            changes.put(module, moduleChanges);
        });
        ArchitectureTestRun.Outcome verify = ArchitectureTestRun.run(repo, tests, ArchitectureTestRun.WRITES_FORBIDDEN);
        logs.add("log: " + verify.query().result().log());
        if (!verify.failures().isEmpty()) {
            return finish(verify.failures(), logs, 1, out);
        }
        Set<Path> reconciled = stores.values().stream().map(StoreSnapshot::dir).collect(Collectors.toSet());
        List<String> unread = changedOutside(snapshots.values(), reconciled).stream()
                .map(dir -> "error: the re-freeze also wrote " + RepoGit.relative(top, dir) + ", which is not the"
                        + " store archunit.properties gives any module, so upgrade cannot tell what the release"
                        + " changed there; every store is back as it was. Set that store's path in the module's"
                        + " archunit.properties (freeze.store.default.path), commit it, and start again with"
                        + " upgrade-check")
                .toList();
        if (!unread.isEmpty()) {
            return finish(unread, logs, 2, out);
        }
        List<String> report = new ArrayList<>();
        UpgradeVersions.oldest(proof.fromVersions()).ifPresent(version -> report.add("from: " + version));
        report.add("to: " + CorralSetup.VERSION);
        changed.forEach(path -> report.add("changed: " + path));
        List<String> notes = new ArrayList<>();
        changes.forEach((module, moduleChanges) -> {
            report.add("store: " + module.name() + " " + RepoGit.relative(top, stores.get(module).dir()) + " ("
                    + moduleChanges.size() + " rules)");
            report.addAll(changeLines(module.name(), moduleChanges));
            report.add("verified: " + module.name());
            String was = proof.archunitByModule().get(module.name());
            verify.query().byModule().getOrDefault(module.name(), ModuleClasspath.EMPTY).version(Detect.ARCHUNIT)
                    .filter(now -> was != null && !now.equals(was))
                    .ifPresent(now -> notes.add("note: " + module.name() + " ArchUnit " + was + " -> " + now
                            + "; frozen rules outside the Corral architecture tests were not re-frozen"));
        });
        report.addAll(notes);
        UpgradeProof.delete(gitDir);
        return finish(report, logs, 0, out);
    }

    static List<Path> changedOutside(Collection<StoreSnapshot> snapshots, Set<Path> reconciled) {
        return snapshots.stream().filter(snapshot -> !reconciled.contains(snapshot.dir()))
                .filter(snapshot -> !snapshot.sameBytes(StoreSnapshot.of(snapshot.dir())))
                .map(StoreSnapshot::dir).toList();
    }

    static String buildName(BuildTool tool) {
        return tool.name().toLowerCase(Locale.ROOT);
    }

    static List<String> changeLines(String module, List<RuleChange> changes) {
        List<String> lines = new ArrayList<>();
        changes.stream().filter(kind(ChangeKind.REFROZEN)).forEach(change -> lines.add(
                "refrozen: " + module + " " + change.id() + " " + change.before() + " -> " + change.after()));
        changes.stream().filter(kind(ChangeKind.SEEDED)).forEach(change -> lines.add(
                "seeded: " + module + " " + change.id() + "=" + change.after()));
        changes.stream().filter(kind(ChangeKind.REMOVED)).forEach(change -> lines.add(
                "removed: " + module + " " + change.id() + " (retired)"));
        changes.stream().filter(kind(ChangeKind.UNWIRED)).forEach(change -> lines.add(
                "unwired: " + module + " " + change.id() + " (now in " + liveIn(change.id()) + ")"));
        lines.add("unchanged: " + module + " " + changes.stream().filter(kind(ChangeKind.UNCHANGED)).count()
                + " rules");
        return lines;
    }

    private static Predicate<RuleChange> kind(ChangeKind kind) {
        return change -> change.kind() == kind;
    }

    private static String liveIn(String id) {
        return Catalog.entries().stream().filter(entry -> entry.liveRuleIds().contains(id))
                .map(CatalogEntry::simpleName).findFirst().orElse("no catalog entry");
    }

    /** A store several modules read holds the rules of them all, so it gets the ids of every one. */
    static Map<Path, Set<String>> idsByStore(Map<Module, StoreSnapshot> stores, Function<Module, Set<String>> ids) {
        Map<Path, Set<String>> byStore = new HashMap<>();
        stores.forEach((module, store) -> byStore.computeIfAbsent(store.dir(), dir -> new TreeSet<>())
                .addAll(ids.apply(module)));
        return byStore;
    }

    private static Set<String> excludedIds(Module module) {
        return CorralSettings.read(module).keySet().stream().filter(key -> key.startsWith(CorralSettings.EXCLUDE_PREFIX))
                .map(key -> key.substring(CorralSettings.EXCLUDE_PREFIX.length())).collect(Collectors.toSet());
    }

    static int finish(List<String> lines, List<String> logs, int exit, PrintStream out) {
        lines.forEach(out::println);
        logs.forEach(out::println);
        return exit;
    }
}

final class UpgradeGate {

    private static final Pattern IMPORT_LINE =
            Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+?)(?:\\.\\*)?(?:\\s+as\\s+\\w+)?\\s*;?\\s*$");
    private static final String TEXT_BLOCK_QUOTES = "\"\"\"";
    private static final String CORRAL_CLASS_PREFIX = "io.github.milczekt1.corral.";
    private static final String ARCHUNIT_CLASS_PREFIX = "com.tngtech.archunit.";
    private static final Set<String> KEPT_CORRAL_KEYS =
            Set.of("corral.ignore-patterns.fail", "corral.generated-sources");

    private UpgradeGate() { }

    static List<String> problems(List<ChangedFile> files, Set<String> fromVersions, String toVersion) {
        List<String> problems = new ArrayList<>();
        for (ChangedFile file : files) {
            String reason = reason(file, fromVersions, toVersion);
            if (reason != null) {
                problems.add(file.path() + ": " + reason);
            }
        }
        return problems;
    }

    private static String reason(ChangedFile file, Set<String> fromVersions, String toVersion) {
        String path = file.path();
        if (file.before() == null) {
            return "the file was added; an upgrade changes only existing files";
        }
        if (file.after() == null) {
            return "the file was deleted; an upgrade changes only existing files";
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        boolean buildFile = isBuildFile(path, name);
        boolean sourceFile = name.endsWith(".java") || name.endsWith(".kt");
        if (!buildFile && !sourceFile && !name.equals("archunit.properties") && !name.equals("corral.properties")) {
            return "this file is not one an upgrade may change";
        }
        if (buildFile) {
            return versionSwapOnly(file.before(), file.after(), fromVersions, toVersion) ? null
                    : "a build file may only change the Corral version from " + fromVersions + " to " + toVersion;
        }
        if (sourceFile) {
            return withoutCorralImports(file.before()).equals(withoutCorralImports(file.after())) ? null
                    : "a source file may only add or remove imports from " + CORRAL_CLASS_PREFIX + " or "
                            + ARCHUNIT_CLASS_PREFIX;
        }
        Properties before = parsedOrNull(file.before());
        Properties after = parsedOrNull(file.after());
        if (before == null || after == null) {
            return "the file cannot be read as properties";
        }
        if (name.equals("archunit.properties")) {
            return corralClassSwapOnly(before, after) ? null
                    : "archunit.properties may only swap one " + CORRAL_CLASS_PREFIX + " class name for another";
        }
        return corralKeysOnly(before, after) ? null
                : "corral.properties may only add or remove corral.* keys other than corral.exclude.*,"
                        + " corral.ignore-patterns.fail and corral.generated-sources";
    }

    private static boolean isBuildFile(String path, String name) {
        if (name.equals("pom.xml") || name.endsWith(".gradle") || name.endsWith(".gradle.kts")
                || name.equals("gradle.properties")) {
            return true;
        }
        if (!name.endsWith(".toml")) {
            return false;
        }
        String[] parts = path.split("/");
        return parts.length >= 2 && parts[parts.length - 2].equals("gradle");
    }

    private static boolean versionSwapOnly(String before, String after, Set<String> fromVersions, String toVersion) {
        List<String> was = before.lines().toList();
        List<String> now = after.lines().toList();
        if (was.size() != now.size()) {
            return false;
        }
        List<Pattern> versions = fromVersions.stream()
                .map(from -> Pattern.compile("(?<![\\w.-])" + Pattern.quote(from) + "(?![\\w.-])"))
                .toList();
        for (int i = 0; i < was.size(); i++) {
            String line = was.get(i);
            String changed = now.get(i);
            if (!line.equals(changed)
                    && versions.stream().noneMatch(version -> swaps(version, line, changed, toVersion))) {
                return false;
            }
        }
        return true;
    }

    private static boolean swaps(Pattern version, String line, String changed, String toVersion) {
        Matcher matcher = version.matcher(line);
        return matcher.find() && matcher.replaceAll(Matcher.quoteReplacement(toVersion)).equals(changed);
    }

    private static List<String> withoutCorralImports(String text) {
        List<String> kept = new ArrayList<>();
        boolean pastFirstQuotes = false;
        for (String line : text.lines().toList()) {
            // Imports precede every declaration, so every text block and raw string: from the first """ on, all counts.
            pastFirstQuotes |= line.contains(TEXT_BLOCK_QUOTES);
            if (pastFirstQuotes || !corralImportOrBlank(line)) {
                kept.add(line);
            }
        }
        return kept;
    }

    private static boolean corralImportOrBlank(String line) {
        if (line.isBlank()) {
            return true;
        }
        Matcher imported = IMPORT_LINE.matcher(line);
        if (!imported.matches()) {
            return false;
        }
        String name = imported.group(1) + ".";
        return name.startsWith(CORRAL_CLASS_PREFIX) || name.startsWith(ARCHUNIT_CLASS_PREFIX);
    }

    private static Properties parsedOrNull(String text) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(text));
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
        return properties;
    }

    private static boolean corralClassSwapOnly(Properties before, Properties after) {
        if (!before.stringPropertyNames().equals(after.stringPropertyNames())) {
            return false;
        }
        for (String key : before.stringPropertyNames()) {
            String was = before.getProperty(key).strip();
            String now = after.getProperty(key).strip();
            if (!was.equals(now) && !(was.startsWith(CORRAL_CLASS_PREFIX) && now.startsWith(CORRAL_CLASS_PREFIX))) {
                return false;
            }
        }
        return true;
    }

    private static boolean corralKeysOnly(Properties before, Properties after) {
        Set<String> keys = new TreeSet<>(before.stringPropertyNames());
        keys.addAll(after.stringPropertyNames());
        for (String key : keys) {
            String was = before.getProperty(key);
            String now = after.getProperty(key);
            boolean allowed = was != null && now != null ? was.strip().equals(now.strip()) : changeableCorralKey(key);
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    private static boolean changeableCorralKey(String key) {
        return key.startsWith("corral.") && !key.startsWith(CorralSettings.EXCLUDE_PREFIX) && !KEPT_CORRAL_KEYS.contains(key);
    }
}
