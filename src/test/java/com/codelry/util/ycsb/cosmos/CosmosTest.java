package com.codelry.util.ycsb.cosmos;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Base for tests that run against a live Cosmos DB account. They are skipped unless
 * {@code COSMOS_ENDPOINT} is set (typically from {@code .env}, which Gradle loads). Credentials
 * come from {@code COSMOS_KEY}; when it is absent the tests authenticate with Entra ID.
 */
@EnabledIfEnvironmentVariable(named = "COSMOS_ENDPOINT", matches = ".+")
public abstract class CosmosTest {
}
