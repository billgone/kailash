/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.test.harness;

import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DriverContractHarnessSelfTest {

  private static DriverContractProfile fullProfile() {
    return DriverContractProfile.builder()
        .snapshot(true)
        .templateDistribution(true)
        .logs(DriverContractProfile.LogsSupport.EMPTY_PAGE)
        .statsFailure(DriverContractProfile.StatsFailureStyle.THROW)
        .instanceless(true)
        .build();
  }

  @Test
  void fullSequence_allStepsPassAndHooksSeeRealEffects() {
    InMemoryContractDriver driver = new InMemoryContractDriver(true, true);
    AtomicInteger provisioned = new AtomicInteger();
    AtomicInteger restored = new AtomicInteger();
    AtomicInteger deprovisioned = new AtomicInteger();
    DriverContractReport report =
        DriverContractHarness.builder()
            .driver(driver)
            .profile(fullProfile())
            .specModule(new InMemoryContractDriver.FakeSpecModule())
            .specFactory(n -> new InMemoryContractDriver.FakeSlotSpec(List.of("append:row-" + n)))
            .mutationSeed(
                n -> new InMemoryContractDriver.FakeSeedSpec(List.of("append:after-snapshot")))
            .poisonSeed(n -> new InMemoryContractDriver.FakeSeedSpec(List.of("append:poison-now")))
            .onProvisioned(
                (slotId, out) -> {
                  int round = provisioned.incrementAndGet();

                  if (round == 1) {
                    assertThat(driver.rowsOf(slotId)).containsExactly("append:row-1");
                  } else {

                    assertThat(driver.rowsOf(slotId))
                        .containsExactly("append:row-1", "append:row-2");
                  }
                })
            .onRestored(
                (slotId, out) -> {
                  restored.incrementAndGet();

                  assertThat(driver.rowsOf(slotId)).containsExactly("append:row-1");
                })
            .onDeprovisioned(
                (slotId, out) -> {
                  deprovisioned.incrementAndGet();

                  assertThat(driver.exists(slotId)).isFalse();
                })
            .build()
            .run();

    assertThat(report.failures()).isEmpty();
    assertThat(report.toString()).contains("step7 snapshot ok");
    assertThat(report.toString()).contains("step8 restoreSameNamespace pair ok");
    assertThat(report.toString()).contains("step9 acquireWithSnapshot composition ok");
    assertThat(report.toString()).contains("step10 second deprovision ok");
    assertThat(report.toString()).contains("step11 poison provision failed as expected");
    assertThat(provisioned.get()).isEqualTo(2);
    assertThat(restored.get()).isEqualTo(1);
    assertThat(deprovisioned.get()).isEqualTo(2);
  }

  @Test
  void snapshotUnsupported_profileTrimsSequenceAndAssertsUoe() {
    InMemoryContractDriver driver = new InMemoryContractDriver(false, false);
    DriverContractReport report =
        DriverContractHarness.builder()
            .driver(driver)
            .specModule(new InMemoryContractDriver.FakeSpecModule())
            .specFactory(n -> new InMemoryContractDriver.FakeSlotSpec(List.of("append:row")))
            .profile(
                DriverContractProfile.builder()
                    .snapshot(false)
                    .templateDistribution(false)
                    .logs(DriverContractProfile.LogsSupport.EMPTY_PAGE)
                    .instanceless(true)
                    .build())
            .build()
            .run();

    assertThat(report.failures()).isEmpty();
    assertThat(report.toString()).contains("step7 snapshot UOE ok");
    assertThat(report.toString()).contains("step8 skipped (snapshot unsupported per profile)");

    assertThat(report.toString()).contains("step9 acquireWithSnapshot UOE ok");
  }

  @Test
  void poisonSeed_provisionFailsAndSelfCleanupVerified() {
    InMemoryContractDriver driver = new InMemoryContractDriver(true, true);
    AtomicInteger cleanupChecks = new AtomicInteger();
    DriverContractReport report =
        DriverContractHarness.builder()
            .driver(driver)
            .profile(fullProfile())
            .specModule(new InMemoryContractDriver.FakeSpecModule())
            .specFactory(n -> new InMemoryContractDriver.FakeSlotSpec(List.of()))
            .poisonSeed(n -> new InMemoryContractDriver.FakeSeedSpec(List.of("append:poison")))
            .onDeprovisioned(
                (slotId, out) -> {
                  cleanupChecks.incrementAndGet();
                  assertThat(driver.exists(slotId))
                      .as("毒 seed 失败后资源必须已被 driver 自清理（provision rethrow 前拆净）")
                      .isFalse();
                })
            .build()
            .run();

    assertThat(report.failures()).isEmpty();
    assertThat(report.toString()).contains("step11 poison provision failed as expected");

    assertThat(cleanupChecks.get()).isEqualTo(2);
  }

  @Test
  void sequenceRecorder_filtersBySlotId() {
    InMemoryContractDriver driver = new InMemoryContractDriver(true, true);
    SequenceRecorder recorder = SequenceRecorder.wrap(driver);
    SlotDriver proxied = recorder.proxy();

    proxied.categoryId();
    proxied.probeInstanceHealth(null);
    proxied.pickResourceSlot(List.of());

    ShellRequest reqA = new ShellRequest("slot-a", "fake-pending-a", null, null, null);
    AcquireResult outA = proxied.acquire(reqA);
    proxied.provision(
        new SeedRequest("slot-a", outA.resourceName(), outA.credentials(), null, null), null);
    proxied.deprovision(reqA);

    ShellRequest reqB = new ShellRequest("slot-b", "fake-pending-b", null, null, null);
    AcquireResult outB = proxied.acquire(reqB);
    String refB = driver.snapshot(reqB);
    proxied.restoreSameNamespace(reqB, refB);
    proxied.restoreSameNamespace(
        new SeedRequest("slot-b", outB.resourceName(), outB.credentials(), null, null), refB);

    assertThat(recorder.callNamesForSlot("slot-a"))
        .containsExactly(
            "acquire:ShellRequest", "provision:SeedRequest", "deprovision:ShellRequest");
    assertThat(recorder.callNamesForSlot("slot-b"))
        .containsExactly(
            "acquire:ShellRequest",
            "restoreSameNamespace:ShellRequest",
            "restoreSameNamespace:SeedRequest");
  }

  @Test
  void harnessAssertionsCatchViolations() {
    InMemoryContractDriver driver =
        new InMemoryContractDriver(true, true) {
          @Override
          public com.wxcount.kailash.sdk.driver.AcquireResult acquire(ShellRequest req) {
            com.wxcount.kailash.sdk.driver.AcquireResult out = super.acquire(req);

            return new com.wxcount.kailash.sdk.driver.AcquireResult(out.credentials(), "  ");
          }
        };
    DriverContractReport report =
        DriverContractHarness.builder()
            .driver(driver)
            .profile(fullProfile())
            .specModule(new InMemoryContractDriver.FakeSpecModule())
            .specFactory(n -> new InMemoryContractDriver.FakeSlotSpec(List.of()))
            .build()
            .run();

    assertThat(report.failures())
        .anySatisfy(
            failure -> {
              assertThat(failure.step()).isEqualTo("step4 acquire");
              assertThat(failure.message()).contains("resourceName");
            });
  }

  @Test
  void builder_requiresSpecModule() {
    try {
      DriverContractHarness.builder()
          .driver(new InMemoryContractDriver(true, true))
          .profile(fullProfile())
          .build();
      throw new AssertionError("build() must fail without specModule");
    } catch (NullPointerException expected) {
      assertThat(expected).hasMessageContaining("specModule");
    }
  }

  @Test
  void harnessAssertionsCatchNullCredentialsWhenNotNullable() {
    InMemoryContractDriver driver =
        new InMemoryContractDriver(true, true) {
          @Override
          public com.wxcount.kailash.sdk.driver.AcquireResult acquire(ShellRequest req) {
            return new com.wxcount.kailash.sdk.driver.AcquireResult(null, "kg-" + req.slotId());
          }
        };
    DriverContractReport report =
        DriverContractHarness.builder()
            .driver(driver)
            .profile(
                DriverContractProfile.builder()
                    .snapshot(false)
                    .templateDistribution(false)
                    .credentialsNullable(false)
                    .logs(DriverContractProfile.LogsSupport.UNSUPPORTED)
                    .instanceless(true)
                    .build())
            .specModule(new InMemoryContractDriver.FakeSpecModule())
            .specFactory(n -> new InMemoryContractDriver.FakeSlotSpec(List.of()))
            .build()
            .run();

    assertThat(report.failures())
        .anySatisfy(
            failure -> {
              assertThat(failure.step()).isEqualTo("step4 acquire");
              assertThat(failure.message()).contains("credentials");
            });
  }
}
