package com.codelry.util.ycsb.cosmos;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.azure.cosmos.models.CosmosQueryRequestOptions;
import com.azure.cosmos.models.PartitionKey;
import com.azure.cosmos.models.SqlParameter;
import com.azure.cosmos.models.SqlQuerySpec;
import com.codelry.util.ycsb.ByteIterator;
import com.codelry.util.ycsb.Status;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Record store that reads documents with a SQL query ({@code SELECT ... WHERE c.id = @key})
 * scoped to the key's partition, to measure query-path cost versus a point read.
 */
class QueryRecordStore extends CosmosRecordStore {

  QueryRecordStore(CosmosConfig config) {
    super(config);
  }

  @Override
  protected Status doRead(String key, Set<String> fields, Map<String, ByteIterator> result) {
    SqlQuerySpec spec = new SqlQuerySpec(
        "SELECT " + projection(fields) + " FROM c WHERE c.id = @key",
        List.of(new SqlParameter("@key", key)));
    CosmosQueryRequestOptions options = queryOptions().setPartitionKey(new PartitionKey(key));

    Iterator<ObjectNode> documents = container.queryItems(spec, options, ObjectNode.class).iterator();
    if (!documents.hasNext()) {
      return Status.NOT_FOUND;
    }
    extractFields(documents.next(), fields, result);
    return Status.OK;
  }
}
