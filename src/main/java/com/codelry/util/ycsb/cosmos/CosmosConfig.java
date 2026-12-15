package com.codelry.util.ycsb.cosmos;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import com.azure.cosmos.ConsistencyLevel;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Azure Cosmos DB connection and test configuration.
 *
 * <p>Resolution order (highest wins): JVM system property, environment variable,
 * constructor overrides (the YCSB run properties), {@code db.properties}.
 */
public class CosmosConfig {

  private static final Logger logger = LoggerFactory.getLogger(CosmosConfig.class);

  public static final String PROPERTY_FILE = "db.properties";

  public static final String COSMOS_ENDPOINT = "cosmos.endpoint";
  public static final String COSMOS_KEY = "cosmos.key";
  public static final String COSMOS_AUTH = "cosmos.auth";
  public static final String COSMOS_DATABASE = "cosmos.database";
  public static final String COSMOS_CONTAINER = "cosmos.container";
  public static final String COSMOS_MODE = "cosmos.mode";
  public static final String COSMOS_UPSERT = "cosmos.upsert";
  public static final String COSMOS_UPDATE_MODE = "cosmos.update.mode";
  public static final String COSMOS_GATEWAY = "cosmos.gateway";
  public static final String COSMOS_CONSISTENCY = "cosmos.consistency";
  public static final String COSMOS_PREFERRED_REGIONS = "cosmos.preferredRegions";
  public static final String COSMOS_USER_AGENT = "cosmos.userAgent";
  public static final String COSMOS_CONTENT_RESPONSE = "cosmos.contentResponseOnWrite";
  public static final String COSMOS_RETRY_COUNT = "cosmos.retry.count";
  public static final String COSMOS_THROTTLE_RETRIES = "cosmos.maxRetryAttemptsOnThrottledRequests";
  public static final String COSMOS_THROTTLE_WAIT = "cosmos.maxRetryWaitTimeInSeconds";
  public static final String COSMOS_GATEWAY_POOL = "cosmos.gateway.maxConnectionPoolSize";
  public static final String COSMOS_GATEWAY_IDLE = "cosmos.gateway.idleConnectionTimeoutInSeconds";
  public static final String COSMOS_DIRECT_CONNECTIONS = "cosmos.direct.maxConnectionsPerEndpoint";
  public static final String COSMOS_DIRECT_IDLE = "cosmos.direct.idleConnectionTimeoutInSeconds";
  public static final String COSMOS_QUERY_PARALLELISM = "cosmos.query.maxDegreeOfParallelism";
  public static final String COSMOS_QUERY_BUFFERED = "cosmos.query.maxBufferedItemCount";
  public static final String COSMOS_QUERY_PAGE_SIZE = "cosmos.query.preferredPageSize";
  public static final String COSMOS_THROUGHPUT = "cosmos.throughput";
  public static final String COSMOS_THROUGHPUT_MODE = "cosmos.throughput.mode";
  public static final String COSMOS_DROP_DATABASE = "cosmos.cleanup.dropDatabase";
  public static final String COSMOS_DEBUG = "cosmos.debug";
  public static final String BATCH_SIZE = "batchsize";
  public static final String TABLE_PROPERTY = "table";
  public static final String TEST_CONFIRMATION_RESPONSE = "test.confirmation.response";

  public static final String MODE_POINT = "point";
  public static final String MODE_SQL = "sql";

  public static final String AUTH_KEY = "key";
  public static final String AUTH_ENTRA = "entra";

  public static final String UPDATE_PATCH = "patch";
  public static final String UPDATE_REPLACE = "replace";

  public static final String THROUGHPUT_MANUAL = "manual";
  public static final String THROUGHPUT_AUTOSCALE = "autoscale";

  /** Marker for an optional numeric setting that was not configured. */
  public static final int UNSET = Integer.MIN_VALUE;

  private final String endpoint;
  private final String key;
  private final String auth;
  private final String database;
  private final String container;
  private final String mode;
  private final boolean upsert;
  private final String updateMode;
  private final boolean gateway;
  private final ConsistencyLevel consistency;
  private final List<String> preferredRegions;
  private final String userAgent;
  private final boolean contentResponseOnWrite;
  private final int retryCount;
  private final int throttleRetries;
  private final int throttleWaitSeconds;
  private final int gatewayPoolSize;
  private final int gatewayIdleSeconds;
  private final int directConnections;
  private final int directIdleSeconds;
  private final int queryParallelism;
  private final int queryBuffered;
  private final int queryPageSize;
  private final int throughput;
  private final String throughputMode;
  private final boolean dropDatabase;
  private final boolean debug;
  private final int batchSize;
  private final String confirmationResponse;
  private final Properties properties;

