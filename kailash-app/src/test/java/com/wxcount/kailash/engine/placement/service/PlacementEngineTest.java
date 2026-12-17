/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;

class PlacementEngineTest {

  private static final String CATEGORY = "mysql";

  record ScoringRow(
      String displayName,
      double weightLeft,
      long slotsLeft,
      long queuedLeft,
      double weightRight,
      long slotsRight,
      long queuedRight,
      String expectedWinner) {

    @Override
    public String toString() {
      return displayName;
    }
  }

  static Stream<ScoringRow> scoringTable() {
    return Stream.of(

        new ScoringRow("weightedHigherWeightWins", 3.0, 6, 0, 1.0, 3, 0, "inst-a"),

        new ScoringRow("queuedOpsCountIntoScore", 1.0, 0, 2, 1.0, 0, 0, "inst-b"),

        new ScoringRow("tieBreaksByInstanceName", 1.0, 1, 0, 1.0, 1, 0, "inst-a"),

        new ScoringRow("missingMetaDefaultsWeightOneQueuedZero", 1.0, 0, 0, 0.5, 0, 0, "inst-a"),

        new ScoringRow("reregisteredWeightFlipsWinner", 0.5, 0, 0, 1.0, 0, 0, "inst-b"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("scoringTable")
  @DisplayName(
      "scoring table: score = (activeSlots + queuedOps + 1) / weight, lowest wins, ties broken by smallest name")
  void scoringTablePicksMinScore(ScoringRow row) {
    InstanceEntity left = inst("inst-a", "tenant-a", "site-main", "agent-a", 10, row.slotsLeft);
    InstanceEntity right = inst("inst-b", "tenant-a", "site-main", "agent-b", 10, row.slotsRight);
    PlacementRequest request =
        tenantRequest(List.of(left, right))
            .sitePriority(List.of("site-main"))
            .agentMeta(
                Map.of(
                    "agent-a", new AgentPlacementMeta("TENANT", row.weightLeft),
                    "agent-b", new AgentPlacementMeta("TENANT", row.weightRight)))
            .queuedOps(Map.of("agent-a", row.queuedLeft, "agent-b", row.queuedRight))
            .activeSlots(Map.of("inst-a", row.slotsLeft, "inst-b", row.slotsRight))
            .build();
    PlacementDecision decision = PlacementEngine.select(request);
    assertThat(decision.failed()).as("the scoring-table case should succeed").isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo(row.expectedWinner());
  }

  @Test
  @DisplayName(
      "full capacity excluded first: a full instance is never picked no matter how good its score"
          + " (capacity is re-verified by the authoritative count under lock; this is the"
          + " lock-free-stage filter)")
  void capacityFullExcludedBeforeScoring() {
    InstanceEntity full = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity free = inst("inst-b", "tenant-a", "site-main", "agent-b", 5, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(full, free))
                .sitePriority(List.of("site-main"))
                .activeSlots(Map.of("inst-a", 1L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-b");
  }

  @Test
  @DisplayName(
      "version mismatch excluded: after requestedVersion filtering only the matching instance remains (existing platform-path semantics kept)")
  void versionMismatchExcluded() {
    InstanceEntity v8 = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 0);
    v8.setVersion("8.4");
    InstanceEntity v9 = inst("inst-b", "tenant-a", "site-main", "agent-a", 3, 0);
    v9.setVersion("9.1");
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(v8, v9))
                .requestedVersion("8.*")
                .sitePriority(List.of("site-main"))
                .activeSlots(Map.of("inst-a", 0L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-a");
  }

  @Test
  @DisplayName(
      "tenant hard filter: other-tenant instances never enter the candidates (when the only candidate is another tenant's, it counts as exhausted)")
  void tenantFilterExcludesOtherTenantInstances() {
    InstanceEntity other = inst("inst-b", "tenant-b", "site-main", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(other))
                .sitePriority(List.of("site-main"))
                .activeSlots(Map.of("inst-b", 0L))
                .build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason())
        .isEqualTo(PlacementFailure.SITES_EXHAUSTED_FALLBACK_DISABLED);
  }

  @Test
  @DisplayName(
      "engine-level group-constraint backstop: an out-of-domain instance name mixed into the"
          + " binding set gets an explicit 409 (the real domain narrowing happens at the placement"
          + " entry groupBoundOf, §5.5)")
  void dualTenantSameGroupNameInvisibleViaTenantFilter() {

    InstanceEntity own = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 0);
    InstanceEntity otherTenant = inst("inst-b", "tenant-b", "site-main", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(own, otherTenant))
                .sitePriority(List.of("site-main"))
                .groupBound(Set.of("inst-b"))
                .activeSlots(Map.of("inst-a", 0L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason()).isEqualTo(PlacementFailure.GROUP_BOUND_UNAVAILABLE);
  }

  @Test
  @DisplayName(
      "site sequence: if the first site has available instances the next site is not entered; a dead first site degrades to the next")
  void siteSequenceFallsToNextSiteOnExhaustion() {
    InstanceEntity site1Dead = inst("inst-a", "tenant-a", "site-1", "agent-a", 3, 5);
    InstanceEntity site2Live = inst("inst-b", "tenant-a", "site-2", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(site1Dead, site2Live))
                .sitePriority(List.of("site-1", "site-2"))
                .activeSlots(Map.of("inst-a", 5L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-b");
    assertThat(decision.providerFallback()).isFalse();
  }

  @Test
  @DisplayName(
      "site sequence exhausted -> PROVIDER fallback: when all sites are at capacity the PROVIDER pool is used (providerFallback=true)")
  void sitesExhaustedFallsToProviderPool() {
    InstanceEntity siteFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity provider = inst("inst-p", null, null, "agent-p", 5, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(siteFull, provider))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(true)
                .providerQuota(2)
                .providerSlotCount(0)
                .activeSlots(Map.of("inst-a", 1L, "inst-p", 0L))
                .agentMeta(Map.of("agent-p", new AgentPlacementMeta("PROVIDER", 2.0)))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-p");
    assertThat(decision.providerFallback()).isTrue();
  }

  @Test
  @DisplayName(
      "DISABLED refuses PROVIDER: fallback disabled and sites exhausted -> SITES_EXHAUSTED_FALLBACK_DISABLED")
  void fallbackDisabledRefusesProviderPool() {
    InstanceEntity siteFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity provider = inst("inst-p", null, null, "agent-p", 5, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(siteFull, provider))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(false)
                .activeSlots(Map.of("inst-a", 1L, "inst-p", 0L))
                .agentMeta(Map.of("agent-p", new AgentPlacementMeta("PROVIDER", 2.0)))
                .build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason())
        .isEqualTo(PlacementFailure.SITES_EXHAUSTED_FALLBACK_DISABLED);
  }

  @Test
  @DisplayName(
      "PROVIDER is always a fallback, never a peer: with fallback disabled, no in-site candidates means PROVIDER instances are never touched")
  void providerNeverPeerCandidate() {
    InstanceEntity provider = inst("inst-p", null, null, "agent-p", 5, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(provider))
                .sitePriority(List.of())
                .providerFallbackEnabled(false)
                .activeSlots(Map.of("inst-p", 0L))
                .agentMeta(Map.of("agent-p", new AgentPlacementMeta("PROVIDER", 2.0)))
                .build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason())
        .isEqualTo(PlacementFailure.SITES_EXHAUSTED_FALLBACK_DISABLED);
  }

  @Test
  @DisplayName(
      "an instance whose agent has no ka_agent row is never PROVIDER: it stays a tenant main-leg peer even"
          + " with fallback disabled (the white-box IT fixtures rely on this — they insert ka_instance rows"
          + " under agent-embedded without a ka_agent row)")
  void instanceWithoutAgentMetaRowStaysTenantPeerCandidate() {
    InstanceEntity whiteBoxRow = inst("inst-wb", "tenant-a", "site-main", "agent-embedded", 5, 0);

    PlacementDecision withoutMeta =
        PlacementEngine.select(
            tenantRequest(List.of(whiteBoxRow))
                .sitePriority(List.of())
                .providerFallbackEnabled(false)
                .activeSlots(Map.of("inst-wb", 0L))
                .build());
    assertThat(withoutMeta.failed()).isFalse();
    assertThat(withoutMeta.rankedTargets().get(0).getName()).isEqualTo("inst-wb");
    assertThat(withoutMeta.providerFallback()).isFalse();

    PlacementDecision providerOwned =
        PlacementEngine.select(
            tenantRequest(List.of(whiteBoxRow))
                .sitePriority(List.of())
                .providerFallbackEnabled(false)
                .agentMeta(Map.of("agent-embedded", new AgentPlacementMeta("PROVIDER", 1.0)))
                .activeSlots(Map.of("inst-wb", 0L))
                .build());
    assertThat(providerOwned.failed()).isTrue();
    assertThat(providerOwned.rejection().reason())
        .isEqualTo(PlacementFailure.SITES_EXHAUSTED_FALLBACK_DISABLED);
  }

  @Test
  @DisplayName(
      "inside the PROVIDER pool scoring applies equally: two provider agents are ranked by weight")
  void providerPoolScoresByWeight() {
    InstanceEntity siteFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity providerHeavy = inst("inst-p1", null, null, "agent-p1", 5, 0);
    InstanceEntity providerLight = inst("inst-p2", null, null, "agent-p2", 5, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(siteFull, providerHeavy, providerLight))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(true)
                .activeSlots(Map.of("inst-a", 1L, "inst-p1", 0L, "inst-p2", 0L))
                .agentMeta(
                    Map.of(
                        "agent-p1", new AgentPlacementMeta("PROVIDER", 2.0),
                        "agent-p2", new AgentPlacementMeta("PROVIDER", 1.0)))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.providerFallback()).isTrue();

    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-p1");
  }

  @Test
  @DisplayName(
      "sites exhausted + empty PROVIDER pool (fallback on) -> NO_HEALTHY (no-healthy-instance fallback reason)")
  void exhaustedWithEmptyProviderPoolFailsNoHealthy() {
    InstanceEntity siteDead = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 5);
    siteDead.setHealthy(false);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(siteDead))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(true)
                .activeSlots(Map.of("inst-a", 5L))
                .build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason()).isEqualTo(PlacementFailure.NO_HEALTHY);
  }

