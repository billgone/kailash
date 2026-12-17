/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.util;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SdkVersionsTest {

  private static final String POM_PROPERTIES =
      "META-INF/maven/com.wxcount/kailash-sdk/pom.properties";

  @TempDir Path tempDir;

  @Test
  void classLoaderWithSdkJar_readsPomPropertiesVersion() throws Exception {
    try (URLClassLoader loader = isolatedLoader(sdkJarWithVersion("1.2.3").toUri().toURL())) {
      assertThat(SdkVersions.currentSdkVersion(loader)).contains("1.2.3");
    }
  }

  @Test
  void classLoaderWithExplodedDirectory_returnsEmpty() throws Exception {
    try (URLClassLoader loader = isolatedLoader(tempDir.toUri().toURL())) {
      assertThat(SdkVersions.currentSdkVersion(loader)).isEmpty();
    }
  }

  @Test
  void classLoaderNull_returnsEmpty() {
    assertThat(SdkVersions.currentSdkVersion((ClassLoader) null)).isEmpty();
  }

  @Test
  void classLoaderResourceWithoutVersionKey_returnsEmpty() throws Exception {

    Path jar = tempDir.resolve("no-version.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry(POM_PROPERTIES));
      out.write("groupId=com.wxcount\n".getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
    try (URLClassLoader loader = isolatedLoader(jar.toUri().toURL())) {
      assertThat(SdkVersions.currentSdkVersion(loader)).isEmpty();
    }
  }

  @Test
  void classLoaderResourceStreamBroken_returnsEmpty() throws Exception {

    URL missing = tempDir.resolve("missing.properties").toUri().toURL();
    ClassLoader broken =
        new ClassLoader() {
          @Override
          public URL getResource(String name) {
            return missing;
          }
        };
    assertThat(SdkVersions.currentSdkVersion(broken)).isEmpty();
  }

  @Test
  void codeSourceJar_readsPomPropertiesVersion() throws Exception {
    assertThat(SdkVersions.currentSdkVersion(sdkJarWithVersion("2.5.0").toUri().toURL()))
        .contains("2.5.0");
  }

  @Test
  void codeSourceDirectory_returnsEmpty() throws Exception {
    assertThat(SdkVersions.currentSdkVersion(tempDir.toUri().toURL())).isEmpty();
  }

  @Test
  void codeSourceJarWithoutPomProperties_returnsEmpty() throws Exception {
    Path jar = tempDir.resolve("other-entry.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("some/other.txt"));
      out.write("x".getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
    assertThat(SdkVersions.currentSdkVersion(jar.toUri().toURL())).isEmpty();
  }

  @Test
  void codeSourceIllegalPath_returnsEmpty() throws Exception {

    assertThat(SdkVersions.currentSdkVersion(new URL("file", null, "path with space"))).isEmpty();
  }

  @Test
  void majorOf_parsesFirstSegment() {
    assertThat(SdkVersions.majorOf("1.2.3")).isEqualTo(1);
    assertThat(SdkVersions.majorOf("0.1.0-SNAPSHOT")).isZero();
  }

  @Test
  void majorOf_nonNumericSegment_throws() {
    assertThatThrownBy(() -> SdkVersions.majorOf("abc.1"))
        .isInstanceOf(NumberFormatException.class);
  }

  private Path sdkJarWithVersion(String version) throws Exception {
    Path jar = tempDir.resolve("kailash-sdk-" + version + ".jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry(POM_PROPERTIES));
      out.write(("version=" + version + "\n").getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
    return jar;
  }

  private static URLClassLoader isolatedLoader(URL location) {
    return new URLClassLoader(new URL[] {location}, null);
  }
}
