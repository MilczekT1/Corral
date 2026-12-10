import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class CorralSetup {

    static final String VERSION = "0.6.2-SNAPSHOT";

    private static final String DOCS_BASE = "https://github.com/MilczekT1/Corral/blob/";

    private static final String USAGE = "usage: java CorralSetup.java <command> [repo] [options]\n"
            + "commands:\n"
            + "  version    print the Corral version and the documentation URL\n"
            + "  catalog    list every group and standalone rule, one TAB-separated line each;\n"
            + "             --canaries <dir> also writes each entry's canary files there";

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
                default -> throw new SetupException("unknown command: " + parsed.command() + "\n" + USAGE);
            }
            return 0;
        } catch (SetupException e) {
            out.println("error: " + e.getMessage());
            return 2;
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

    private Marker() {
    }

    static String line() {
        return LINE;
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