  @Test
  @DisplayName(
      "quota boundary: quota=2 with 1 active PROVIDER slot -> still allowed; at 2 -> PROVIDER_QUOTA_EXHAUSTED")
  void providerQuotaBoundary() {
    InstanceEntity siteFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity provider = inst("inst-p", null, null, "agent-p", 5, 0);
    PlacementDecision withinQuota =
        PlacementEngine.select(
            tenantRequest(List.of(siteFull, provider))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(true)
                .providerQuota(2)
                .providerSlotCount(1)
                .activeSlots(Map.of("inst-a", 1L, "inst-p", 0L))
                .agentMeta(Map.of("agent-p", new AgentPlacementMeta("PROVIDER", 1.0)))
                .build());
    assertThat(withinQuota.failed())
        .as("within quota (1/2) PROVIDER should be enterable")
        .isFalse();

    PlacementDecision quotaExhausted =
        PlacementEngine.select(
            tenantRequest(List.of(siteFull, provider))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(true)
                .providerQuota(2)
                .providerSlotCount(2)
                .activeSlots(Map.of("inst-a", 1L, "inst-p", 0L))
                .agentMeta(Map.of("agent-p", new AgentPlacementMeta("PROVIDER", 1.0)))
                .build());
    assertThat(quotaExhausted.failed()).as("quota exhausted (2/2) should be rejected").isTrue();
    assertThat(quotaExhausted.rejection().reason())
        .isEqualTo(PlacementFailure.PROVIDER_QUOTA_EXHAUSTED);
  }

