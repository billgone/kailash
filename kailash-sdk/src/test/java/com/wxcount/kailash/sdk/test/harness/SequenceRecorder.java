/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.test.harness;

import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class SequenceRecorder {

  public record RecordedCall(
      String method, String slotId, String resourceName, String instanceName, int seq) {}

  private final SlotDriver target;
  private final List<RecordedCall> calls = new ArrayList<>();
  private final AtomicInteger seq = new AtomicInteger();

  private SequenceRecorder(SlotDriver target) {
    this.target = target;
  }

  public static SequenceRecorder wrap(SlotDriver target) {
    return new SequenceRecorder(target);
  }

  public SlotDriver proxy() {
    return (SlotDriver)
        Proxy.newProxyInstance(
            SlotDriver.class.getClassLoader(), new Class<?>[] {SlotDriver.class}, new Handler());
  }

  private final class Handler implements InvocationHandler {
    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
      record(method, args);
      try {
        return method.invoke(target, args);
      } catch (java.lang.reflect.InvocationTargetException e) {
        throw e.getCause();
      }
    }
  }

  private void record(Method method, Object[] args) {
    String name = callName(method, args);
    String slotId = null;
    String resourceName = null;
    String instanceName = null;
    Object first = args == null || args.length == 0 ? null : args[0];
    if (first instanceof ShellRequest req) {
      slotId = req.slotId();
      resourceName = req.resourceName();
      instanceName = req.instance() == null ? null : req.instance().name();
    } else if (first instanceof SeedRequest req) {
      slotId = req.slotId();
      resourceName = req.resourceName();
      instanceName = req.instance() == null ? null : req.instance().name();
    } else if (first instanceof Slot slot) {
      slotId = slot.slotId();
      resourceName = slot.resourceName();
    } else if (first instanceof InstanceHandle handle) {
      instanceName = handle.name();
    }
    synchronized (calls) {
      calls.add(new RecordedCall(name, slotId, resourceName, instanceName, seq.incrementAndGet()));
    }
  }

  private static String callName(Method method, Object[] args) {
    Object first = args == null || args.length == 0 ? null : args[0];
    if (first instanceof ShellRequest || first instanceof SeedRequest) {
      return method.getName() + ":" + first.getClass().getSimpleName();
    }
    return method.getName();
  }

  public List<RecordedCall> calls() {
    synchronized (calls) {
      return List.copyOf(calls);
    }
  }

  public List<String> callNamesForSlot(String slotId) {
    List<String> names = new ArrayList<>();
    synchronized (calls) {
      for (RecordedCall call : calls) {
        if (slotId.equals(call.slotId())) {
          names.add(call.method());
        }
      }
    }
    return Collections.unmodifiableList(names);
  }

  public List<RecordedCall> callsForSlot(String slotId) {
    List<RecordedCall> matched = new ArrayList<>();
    synchronized (calls) {
      for (RecordedCall call : calls) {
        if (slotId.equals(call.slotId())) {
          matched.add(call);
        }
      }
    }
    return Collections.unmodifiableList(matched);
  }
}
