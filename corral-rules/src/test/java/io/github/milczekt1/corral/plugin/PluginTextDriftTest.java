package io.github.milczekt1.corral.plugin;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.milczekt1.corral.groups.EveryPublishedGroup;
import io.github.milczekt1.corral.groups.EveryStandaloneRule;
import io.github.milczekt1.corral.reflect.PublishedRules;
import io.github.milczekt1.corral.settings.CorralSettings;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class PluginTextDriftTest {

    /** Resolved from the module directory, where Surefire runs; the reactor root is the fallback. */
    private static final List<Path> PLUGINS_LOCATIONS = List.of(Path.of("..", "plugins"), Path.of("plugins"));

    private static final List<Path> DOCS_LOCATIONS = List.of(Path.of("..", "docs"), Path.of("docs"));

    private static final Pattern CORRAL_CLASS =
            Pattern.compile("io\\.github\\.milczekt1\\.corral(?:\\.[a-z][a-z0-9]*)+\\.[A-Z]\\w*");

    private static final Pattern CORRAL_KEY_OR_ID = Pattern.compile("(?<![\\w.])corral\\.[a-z0-9]+(?:[.-][a-z0-9]+)*");

    private static final Pattern ARCHUNIT_PROPERTY =
            Pattern.compile("(?<![\\w.])(?:archunit\\.)?(freeze\\.[A-Za-z.]*[A-Za-z]|failureDisplayFormat)");

    private static final Pattern DOCS_LINK = Pattern.compile("(?<![\\w./-])docs/([a-z0-9-]+\\.md)(?:#([a-z0-9-]+))?");

    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.*?)\\s*$");

    private record Found(Path file, MatchResult match) {

        String where() {
            return file + ": " + match.group();
        }
    }

    @Test
    void everyCorralClassNamedUnderPluginsExists() throws IOException {
        assertEveryMatch(CORRAL_CLASS, match -> classExists(match.group()),
                "these Corral classes do not exist; rename them under plugins/ or restore the class");
    }

    @Test
    void everyCorralKeyOrIdNamedUnderPluginsExists() throws IOException {
        Set<String> ids = new HashSet<>(PublishedRules.idsOf(EveryPublishedGroup.class));
        ids.addAll(PublishedRules.idsOf(EveryStandaloneRule.class));
        Set<String> known = new HashSet<>(ids);
        known.addAll(settingsConstants());
        known.add(CorralSettings.FILE);
        known.add(CorralSettings.EXCLUDE_PREFIX.substring(0, CorralSettings.EXCLUDE_PREFIX.length() - 1));
        ids.forEach(id -> known.add(CorralSettings.EXCLUDE_PREFIX + id));

        assertEveryMatch(CORRAL_KEY_OR_ID, match -> known.contains(match.group()),
                "these corral.* names are neither a published rule id nor a Corral setting");
    }

    @Test
    void everyArchUnitPropertyNamedUnderPluginsIsDocumented() throws IOException {
        String documented = Files.readString(docs().resolve("configuration.md"))
                + Files.readString(docs().resolve("freezing.md"));

        assertEveryMatch(ARCHUNIT_PROPERTY, match -> documented.contains(match.group(1)),
                "these ArchUnit properties are in neither docs/configuration.md nor docs/freezing.md");
    }

    @Test
    void everyDocsLinkUnderPluginsResolves() throws IOException {
        assertEveryMatch(DOCS_LINK, match -> resolves(match.group(1), match.group(2)),
                "these docs links name a missing file or a heading the file does not have");
    }

    private static void assertEveryMatch(Pattern pattern, Predicate<MatchResult> valid, String problem)
            throws IOException {
        List<Found> found = findUnderPlugins(pattern);
        assertFalse(found.isEmpty(), () -> "nothing under " + plugins() + " matches " + pattern
                + "; the check would pass vacuously");

        List<String> invalid = found.stream().filter(each -> !valid.test(each.match())).map(Found::where)
                .distinct().toList();
        assertTrue(invalid.isEmpty(), () -> problem + ":\n" + String.join("\n", invalid));
    }

    private static List<Found> findUnderPlugins(Pattern pattern) throws IOException {
        List<Found> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(plugins())) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                // Do not use Files.readString: it throws on a binary file such as an icon or .DS_Store.
                Matcher matcher = pattern.matcher(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                while (matcher.find()) {
                    found.add(new Found(file, matcher.toMatchResult()));
                }
            }
        }
        return found;
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name, false, PluginTextDriftTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static Set<String> settingsConstants() {
        Set<String> constants = new HashSet<>();
        for (Field field : CorralSettings.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                try {
                    constants.add((String) field.get(null));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return constants;
    }

    private static boolean resolves(String file, String anchor) {
        Path doc = docs().resolve(file);
        if (!Files.isRegularFile(doc)) {
            return false;
        }
        return anchor == null || headingSlugs(doc).contains(anchor);
    }

    private static Set<String> headingSlugs(Path doc) {
        Set<String> slugs = new HashSet<>();
        boolean inCodeBlock = false;
        try {
            for (String line : Files.readAllLines(doc)) {
                if (line.startsWith("```")) {
                    inCodeBlock = !inCodeBlock;
                    continue;
                }
                Matcher heading = HEADING.matcher(line);
                if (!inCodeBlock && heading.matches()) {
                    slugs.add(heading.group(1).toLowerCase(Locale.ROOT)
                            .replaceAll("[^\\p{L}\\p{N} _-]", "")
                            .replace(' ', '-'));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + doc, e);
        }
        return slugs;
    }

    private static Path plugins() {
        return firstDirectory(PLUGINS_LOCATIONS);
    }

    private static Path docs() {
        return firstDirectory(DOCS_LOCATIONS);
    }

    private static Path firstDirectory(List<Path> candidates) {
        return candidates.stream()
                .filter(Files::isDirectory)
                .findFirst()
                .orElseThrow(() -> new AssertionError("none of " + candidates + " exists; run this test from the"
                        + " corral-rules module or the reactor root"));
    }
}
