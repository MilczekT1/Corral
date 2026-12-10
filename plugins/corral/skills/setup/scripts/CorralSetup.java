import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

public final class CorralSetup {

    static final String VERSION = "0.6.2-SNAPSHOT";

    private static final String DOCS_BASE = "https://github.com/MilczekT1/Corral/blob/";

    private static final String USAGE = "usage: java CorralSetup.java <command> [repo] [options]\n"
            + "commands:\n"
            + "  version    print the Corral version and the documentation URL\n"
            + "  catalog    list every group and standalone rule, one TAB-separated line each;\n"
            + "             --canaries <dir> also writes each entry's canary files there\n"
            + "  check      verify the wiring in [repo]; --only <n,...> selects lines, --strict fails on\n"
            + "             UNVERIFIED, --build maven|gradle picks the build tool";

    private CorralSetup() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out));
    }

    static int run(String[] args, PrintStream out) {
        try {
            Args parsed = Args.parse(args);
            switch (parsed.command()) {
                case "version" -> version(out);
                case "catalog" -> catalog(parsed, out);
                case "check" -> {
                    return check(parsed, out);
                }
                default -> throw new SetupException("unknown command: " + parsed.command() + "\n" + USAGE);
            }
            return 0;
        } catch (SetupException e) {
            out.println("error: " + e.getMessage());
            return 2;
        }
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
    }
}

enum Kind { GROUP, STANDALONE }

enum Preselection { ALWAYS, NEVER, IF_PRESENT }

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
}

record CatalogEntry(Kind kind, String className, String nestedIn, Preselection preselection,
        List<String> preselectCoordinates, List<String> ruleIds, List<String> requiredSettings, Canary canary) {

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
                preselectionField(),
                String.join(",", ruleIds),
                requiredSettings.isEmpty() ? "-" : String.join(",", requiredSettings),
                canary == null ? "-" : canary.ruleId(),
                canary == null ? "-" : canary.sourceSet().name().toLowerCase(Locale.ROOT),
                canary == null || canary.requires().isEmpty() ? "-" : String.join(",", canary.requires()));
    }

    private String preselectionField() {
        return switch (preselection) {
            case ALWAYS -> "always";
            case NEVER -> "never";
            case IF_PRESENT -> "if:" + String.join("|", preselectCoordinates);
        };
    }
}

/** Must match corral-rules; SetupCatalogTest fails with the line to paste. */
final class Catalog {

    private static final List<CatalogEntry> ENTRIES = build();

    private Catalog() {
    }

