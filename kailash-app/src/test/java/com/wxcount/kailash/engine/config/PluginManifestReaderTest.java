/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class PluginManifestReaderTest {

  @Test
  void readsSdkVersionFromJarManifest(@TempDir Path tmp) throws Exception {
    Path jar = tmp.resolve("fake-driver.jar");
    Manifest mf = new Manifest();
    mf.getMainAttributes().putValue("Manifest-Version", "1.0");
    mf.getMainAttributes().putValue("Kailash-Sdk-Version", "9.9.9");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), mf)) {
      out.putNextEntry(new JarEntry("com/example/Empty.class"));
      out.write(new byte[] {0});
      out.closeEntry();
    }
    assertThat(PluginManifestReader.readSdkVersionFromJar(jar)).contains("9.9.9");
  }

  @Test
  void readsSdkVersionFromNestedJarUrlSpec(@TempDir Path tmp) throws Exception {

    Path inner = tmp.resolve("fake-sdk.jar");
    Manifest mf = new Manifest();
    mf.getMainAttributes().putValue("Manifest-Version", "1.0");
    mf.getMainAttributes().putValue("Kailash-Sdk-Version", "9.8.7");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(inner), mf)) {
      out.putNextEntry(new JarEntry("com/example/Empty.class"));
      out.write(new byte[] {0});
      out.closeEntry();
    }
    Path outer = tmp.resolve("app.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(outer))) {
      out.putNextEntry(new JarEntry("BOOT-INF/lib/fake-sdk.jar"));
      Files.copy(inner, out);
      out.closeEntry();
    }
    URL jarUrl =
        new URL(
            "jar",
            null,
            -1,
            "nested:" + outer + "/!BOOT-INF/lib/fake-sdk.jar!/",
            passthroughHandler());
    assertThat(PluginManifestReader.readSdkVersionFromJarUrl(jarUrl)).contains("9.8.7");
  }

  private static URLStreamHandler passthroughHandler() {
    return new URLStreamHandler() {
      @Override
      protected URLConnection openConnection(URL u) {
        throw new UnsupportedOperationException("passthrough handler never connects");
      }
    };
  }

  @Test
  void readsSdkVersionFromPlainJarUrlSpec(@TempDir Path tmp) throws Exception {

    Path jar = tmp.resolve("plain.jar");
    Manifest mf = new Manifest();
    mf.getMainAttributes().putValue("Manifest-Version", "1.0");
    mf.getMainAttributes().putValue("Kailash-Sdk-Version", "9.7.6");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), mf)) {
      out.putNextEntry(new JarEntry("com/example/Empty.class"));
      out.write(new byte[] {0});
      out.closeEntry();
    }
    URL jarUrl = new URL("jar:file:" + jar + "!/");
    assertThat(PluginManifestReader.readSdkVersionFromJarUrl(jarUrl)).contains("9.7.6");
  }

  @Test
  void missingHeaderYieldsEmpty(@TempDir Path tmp) throws Exception {
    Path jar = tmp.resolve("no-header.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("x.txt"));
      out.write("x".getBytes());
      out.closeEntry();
    }
    assertThat(PluginManifestReader.readSdkVersionFromJar(jar)).isEmpty();
  }

  @Test
  void nonJarSpecYieldsEmpty() throws Exception {

    assertThat(PluginManifestReader.readSdkVersionFromJarUrl(new URL("http://localhost/x.jar")))
        .isEmpty();
  }

  @Test
  void nestedSpecWithoutEntrySeparatorYieldsEmpty() throws Exception {

    URL jarUrl = new URL("jar", null, -1, "nested:/app/app.jar!/", passthroughHandler());
    assertThat(PluginManifestReader.readSdkVersionFromJarUrl(jarUrl)).isEmpty();
  }

  @Test
  void jarSpecWithUnknownInnerProtocolYieldsEmpty() throws Exception {

    URL jarUrl = new URL("jar", null, -1, "https://localhost/x.jar!/", passthroughHandler());
    assertThat(PluginManifestReader.readSdkVersionFromJarUrl(jarUrl)).isEmpty();
  }

  @Test
  void nestedEntryMissingFromOuterJarYieldsEmpty(@TempDir Path tmp) throws Exception {

    Path outer = tmp.resolve("app.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(outer))) {
      out.putNextEntry(new JarEntry("other.txt"));
      out.write("x".getBytes());
      out.closeEntry();
    }
    URL jarUrl =
        new URL(
            "jar",
            null,
            -1,
            "nested:" + outer + "/!BOOT-INF/lib/missing.jar!/",
            passthroughHandler());
    assertThat(PluginManifestReader.readSdkVersionFromJarUrl(jarUrl)).isEmpty();
  }

  @Test
  void sdkVersionOfBootstrapClassYieldsEmpty() {

    assertThat(PluginManifestReader.sdkVersionOf(Object.class)).isEmpty();
  }
}
