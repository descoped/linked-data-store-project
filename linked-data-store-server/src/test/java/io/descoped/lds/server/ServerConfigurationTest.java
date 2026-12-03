package io.descoped.lds.server;

import io.descoped.config.ConfigurationException;
import io.descoped.config.DynamicConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The configuration of the server as the image is given it: an environment variable that starts with {@code LDS_}
 * sets the key a file has, a system property wins over it, and a variable that sets no key stops the start. The
 * files under the working directory are looked for in an empty directory, so a developer's own {@code conf/} or
 * {@code conf_dev/} in the module does not change what the tests see.
 */
class ServerConfigurationTest {

    @TempDir
    Path directory;

    private DynamicConfiguration configuration(Map<String, String> environment, Map<String, String> systemProperties) {
        return Server.configuration(directory)
                .withEnvironment(environment)
                .withSystemProperties(systemProperties)
                .build();
    }

    @Test
    void theDefaultsAreThoseOfCoreAndTheServer() {
        DynamicConfiguration configuration = configuration(Map.of(), Map.of());

        assertThat(configuration.get("http.port")).isEqualTo("9090"); // core
        assertThat(configuration.get("persistence.provider")).isEqualTo("mem"); // the server, over core
        assertThat(configuration.get("txlog.config.postgres.migrate-3.1")).isEqualTo("false");
        assertThat(configuration.get("txlog.config.postgres.driver.ssl-mode")).isEmpty();
    }

    @Test
    void aVariableSetsTheKeyItNames() {
        DynamicConfiguration configuration = configuration(Map.of(
                "LDS_HTTP_PORT", "9000",
                "LDS_TXLOG_RAWDATA_PROVIDER", "postgres",
                "LDS_TXLOG_CONFIG_POSTGRES_MIGRATE_3_1", "true",
                "LDS_TXLOG_CONFIG_POSTGRES_DRIVER_TCP_KEEP_ALIVE", "true",
                "LDS_TXLOG_CONFIG_POSTGRES_DRIVER_SSL_MODE", "verify-full",
                "LDS_TXLOG_CONFIG_POSTGRES_DRIVER_SSL_ROOT_CERT", "/lds/certs/root.crt",
                "LDS_TXLOG_CONFIG_RAWDATA_POSTGRES_PUBLISH_LOCK_TIMEOUT_MS", "5000",
                "HTTP_PORT", "9500"), Map.of()); // without the prefix: not LDS's

        assertThat(configuration.get("http.port")).isEqualTo("9000");
        assertThat(configuration.get("txlog.rawdata.provider")).isEqualTo("postgres");
        assertThat(configuration.get("txlog.config.postgres.migrate-3.1")).isEqualTo("true");
        assertThat(configuration.get("txlog.config.postgres.driver.tcp-keep-alive")).isEqualTo("true");
        assertThat(configuration.get("txlog.config.postgres.driver.ssl-mode")).isEqualTo("verify-full");
        assertThat(configuration.get("txlog.config.postgres.driver.ssl-root-cert")).isEqualTo("/lds/certs/root.crt");
        assertThat(configuration.get("txlog.config.rawdata.postgres.publish.lock-timeout-ms")).isEqualTo("5000");
    }

    @Test
    void aSystemPropertyWinsOverAVariable() {
        DynamicConfiguration configuration = configuration(
                Map.of("LDS_HTTP_PORT", "9000"),
                Map.of("http.port", "9100"));

        assertThat(configuration.get("http.port")).isEqualTo("9100");
    }

    @Test
    void aVariableThatSetsNoKeyStopsTheStart() {
        assertThatThrownBy(() -> configuration(Map.of("LDS_HTTP_PROT", "9000", "LDS_HTTP_PORT", "9000"), Map.of()))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("LDS_HTTP_PROT")
                .hasMessageNotContaining("9000"); // names only, never values
    }
}
