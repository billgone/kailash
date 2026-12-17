/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;

public final class PluginManifestReader {

  private PluginManifestReader() {}

  public static Optional<String> sdkVersionOf(Class<?> driverClass) {
    try {
      URL location = driverClass.getProtectionDomain().getCodeSource().getLocation();
      if ("file".equals(location.getProtocol())) {
        return readSdkVersionFromJar(Path.of(location.toURI()));
      }
      if ("jar".equals(location.getProtocol())) {
        return readSdkVersionFromJarUrl(location);
      }
      return Optional.empty();
    } catch (URISyntaxException | IOException | RuntimeException e) {

      return Optional.empty();
    }
  }

  public static Optional<String> readSdkVersionFromJar(Path jarPath) {
    try (JarFile jf = new JarFile(jarPath.toFile())) {
      return Optional.ofNullable(jf.getManifest())
          .map(m -> m.getMainAttributes().getValue("Kailash-Sdk-Version"));
    } catch (IOException | RuntimeException e) {

      return Optional.empty();
    }
  }

  static Optional<String> readSdkVersionFromJarUrl(URL jarUrl) throws IOException {
    String spec = jarUrl.toString();
    if (!spec.startsWith("jar:")) {
      return Optional.empty();
    }
    String body = spec.substring("jar:".length());
    if (body.endsWith("!/")) {
      body = body.substring(0, body.length() - 2);
    }
    if (body.startsWith("nested:")) {
      body = body.substring("nested:".length());
      int sep = body.indexOf("/!");
      if (sep < 0) {
        return Optional.empty();
      }
      return readSdkVersionFromOuterEntry(Path.of(body.substring(0, sep)), body.substring(sep + 2));
    }
    if (body.startsWith("file:")) {
      return readSdkVersionFromJar(Path.of(body.substring("file:".length())));
    }
    return Optional.empty();
  }

  private static Optional<String> readSdkVersionFromOuterEntry(Path outerJar, String entry)
      throws IOException {
    try (JarFile outer = new JarFile(outerJar.toFile())) {
      JarEntry nested = outer.getJarEntry(entry);
      if (nested == null) {
        return Optional.empty();
      }
      try (JarInputStream in = new JarInputStream(outer.getInputStream(nested))) {
        return Optional.ofNullable(in.getManifest())
            .map(m -> m.getMainAttributes().getValue("Kailash-Sdk-Version"));
      }
    }
  }
}
