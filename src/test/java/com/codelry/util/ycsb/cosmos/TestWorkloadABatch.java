package com.codelry.util.ycsb.cosmos;

import com.codelry.util.ycsb.RunBenchmark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class TestWorkloadABatch extends CosmosTest {

  @AfterEach
  void clearBatchSize() {
    System.clearProperty(CosmosConfig.BATCH_SIZE);
  }

  @Test
  void runWorkloadAWithBatchedLoad() {
    System.setProperty(CosmosConfig.BATCH_SIZE, "25");
    assertDoesNotThrow(() ->
        RunBenchmark.main(new String[] { "-w", "a" })
    );
  }
}
