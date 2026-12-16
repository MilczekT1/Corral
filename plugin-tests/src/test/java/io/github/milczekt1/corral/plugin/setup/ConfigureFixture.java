package io.github.milczekt1.corral.plugin.setup;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class ConfigureFixture {

    static final String SELECTION = "TestingRulesGroup,LoggingRulesGroup,JavaCorrectnessRulesGroup";
    static final String AFTER = "src/test/resources/fixtures/after/maven-shared/";
    static final String RULES = "architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java";
    static final String CORE_TEST = "core/src/test/java/com/acme/core/architecture/ArchitectureTest.java";
    static final String APP_TEST = "app/src/test/java/com/acme/app/architecture/ArchitectureTest.java";
    static final String CORE_PROPERTIES = "core/src/test/resources/archunit.properties";
    static final String APP_PROPERTIES = "app/src/test/resources/archunit.properties";
    static final List<String> GENERATED = List.of(RULES, CORE_TEST, APP_TEST, CORE_PROPERTIES, APP_PROPERTIES);

    private ConfigureFixture() {
    }

    static Path strippedCopy() {
        Path repo = FixtureRepo.copy("maven-shared");
        for (String file : GENERATED) {
            try {
                Files.delete(repo.resolve(file));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return repo;
    }

    static Result configure(Path repo, String... options) {
        String[] args = new String[options.length + 2];
        args[0] = "configure";
        args[1] = repo.toString();
        System.arraycopy(options, 0, args, 2, options.length);
        return SetupProgram.run(args);
    }

    static Result configureShared(Path repo, String... extra) {
        String[] options = new String[extra.length + 4];
        options[0] = "--select";
        options[1] = SELECTION;
        options[2] = "--shared";
        options[3] = "architecture-rules";
        System.arraycopy(extra, 0, options, 4, extra.length);
        return configure(repo, options);
    }
}
