package com.cogitosum.setup;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DatabaseConfigurationStoreTest {

    private static final Path DEFAULT_CONFIGURATION_FILE =
            Path.of("c:/accounting/database/database.properties");

    @Test
    void defaultStorePathMatchesSpringConfigurationImport() throws Exception {
        String expectedImport = "optional:file:${APP_DATABASE_CONFIG_PATH:"
                + DEFAULT_CONFIGURATION_FILE.toString().replace('\\', '/') + "}";
        var applicationConfiguration = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .getFirst();

        assertEquals(expectedImport, applicationConfiguration.getProperty("spring.config.import"));
        assertEquals(DEFAULT_CONFIGURATION_FILE,
                DatabaseConfigurationStore.resolveConfigurationPath(null));
    }

    @Test
    void usesTheSameEnvironmentOverrideAsSpringConfigurationImport() {
        Path configuredPath = Path.of("C:\\data\\accounting.properties");

        assertEquals(configuredPath,
                DatabaseConfigurationStore.resolveConfigurationPath(configuredPath.toString()));
    }
}
