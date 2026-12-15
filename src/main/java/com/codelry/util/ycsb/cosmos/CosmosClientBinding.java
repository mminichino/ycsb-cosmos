package com.codelry.util.ycsb.cosmos;

import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.DB;
import com.codelry.util.ycsb.DBException;
import com.codelry.util.ycsb.Status;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.Vector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Azure Cosmos DB (NoSQL API) client for the YCSB framework.
 *
 * <p>Properties to set:
 * <pre>
 * cosmos.endpoint=https://account.documents.azure.com:443/
 * cosmos.key=...            (omit to authenticate with Microsoft Entra ID / az login)
 * cosmos.database=ycsb
 * cosmos.mode=point         (point reads, default) or sql (SQL query reads)
 * </pre>
 * Records are stored as documents with {@code id} as the partition key (path {@code /id}).
 */
public class CosmosClientBinding extends DB {

  private static final Logger LOGGER = LoggerFactory.getLogger(CosmosClientBinding.class);

  private RecordStore recordStore;

  /**
   * Initialize any state for this DB.
   * Called once per DB instance; there is one DB instance per client thread.
   */
  @Override
  public void init() throws DBException {
    Properties props = new Properties();
    props.putAll(getProperties());

    try {
      CosmosConfig cosmosConfig = new CosmosConfig(props);
      if (cosmosConfig.isSqlMode()) {
        recordStore = new QueryRecordStore(cosmosConfig);
      } else {
        recordStore = new PointRecordStore(cosmosConfig);
      }
    } catch (Exception e) {
      LOGGER.error("Could not initialize Cosmos DB client: {}", e.getMessage());
      throw new DBException(e);
    }
  }

  /**
   * Clean up any state for this DB.
   * Called once per DB instance; there is one DB instance per client thread.
   */
  @Override
  public void cleanup() {
    if (recordStore != null) {
      recordStore.disconnect();
    }
  }

  @Override
  public Status delete(String table, String key) {
    return recordStore.delete(table, key);
  }

  @Override
  public Status insert(String table, String key, Map<String, ByteIterator> values) {
    return recordStore.insert(table, key, values);
  }

  @Override
  public Status read(String table, String key, Set<String> fields,
                     Map<String, ByteIterator> result) {
    return recordStore.read(table, key, fields, result);
  }

  @Override
  public Status update(String table, String key, Map<String, ByteIterator> values) {
    return recordStore.update(table, key, values);
  }

  @Override
  public Status scan(String table, String startkey, int recordcount,
                     Set<String> fields, Vector<HashMap<String, ByteIterator>> result) {
    return recordStore.scan(table, startkey, recordcount, fields, result);
  }
}
