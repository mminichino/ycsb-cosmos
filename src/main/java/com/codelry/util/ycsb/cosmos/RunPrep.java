package com.codelry.util.ycsb.cosmos;

import com.codelry.util.ycsb.TestSetup;

import java.util.Properties;
import java.util.Scanner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Prepare a Cosmos DB database and container for testing.
 */
public final class RunPrep extends TestSetup {

  public static final Logger logger = LoggerFactory.getLogger(RunPrep.class);

  @Override
  public void testSetup(Properties properties) {
    try {
      CosmosConfig cosmosConfig = new CosmosConfig(properties);
      cosmosConfig.validateConnection();
      requestConfirmation(cosmosConfig);
      prepareContainer(cosmosConfig);
    } catch (Exception e) {
      logger.error(e.getMessage(), e);
      System.exit(1);
    }
  }

  public void requestConfirmation(CosmosConfig cosmosConfig) {
    if (System.getProperty("ycsb.run.confirm") != null
        || cosmosConfig.getConfirmationResponse().equals("yes")) {
      return;
    }

    Scanner scanner = new Scanner(System.in);

    logger.info("WARNING: This will drop and recreate (or, with Entra ID auth, empty) container {} in database {}.",
        cosmosConfig.getContainer(), cosmosConfig.getDatabase());
    logger.info("Proceed with benchmark run? (y/n): ");
    String response = scanner.nextLine().toLowerCase();

    if (response.equals("y") || response.equals("yes")) {
      System.setProperty("ycsb.run.confirm", "true");
      scanner.close();
    } else {
      logger.warn("Benchmark run cancelled.");
      System.exit(0);
    }
  }

  public static void prepareContainer(CosmosConfig cosmosConfig) {
    try {
      CosmosAdmin.prepare(cosmosConfig);
    } catch (Exception e) {
      logger.error("Cosmos DB container preparation failed: {}", e.getMessage(), e);
      System.exit(1);
    }
  }

  public RunPrep() {
    super();
  }
}
