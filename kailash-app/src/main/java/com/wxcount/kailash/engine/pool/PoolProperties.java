/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kailash.pool")
public class PoolProperties {

  private final Empty empty = new Empty();
  private final Initialized initialized = new Initialized();
  private final Worker worker = new Worker(this);
  private final OperationTimeouts operationTimeouts = new OperationTimeouts();
  private Duration unrecoverableAfter = Duration.ofMinutes(30);
  private Duration oldestWaitWarn = Duration.ofSeconds(60);

  public static class Empty {
    private boolean enabled;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }
  }

  public static class Initialized {
    private boolean enabled;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }
  }

  public static final class Worker {
    private final PoolProperties properties;

    private Worker(PoolProperties properties) {
      this.properties = properties;
    }

    private Duration scanInterval = Duration.ofSeconds(1);
    private int parallelism = 8;
    private Duration backoffMax = Duration.ofSeconds(60);

    public Duration getClaimLease() {
      return properties.operationTimeouts.getPoolRecycle().plusSeconds(60);
    }

    public Duration getScanInterval() {
      return scanInterval;
    }

    public void setScanInterval(Duration scanInterval) {
      this.scanInterval = scanInterval;
    }

    public int getParallelism() {
      return parallelism;
    }

    public void setParallelism(int parallelism) {
      this.parallelism = parallelism;
    }

    public Duration getBackoffMax() {
      return backoffMax;
    }

    public void setBackoffMax(Duration backoffMax) {
      this.backoffMax = backoffMax;
    }
  }

  public static class OperationTimeouts {
    private Duration poolRecycle = Duration.ofSeconds(600);

    public Duration getPoolRecycle() {
      return poolRecycle;
    }

    public void setPoolRecycle(Duration poolRecycle) {
      this.poolRecycle = poolRecycle;
    }
  }

  public Empty getEmpty() {
    return empty;
  }

  public Initialized getInitialized() {
    return initialized;
  }

  public Worker getWorker() {
    return worker;
  }

  public OperationTimeouts getOperationTimeouts() {
    return operationTimeouts;
  }

  public Duration getUnrecoverableAfter() {
    return unrecoverableAfter;
  }

  public void setUnrecoverableAfter(Duration unrecoverableAfter) {
    this.unrecoverableAfter = unrecoverableAfter;
  }

  public Duration getOldestWaitWarn() {
    return oldestWaitWarn;
  }

  public void setOldestWaitWarn(Duration oldestWaitWarn) {
    this.oldestWaitWarn = oldestWaitWarn;
  }

  @PostConstruct
  public void validate() {
    requirePositive(
        "kailash.pool.operation-timeouts.pool-recycle", operationTimeouts.getPoolRecycle());
    requirePositive("kailash.pool.worker.scan-interval", worker.getScanInterval());
    requirePositive("kailash.pool.worker.backoff-max", worker.getBackoffMax());
    requirePositive("kailash.pool.unrecoverable-after", unrecoverableAfter);
    requirePositive("kailash.pool.oldest-wait-warn", oldestWaitWarn);
    if (worker.getParallelism() < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.pool.worker.parallelism must be > 0, got: " + worker.getParallelism());
    }
  }

  private static void requirePositive(String key, Duration value) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR, key + " must be > 0, got: " + value);
    }
  }
}