  public CosmosConfig() {
    this(new Properties());
  }

  public CosmosConfig(Properties overrides) {
    this(overrides, loadPropertyFile());
  }

  /**
   * @param overrides run properties, which win over {@code base}
   * @param base      properties normally read from {@code db.properties}
   */
  CosmosConfig(Properties overrides, Properties base) {
    this(overrides, base, System::getenv);
  }

  CosmosConfig(Properties overrides, Properties base, java.util.function.UnaryOperator<String> env) {
    Properties loaded = new Properties();
    loaded.putAll(base);
    if (overrides != null) {
      loaded.putAll(overrides);
    }

    this.endpoint = firstNonEmpty(
        System.getProperty(COSMOS_ENDPOINT),
        env.apply("COSMOS_ENDPOINT"),
        loaded.getProperty(COSMOS_ENDPOINT, ""));
    this.key = firstNonEmpty(
        System.getProperty(COSMOS_KEY),
        env.apply("COSMOS_KEY"),
        loaded.getProperty(COSMOS_KEY, ""));
    this.auth = resolveAuth(firstNonEmpty(
        System.getProperty(COSMOS_AUTH),
        env.apply("COSMOS_AUTH"),
        loaded.getProperty(COSMOS_AUTH, "")), this.key);
    this.database = firstNonEmpty(
        System.getProperty(COSMOS_DATABASE),
        env.apply("COSMOS_DATABASE"),
        loaded.getProperty(COSMOS_DATABASE, "ycsb"));
    this.container = firstNonEmpty(
        System.getProperty(COSMOS_CONTAINER),
        env.apply("COSMOS_CONTAINER"),
        loaded.getProperty(COSMOS_CONTAINER, ""),
        loaded.getProperty(TABLE_PROPERTY, "usertable"));
    this.mode = resolveMode(firstNonEmpty(
        System.getProperty(COSMOS_MODE),
        loaded.getProperty(COSMOS_MODE, MODE_POINT)));
    this.upsert = bool(loaded, COSMOS_UPSERT, true);
    this.updateMode = resolveUpdateMode(firstNonEmpty(
        System.getProperty(COSMOS_UPDATE_MODE),
        loaded.getProperty(COSMOS_UPDATE_MODE, UPDATE_PATCH)));
    this.gateway = bool(loaded, COSMOS_GATEWAY, false);
    this.consistency = resolveConsistency(firstNonEmpty(
        System.getProperty(COSMOS_CONSISTENCY),
        loaded.getProperty(COSMOS_CONSISTENCY, "SESSION")));
    this.preferredRegions = parseList(firstNonEmpty(
        System.getProperty(COSMOS_PREFERRED_REGIONS),
        loaded.getProperty(COSMOS_PREFERRED_REGIONS, "")));
    this.userAgent = firstNonEmpty(
        System.getProperty(COSMOS_USER_AGENT),
        loaded.getProperty(COSMOS_USER_AGENT, "cosmos-ycsb"));
    this.contentResponseOnWrite = bool(loaded, COSMOS_CONTENT_RESPONSE, false);
    this.retryCount = Math.max(0, integer(loaded, COSMOS_RETRY_COUNT, 3));
    this.throttleRetries = integer(loaded, COSMOS_THROTTLE_RETRIES, UNSET);
    this.throttleWaitSeconds = integer(loaded, COSMOS_THROTTLE_WAIT, UNSET);
    this.gatewayPoolSize = integer(loaded, COSMOS_GATEWAY_POOL, UNSET);
    this.gatewayIdleSeconds = integer(loaded, COSMOS_GATEWAY_IDLE, UNSET);
    this.directConnections = integer(loaded, COSMOS_DIRECT_CONNECTIONS, UNSET);
    this.directIdleSeconds = integer(loaded, COSMOS_DIRECT_IDLE, UNSET);
    this.queryParallelism = integer(loaded, COSMOS_QUERY_PARALLELISM, UNSET);
    this.queryBuffered = integer(loaded, COSMOS_QUERY_BUFFERED, UNSET);
    this.queryPageSize = integer(loaded, COSMOS_QUERY_PAGE_SIZE, UNSET);
    this.throughput = Math.max(0, integer(loaded, COSMOS_THROUGHPUT, 0));
    this.throughputMode = resolveThroughputMode(firstNonEmpty(
        System.getProperty(COSMOS_THROUGHPUT_MODE),
        loaded.getProperty(COSMOS_THROUGHPUT_MODE, THROUGHPUT_MANUAL)));
    this.dropDatabase = bool(loaded, COSMOS_DROP_DATABASE, false);
    this.debug = bool(loaded, COSMOS_DEBUG, false);
    this.batchSize = Math.max(1, integer(loaded, BATCH_SIZE, 1));
    this.confirmationResponse = firstNonEmpty(
        System.getProperty(TEST_CONFIRMATION_RESPONSE),
        loaded.getProperty(TEST_CONFIRMATION_RESPONSE, "")).toLowerCase(Locale.ROOT);

    this.properties = new Properties();
    this.properties.putAll(loaded);
    applyResolvedProperties();

    if (debug) {
      Configurator.setLevel("com.codelry.util.ycsb.cosmos", Level.DEBUG);
      logger.debug("Cosmos DB debug logging enabled");
    }
  }

