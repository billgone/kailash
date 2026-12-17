/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ClasspathVersionConflictDetectorTest {

  private static Path miniJar(Path dir, String g, String a, String v) throws Exception {
    Path jar = dir.resolve(a + "-" + v + ".jar");
    String props = "groupId=" + g + "\nartifactId=" + a + "\nversion=" + v + "\n";
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("META-INF/maven/" + g + "/" + a + "/pom.properties"));
      out.write(props.getBytes());
      out.closeEntry();
    }
    return jar;
  }

  @Test
  void detectsSameArtifactTwoVersions(@TempDir Path tmp) throws Exception {
    URL[] urls = {
      miniJar(tmp, "com.example", "lib-a", "1.0").toUri().toURL(),
      miniJar(tmp, "com.example", "lib-a", "2.0").toUri().toURL(),
      miniJar(tmp, "com.example", "lib-b", "1.0").toUri().toURL(),
    };
    List<String> conflicts = ClasspathVersionConflictDetector.detect(new URLClassLoader(urls));
    assertThat(conflicts)
        .anyMatch(c -> c.contains("com.example:lib-a") && c.contains("1.0") && c.contains("2.0"));
  }

  @Test
  void noConflictYieldsEmpty(@TempDir Path tmp) throws Exception {
    URL[] urls = {miniJar(tmp, "com.example", "lib-a", "1.0").toUri().toURL()};
    assertThat(ClasspathVersionConflictDetector.detect(new URLClassLoader(urls))).isEmpty();
  }

  @Test
  void skipsNonFileAndUnparseableUrls(@TempDir Path tmp) throws Exception {
    URL[] urls = {

      new URL("http://example.invalid/lib-a-9.9.jar"),

      new URL("file://" + tmp.resolve("bad jar.jar")),
      miniJar(tmp, "com.example", "lib-a", "1.0").toUri().toURL(),
    };
    assertThat(ClasspathVersionConflictDetector.detect(new URLClassLoader(urls))).isEmpty();
  }

  @Test
  void nonUrlClassLoaderYieldsEmpty() {

    assertThat(ClasspathVersionConflictDetector.detect(ClassLoader.getPlatformClassLoader()))
        .isEmpty();
  }

  @Test
  void nonFileProtocolUrlSkipped() throws Exception {
    URL[] urls = {new URL("https://example.com/some/lib-a-1.0.jar")};
    assertThat(ClasspathVersionConflictDetector.detect(new URLClassLoader(urls))).isEmpty();
  }

  @Test
  void incompleteCoordinatesSkipped(@TempDir Path tmp) throws Exception {

    Path jar = tmp.resolve("broken-coords-1.0.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("META-INF/maven/com.example/broken-coords/pom.properties"));
      out.write("groupId=com.example\nartifactId=broken-coords\n".getBytes());
      out.closeEntry();
    }
    assertThat(
            ClasspathVersionConflictDetector.detect(
                new URLClassLoader(new URL[] {jar.toUri().toURL()})))
        .isEmpty();
  }

  @Test
  void corruptJarSkipped(@TempDir Path tmp) throws Exception {

    Path jar = tmp.resolve("corrupt-1.0.jar");
    Files.writeString(jar, "this is not a zip archive");
    assertThat(
            ClasspathVersionConflictDetector.detect(
                new URLClassLoader(new URL[] {jar.toUri().toURL()})))
        .isEmpty();
  }
}
