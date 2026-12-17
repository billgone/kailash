/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.Map;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

public final class KailashSlotExtension
    implements BeforeAllCallback, AfterAllCallback, BeforeEachCallback {

  private final String baseUrl;
  private final SlotSpec spec;
  private final boolean restoreEnabled;
  private final String authUser;
  private final String authPassword;

  private final boolean skipSnapshot;

  @edu.umd.cs.findbugs.annotations.SuppressFBWarnings("UWF_FIELD_NOT_INITIALIZED_IN_CONSTRUCTOR")
  private KailashSlot slot;

  private KailashSlotExtension(
      String baseUrl,
      SlotSpec spec,
      boolean restoreEnabled,
      boolean skipSnapshot,
      String authUser,
      String authPassword) {
    this.baseUrl = baseUrl;
    this.spec = spec;
    this.restoreEnabled = restoreEnabled;
    this.skipSnapshot = skipSnapshot;
    this.authUser = authUser;
    this.authPassword = authPassword;
  }

  public static KailashSlotExtension forSpec(
      String baseUrl, SlotSpec spec, String authUser, String authPassword) {
    return forSpec(baseUrl, spec, true, authUser, authPassword);
  }

  public static KailashSlotExtension forSpec(
      String baseUrl, SlotSpec spec, boolean restoreEnabled, String authUser, String authPassword) {
    return new KailashSlotExtension(baseUrl, spec, restoreEnabled, false, authUser, authPassword);
  }

  public static KailashSlotExtension forSpecWithoutSnapshot(
      String baseUrl, SlotSpec spec, String authUser, String authPassword) {
    return new KailashSlotExtension(baseUrl, spec, false, true, authUser, authPassword);
  }

  @Override
  public void beforeAll(ExtensionContext context) {

    if (slot == null) {
      slot = acquireSlot();
    }
  }

  public void acquireNow() {
    if (slot == null) {
      slot = acquireSlot();
    }
  }

  private KailashSlot acquireSlot() {
    return skipSnapshot
        ? KailashSlot.acquireWithoutSnapshot(baseUrl, spec, authUser, authPassword)
        : KailashSlot.acquire(baseUrl, spec, authUser, authPassword);
  }

  @Override
  public void beforeEach(ExtensionContext context) {

    if (restoreEnabled) {
      slot.restore();
    }
  }

  @SuppressWarnings("PMD.NullAssignment")
  @Override
  public void afterAll(ExtensionContext context) throws Exception {

    if (isNestedClass(context)) {
      return;
    }

    if (slot != null) {
      slot.close();
    }

    slot = null;
  }

  private static boolean isNestedClass(ExtensionContext context) {
    return context
        .getTestClass()
        .map(
            clazz ->
                clazz.isMemberClass() && !java.lang.reflect.Modifier.isStatic(clazz.getModifiers()))
        .orElse(false);
  }

  public ResourceConnection connection() {
    return slot == null ? null : slot.connection();
  }

  public Map<String, String> urls() {
    return slot == null ? null : slot.urls();
  }

  public SlotCredentials credentials() {
    return slot == null ? null : slot.credentials();
  }

  public String resourceName() {
    return slot.resourceName();
  }

  public KailashSlot slot() {
    return slot;
  }
}
