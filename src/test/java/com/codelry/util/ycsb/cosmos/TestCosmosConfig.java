package com.codelry.util.ycsb.cosmos;

import java.util.List;
import java.util.Properties;

import com.azure.cosmos.ConsistencyLevel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestCosmosConfig {

  /** Config without the classpath db.properties so defaults are what is tested. */
  private static CosmosConfig config(Properties overrides) {
    return new CosmosConfig(overrides, new Properties(), name -> null);
  }

  @AfterEach
  void clearProperties() {
    System.clearProperty(CosmosConfig.COSMOS_MODE);
    System.clearProperty(CosmosConfig.COSMOS_KEY);
    System.clearProperty(CosmosConfig.COSMOS_AUTH);
    System.clearProperty(CosmosConfig.COSMOS_ENDPOINT);
  }

  @Test
  void defaults() {
    CosmosConfig config = config(new Properties());
    assertEquals("ycsb", config.getDatabase());
    assertEquals("usertable", config.getContainer());
    assertEquals(CosmosConfig.MODE_POINT, config.getMode());
    assertTrue(config.isPointMode());
    assertFalse(config.isSqlMode());
    assertTrue(config.isUpsert());
    assertTrue(config.isPatchUpdate());
    assertFalse(config.isGateway());
    assertEquals(ConsistencyLevel.SESSION, config.getConsistency());
    assertEquals(1, config.getBatchSize());
    assertEquals(CosmosConfig.UNSET, config.getQueryPageSize());
  }

  @Test
  void containerDefaultsToWorkloadTable() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.TABLE_PROPERTY, "mytable");
    assertEquals("mytable", config(properties).getContainer());

    properties.setProperty(CosmosConfig.COSMOS_CONTAINER, "explicit");
    assertEquals("explicit", config(properties).getContainer());
  }

  @Test
  void sqlModeFromProperties() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_MODE, "SQL");
    CosmosConfig config = config(properties);
    assertEquals(CosmosConfig.MODE_SQL, config.getMode());
    assertTrue(config.isSqlMode());
  }

  @Test
  void modeFromSystemPropertyWins() {
    System.setProperty(CosmosConfig.COSMOS_MODE, "sql");
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_MODE, "point");
    assertTrue(config(properties).isSqlMode());
  }

  @Test
  void invalidModeIsRejected() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_MODE, "cluster");
    assertThrows(IllegalArgumentException.class, () -> config(properties));
  }

  @Test
  void authDefaultsFromKey() {
    Properties withKey = new Properties();
    withKey.setProperty(CosmosConfig.COSMOS_KEY, "secret");
    assertTrue(config(withKey).isKeyAuth());

    assertTrue(config(new Properties()).isEntraAuth());
  }

  @Test
  void explicitAuthOverridesKey() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_KEY, "secret");
    properties.setProperty(CosmosConfig.COSMOS_AUTH, "entra");
    assertTrue(config(properties).isEntraAuth());
  }

  @Test
  void invalidAuthIsRejected() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_AUTH, "password");
    assertThrows(IllegalArgumentException.class, () -> config(properties));
  }

  @Test
  void invalidConsistencyIsRejected() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_CONSISTENCY, "sometimes");
    assertThrows(IllegalArgumentException.class, () -> config(properties));
  }

  @Test
  void invalidIntegerIsRejected() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_RETRY_COUNT, "lots");
    assertThrows(IllegalArgumentException.class, () -> config(properties));
  }

  @Test
  void consistencyAndRegionsAreParsed() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_CONSISTENCY, "eventual");
    properties.setProperty(CosmosConfig.COSMOS_PREFERRED_REGIONS, "East US, West US ,");
    CosmosConfig config = config(properties);
    assertEquals(ConsistencyLevel.EVENTUAL, config.getConsistency());
    assertEquals(List.of("East US", "West US"), config.getPreferredRegions());
  }

  @Test
  void validateConnectionRequiresEndpoint() {
    assertThrows(IllegalArgumentException.class, () -> config(new Properties()).validateConnection());
  }

  @Test
  void validateConnectionRequiresKeyForKeyAuth() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_ENDPOINT, "https://x.documents.azure.com:443/");
    properties.setProperty(CosmosConfig.COSMOS_AUTH, "key");
    assertThrows(IllegalArgumentException.class, () -> config(properties).validateConnection());

    properties.setProperty(CosmosConfig.COSMOS_KEY, "secret");
    config(properties).validateConnection();
  }

  @Test
  void resolvedPropertiesAreExported() {
    Properties properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_MODE, "sql");
    Properties resolved = config(properties).asProperties();
    assertEquals("sql", resolved.getProperty(CosmosConfig.COSMOS_MODE));
    assertEquals("ycsb", resolved.getProperty(CosmosConfig.COSMOS_DATABASE));
  }
}
