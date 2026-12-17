/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class ClasspathVersionConflictDetector {

  private ClasspathVersionConflictDetector() {}

  @SuppressWarnings({"PMD.CloseResource", "PMD.UseConcurrentHashMap"})
  public static List<String> detect(ClassLoader cl) {
    if (!(cl instanceof URLClassLoader urlcl)) {
      return List.of();
    }
    Map<String, Map<String, String>> artifactVersions = new HashMap<>();
    for (URL url : urlcl.getURLs()) {
      if (!"file".equals(url.getProtocol())) {
        continue;
      }
      Path p;
      try {
        p = Path.of(url.toURI());
      } catch (Exception e) {

        if (log.isDebugEnabled()) {
          log.debug("[classpath-conflict] skip unparseable classpath url: {}", url, e);
        }
        continue;
      }
      if (!Files.isRegularFile(p) || !p.toString().endsWith(".jar")) {
        continue;
      }
      scanJar(p, artifactVersions);
    }
    List<String> conflicts = new ArrayList<>();
    artifactVersions.forEach(
        (ga, versions) -> {
          if (versions.size() > 1) {
            conflicts.add(
                ga
                    + " versions coexist: "
                    + versions.keySet()
                    + " ("
                    + String.join(", ", versions.values())
                    + ")");
          }
        });
    return conflicts;
  }

  private static void scanJar(Path jarPath, Map<String, Map<String, String>> artifactVersions) {
    try (JarFile jf = new JarFile(jarPath.toFile())) {
      Enumeration<JarEntry> entries = jf.entries();
      while (entries.hasMoreElements()) {
        JarEntry e = entries.nextElement();
        String n = e.getName();
        if (n.startsWith("META-INF/maven/") && n.endsWith("/pom.properties")) {
          Properties props = new Properties();
          props.load(jf.getInputStream(e));
          String groupId = props.getProperty("groupId");
          String artifactId = props.getProperty("artifactId");
          String version = props.getProperty("version");

          if (groupId == null || artifactId == null || version == null) {
            continue;
          }
          String ga = groupId + ":" + artifactId;

          artifactVersions
              .computeIfAbsent(ga, k -> new HashMap<>())
              .put(version, String.valueOf(jarPath.getFileName()));
        }
      }
    } catch (IOException | RuntimeException ex) {

      if (log.isDebugEnabled()) {
        log.debug("jar scan skipped: {}", jarPath, ex);
      }
    }
  }
}
