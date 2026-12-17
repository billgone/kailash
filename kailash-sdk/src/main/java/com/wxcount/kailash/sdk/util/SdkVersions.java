/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.util;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Reads the kailash-sdk's own version and provides major-segment parsing of version numbers. */
public final class SdkVersions {

  private static final String POM_PROPERTIES =
      "META-INF/maven/com.wxcount/kailash-sdk/pom.properties";

  private SdkVersions() {}

  /**
   * Reads the Maven version through the {@link ClassLoader} that loads kailash-sdk.
   *
   * <p>Both plain jars and Spring Boot nested jars locate the same {@code pom.properties} via the
   * class loader, so the code source does not need to be convertible to a file path. Returns {@link
   * Optional#empty()} for an exploded classpath, a missing resource, or a read failure.
   *
   * @param loader the class loader that loads kailash-sdk; {@code null} is treated as unreadable
   * @return the version declared in the jar; empty when it cannot be read through this class loader
   */
  public static Optional<String> currentSdkVersion(ClassLoader loader) {
    if (loader == null) {
      return Optional.empty();
    }
    try {
      URL resource = loader.getResource(POM_PROPERTIES);
      if (resource == null) {
        return Optional.empty();
      }
      Properties props = new Properties();
      try (InputStream in = resource.openStream()) {
        props.load(in);
      }
      return Optional.ofNullable(props.getProperty("version"));
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  /**
   * Reads the Maven version from the jar containing kailash-sdk.
   *
   * <p>Returns {@link Optional#empty()} for an exploded classpath, a jar without pom.properties, an
   * invalid location, or a jar read failure. Callers use this to distinguish the development-time
   * directory form from the reconcilable jar form.
   *
   * @param codeSourceLocation the code source location of kailash-sdk
   * @return the version declared in the jar; empty when it cannot be read in jar form
   */
  public static Optional<String> currentSdkVersion(URL codeSourceLocation) {
    try {
      Path path = Path.of(codeSourceLocation.toURI());
      if (!Files.isRegularFile(path)) {
        return Optional.empty();
      }
      try (JarFile jar = new JarFile(path.toFile())) {
        JarEntry entry = jar.getJarEntry(POM_PROPERTIES);
        if (entry == null) {
          return Optional.empty();
        }
        Properties props = new Properties();
        try (InputStream in = jar.getInputStream(entry)) {
          props.load(in);
        }
        return Optional.ofNullable(props.getProperty("version"));
      }
    } catch (IOException | URISyntaxException | RuntimeException e) {
      return Optional.empty();
    }
  }

  /**
   * Takes the first dot-separated segment of the version and parses it as an integer — e.g. {@code
   * "1.2.3"} returns {@code 1} and {@code "0.1.0-SNAPSHOT"} returns {@code 0}.
   *
   * @param version the Maven version string
   * @return the major version number
   * @throws NumberFormatException when the first segment is not an integer
   */
  public static int majorOf(String version) {
    return Integer.parseInt(version.split("\\.")[0]);
  }
}
