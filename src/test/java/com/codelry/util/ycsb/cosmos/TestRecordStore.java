package com.codelry.util.ycsb.cosmos;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.Vector;

import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.Status;
import com.codelry.util.ycsb.StringByteIterator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CRUD behavior of the record stores against a live Cosmos DB account.
 */
class TestRecordStore extends CosmosTest {

  private static final String TABLE = "usertable";

  private Properties properties;

  @BeforeEach
  void prepare() {
    properties = new Properties();
    properties.setProperty(CosmosConfig.COSMOS_RETRY_COUNT, "5");
    CosmosAdmin.prepare(new CosmosConfig(properties));
  }

  @AfterEach
  void clean() {
    CosmosAdmin.clean(new CosmosConfig(properties));
  }

  private RecordStore store(String mode, String... extra) {
    Properties props = new Properties();
    props.putAll(properties);
    props.setProperty(CosmosConfig.COSMOS_MODE, mode);
    for (int i = 0; i + 1 < extra.length; i += 2) {
      props.setProperty(extra[i], extra[i + 1]);
    }
    CosmosConfig config = new CosmosConfig(props);
    return config.isSqlMode() ? new QueryRecordStore(config) : new PointRecordStore(config);
  }

  private static Map<String, ByteIterator> record(String prefix, int fields) {
    Map<String, ByteIterator> values = new LinkedHashMap<>();
    for (int i = 0; i < fields; i++) {
      values.put("field" + i, new StringByteIterator(prefix + "-" + i));
    }
    return values;
  }

  @ParameterizedTest
  @ValueSource(strings = {"point", "sql"})
  void insertReadUpdateDelete(String mode) {
    RecordStore store = store(mode);
    try {
      assertEquals(Status.OK, store.insert(TABLE, "user1", record("v1", 10)));

      Map<String, ByteIterator> all = new HashMap<>();
      assertEquals(Status.OK, store.read(TABLE, "user1", null, all));
      assertEquals(10, all.size());
      assertEquals("v1-3", all.get("field3").toString());

      Map<String, ByteIterator> some = new HashMap<>();
      assertEquals(Status.OK, store.read(TABLE, "user1", Set.of("field1", "field2"), some));
      assertEquals(Set.of("field1", "field2"), some.keySet());

      Map<String, ByteIterator> changes = new LinkedHashMap<>();
      changes.put("field0", new StringByteIterator("changed"));
      assertEquals(Status.OK, store.update(TABLE, "user1", changes));

      Map<String, ByteIterator> after = new HashMap<>();
      assertEquals(Status.OK, store.read(TABLE, "user1", null, after));
      assertEquals(10, after.size());
      assertEquals("changed", after.get("field0").toString());
      assertEquals("v1-1", after.get("field1").toString());

      assertEquals(Status.OK, store.delete(TABLE, "user1"));
      assertEquals(Status.NOT_FOUND, store.read(TABLE, "user1", null, new HashMap<>()));
    } finally {
      store.disconnect();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"point", "sql"})
  void missingRecords(String mode) {
    RecordStore store = store(mode);
    try {
      assertEquals(Status.NOT_FOUND, store.read(TABLE, "nope", null, new HashMap<>()));
      assertEquals(Status.NOT_FOUND, store.update(TABLE, "nope", record("x", 2)));
      assertEquals(Status.NOT_FOUND, store.delete(TABLE, "nope"));
    } finally {
      store.disconnect();
    }
  }

  @Test
  void insertWithoutUpsertRejectsDuplicates() {
    RecordStore store = store("point", CosmosConfig.COSMOS_UPSERT, "false");
    try {
      assertEquals(Status.OK, store.insert(TABLE, "dup", record("a", 2)));
      assertFalse(store.insert(TABLE, "dup", record("b", 2)).isOk());
    } finally {
      store.disconnect();
    }
  }

  @Test
  void insertWithUpsertOverwrites() {
    RecordStore store = store("point");
    try {
      assertEquals(Status.OK, store.insert(TABLE, "dup", record("a", 2)));
      assertEquals(Status.OK, store.insert(TABLE, "dup", record("b", 2)));
      Map<String, ByteIterator> result = new HashMap<>();
      assertEquals(Status.OK, store.read(TABLE, "dup", null, result));
      assertEquals("b-0", result.get("field0").toString());
    } finally {
      store.disconnect();
    }
  }

