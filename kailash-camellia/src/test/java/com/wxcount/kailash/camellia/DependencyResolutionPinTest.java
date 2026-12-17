/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.camellia;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DependencyResolutionPinTest {

  private static final Pattern SPRING_BOOT_PIN =
      Pattern.compile("<spring-boot\\.version>([^<]+)</spring-boot\\.version>");

  private static final Pattern NETTY_PIN =
      Pattern.compile("netty-bom[\\s\\S]{0,200}?<version>([^<]+)</version>");

  private static final Pattern FASTJSON_PIN =
      Pattern.compile("<artifactId>fastjson</artifactId>\\s*<version>([^<]+)</version>");

  private static final String BOOT_PREFIX = "spring-boot";

  private static final String NETTY_PREFIX = "netty-";

  private static final String FASTJSON_PREFIX = "fastjson-";

  @Test
  void resolvedClasspathMatchesModuleDeclaredPins() throws IOException {
    String pom = Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8);
    Matcher bootPin = SPRING_BOOT_PIN.matcher(pom);
    assertThat(bootPin.find())
        .as("pom.xml 须声明 <spring-boot.version> 钉版属性（本模块局部 Boot BOM 的单一源）")
        .isTrue();
    Matcher nettyPin = NETTY_PIN.matcher(pom);
    assertThat(nettyPin.find())
        .as("pom.xml 须在 dependencyManagement 内声明 netty-bom 钉版（4.2-only API 的硬前提）")
        .isTrue();
    Matcher fastjsonPin = FASTJSON_PIN.matcher(pom);
    assertThat(fastjsonPin.find())
        .as("pom.xml 须在 dependencyManagement 内声明 fastjson 安全钉版（H5，CVE-2026-16723）")
        .isTrue();
    String bootVersion = bootPin.group(1);
    String nettyVersion = nettyPin.group(1);
    String fastjsonVersion = fastjsonPin.group(1);

    List<String> bootJars = new ArrayList<>();
    List<String> nettyJars = new ArrayList<>();
    List<String> fastjsonJars = new ArrayList<>();
    String pathSeparator = java.io.File.pathSeparator;
    for (String entry : System.getProperty("java.class.path").split(pathSeparator)) {
      String fileName =
          Path.of(entry).getFileName() == null ? "" : Path.of(entry).getFileName().toString();
      if (fileName.startsWith(BOOT_PREFIX)) {
        bootJars.add(fileName);
      } else if (fileName.startsWith(NETTY_PREFIX)) {
        nettyJars.add(fileName);
      } else if (fileName.startsWith(FASTJSON_PREFIX)) {
        fastjsonJars.add(fileName);
      }
    }

    assertThat(bootJars)
        .as("classpath 须含 spring-boot* jar（断言不空转——surefire 传 classpath 的形态变化时此处先红）")
        .isNotEmpty();
    assertThat(nettyJars).as("classpath 须含 netty-* jar").isNotEmpty();
    assertThat(fastjsonJars).as("classpath 须含 fastjson-* jar（fork starter 传递依赖）").isNotEmpty();

    for (String jar : bootJars) {
      assertThat(versionOf(jar))
          .as(
              "spring-boot 解析漂移：pom 钉 %s，classpath 实际 %s（父 BOM 覆盖了本模块局部 Boot BOM？）",
              bootVersion, jar)
          .isEqualTo(bootVersion);
    }
    for (String jar : nettyJars) {
      assertThat(versionOf(jar))
          .as(
              "netty 解析漂移：pom 钉 %s，classpath 实际 %s（Boot 自带 netty 4.1.x 钉点胜出会在运行期炸"
                  + " NoClassDefFoundError——netty-bom 必须保持在 spring-boot-dependencies 之前）",
              nettyVersion, jar)
          .isEqualTo(nettyVersion);
    }
    for (String jar : fastjsonJars) {
      assertThat(versionOf(jar))
          .as(
              "fastjson 解析漂移：pom 钉 %s，classpath 实际 %s（fork starter 升级带回旧传递版本 ="
                  + " CVE-2026-16723 触发面回归——dependencyManagement 钉点不得移除）",
              fastjsonVersion, jar)
          .isEqualTo(fastjsonVersion);
    }
  }

  private static String versionOf(String jarFileName) {
    String stem =
        jarFileName.endsWith(".jar")
            ? jarFileName.substring(0, jarFileName.length() - 4)
            : jarFileName;
    for (String segment : stem.split("-")) {
      char first = segment.isEmpty() ? ' ' : segment.charAt(0);
      if (first >= '0' && first <= '9') {
        return segment;
      }
    }
    return jarFileName.toLowerCase(Locale.ROOT);
  }
}
