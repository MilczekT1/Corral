import java.io.PrintStream;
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
            + "  catalog    list every group and standalone rule, one TAB-separated line each";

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
                case "catalog" -> catalog(out);
                default -> throw new SetupException("unknown command: " + parsed.command() + "\n" + USAGE);
            }
            return 0;
        } catch (SetupException e) {
            out.println("error: " + e.getMessage());
            return 2;
        }
    }

    private static void catalog(PrintStream out) {
        for (CatalogEntry entry : Catalog.entries()) {
            out.println(entry.line());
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
                null));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.TestingJunitRulesGroup",
                "io.github.milczekt1.corral.groups.TestingRulesGroup",
                Preselection.NEVER,
                List.of(),
                List.of(
                    "corral.test.junit.no-disabled-without-reason",
                    "corral.test.no-junit4"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.TestingMockitoRulesGroup",
                "io.github.milczekt1.corral.groups.TestingRulesGroup",
                Preselection.NEVER,
                List.of(),
                List.of(
                    "corral.test.mockito.no-static-mocking",
                    "corral.test.mockito.no-construction-mocking"),
                List.of(),
                null));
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
                null));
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
                null));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.JakartaPersistenceRulesGroup",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jakarta.persistent-class-must-have-no-arg-constructor"),
                List.of(),
                null));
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
                null));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.SecurityRulesGroup",
                null,
                Preselection.ALWAYS,
                List.of(),
                List.of("corral.security.no-jdbc-statement"),
                List.of(),
                null));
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
                null));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.ConcurrencyRulesGroup",
                null,
                Preselection.ALWAYS,
                List.of(),
                List.of(
                    "corral.concurrency.no-object-monitor-methods",
                    "corral.concurrency.no-manual-thread-creation"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.ExceptionRulesGroup",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.exception.no-generic-exception-thrown"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.GROUP,
                "io.github.milczekt1.corral.groups.experimental.JacksonRulesGroup",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jackson.static-object-mapper-must-be-final"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.nomutablestaticstate.NoMutableStaticStateRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.test.no-mutable-static-state"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.dependencies.nojavax.NoJavaxRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.dependencies.no-javax"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nointernalapi.NoInternalApiRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-internal-api"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nolegacydateapi.NoLegacyDateApiRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-legacy-date-api"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nolegacysynchronizedcollections.NoLegacySynchronizedCollectionsRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-legacy-synchronized-collections"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nooptionalfields.NoOptionalFieldsRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-optional-fields"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.nooptionalmethodparameters.NoOptionalMethodParametersRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.no-optional-method-parameters"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.java.serializablemustdeclareserialversionuid.SerializableMustDeclareSerialVersionUidRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.java.serializable-must-declare-serial-version-uid"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.nolegacymockbeanandspybean.NoLegacyMockBeanAndSpyBeanRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.test.spring.no-legacy-mockbean-and-spybean"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.novalueonfield.NoValueOnFieldRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.no-value-on-field"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.norepositoryincontroller.NoRepositoryInControllerRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.no-repository-in-controller"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.notransactionalincontroller.NoTransactionalInControllerRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.no-transactional-in-controller"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.concurrency.nofuturegetwithouttimeout.NoFutureGetWithoutTimeoutRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.concurrency.no-future-get-without-timeout"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.naming.lowercasepackages.LowercasePackagesRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.naming.packages-must-be-lowercase"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jackson.noannotationsonentity.NoAnnotationsOnEntityRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jackson.no-annotations-on-entity"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.layering.notestlibrariesinproduction.NoTestLibrariesInProductionRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.layering.no-test-libraries-in-production"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jakarta.noeagertooneassociation.NoEagerToOneAssociationRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jakarta.no-eager-to-one-association"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.jakarta.noeagercollection.NoEagerCollectionRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.jakarta.no-eager-collection"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.shedlock.nolocknameover64chars.NoLockNameOver64CharsRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.shedlock.no-lock-name-over-64-chars"),
                List.of(),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.spring.configurationpropertiesmustuseprojectprefix.ConfigurationPropertiesMustUseProjectPrefixRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.spring.configuration-properties-must-use-project-prefix"),
                List.of("corral.property-prefix"),
                null));
        list.add(new CatalogEntry(Kind.STANDALONE,
                "io.github.milczekt1.corral.rules.testing.testclassnamingconvention.TestClassNamingConventionRule",
                null,
                Preselection.NEVER,
                List.of(),
                List.of("corral.test.class-names-must-end-with-test-or-it"),
                List.of(),
                null));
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
