package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FoundFileTest {

    @Test
    void valuesAreDecodedAsArchUnitLoadsTheFile() throws ReflectiveOperationException {
        Class<?> type = SetupProgram.type("FoundFile");
        Constructor<?> constructor = type.getDeclaredConstructor(Path.class, boolean.class, boolean.class, String.class,
                boolean.class, byte[].class);
        constructor.setAccessible(true);
        Object file = constructor.newInstance(Path.of("archunit.properties"), false, true, ":app", true,
                "freeze.store.default.path=caf\u00e9".getBytes(StandardCharsets.ISO_8859_1));
        Method values = type.getDeclaredMethod("values");
        values.setAccessible(true);

        assertThat(((Map<?, ?>) values.invoke(file)).get("freeze.store.default.path")).isEqualTo("caf\u00e9");
    }
}
