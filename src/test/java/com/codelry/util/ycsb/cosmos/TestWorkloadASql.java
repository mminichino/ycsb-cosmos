package com.codelry.util.ycsb.cosmos;

import com.codelry.util.ycsb.RunBenchmark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class TestWorkloadASql extends CosmosTest {

  @AfterEach
  void clearMode() {
    System.clearProperty(CosmosConfig.COSMOS_MODE);
  }

  @Test
  void runWorkloadAWithSqlReads() {
    System.setProperty(CosmosConfig.COSMOS_MODE, "sql");
    assertDoesNotThrow(() ->
        RunBenchmark.main(new String[] { "-w", "a" })
    );
  }
}
