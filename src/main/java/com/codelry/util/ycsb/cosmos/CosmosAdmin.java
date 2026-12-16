package com.codelry.util.ycsb.cosmos;

import java.util.ArrayList;
import java.util.List;

import com.azure.cosmos.CosmosClient;
import com.azure.cosmos.CosmosContainer;
import com.azure.cosmos.CosmosDatabase;
import com.azure.cosmos.CosmosException;
import com.azure.cosmos.models.CosmosBulkOperations;
import com.azure.cosmos.models.CosmosContainerProperties;
import com.azure.cosmos.models.CosmosItemOperation;
import com.azure.cosmos.models.CosmosQueryRequestOptions;
import com.azure.cosmos.models.FeedResponse;
import com.azure.cosmos.models.PartitionKey;
import com.azure.cosmos.models.ThroughputProperties;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Database and container management for test setup and cleanup.
 *
 * <p>With account key authentication the container is dropped and recreated. Microsoft Entra ID
 * authentication cannot create or delete databases or containers through the data plane, so in
 * that mode the container must already exist and setup/cleanup empty it instead.
 */
final class CosmosAdmin {

  private static final Logger logger = LoggerFactory.getLogger(CosmosAdmin.class);

  static final String PARTITION_KEY_PATH = "/id";

  private CosmosAdmin() {
  }

  static void prepare(CosmosConfig config) {
    try (CosmosClient client = CosmosClientFactory.create(config)) {
      if (config.isEntraAuth()) {
        CosmosContainer container = existingContainer(client, config);
        logger.info("Emptying container {}/{}", config.getDatabase(), config.getContainer());
        purge(container);
        return;
      }

      logger.info("Creating database {} if it does not exist", config.getDatabase());
      client.createDatabaseIfNotExists(config.getDatabase());
      CosmosDatabase database = client.getDatabase(config.getDatabase());

      logger.info("Dropping container {} if it exists", config.getContainer());
      deleteContainerIfExists(database, config.getContainer());

      CosmosContainerProperties properties =
          new CosmosContainerProperties(config.getContainer(), PARTITION_KEY_PATH);
      if (config.getThroughput() > 0) {
        ThroughputProperties throughput = CosmosConfig.THROUGHPUT_AUTOSCALE.equals(config.getThroughputMode())
            ? ThroughputProperties.createAutoscaledThroughput(config.getThroughput())
            : ThroughputProperties.createManualThroughput(config.getThroughput());
        logger.info("Creating container {} (partition key {}, {} throughput {} RU/s)",
            config.getContainer(), PARTITION_KEY_PATH, config.getThroughputMode(), config.getThroughput());
        database.createContainer(properties, throughput);
      } else {
        logger.info("Creating container {} (partition key {}, account default throughput)",
            config.getContainer(), PARTITION_KEY_PATH);
        database.createContainer(properties);
      }
    }
  }

  static void clean(CosmosConfig config) {
    try (CosmosClient client = CosmosClientFactory.create(config)) {
      if (config.isEntraAuth()) {
        CosmosContainer container = existingContainer(client, config);
        logger.info("Emptying container {}/{}", config.getDatabase(), config.getContainer());
        purge(container);
        return;
      }

      CosmosDatabase database = client.getDatabase(config.getDatabase());
      logger.info("Dropping container {}", config.getContainer());
      deleteContainerIfExists(database, config.getContainer());
      if (config.isDropDatabase()) {
        logger.info("Dropping database {}", config.getDatabase());
        try {
          database.delete();
        } catch (CosmosException e) {
          if (e.getStatusCode() != 404) {
            throw e;
          }
        }
      }
    }
  }

  private static CosmosContainer existingContainer(CosmosClient client, CosmosConfig config) {
    CosmosContainer container = client.getDatabase(config.getDatabase()).getContainer(config.getContainer());
    try {
      container.read();
    } catch (CosmosException e) {
      if (e.getStatusCode() == 404) {
        throw new IllegalStateException("Container " + config.getDatabase() + "/" + config.getContainer()
            + " does not exist. With cosmos.auth=entra it cannot be created by this tool; create it with"
            + " partition key " + PARTITION_KEY_PATH + " (for example: az cosmosdb sql container create"
            + " --partition-key-path " + PARTITION_KEY_PATH + ")", e);
      }
      throw e;
    }
    return container;
  }

  private static void deleteContainerIfExists(CosmosDatabase database, String name) {
    try {
      database.getContainer(name).delete();
    } catch (CosmosException e) {
      if (e.getStatusCode() != 404) {
        throw e;
      }
    }
  }

  /**
   * Delete every document in the container.
   */
  static void purge(CosmosContainer container) {
    long deleted = 0;
    for (FeedResponse<ObjectNode> page : container
        .queryItems("SELECT c.id FROM c", new CosmosQueryRequestOptions(), ObjectNode.class)
        .iterableByPage()) {
      List<CosmosItemOperation> operations = new ArrayList<>();
      for (ObjectNode doc : page.getResults()) {
        String id = doc.get("id").asText();
        operations.add(CosmosBulkOperations.getDeleteItemOperation(id, new PartitionKey(id)));
      }
      if (!operations.isEmpty()) {
        container.executeBulkOperations(operations).forEach(response -> {
          if (response.getResponse() == null || !response.getResponse().isSuccessStatusCode()) {
            throw new IllegalStateException("Bulk delete failed: "
                + (response.getException() != null ? response.getException().getMessage() : "unknown error"));
          }
        });
        deleted += operations.size();
      }
    }
    logger.info("Deleted {} documents", deleted);
  }
}
