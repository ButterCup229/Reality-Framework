package com.reality.core.metadata;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Central runtime view of version metadata generated from the Gradle properties.
 */
public final class RealityVersions {
    private static final String VERSION_RESOURCE = "reality-framework-version.properties";

    public static final VersionMetadata CURRENT = loadCurrent();
    public static final String PROGRAM_VERSION = CURRENT.programVersion();
    public static final int DATA_VERSION = CURRENT.dataVersion();
    public static final int PROTOCOL_VERSION = CURRENT.protocolVersion();
    public static final int RESOURCE_FORMAT_VERSION = CURRENT.resourceFormatVersion();
    public static final String MC_ADAPTER_VERSION = CURRENT.mcAdapterVersion();

    private static VersionMetadata loadCurrent() {
        Properties properties = new Properties();
        try (InputStream input = RealityVersions.class.getClassLoader().getResourceAsStream(VERSION_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Missing generated version resource: " + VERSION_RESOURCE);
            }
            properties.load(input);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load generated version metadata", exception);
        }

        return new VersionMetadata(
                required(properties, "programVersion"),
                positiveInt(properties, "dataVersion"),
                positiveInt(properties, "protocolVersion"),
                positiveInt(properties, "resourceFormatVersion"),
                required(properties, "mcAdapterVersion")
        );
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing or blank version property: " + key);
        }
        return value;
    }

    private static int positiveInt(Properties properties, String key) {
        String value = required(properties, key);
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1) {
                throw new IllegalStateException("Version property must be positive: " + key);
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Version property must be an integer: " + key, exception);
        }
    }

    private RealityVersions() {}
}