  @Test
  void replaceUpdateMode() {
    RecordStore store = store("point", CosmosConfig.COSMOS_UPDATE_MODE, "replace");
    try {
      assertEquals(Status.OK, store.insert(TABLE, "user1", record("v", 4)));
      Map<String, ByteIterator> changes = new LinkedHashMap<>();
      changes.put("field2", new StringByteIterator("replaced"));
      assertEquals(Status.OK, store.update(TABLE, "user1", changes));

      Map<String, ByteIterator> result = new HashMap<>();
      assertEquals(Status.OK, store.read(TABLE, "user1", null, result));
      assertEquals(4, result.size());
      assertEquals("replaced", result.get("field2").toString());
      assertEquals(Status.NOT_FOUND, store.update(TABLE, "missing", changes));
    } finally {
      store.disconnect();
    }
  }

  @Test
  void updateOfMoreFieldsThanPatchAllowsFallsBackToReplace() {
    RecordStore store = store("point");
    try {
      int fields = CosmosRecordStore.PATCH_MAX_OPERATIONS + 5;
      assertEquals(Status.OK, store.insert(TABLE, "wide", record("old", fields)));
      assertEquals(Status.OK, store.update(TABLE, "wide", record("new", fields)));

      Map<String, ByteIterator> result = new HashMap<>();
      assertEquals(Status.OK, store.read(TABLE, "wide", null, result));
      assertEquals(fields, result.size());
      assertEquals("new-" + (fields - 1), result.get("field" + (fields - 1)).toString());
    } finally {
      store.disconnect();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"point", "sql"})
  void scanReturnsOrderedRangeFromStartKey(String mode) {
    RecordStore store = store(mode);
    try {
      for (int i = 0; i < 20; i++) {
        assertEquals(Status.OK, store.insert(TABLE, String.format("user%02d", i), record("r" + i, 3)));
      }

      Vector<HashMap<String, ByteIterator>> rows = new Vector<>();
      assertEquals(Status.OK, store.scan(TABLE, "user05", 5, null, rows));
      assertEquals(5, rows.size());
      assertEquals("r5-0", rows.get(0).get("field0").toString());
      assertEquals("r9-0", rows.get(4).get("field0").toString());

      Vector<HashMap<String, ByteIterator>> projected = new Vector<>();
      assertEquals(Status.OK, store.scan(TABLE, "user18", 10, Set.of("field1"), projected));
      assertEquals(2, projected.size());
      assertEquals(Set.of("field1"), projected.get(0).keySet());
      assertEquals("r18-1", projected.get(0).get("field1").toString());
      assertEquals("r19-1", projected.get(1).get("field1").toString());
    } finally {
      store.disconnect();
    }
  }

  @Test
  void batchedInsertsAreFlushedOnDisconnect() {
    RecordStore writer = store("point", CosmosConfig.BATCH_SIZE, "4");
    int batched = 0;
    for (int i = 0; i < 10; i++) {
      Status status = writer.insert(TABLE, "batch" + i, record("b" + i, 2));
      assertTrue(status.isOk());
      if (status == Status.BATCHED_OK) {
        batched++;
      }
    }
    assertEquals(8, batched);
    writer.disconnect();

    RecordStore reader = store("point");
    try {
      for (int i = 0; i < 10; i++) {
        Map<String, ByteIterator> result = new HashMap<>();
        assertEquals(Status.OK, reader.read(TABLE, "batch" + i, null, result), "batch" + i);
        assertEquals("b" + i + "-1", result.get("field1").toString());
      }
    } finally {
      reader.disconnect();
    }
  }

  @Test
  void readsFlushPendingBatchedInserts() {
    RecordStore store = store("point", CosmosConfig.BATCH_SIZE, "50");
    try {
      assertEquals(Status.BATCHED_OK, store.insert(TABLE, "pending", record("p", 2)));
      Map<String, ByteIterator> result = new HashMap<>();
      assertEquals(Status.OK, store.read(TABLE, "pending", null, result));
      assertEquals(2, result.size());
    } finally {
      store.disconnect();
    }
  }

  @Test
  void missingContainerFailsFast() {
    Properties props = new Properties();
    props.setProperty(CosmosConfig.COSMOS_CONTAINER, "does-not-exist");
    IllegalStateException error = org.junit.jupiter.api.Assertions.assertThrows(
        IllegalStateException.class, () -> new PointRecordStore(new CosmosConfig(props)));
    assertTrue(error.getMessage().contains("does-not-exist"));
  }
}
