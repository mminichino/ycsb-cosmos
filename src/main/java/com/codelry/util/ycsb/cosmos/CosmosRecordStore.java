package com.codelry.util.ycsb.cosmos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.Callable;

import com.azure.cosmos.CosmosClient;
import com.azure.cosmos.CosmosContainer;
import com.azure.cosmos.CosmosException;
import com.azure.cosmos.models.CosmosBulkOperationResponse;
import com.azure.cosmos.models.CosmosBulkOperations;
import com.azure.cosmos.models.CosmosItemOperation;
import com.azure.cosmos.models.CosmosItemRequestOptions;
import com.azure.cosmos.models.CosmosItemResponse;
import com.azure.cosmos.models.CosmosPatchOperations;
import com.azure.cosmos.models.CosmosQueryRequestOptions;
import com.azure.cosmos.models.FeedResponse;
import com.azure.cosmos.models.PartitionKey;
import com.azure.cosmos.models.SqlParameter;
import com.azure.cosmos.models.SqlQuerySpec;
import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.Status;
import com.codelry.util.ycsb.StringByteIterator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared Cosmos DB client lifecycle, document conversion, and YCSB CRUD flow. Subclasses choose
 * how a single record is read (point read or SQL query).
 *
 * <p>Documents use the YCSB key as both {@code id} and partition key value (container partition
 * key path {@code /id}) and store every field as a string property.
 */
abstract class CosmosRecordStore implements RecordStore {

  protected static final Logger LOGGER = LoggerFactory.getLogger(CosmosRecordStore.class);

  protected static final ObjectMapper MAPPER = new ObjectMapper();

  /** Name of the document property holding the YCSB key. */
  static final String ID_FIELD = "id";

  /** Cosmos DB limits the number of operations in one patch request. */
  static final int PATCH_MAX_OPERATIONS = 10;

  /** Attempts for the optimistic-concurrency replace path of an update. */
  static final int REPLACE_UPDATE_ATTEMPTS = 4;

  private static final Object INIT_COORDINATOR = new Object();

  protected final CosmosConfig config;
  protected final CosmosContainer container;
  protected final int retryCount;
  private final int batchSize;
  private final boolean upsert;
  private final boolean patchUpdate;
  private final List<PendingInsert> pendingInserts = new ArrayList<>();
  private boolean connected;

  CosmosRecordStore(CosmosConfig config) {
    this.config = config;
    this.retryCount = config.getRetryCount();
    this.batchSize = config.getBatchSize();
    this.upsert = config.isUpsert();
    this.patchUpdate = config.isPatchUpdate();

    CosmosClient client;
    synchronized (INIT_COORDINATOR) {
      client = CosmosClientFactory.acquire(config);
      this.connected = true;
    }
    try {
      this.container = client.getDatabase(config.getDatabase()).getContainer(config.getContainer());
      // Metadata only; fails fast if the database or container is missing.
      this.container.read();
    } catch (RuntimeException e) {
      disconnect();
      if (e instanceof CosmosException ce && ce.getStatusCode() == 404) {
        throw new IllegalStateException("Cosmos DB container " + config.getDatabase() + "/"
            + config.getContainer() + " not found; run test setup or create it with partition key /id", e);
      }
      throw e;
    }
    LOGGER.debug("Cosmos DB {} record store ready (database={}, container={}, batchsize={})",
        config.getMode(), config.getDatabase(), config.getContainer(), batchSize);
  }

  @Override
  public void disconnect() {
    try {
      flushPendingInserts();
    } finally {
      synchronized (INIT_COORDINATOR) {
        if (connected) {
          connected = false;
          CosmosClientFactory.release();
        }
      }
    }
  }

  /**
   * Read one document into {@code result}.
   */
  protected abstract Status doRead(String key, Set<String> fields, Map<String, ByteIterator> result)
      throws Exception;

  @Override
  public Status read(String table, String key, Set<String> fields, Map<String, ByteIterator> result) {
    flushPendingInserts();
    try {
      return withRetry(() -> doRead(key, fields, result));
    } catch (Exception e) {
      return failure("read", key, e);
    }
  }

  @Override
  public Status insert(String table, String key, Map<String, ByteIterator> values) {
    ObjectNode document = toDocument(key, values);
    if (batchSize <= 1) {
      try {
        withRetry(() -> {
          writeItem(document, key);
          return Boolean.TRUE;
        });
        return Status.OK;
      } catch (Exception e) {
        return failure("insert", key, e);
      }
    }

    pendingInserts.add(new PendingInsert(key, document));
    if (pendingInserts.size() < batchSize) {
      return Status.BATCHED_OK;
    }
    return flushPendingInserts();
  }

  @Override
  public Status update(String table, String key, Map<String, ByteIterator> values) {
    flushPendingInserts();
    if (values == null || values.isEmpty()) {
      return Status.BAD_REQUEST;
    }
    try {
      if (patchUpdate && values.size() <= PATCH_MAX_OPERATIONS) {
        withRetry(() -> {
          patchItem(key, values);
          return Boolean.TRUE;
        });
      } else {
        replaceItem(key, values);
      }
      return Status.OK;
    } catch (Exception e) {
      return failure("update", key, e);
    }
  }

