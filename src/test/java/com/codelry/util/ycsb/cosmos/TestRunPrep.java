package com.codelry.util.ycsb.cosmos;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class TestRunPrep extends CosmosTest {

  @AfterEach
  void clean() {
    new RunClean().testClean(new Properties());
  }

  @Test
  void runCreateContainer() {
    Properties properties = new Properties();

    assertDoesNotThrow(() ->
        new RunPrep().testSetup(properties)
    );
  }
}