  @Test
  @DisplayName(
      "quota=NULL means unlimited: allowed no matter how large the active count (NULL semantics)")
  void nullQuotaMeansUnlimited() {
    InstanceEntity siteFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity provider = inst("inst-p", null, null, "agent-p", 5, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(siteFull, provider))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(true)
                .providerQuota(null)
                .providerSlotCount(99)
                .activeSlots(Map.of("inst-a", 1L, "inst-p", 0L))
                .agentMeta(Map.of("agent-p", new AgentPlacementMeta("PROVIDER", 1.0)))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.providerFallback()).isTrue();
  }

  @Test
  @DisplayName(
      "credential group hit: the bound instance is picked directly when available (group constraint takes precedence over scoring)")
  void groupBoundInstanceHonoredOverScoring() {
    InstanceEntity bound = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 2);
    InstanceEntity cheaper = inst("inst-b", "tenant-a", "site-main", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(bound, cheaper))
                .sitePriority(List.of("site-main"))
                .groupBound(Set.of("inst-a"))
                .activeSlots(Map.of("inst-a", 2L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-a");
  }

  @Test
  @DisplayName(
      "bound credential-group instance unavailable -> GROUP_BOUND_UNAVAILABLE (no cross-site migration, no fallback to another instance)")
  void groupBoundUnavailableRejectsWith409Reason() {
    InstanceEntity boundDead = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 2);
    boundDead.setHealthy(false);
    InstanceEntity otherSiteFree = inst("inst-b", "tenant-a", "site-2", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(boundDead, otherSiteFree))
                .sitePriority(List.of("site-main", "site-2"))
                .groupBound(Set.of("inst-a"))
                .activeSlots(Map.of("inst-a", 2L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason()).isEqualTo(PlacementFailure.GROUP_BOUND_UNAVAILABLE);
    assertThat(decision.rejection().message()).contains("inst-a");
  }

  @Test
  @DisplayName(
      "snapshot routing > credential group (§5.4): once candidates are pinned by the snapshot and"
          + " the group-bound instance is not among them -> the group check fails with 409")
  void snapshotRoutingBeatsGroupBinding() {

    InstanceEntity snapshotPinned = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(snapshotPinned))
                .sitePriority(List.of("site-main"))
                .groupBound(Set.of("inst-b"))
                .activeSlots(Map.of("inst-a", 0L))
                .build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason()).isEqualTo(PlacementFailure.GROUP_BOUND_UNAVAILABLE);
  }

  @Test
  @DisplayName(
      "group absent (empty pinned = no narrowing) -> normal assignment by scoring (existing semantics kept)")
  void emptyGroupBindingDoesNotNarrow() {
    InstanceEntity a = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 2);
    InstanceEntity b = inst("inst-b", "tenant-a", "site-main", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(a, b))
                .sitePriority(List.of("site-main"))
                .groupBound(Set.of())
                .activeSlots(Map.of("inst-a", 2L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-b");
  }

  @Test
  @DisplayName(
      "affinity hit skips scoring: the affinity instance is picked directly no matter how poor its score (affinityTarget flagged)")
  void affinityHitSkipsScoring() {
    InstanceEntity affinity = inst("inst-a", "tenant-a", "site-main", "agent-a", 10, 4);
    InstanceEntity cheaper = inst("inst-b", "tenant-a", "site-main", "agent-b", 10, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(affinity, cheaper))
                .sitePriority(List.of("site-main"))
                .affinityInstance("inst-a")
                .activeSlots(Map.of("inst-a", 4L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-a");
    assertThat(decision.affinityTarget()).isEqualTo("inst-a");
  }

  @Test
  @DisplayName(
      "affinity instance unhealthy -> reselection within the site (no cross-site; affinityTarget not flagged)")
  void affinityInstanceUnhealthyReselectsInSite() {
    InstanceEntity affinityDead = inst("inst-a", "tenant-a", "site-main", "agent-a", 3, 0);
    affinityDead.setHealthy(false);
    InstanceEntity sameSite = inst("inst-b", "tenant-a", "site-main", "agent-b", 3, 0);
    InstanceEntity otherSite = inst("inst-c", "tenant-a", "site-2", "agent-c", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(affinityDead, sameSite, otherSite))
                .sitePriority(List.of("site-main", "site-2"))
                .affinityInstance("inst-a")
                .activeSlots(Map.of("inst-a", 0L, "inst-b", 0L, "inst-c", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-b");
    assertThat(decision.affinityTarget()).isNull();
  }

  @Test
  @DisplayName(
      "affinity instance at capacity -> reselection within the site (scoring takes over, hit not flagged)")
  void affinityInstanceFullReselectsInSite() {
    InstanceEntity affinityFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity sameSite = inst("inst-b", "tenant-a", "site-main", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(affinityFull, sameSite))
                .sitePriority(List.of("site-main"))
                .affinityInstance("inst-a")
                .activeSlots(Map.of("inst-a", 1L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-b");
    assertThat(decision.affinityTarget()).isNull();
  }

  @Test
  @DisplayName(
      "affinity points at a PROVIDER instance: when sites exhaust into PROVIDER the affinity is honored (the same steps 3/4/5)")
  void affinityHonoredInProviderLeg() {
    InstanceEntity siteFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    InstanceEntity provider = inst("inst-p", null, null, "agent-p", 5, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(siteFull, provider))
                .sitePriority(List.of("site-main"))
                .providerFallbackEnabled(true)
                .affinityInstance("inst-p")
                .activeSlots(Map.of("inst-a", 1L, "inst-p", 0L))
                .agentMeta(Map.of("agent-p", new AgentPlacementMeta("PROVIDER", 1.0)))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.providerFallback()).isTrue();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-p");
    assertThat(decision.affinityTarget()).isEqualTo("inst-p");
  }

  @Test
  @DisplayName(
      "ROOT does not filter: both the tenant and site dimensions are skipped (the whole pool across tenants and sites is ranked)")
  void platformSkipsTenantAndSiteDimensions() {
    InstanceEntity tenantASiteA = inst("inst-a", "tenant-a", "site-a", "agent-a", 3, 0);
    InstanceEntity tenantBSiteB = inst("inst-b", "tenant-b", "site-b", "agent-b", 3, 0);
    InstanceEntity localBare = inst("inst-c", "tenant-default", null, null, 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            platformRequest(List.of(tenantASiteA, tenantBSiteB, localBare))
                .activeSlots(Map.of("inst-a", 0L, "inst-b", 0L, "inst-c", 0L))
                .build());
    assertThat(decision.failed()).isFalse();

    assertThat(decision.rankedTargets()).hasSize(3);
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-a");
    assertThat(decision.providerFallback()).isFalse();
  }

  @Test
  @DisplayName(
      "ROOT skips affinity: a platform-level request is never pinned to an affinity instance (platform ops has no back-to-original-instance need)")
  void platformSkipsAffinity() {
    InstanceEntity affinityTarget = inst("inst-a", "tenant-a", "site-a", "agent-a", 3, 4);
    InstanceEntity cheaper = inst("inst-b", "tenant-a", "site-a", "agent-b", 3, 0);
    PlacementDecision decision =
        PlacementEngine.select(
            platformRequest(List.of(affinityTarget, cheaper))
                .affinityInstance("inst-a")
                .activeSlots(Map.of("inst-a", 4L, "inst-b", 0L))
                .build());
    assertThat(decision.failed()).isFalse();
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-b");
    assertThat(decision.affinityTarget()).isNull();
  }

  @Test
  @DisplayName(
      "empty site_priority = no site filter: this tenant's site=NULL instances are scored in the same pool as any-site instances")
  void emptySitePrioritySkipsSiteDimension() {
    InstanceEntity localNoSite = inst("inst-local", "tenant-a", null, null, 3, 0);
    InstanceEntity siteX = inst("inst-x", "tenant-a", "site-x", "agent-x", 3, 2);
    PlacementDecision decision =
        PlacementEngine.select(
            tenantRequest(List.of(localNoSite, siteX))
                .sitePriority(List.of())
                .activeSlots(Map.of("inst-local", 0L, "inst-x", 2L))
                .build());
    assertThat(decision.failed()).isFalse();

    assertThat(decision.rankedTargets()).hasSize(2);
    assertThat(decision.rankedTargets().get(0).getName()).isEqualTo("inst-local");
  }

  @Test
  @DisplayName(
      "failure reasons: healthy but all full -> ALL_AT_CAPACITY; all unhealthy -> NO_HEALTHY (platform path)")
  void failureReasonsDistinguishCapacityFromHealth() {
    InstanceEntity healthyFull = inst("inst-a", "tenant-a", "site-main", "agent-a", 1, 1);
    PlacementDecision allFull =
        PlacementEngine.select(
            platformRequest(List.of(healthyFull)).activeSlots(Map.of("inst-a", 1L)).build());
    assertThat(allFull.failed()).isTrue();
    assertThat(allFull.rejection().reason()).isEqualTo(PlacementFailure.ALL_AT_CAPACITY);

    InstanceEntity dead = inst("inst-b", "tenant-a", "site-main", "agent-a", 1, 0);
    dead.setHealthy(false);
    PlacementDecision allDead =
        PlacementEngine.select(
            platformRequest(List.of(dead)).activeSlots(Map.of("inst-b", 0L)).build());
    assertThat(allDead.failed()).isTrue();
    assertThat(allDead.rejection().reason()).isEqualTo(PlacementFailure.NO_HEALTHY);
  }

  @Test
  @DisplayName(
      "no candidates at all -> NO_HEALTHY (empty-pool platform-path semantics keeping the cause side of 503 NO_AVAILABLE_INSTANCE)")
  void emptyCandidatePoolFailsNoHealthy() {
    PlacementDecision decision =
        PlacementEngine.select(platformRequest(List.of()).activeSlots(Map.of()).build());
    assertThat(decision.failed()).isTrue();
    assertThat(decision.rejection().reason()).isEqualTo(PlacementFailure.NO_HEALTHY);
  }

  private static PlacementRequest.Builder tenantRequest(List<InstanceEntity> candidates) {
    return PlacementRequest.builder()
        .tenantId("tenant-a")
        .category(CATEGORY)
        .candidates(candidates);
  }

  private static PlacementRequest.Builder platformRequest(List<InstanceEntity> candidates) {
    return PlacementRequest.builder().category(CATEGORY).candidates(candidates);
  }

  private static InstanceEntity inst(
      String name, String tenantId, String site, String agentId, int capacity, long activeSlots) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName(name);
    entity.setTenantId(tenantId);
    entity.setSite(site);
    entity.setAgentId(agentId);
    entity.setCapacity(capacity);
    entity.setHealthy(true);
    return entity;
  }
}