  private void applyResolvedProperties() {
    properties.setProperty(COSMOS_ENDPOINT, endpoint);
    if (!key.isEmpty()) {
      properties.setProperty(COSMOS_KEY, key);
    }
    properties.setProperty(COSMOS_AUTH, auth);
    properties.setProperty(COSMOS_DATABASE, database);
    properties.setProperty(COSMOS_CONTAINER, container);
    properties.setProperty(COSMOS_MODE, mode);
    properties.setProperty(COSMOS_UPSERT, Boolean.toString(upsert));
    properties.setProperty(COSMOS_UPDATE_MODE, updateMode);
    properties.setProperty(COSMOS_GATEWAY, Boolean.toString(gateway));
    properties.setProperty(COSMOS_CONSISTENCY, consistency.name());
    properties.setProperty(COSMOS_USER_AGENT, userAgent);
    properties.setProperty(COSMOS_CONTENT_RESPONSE, Boolean.toString(contentResponseOnWrite));
    properties.setProperty(COSMOS_RETRY_COUNT, Integer.toString(retryCount));
    properties.setProperty(COSMOS_DEBUG, Boolean.toString(debug));
    properties.setProperty(BATCH_SIZE, Integer.toString(batchSize));
  }

  public Properties asProperties() {
    Properties copy = new Properties();
    copy.putAll(properties);
    return copy;
  }

  /**
   * Fail fast with a descriptive message when the connection settings are incomplete.
   */
  public void validateConnection() {
    if (endpoint.isEmpty()) {
      throw new IllegalArgumentException(
          "Missing " + COSMOS_ENDPOINT + " (or COSMOS_ENDPOINT); set the Cosmos DB account URI,"
              + " e.g. https://<account>.documents.azure.com:443/");
    }
    if (isKeyAuth() && key.isEmpty()) {
      throw new IllegalArgumentException(
          COSMOS_AUTH + "=key requires " + COSMOS_KEY + " (or COSMOS_KEY)");
    }
  }

  static String resolveAuth(String value, String key) {
    String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    if (normalized.isEmpty()) {
      return key == null || key.isEmpty() ? AUTH_ENTRA : AUTH_KEY;
    }
    if (AUTH_KEY.equals(normalized) || AUTH_ENTRA.equals(normalized)) {
      return normalized;
    }
    throw new IllegalArgumentException(
        "Invalid " + COSMOS_AUTH + ": '" + value + "'. Must be [ key | entra ]");
  }

  static String resolveMode(String value) {
    String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    if (normalized.isEmpty()) {
      return MODE_POINT;
    }
    if (MODE_POINT.equals(normalized) || MODE_SQL.equals(normalized)) {
      return normalized;
    }
    throw new IllegalArgumentException(
        "Invalid " + COSMOS_MODE + ": '" + value + "'. Must be [ point | sql ]");
  }

  static String resolveUpdateMode(String value) {
    String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    if (normalized.isEmpty()) {
      return UPDATE_PATCH;
    }
    if (UPDATE_PATCH.equals(normalized) || UPDATE_REPLACE.equals(normalized)) {
      return normalized;
    }
    throw new IllegalArgumentException(
        "Invalid " + COSMOS_UPDATE_MODE + ": '" + value + "'. Must be [ patch | replace ]");
  }

  static String resolveThroughputMode(String value) {
    String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    if (normalized.isEmpty()) {
      return THROUGHPUT_MANUAL;
    }
    if (THROUGHPUT_MANUAL.equals(normalized) || THROUGHPUT_AUTOSCALE.equals(normalized)) {
      return normalized;
    }
    throw new IllegalArgumentException(
        "Invalid " + COSMOS_THROUGHPUT_MODE + ": '" + value + "'. Must be [ manual | autoscale ]");
  }