  @Override
  public Status delete(String table, String key) {
    flushPendingInserts();
    try {
      withRetry(() -> {
        container.deleteItem(key, new PartitionKey(key), new CosmosItemRequestOptions());
        return Boolean.TRUE;
      });
      return Status.OK;
    } catch (Exception e) {
      return failure("delete", key, e);
    }
  }

  @Override
  public Status scan(String table, String startkey, int recordcount, Set<String> fields,
                     Vector<HashMap<String, ByteIterator>> result) {
    flushPendingInserts();
    int limit = Math.max(1, recordcount);
    String sql = "SELECT TOP " + limit + " " + projection(fields)
        + " FROM c WHERE c.id >= @startkey ORDER BY c.id";
    SqlQuerySpec spec = new SqlQuerySpec(sql, List.of(new SqlParameter("@startkey", startkey)));
    try {
      return withRetry(() -> {
        // A retried attempt must not duplicate rows from a partially consumed one.
        List<HashMap<String, ByteIterator>> rows = new ArrayList<>(limit);
        int pageSize = config.getQueryPageSize() == CosmosConfig.UNSET ? limit : config.getQueryPageSize();
        for (FeedResponse<ObjectNode> page
            : container.queryItems(spec, queryOptions(), ObjectNode.class).iterableByPage(pageSize)) {
          for (ObjectNode doc : page.getResults()) {
            HashMap<String, ByteIterator> row = new HashMap<>();
            extractFields(doc, fields, row);
            rows.add(row);
          }
        }
        result.addAll(rows);
        return Status.OK;
      });
    } catch (Exception e) {
      return failure("scan", startkey, e);
    }
  }

  protected CosmosQueryRequestOptions queryOptions() {
    CosmosQueryRequestOptions options = new CosmosQueryRequestOptions();
    if (config.getQueryParallelism() != CosmosConfig.UNSET) {
      options.setMaxDegreeOfParallelism(config.getQueryParallelism());
    }
    if (config.getQueryBuffered() != CosmosConfig.UNSET) {
      options.setMaxBufferedItemCount(config.getQueryBuffered());
    }
    return options;
  }

  private void writeItem(ObjectNode document, String key) {
    PartitionKey partitionKey = new PartitionKey(key);
    if (upsert) {
      container.upsertItem(document, partitionKey, new CosmosItemRequestOptions());
    } else {
      container.createItem(document, partitionKey, new CosmosItemRequestOptions());
    }
  }

  private void patchItem(String key, Map<String, ByteIterator> values) {
    CosmosPatchOperations operations = CosmosPatchOperations.create();
    for (Map.Entry<String, ByteIterator> entry : values.entrySet()) {
      operations.set("/" + escapePointer(entry.getKey()), entry.getValue().toString());
    }
    container.patchItem(key, new PartitionKey(key), operations, ObjectNode.class);
  }

  /**
   * Read-modify-write guarded by the document ETag; retried when another writer wins the race.
   */
  private void replaceItem(String key, Map<String, ByteIterator> values) throws Exception {
    PartitionKey partitionKey = new PartitionKey(key);
    Map<String, String> changes = StringByteIterator.getStringMap(values);
    for (int attempt = 1; ; attempt++) {
      try {
        withRetry(() -> {
          CosmosItemResponse<ObjectNode> response = container.readItem(key, partitionKey, ObjectNode.class);
          ObjectNode node = response.getItem();
          changes.forEach(node::put);
          CosmosItemRequestOptions options = new CosmosItemRequestOptions().setIfMatchETag(response.getETag());
          container.replaceItem(node, key, partitionKey, options);
          return Boolean.TRUE;
        });
        return;
      } catch (CosmosException e) {
        if (e.getStatusCode() != 412 || attempt >= REPLACE_UPDATE_ATTEMPTS) {
          throw e;
        }
      }
    }
  }

  /**
   * Write buffered inserts with one bulk request.
   */
  private Status flushPendingInserts() {
    if (pendingInserts.isEmpty()) {
      return Status.OK;
    }
    List<PendingInsert> batch = new ArrayList<>(pendingInserts);
    pendingInserts.clear();

    List<CosmosItemOperation> operations = new ArrayList<>(batch.size());
    for (PendingInsert insert : batch) {
      PartitionKey partitionKey = new PartitionKey(insert.key);
      operations.add(upsert
          ? CosmosBulkOperations.getUpsertItemOperation(insert.document, partitionKey)
          : CosmosBulkOperations.getCreateItemOperation(insert.document, partitionKey));
    }

    int failed = 0;
    String firstError = null;
    try {
      for (CosmosBulkOperationResponse<Object> response : container.executeBulkOperations(operations)) {
        if (response.getResponse() == null || !response.getResponse().isSuccessStatusCode()) {
          failed++;
          if (firstError == null) {
            firstError = response.getException() != null
                ? response.getException().getMessage()
                : "status " + (response.getResponse() == null ? "unknown" : response.getResponse().getStatusCode());
          }
        }
      }
    } catch (RuntimeException e) {
      LOGGER.error("batched insert of {} documents failed: {}", batch.size(), shortMessage(e));
      LOGGER.debug("batched insert failure", e);
      return Status.ERROR;
    }
    if (failed > 0) {
      LOGGER.error("batched insert: {} of {} operations failed: {}", failed, batch.size(), firstError);
      return Status.ERROR;
    }
    return Status.OK;
  }

