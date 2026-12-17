package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class PropertiesTextTest {

    private static String escape(String value) throws ReflectiveOperationException {
        Method escape = SetupProgram.type("PropertiesText").getDeclaredMethod("escape", String.class);
        escape.setAccessible(true);
        return (String) escape.invoke(null, value);
    }

    @Test
    void anEscapedValueReadsBackFromTheBytesArchUnitLoads() throws ReflectiveOperationException, IOException {
        String line = "freeze.store.default.path=" + escape("caf\u00e9\\store");
        Properties properties = new Properties();
        properties.load(new ByteArrayInputStream(line.getBytes(StandardCharsets.UTF_8)));

        assertThat(line).isEqualTo("freeze.store.default.path=caf\\u00e9\\\\store");
        assertThat(properties.getProperty("freeze.store.default.path")).isEqualTo("caf\u00e9\\store");
    }
}
