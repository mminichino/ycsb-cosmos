package com.codelry.util.ycsb.cosmos;

import java.util.Map;
import java.util.Set;

import com.azure.cosmos.models.CosmosItemResponse;
import com.azure.cosmos.models.PartitionKey;
import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.Status;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Record store that reads documents with a Cosmos DB point read (id plus partition key).
 * This is the cheapest and fastest read path and the default.
 */
class PointRecordStore extends CosmosRecordStore {

  PointRecordStore(CosmosConfig config) {
    super(config);
  }

  @Override
  protected Status doRead(String key, Set<String> fields, Map<String, ByteIterator> result) {
    CosmosItemResponse<ObjectNode> response = container.readItem(key, new PartitionKey(key), ObjectNode.class);
    extractFields(response.getItem(), fields, result);
    return Status.OK;
  }
}