  static ConsistencyLevel resolveConsistency(String value) {
    String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    if (normalized.isEmpty()) {
      return ConsistencyLevel.SESSION;
    }
    try {
      return ConsistencyLevel.valueOf(normalized);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException(
          "Invalid " + COSMOS_CONSISTENCY + ": '" + value + "'. Must be [ STRONG | BOUNDED_STALENESS"
              + " | SESSION | CONSISTENT_PREFIX | EVENTUAL ]", e);
    }
  }

  private static List<String> parseList(String value) {
    if (value == null || value.isBlank()) {
      return Collections.emptyList();
    }
    List<String> items = new ArrayList<>();
    for (String part : value.split(",")) {
      String trimmed = part.trim();
      if (!trimmed.isEmpty()) {
        items.add(trimmed);
      }
    }
    return Collections.unmodifiableList(items);
  }

  private static boolean bool(Properties props, String name, boolean defaultValue) {
    String value = firstNonEmpty(System.getProperty(name), props.getProperty(name, ""));
    return value.isEmpty() ? defaultValue : Boolean.parseBoolean(value);
  }

  private static int integer(Properties props, String name, int defaultValue) {
    String value = firstNonEmpty(System.getProperty(name), props.getProperty(name, ""));
    if (value.isEmpty()) {
      return defaultValue;
    }
    try {
      return Integer.parseInt(value);
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Invalid integer for " + name + ": '" + value + "'", e);
    }
  }

  private static Properties loadPropertyFile() {
    Properties properties = new Properties();
    ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
    if (classLoader == null) {
      classLoader = CosmosConfig.class.getClassLoader();
    }
    try (InputStream in = classLoader.getResourceAsStream(PROPERTY_FILE)) {
      if (in != null) {
        properties.load(in);
      }
    } catch (IOException e) {
      logger.warn("Unable to load {}", PROPERTY_FILE, e);
    }
    return properties;
  }

  private static String firstNonEmpty(String... values) {
    for (String value : values) {
      if (value != null && !value.isBlank()) {
        return value.trim();
      }
    }
    return "";
  }

  public String getEndpoint() {
    return endpoint;
  }

  public String getKey() {
    return key;
  }

  public String getAuth() {
    return auth;
  }

  public boolean isKeyAuth() {
    return AUTH_KEY.equals(auth);
  }

  public boolean isEntraAuth() {
    return AUTH_ENTRA.equals(auth);
  }

  public String getDatabase() {
    return database;
  }

  public String getContainer() {
    return container;
  }

  public String getMode() {
    return mode;
  }

  public boolean isPointMode() {
    return MODE_POINT.equals(mode);
  }

  public boolean isSqlMode() {
    return MODE_SQL.equals(mode);
  }

  public boolean isUpsert() {
    return upsert;
  }

  public String getUpdateMode() {
    return updateMode;
  }

  public boolean isPatchUpdate() {
    return UPDATE_PATCH.equals(updateMode);
  }

  public boolean isGateway() {
    return gateway;
  }

  public ConsistencyLevel getConsistency() {
    return consistency;
  }

  public List<String> getPreferredRegions() {
    return preferredRegions;
  }

  public String getUserAgent() {
    return userAgent;
  }

  public boolean isContentResponseOnWrite() {
    return contentResponseOnWrite;
  }

  public int getRetryCount() {
    return retryCount;
  }

  public int getThrottleRetries() {
    return throttleRetries;
  }

  public int getThrottleWaitSeconds() {
    return throttleWaitSeconds;
  }

  public int getGatewayPoolSize() {
    return gatewayPoolSize;
  }

  public int getGatewayIdleSeconds() {
    return gatewayIdleSeconds;
  }

  public int getDirectConnections() {
    return directConnections;
  }

  public int getDirectIdleSeconds() {
    return directIdleSeconds;
  }

  public int getQueryParallelism() {
    return queryParallelism;
  }

  public int getQueryBuffered() {
    return queryBuffered;
  }

  public int getQueryPageSize() {
    return queryPageSize;
  }

  public int getThroughput() {
    return throughput;
  }

  public String getThroughputMode() {
    return throughputMode;
  }

  public boolean isDropDatabase() {
    return dropDatabase;
  }

  public boolean isDebug() {
    return debug;
  }

  public int getBatchSize() {
    return batchSize;
  }

  public String getConfirmationResponse() {
    return confirmationResponse;
  }
}