    static List<CatalogEntry> entries() {
        return ENTRIES;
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
                Preselection.ALWAYS,
                List.of(),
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
                Preselection.NEVER,
                List.of(),
                List.of(
                    "corral.test.junit.no-disabled-without-reason",
                    "corral.test.no-junit4"),
                List.of(),
                Canaries.of("TestingJunitRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.TestingMockitoRulesGroup",
                "io.github.milczekt1.corral.groups.TestingRulesGroup",
                Preselection.NEVER,
                List.of(),
                List.of(
                    "corral.test.mockito.no-static-mocking",
                    "corral.test.mockito.no-construction-mocking"),
                List.of(),
                Canaries.of("TestingMockitoRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.LoggingRulesGroup",
                null,
                Preselection.ALWAYS,
                List.of(),
                List.of(
                    "corral.logging.no-system-out",
                    "corral.logging.no-system-err",
                    "corral.logging.no-print-stack-trace"),
                List.of(),
                Canaries.of("LoggingRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.JakartaMigrationRulesGroup",
                null,
                Preselection.IF_PRESENT,
                List.of(
                    "jakarta.validation:jakarta.validation-api",
                    "jakarta.persistence:jakarta.persistence-api",
                    "jakarta.servlet:jakarta.servlet-api"),
                List.of(
                    "corral.jakarta.no-javax-validation",
                    "corral.jakarta.no-javax-persistence",
                    "corral.jakarta.no-javax-servlet"),
                List.of(),
                Canaries.of("JakartaMigrationRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.JakartaPersistenceRulesGroup",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jakarta.persistent-class-must-have-no-arg-constructor"),
                List.of(),
                Canaries.of("JakartaPersistenceRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.SpringRulesGroup",
                null,
                Preselection.IF_PRESENT,
                List.of("org.springframework:spring-context"),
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
                Preselection.ALWAYS,
                List.of(),
                List.of("corral.security.no-jdbc-statement"),
                List.of(),
                Canaries.of("SecurityRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.JavaCorrectnessRulesGroup",
                null,
                Preselection.ALWAYS,
                List.of(),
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
                Preselection.ALWAYS,
                List.of(),
                List.of(
                    "corral.concurrency.no-object-monitor-methods",
                    "corral.concurrency.no-manual-thread-creation"),
                List.of(),
                Canaries.of("ConcurrencyRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.ExceptionRulesGroup",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.exception.no-generic-exception-thrown"),
                List.of(),
                Canaries.of("ExceptionRulesGroup")));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.JacksonRulesGroup",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jackson.static-object-mapper-must-be-final"),
                List.of(),
                Canaries.of("JacksonRulesGroup")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.nomutablestaticstate.NoMutableStaticStateRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.test.no-mutable-static-state"),
                List.of(),
                Canaries.of("NoMutableStaticStateRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.dependencies.nojavax.NoJavaxRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.dependencies.no-javax"),
                List.of(),
                Canaries.of("NoJavaxRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nointernalapi.NoInternalApiRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-internal-api"),
                List.of(),
                Canaries.of("NoInternalApiRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nolegacydateapi.NoLegacyDateApiRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-legacy-date-api"),
                List.of(),
                Canaries.of("NoLegacyDateApiRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nolegacysynchronizedcollections.NoLegacySynchronizedCollectionsRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-legacy-synchronized-collections"),
                List.of(),
                Canaries.of("NoLegacySynchronizedCollectionsRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nooptionalfields.NoOptionalFieldsRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-optional-fields"),
                List.of(),
                Canaries.of("NoOptionalFieldsRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nooptionalmethodparameters.NoOptionalMethodParametersRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-optional-method-parameters"),
                List.of(),
                Canaries.of("NoOptionalMethodParametersRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.serializablemustdeclareserialversionuid.SerializableMustDeclareSerialVersionUidRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.serializable-must-declare-serial-version-uid"),
                List.of(),
                Canaries.of("SerializableMustDeclareSerialVersionUidRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.nolegacymockbeanandspybean.NoLegacyMockBeanAndSpyBeanRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.test.spring.no-legacy-mockbean-and-spybean"),
                List.of(),
                Canaries.of("NoLegacyMockBeanAndSpyBeanRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.novalueonfield.NoValueOnFieldRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.no-value-on-field"),
                List.of(),
                Canaries.of("NoValueOnFieldRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.norepositoryincontroller.NoRepositoryInControllerRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.no-repository-in-controller"),
                List.of(),
                Canaries.of("NoRepositoryInControllerRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.notransactionalincontroller.NoTransactionalInControllerRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.no-transactional-in-controller"),
                List.of(),
                Canaries.of("NoTransactionalInControllerRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.concurrency.nofuturegetwithouttimeout.NoFutureGetWithoutTimeoutRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.concurrency.no-future-get-without-timeout"),
                List.of(),
                Canaries.of("NoFutureGetWithoutTimeoutRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.naming.lowercasepackages.LowercasePackagesRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.naming.packages-must-be-lowercase"),
                List.of(),
                Canaries.of("LowercasePackagesRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jackson.noannotationsonentity.NoAnnotationsOnEntityRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jackson.no-annotations-on-entity"),
                List.of(),
                Canaries.of("NoAnnotationsOnEntityRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.layering.notestlibrariesinproduction.NoTestLibrariesInProductionRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.layering.no-test-libraries-in-production"),
                List.of(),
                Canaries.of("NoTestLibrariesInProductionRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jakarta.noeagertooneassociation.NoEagerToOneAssociationRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jakarta.no-eager-to-one-association"),
                List.of(),
                Canaries.of("NoEagerToOneAssociationRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jakarta.noeagercollection.NoEagerCollectionRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jakarta.no-eager-collection"),
                List.of(),
                Canaries.of("NoEagerCollectionRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.shedlock.nolocknameover64chars.NoLockNameOver64CharsRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.shedlock.no-lock-name-over-64-chars"),
                List.of(),
                Canaries.of("NoLockNameOver64CharsRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.configurationpropertiesmustuseprojectprefix.ConfigurationPropertiesMustUseProjectPrefixRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.configuration-properties-must-use-project-prefix"),
                List.of("corral.property-prefix"),
                Canaries.of("ConfigurationPropertiesMustUseProjectPrefixRule")));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.testclassnamingconvention.TestClassNamingConventionRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.test.class-names-must-end-with-test-or-it"),
                List.of(),
                Canaries.of("TestClassNamingConventionRule")));
        return List.copyOf(list);
    }
}

