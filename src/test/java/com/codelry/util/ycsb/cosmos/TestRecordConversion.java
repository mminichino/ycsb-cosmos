package com.codelry.util.ycsb.cosmos;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.Status;
import com.codelry.util.ycsb.StringByteIterator;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TestRecordConversion {

  @Test
  void documentHasIdAndStringFields() {
    Map<String, ByteIterator> values = new LinkedHashMap<>();
    values.put("field0", new StringByteIterator("alpha"));
    values.put("field1", new StringByteIterator("beta"));

    ObjectNode node = CosmosRecordStore.toDocument("user1", values);
    assertEquals("user1", node.get("id").asText());
    assertEquals("alpha", node.get("field0").asText());
    assertEquals("beta", node.get("field1").asText());
    assertEquals(3, node.size());
  }

  @Test
  void extractSkipsIdAndSystemProperties() {
    ObjectNode node = CosmosRecordStore.MAPPER.createObjectNode();
    node.put("id", "user1");
    node.put("field0", "alpha");
    node.put("_rid", "abc");
    node.put("_etag", "\"tag\"");
    node.put("_ts", 1L);
    node.putNull("field1");

    Map<String, ByteIterator> result = new HashMap<>();
    CosmosRecordStore.extractFields(node, null, result);
    assertEquals(Set.of("field0"), result.keySet());
    assertEquals("alpha", result.get("field0").toString());
  }

  @Test
  void extractHonorsRequestedFields() {
    ObjectNode node = CosmosRecordStore.MAPPER.createObjectNode();
    node.put("id", "user1");
    node.put("field0", "alpha");
    node.put("field1", "beta");
    node.put("field2", 42);

    Map<String, ByteIterator> result = new HashMap<>();
    CosmosRecordStore.extractFields(node, Set.of("field1", "field2"), result);
    assertEquals(Set.of("field1", "field2"), result.keySet());
    assertEquals("beta", result.get("field1").toString());
    assertEquals("42", result.get("field2").toString());
  }

  @Test
  void projectionSelectsAllOrNamedFields() {
    assertEquals("*", CosmosRecordStore.projection(null));
    assertEquals("*", CosmosRecordStore.projection(Set.of()));
    assertEquals("c[\"field0\"]", CosmosRecordStore.projection(Set.of("field0")));
    assertEquals("c[\"a\\\"b\"]", CosmosRecordStore.projection(Set.of("a\"b")));
  }

  @Test
  void jsonPointerEscaping() {
    assertEquals("field0", CosmosRecordStore.escapePointer("field0"));
    assertEquals("a~1b~0c", CosmosRecordStore.escapePointer("a/b~c"));
  }

  @Test
  void nonCosmosExceptionIsError() {
    assertEquals(Status.ERROR, CosmosRecordStore.toStatus(new RuntimeException("boom")));
    assertFalse(CosmosRecordStore.shortMessage(new RuntimeException("boom")).isEmpty());
  }
}