  /**
   * Run {@code block}, retrying transient Cosmos DB failures (throttling, timeouts, service
   * unavailability) with exponential backoff.
   */
  protected <T> T withRetry(Callable<T> block) throws Exception {
    for (int attempt = 0; ; attempt++) {
      try {
        return block.call();
      } catch (CosmosException e) {
        if (attempt >= retryCount || !isTransient(e)) {
          throw e;
        }
        long backoff = Math.min(2000L, 50L << Math.min(attempt, 10));
        if (e.getRetryAfterDuration() != null) {
          backoff = Math.max(backoff, Math.min(5000L, e.getRetryAfterDuration().toMillis()));
        }
        LOGGER.debug("Transient Cosmos DB error {} (attempt {}), retrying in {} ms",
            e.getStatusCode(), attempt + 1, backoff);
        try {
          Thread.sleep(backoff);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
          throw e;
        }
      }
    }
  }

  static boolean isTransient(CosmosException e) {
    return switch (e.getStatusCode()) {
      case 408, 410, 429, 449, 500, 503 -> true;
      default -> false;
    };
  }

  /**
   * Translate an exception into a YCSB status, logging anything other than a miss.
   */
  protected Status failure(String operation, String key, Exception e) {
    Status status = toStatus(e);
    if (status == Status.NOT_FOUND) {
      LOGGER.debug("{} key {}: not found", operation, key);
    } else {
      LOGGER.error("{} failed for key {}: {}", operation, key, shortMessage(e));
      LOGGER.debug("{} failure detail for key {}", operation, key, e);
    }
    return status;
  }

  static Status toStatus(Exception e) {
    if (e instanceof CosmosException ce) {
      return switch (ce.getStatusCode()) {
        case 404 -> Status.NOT_FOUND;
        case 400 -> Status.BAD_REQUEST;
        case 401, 403 -> Status.FORBIDDEN;
        case 503 -> Status.SERVICE_UNAVAILABLE;
        default -> Status.ERROR;
      };
    }
    return Status.ERROR;
  }

  static String shortMessage(Exception e) {
    if (e instanceof CosmosException ce) {
      String message = ce.getShortMessage();
      return "HTTP " + ce.getStatusCode() + "/" + ce.getSubStatusCode()
          + (message == null ? "" : " " + message);
    }
    return e.toString();
  }

  /**
   * Build the document for a record: {@code id} plus one string property per field.
   */
  static ObjectNode toDocument(String key, Map<String, ByteIterator> values) {
    ObjectNode node = MAPPER.createObjectNode();
    node.put(ID_FIELD, key);
    for (Map.Entry<String, ByteIterator> entry : values.entrySet()) {
      node.put(entry.getKey(), entry.getValue().toString());
    }
    return node;
  }

  /**
   * Copy data fields from a document into {@code result}, skipping {@code id} and Cosmos system
   * properties ({@code _rid}, {@code _etag}, ...). When {@code fields} is non-null only those
   * fields are copied.
   */
  static void extractFields(JsonNode document, Set<String> fields, Map<String, ByteIterator> result) {
    Iterator<Map.Entry<String, JsonNode>> iterator = document.fields();
    while (iterator.hasNext()) {
      Map.Entry<String, JsonNode> entry = iterator.next();
      String name = entry.getKey();
      JsonNode value = entry.getValue();
      if (ID_FIELD.equals(name) || name.startsWith("_") || value == null || value.isNull()) {
        continue;
      }
      if (fields != null && !fields.contains(name)) {
        continue;
      }
      result.put(name, new StringByteIterator(value.isTextual() ? value.asText() : value.toString()));
    }
  }

  /**
   * SQL select list for the requested fields, or {@code *} for all of them.
   */
  static String projection(Set<String> fields) {
    if (fields == null || fields.isEmpty()) {
      return "*";
    }
    StringBuilder select = new StringBuilder();
    for (String field : fields) {
      if (select.length() > 0) {
        select.append(", ");
      }
      select.append("c[\"").append(field.replace("\\", "\\\\").replace("\"", "\\\"")).append("\"]");
    }
    return select.toString();
  }

  /** Escape a property name as a JSON Pointer segment (RFC 6901). */
  static String escapePointer(String name) {
    return name.replace("~", "~0").replace("/", "~1");
  }

  private record PendingInsert(String key, ObjectNode document) {
  }
}
