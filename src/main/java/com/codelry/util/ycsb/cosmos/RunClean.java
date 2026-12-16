package com.codelry.util.ycsb.cosmos;

import com.codelry.util.ycsb.TestCleanup;

import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Clean up the Cosmos DB container after testing.
 */
public final class RunClean extends TestCleanup {

  public static final Logger logger = LoggerFactory.getLogger(RunClean.class);

  @Override
  public void testClean(Properties properties) {
    try {
      dropContainer(properties);
    } catch (Exception e) {
      logger.error("Error: {}", String.valueOf(e));
      e.printStackTrace(System.err);
      System.exit(1);
    }
  }

  public static void dropContainer(Properties properties) {
    CosmosConfig cosmosConfig = new CosmosConfig(properties);
    try {
      CosmosAdmin.clean(cosmosConfig);
    } catch (Exception e) {
      logger.error("Error cleaning up container: {}", e.getMessage(), e);
      System.exit(1);
    }
  }

  public RunClean() {
    super();
  }
}