final class SetupException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SetupException(String message) {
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
    private static final Set<String> SKIPPED_DIRECTORIES =
            Set.of(".git", "target", "build", "out", ".gradle", "node_modules");
    private static final long MAX_BYTES = 1024 * 1024;

    private Marker() {
    }

    static String line() {
        return LINE;
    }

    static List<Path> find(Path root) {
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    boolean skipped = !dir.equals(root) && SKIPPED_DIRECTORIES.contains(dir.getFileName().toString());
                    return skipped ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && attrs.size() <= MAX_BYTES && containsMarker(file)) {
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

    private static boolean containsMarker(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8).contains(LINE);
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
        boolean pom = Files.isRegularFile(absolute.resolve("pom.xml"));
        boolean gradle = Files.isRegularFile(absolute.resolve("settings.gradle"))
                || Files.isRegularFile(absolute.resolve("settings.gradle.kts"));
        BuildTool tool = chooseTool(absolute, buildOption, pom, gradle);
        if (tool == BuildTool.GRADLE) {
            throw new SetupException("Gradle repositories are not supported yet");
        }
        return new Repo(absolute, tool, mavenWrapper(absolute), new MavenModules(absolute).load());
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

    private static List<String> mavenWrapper(Path root) {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path wrapper = root.resolve(windows ? "mvnw.cmd" : "mvnw");
        if (Files.isRegularFile(wrapper)) {
            return List.of(wrapper.toString());
        }
        return List.of(windows ? "mvn.cmd" : "mvn");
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
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Element project = factory.newDocumentBuilder().parse(pom.toFile()).getDocumentElement();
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
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new SetupException("cannot parse " + pom + ": " + e.getMessage());
        }
        return names;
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
        boolean rules = hasMain && mainKotlin.isEmpty() && mainJava.stream().allMatch(file -> read(file).contains("@ArchTest"));
        return new Module(name, dir, hasMain, hasTest, rules);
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

    static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SetupException("cannot read " + file + ": " + e.getMessage());
        }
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

