package com.codelry.util.ycsb.cosmos;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.azure.cosmos.CosmosClient;
import com.azure.cosmos.CosmosClientBuilder;
import com.azure.cosmos.DirectConnectionConfig;
import com.azure.cosmos.GatewayConnectionConfig;
import com.azure.cosmos.ThrottlingRetryOptions;
import com.azure.identity.DefaultAzureCredentialBuilder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds Cosmos DB clients. Benchmark threads share one reference-counted client; setup and
 * cleanup helpers use short-lived unshared clients.
 */
final class CosmosClientFactory {

  private static final Logger logger = LoggerFactory.getLogger(CosmosClientFactory.class);

  private static final Object COORDINATOR = new Object();
  private static final AtomicInteger REF_COUNT = new AtomicInteger(0);
  private static CosmosClient sharedClient;

  private CosmosClientFactory() {
  }

  /**
   * Build a new client. The caller owns it and must close it.
   */
  static CosmosClient create(CosmosConfig config) {
    config.validateConnection();

    ThrottlingRetryOptions retryOptions = new ThrottlingRetryOptions();
    if (config.getThrottleRetries() != CosmosConfig.UNSET) {
      retryOptions.setMaxRetryAttemptsOnThrottledRequests(config.getThrottleRetries());
    }
    if (config.getThrottleWaitSeconds() != CosmosConfig.UNSET) {
      retryOptions.setMaxRetryWaitTime(Duration.ofSeconds(config.getThrottleWaitSeconds()));
    }

    CosmosClientBuilder builder = new CosmosClientBuilder()
        .endpoint(config.getEndpoint())
        .consistencyLevel(config.getConsistency())
        .throttlingRetryOptions(retryOptions)
        .userAgentSuffix(config.getUserAgent())
        .contentResponseOnWriteEnabled(config.isContentResponseOnWrite());

    if (config.isKeyAuth()) {
      builder.key(config.getKey());
    } else {
      builder.credential(new DefaultAzureCredentialBuilder().build());
    }

    if (!config.getPreferredRegions().isEmpty()) {
      builder.preferredRegions(config.getPreferredRegions());
    }

    if (config.isGateway()) {
      GatewayConnectionConfig gatewayConfig = new GatewayConnectionConfig();
      if (config.getGatewayPoolSize() != CosmosConfig.UNSET) {
        gatewayConfig.setMaxConnectionPoolSize(config.getGatewayPoolSize());
      }
      if (config.getGatewayIdleSeconds() != CosmosConfig.UNSET) {
        gatewayConfig.setIdleConnectionTimeout(Duration.ofSeconds(config.getGatewayIdleSeconds()));
      }
      builder.gatewayMode(gatewayConfig);
    } else {
      DirectConnectionConfig directConfig = new DirectConnectionConfig();
      if (config.getDirectConnections() != CosmosConfig.UNSET) {
        directConfig.setMaxConnectionsPerEndpoint(config.getDirectConnections());
      }
      if (config.getDirectIdleSeconds() != CosmosConfig.UNSET) {
        directConfig.setIdleConnectionTimeout(Duration.ofSeconds(config.getDirectIdleSeconds()));
      }
      builder.directMode(directConfig);
    }

    logger.debug("Creating Cosmos DB client endpoint={} auth={} gateway={} consistency={}",
        config.getEndpoint(), config.getAuth(), config.isGateway(), config.getConsistency());
    return builder.buildClient();
  }

  /**
   * Get the process-wide shared client, creating it on first use.
   */
  static CosmosClient acquire(CosmosConfig config) {
    synchronized (COORDINATOR) {
      if (sharedClient == null) {
        sharedClient = create(config);
      }
      REF_COUNT.incrementAndGet();
      return sharedClient;
    }
  }

  /**
   * Release a reference obtained from {@link #acquire}; the last release closes the client.
   */
  static void release() {
    synchronized (COORDINATOR) {
      if (REF_COUNT.decrementAndGet() <= 0 && sharedClient != null) {
        logger.debug("Closing Cosmos DB client");
        try {
          sharedClient.close();
        } finally {
          sharedClient = null;
          REF_COUNT.set(0);
        }
      }
    }
  }
}