    static List<ArchitectureTest> find(Repo repo) {
        Wiring wiring = new Wiring(repo);
        List<ArchitectureTest> found = new ArrayList<>();
        for (Module module : repo.modules()) {
            for (Path file : ModuleScan.sources(module.dir(), "src/test/java", ".java")) {
                String text = withoutComments(ModuleScan.read(file));
                if (ANALYZE.matcher(text).find()) {
                    wiring.candidate(module, file, text).ifPresent(found::add);
                }
            }
        }
        return found;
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

    private static String withoutComments(String text) {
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

record ModuleConfig(Module module, Path archunitFile, Map<String, String> archunit,
        Path corralFile, Map<String, String> corral, Path storeDir) {

    static final String STORE_PATH_KEY = "freeze.store.default.path";
    private static final String DEFAULT_STORE = "archunit_store";

    static ModuleConfig read(Module module) {
        Path archunitFile = module.dir().resolve("src/test/resources/archunit.properties");
        Path corralFile = module.dir().resolve("src/test/resources/corral.properties");
        Map<String, String> archunit = properties(archunitFile);
        Map<String, String> corral = properties(corralFile);
        String configured = archunit.getOrDefault(STORE_PATH_KEY, "");
        Path storeDir = module.dir().resolve(configured.isBlank() ? DEFAULT_STORE : configured).normalize();
        return new ModuleConfig(module, archunitFile, archunit, corralFile, corral, storeDir);
    }

    private static Map<String, String> properties(Path file) {
        if (!Files.isRegularFile(file)) {
            return Map.of();
        }
        String text = ModuleScan.read(file);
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
}

final class Ci {

    private static final List<String> OTHER = List.of("Jenkinsfile", ".gitlab-ci.yml", ".circleci/config.yml",
            "azure-pipelines.yml", "bitbucket-pipelines.yml", ".travis.yml");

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

    static List<Path> otherCiFiles(Path root) {
        return OTHER.stream().map(root::resolve).filter(Files::isRegularFile).toList();
    }
}

final class FilesChecks {

    private static final String FORMAT_CLASS = "io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat";
    private static final List<String> STORE_WRITE_SWITCHES = List.of("freeze.store.default.allowStoreCreation",
            "freeze.store.default.allowStoreUpdate", "freeze.refreeze");
    private static final Set<String> CORRAL_KEYS = Set.of("corral.base-package", "corral.property-prefix",
            "corral.ignore-patterns.fail", "corral.generated-sources");
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*+(?:\\.[A-Za-z_$][A-Za-z0-9_$]*+)*+$");
    private static final Pattern PROPERTY_NAME = Pattern.compile("^[a-z0-9][a-z0-9-]*+(?:\\.[a-z0-9][a-z0-9-]*+)*+$");
    private static final Pattern RULE_ID = Pattern.compile("^[a-z0-9]++(?:\\.[a-z0-9-]++)++$");
    private static final Pattern BUILD_LINE = Pattern.compile(
            "(mvnw|mvn|gradlew|gradle)\\b.*\\b(test|verify|install|package|build|check)\\b");
    private static final String ALLOW_STORE_UPDATE_OFF = "-Darchunit.freeze.store.default.allowStoreUpdate=false";
    private static final int GIT_TIMEOUT_SECONDS = 30;

    private FilesChecks() {
    }

    static LineResult line2(Repo repo) {
        List<String> failures = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            String name = module.name();
            ModuleConfig config;
            try {
                config = ModuleConfig.read(module);
            } catch (SetupException e) {
                failures.add(name + ": " + e.getMessage());
                continue;
            }
            if (!Files.isRegularFile(config.archunitFile())) {
                failures.add(name + ": " + repo.relative(config.archunitFile()) + " does not exist");
                continue;
            }
            Map<String, String> values = config.archunit();
            if (values.getOrDefault(ModuleConfig.STORE_PATH_KEY, "").isBlank()) {
                failures.add(name + ": " + ModuleConfig.STORE_PATH_KEY + " is missing or blank");
            }
            if (!FORMAT_CLASS.equals(values.get("failureDisplayFormat"))) {
                failures.add(name + ": failureDisplayFormat must be " + FORMAT_CLASS);
            }
            if (!values.containsKey("freeze.store")) {
                failures.add(name + ": freeze.store is missing");
            }
            for (String key : STORE_WRITE_SWITCHES) {
                if (values.containsKey(key)) {
                    failures.add(name + ": " + key + " is set; remove it so the store stays read-only in CI");
                }
            }
        }
        return result(2, failures, "archunit.properties is complete and does not unlock the store",
                " problem(s) in archunit.properties");
    }

    static LineResult line3(Repo repo, List<ArchitectureTest> tests) {
        List<String> failures = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            ModuleConfig config;
            try {
                config = ModuleConfig.read(module);
            } catch (SetupException e) {
                failures.add(module.name() + ": " + e.getMessage());
                continue;
            }
            Map<String, String> corral = config.corral();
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
                if (corral.getOrDefault(key, "").isBlank()) {
                    failures.add(module.name() + ": " + key + " is required by a wired rule and is missing or blank in "
                            + repo.relative(config.corralFile()));
                }
            }
            corral.forEach((key, value) -> problemWith(key, value)
                    .ifPresent(problem -> failures.add(module.name() + ": " + key + " " + problem)));
        }
        return result(3, failures, "corral.properties holds every required setting and only valid keys",
                " problem(s) in corral.properties");
    }

    private static Optional<String> problemWith(String key, String value) {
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
        if (key.startsWith("corral.exclude.")) {
            String id = key.substring("corral.exclude.".length());
            if (!RULE_ID.matcher(id).matches()) {
                return Optional.of("is not the shape of an exclusion; '" + id + "' is not a rule id");
            }
            return value.isBlank() ? Optional.of("needs a reason as the value") : Optional.empty();
        }
        return CORRAL_KEYS.contains(key) ? Optional.empty() : Optional.of("is not a key Corral defines");
    }

    static LineResult line7(Repo repo) {
        List<String> failures = new ArrayList<>();
        List<String> unverified = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            ModuleConfig config;
            try {
                config = ModuleConfig.read(module);
            } catch (SetupException e) {
                unverified.add(module.name() + ": " + e.getMessage());
                continue;
            }
            String stored = repo.relative(config.storeDir()) + "/stored.rules";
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

    static LineResult line10(Repo repo) {
        try {
            return guardedStore(repo);
        } catch (SetupException e) {
            return new LineResult(10, Status.UNVERIFIED, "the CI guard could not be checked", List.of(e.getMessage()));
        }
    }

    private static LineResult guardedStore(Repo repo) {
        List<Path> workflows = Ci.githubWorkflows(repo.root());
        if (workflows.isEmpty()) {
            List<Path> others = Ci.otherCiFiles(repo.root());
            if (others.isEmpty()) {
                return new LineResult(10, Status.UNVERIFIED, "no CI found", List.of());
            }
            return new LineResult(10, Status.UNVERIFIED, "CI is not GitHub Actions; read it to confirm the store guard",
                    others.stream().map(repo::relative).toList());
        }
        List<String> storePaths = new ArrayList<>();
        for (Module module : repo.modulesWithCode()) {
            Path store = ModuleConfig.read(module).storeDir();
            storePaths.add(module.dir().relativize(store).toString().replace('\\', '/'));
        }
        for (Path workflow : workflows) {
            for (List<String> job : jobs(ModuleScan.read(workflow))) {
                if (guards(job, storePaths, repo.tool() == BuildTool.MAVEN)) {
                    return new LineResult(10, Status.PASS,
                            "CI fails when the build changes a freeze store (" + repo.relative(workflow) + ")", List.of());
                }
            }
        }
        return new LineResult(10, Status.FAIL, "no GitHub workflow job fails when the build changes a freeze store",
                List.of("after the build step, run git status --porcelain over " + String.join(", ", storePaths)
                        + " and fail on output, in the same job"));
    }

    private static boolean guards(List<String> job, List<String> storePaths, boolean maven) {
        for (int build = 0; build < job.size(); build++) {
            String line = job.get(build);
            if (!BUILD_LINE.matcher(line).find()) {
                continue;
            }
            if (maven && line.contains(ALLOW_STORE_UPDATE_OFF)) {
                return true;
            }
            for (int diff = build + 1; diff < job.size(); diff++) {
                if (job.get(diff).contains("git status --porcelain") && namesEvery(job.subList(diff, job.size()), storePaths)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean namesEvery(List<String> lines, List<String> storePaths) {
        return storePaths.stream().allMatch(path -> lines.stream().anyMatch(line -> line.contains(path)));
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

    static LineResult line11(Repo repo) {
        List<String> found = Marker.find(repo.root()).stream().map(repo::relative).toList();
        return result(11, found, "no temporary setup file is left behind", " leftover setup file(s); delete them");
    }

    private static LineResult result(int number, List<String> failures, String passSummary, String failSuffix) {
        if (failures.isEmpty()) {
            return new LineResult(number, Status.PASS, passSummary, List.of());
        }
        return new LineResult(number, Status.FAIL, failures.size() + failSuffix, failures);
    }
}

final class Check {

    private static final List<Integer> IMPLEMENTED = List.of(1, 2, 3, 7, 8, 9, 10, 11);

    private Check() {
    }

    static List<Integer> implemented() {
        return IMPLEMENTED;
    }

    static int run(Repo repo, Set<Integer> only, boolean strict, PrintStream out) {
        List<ArchitectureTest> tests = Wiring.find(repo);
        Map<Integer, LineResult> results = new TreeMap<>();
        for (int number : IMPLEMENTED) {
            if (only.isEmpty() || only.contains(number)) {
                results.put(number, line(number, repo, tests));
            }
        }
        int[] counts = new int[Status.values().length];
        for (LineResult result : results.values()) {
            counts[result.status().ordinal()]++;
            out.println("[" + result.number() + "] " + result.status() + " " + result.summary());
            result.details().forEach(detail -> out.println("    " + detail));
        }
        int failed = counts[Status.FAIL.ordinal()];
        int unverified = counts[Status.UNVERIFIED.ordinal()];
        out.println("result: " + failed + " failed, " + unverified + " unverified, "
                + counts[Status.PASS.ordinal()] + " passed");
        return failed > 0 || strict && unverified > 0 ? 1 : 0;
    }

    private static LineResult line(int number, Repo repo, List<ArchitectureTest> tests) {
        return switch (number) {
            case 1 -> line1(repo, tests);
            case 2 -> FilesChecks.line2(repo);
            case 3 -> FilesChecks.line3(repo, tests);
            case 7 -> FilesChecks.line7(repo);
            case 8 -> FilesChecks.line8(repo);
            case 9 -> line9(repo, tests);
            case 10 -> FilesChecks.line10(repo);
            case 11 -> FilesChecks.line11(repo);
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
