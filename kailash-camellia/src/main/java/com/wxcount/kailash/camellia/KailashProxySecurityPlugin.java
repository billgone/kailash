/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.camellia;

import com.netease.nim.camellia.redis.proxy.auth.ClientIdentity;
import com.netease.nim.camellia.redis.proxy.auth.HelloCommandUtil;
import com.netease.nim.camellia.redis.proxy.command.Command;
import com.netease.nim.camellia.redis.proxy.enums.RedisCommand;
import com.netease.nim.camellia.redis.proxy.enums.RedisKeyword;
import com.netease.nim.camellia.redis.proxy.netty.ChannelInfo;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyBeanFactory;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyPlugin;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyPluginOrder;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyPluginResponse;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyRequest;
import com.netease.nim.camellia.redis.proxy.reply.ErrorReply;
import com.netease.nim.camellia.redis.proxy.reply.Reply;
import com.netease.nim.camellia.redis.proxy.reply.StatusReply;
import com.netease.nim.camellia.redis.proxy.route.RouteConfProvider;
import com.netease.nim.camellia.redis.proxy.util.Utils;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class KailashProxySecurityPlugin implements ProxyPlugin {

  private static final String SLOT_USER_PREFIX = "slot-";

  private static final int REQUEST_ORDER = Integer.MAX_VALUE - 10_000;

  private static final int AUDIT_PREFIX_LIMIT = 16;

  private static final ProxyPluginResponse SELECT_OK =
      new ProxyPluginResponse(false, StatusReply.OK);

  private static final ProxyPluginResponse CLIENT_SETINFO_OK =
      new ProxyPluginResponse(false, StatusReply.OK);

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile ProxyBeanFactory beanFactory;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile RouteConfProvider provider;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile boolean providerMissLogged;

  @Override
  public void init(ProxyBeanFactory factory) {
    this.beanFactory = factory;
  }

  @Override
  public ProxyPluginOrder order() {
    return SecurityPluginOrder.INSTANCE;
  }

  private static final class SecurityPluginOrder implements ProxyPluginOrder {
    static final SecurityPluginOrder INSTANCE = new SecurityPluginOrder();

    @Override
    public int request() {
      return REQUEST_ORDER;
    }
  }

  @SuppressFBWarnings(
      value = "REC_CATCH_EXCEPTION",
      justification =
          "Deliberate fail-closed boundary: any RuntimeException from fork internals must be"
              + " converted to a NOT_SUPPORT reply instead of leaking into the routing chain")
  @Override
  public ProxyPluginResponse executeRequest(ProxyRequest request) {
    try {
      Command command = request == null ? null : request.getCommand();
      if (command == null) {
        return ProxyPluginResponse.SUCCESS;
      }
      RedisCommand redisCommand = command.getRedisCommand();
      if (redisCommand == null) {

        return ProxyPluginResponse.SUCCESS;
      }
      switch (redisCommand) {
        case AUTH:
          return onAuth(command);
        case SELECT:
          return onSelect(command);
        case CLIENT:
          return onClient(command);
        case HELLO:
          return onHello(command);
        case INFO:
          return reject(command, ErrorReply.NOT_SUPPORT, "info rejected");
        default:

          return ProxyPluginResponse.SUCCESS;
      }
    } catch (Exception e) {

      Command command = request == null ? null : request.getCommand();
      log.warn(
          "[kailash-security] unexpected error, fail closed, command={}, consid={}",
          command == null ? "null" : command.getName(),
          consid(command));
      return new ProxyPluginResponse(false, ErrorReply.NOT_SUPPORT);
    }
  }

  private ProxyPluginResponse onAuth(Command command) {
    byte[][] objects = command.getObjects();
    ChannelInfo channelInfo = command.getChannelInfo();
    if (objects == null || channelInfo == null) {
      return failClosed(command, "auth unparseable form");
    }
    if (objects.length != 2 && objects.length != 3) {
      return failClosed(command, "auth wrong arg count");
    }
    if (objects.length == 2) {
      return reject(
          command,
          new ErrorReply(
              "ERR auth requires both username and password, use AUTH <username> <password>"),
          "two-arg auth rejected");
    }
    if (!verifyCredentials(
        command, channelInfo, Utils.bytesToString(objects[1]), Utils.bytesToString(objects[2]))) {
      return reject(command, ErrorReply.INVALID_PASSWORD, "auth rejected");
    }
    return ProxyPluginResponse.SUCCESS;
  }

  private ProxyPluginResponse onSelect(Command command) {
    byte[][] objects = command.getObjects();
    ChannelInfo channelInfo = command.getChannelInfo();
    if (objects == null || channelInfo == null) {
      return failClosed(command, "select unparseable form");
    }
    if (!channelInfo.getAuth()) {
      return reject(command, ErrorReply.NO_AUTH, "select before auth");
    }
    if (objects.length != 2) {
      return reject(command, ErrorReply.argNumWrong(RedisCommand.SELECT), "select wrong arg count");
    }

    if (!isNonNegativeInteger(Utils.bytesToString(objects[1]))) {
      return reject(
          command,
          ErrorReply.NOT_SUPPORT,
          "select db index not a non-negative integer, arg=" + auditSummary(objects[1]));
    }
    if (channelInfo.isInTransaction()) {

      channelInfo.recordVirtualTransactionCommand();
      if (log.isDebugEnabled()) {
        log.debug(
            "[kailash-security] select in transaction, reply QUEUED with virtual record, consid={}",
            channelInfo.getConsid());
      }
      return new ProxyPluginResponse(false, new StatusReply(RedisKeyword.QUEUED.name()));
    }

    return SELECT_OK;
  }

  private ProxyPluginResponse onClient(Command command) {
    byte[][] objects = command.getObjects();
    ChannelInfo channelInfo = command.getChannelInfo();
    if (objects == null || channelInfo == null) {
      return failClosed(command, "client unparseable form");
    }
    if (objects.length < 2) {
      return reject(command, ErrorReply.NOT_SUPPORT, "client without subcommand");
    }
    String section = Utils.bytesToString(objects[1]);
    if (RedisKeyword.GETNAME.name().equalsIgnoreCase(section)) {

      if (objects.length != 2) {
        return reject(command, ErrorReply.NOT_SUPPORT, "client getname wrong arg count");
      }
      return ProxyPluginResponse.SUCCESS;
    }
    if ("SETINFO".equalsIgnoreCase(section)) {
      if (objects.length != 4) {

        return reject(command, ErrorReply.SYNTAX_ERROR, "client setinfo wrong arg count");
      }

      return CLIENT_SETINFO_OK;
    }

    return reject(
        command,
        ErrorReply.NOT_SUPPORT,
        "client subcommand rejected, arg=" + auditSummary(objects[1]));
  }

  private ProxyPluginResponse onHello(Command command) {
    byte[][] objects = command.getObjects();
    ChannelInfo channelInfo = command.getChannelInfo();
    if (objects == null || channelInfo == null) {
      return failClosed(command, "hello unparseable form");
    }
    if (objects.length == 1) {

      return ProxyPluginResponse.SUCCESS;
    }

    ProxyPluginResponse rejection = null;
    int index = 1;
    while (rejection == null && index < objects.length) {
      String param = Utils.bytesToString(objects[index]);
      if ("AUTH".equalsIgnoreCase(param)) {
        if (index + 2 >= objects.length) {
          rejection =
              reject(command, HelloCommandUtil.AUTH_SYNTAX_ERROR, "hello auth option malformed");
        } else {
          boolean pass =
              verifyCredentials(
                  command,
                  channelInfo,
                  Utils.bytesToString(objects[index + 1]),
                  Utils.bytesToString(objects[index + 2]));
          if (pass) {

            index += 3;
          } else {
            rejection = reject(command, ErrorReply.WRONG_PASS, "hello auth rejected");
          }
        }
      } else if ("SETNAME".equalsIgnoreCase(param)) {
        rejection = reject(command, ErrorReply.NOT_SUPPORT, "hello setname rejected");
      } else if (index == 1 && isNumeric(param)) {

        index++;
      } else {

        rejection =
            reject(
                command,
                ErrorReply.NOT_SUPPORT,
                "hello unknown option, arg=" + auditSummary(objects[index]));
      }
    }
    return rejection == null ? ProxyPluginResponse.SUCCESS : rejection;
  }

  private boolean verifyCredentials(
      Command command, ChannelInfo channelInfo, String username, String password) {
    RouteConfProvider routeConfProvider = provider();
    if (routeConfProvider == null) {
      log.warn(
          "[kailash-security] route conf provider unavailable, auth fail closed, consid={}",
          consid(command));
      return false;
    }
    ClientIdentity identity;
    try {
      identity = routeConfProvider.auth(username, password);
    } catch (Exception e) {
      log.warn(
          "[kailash-security] provider auth error, auth fail closed, consid={}", consid(command));
      return false;
    }
    if (identity == null || !identity.isPass()) {
      log.warn("[kailash-security] credential reverse lookup miss, consid={}", consid(command));
      return false;
    }
    String expectedUser = SLOT_USER_PREFIX + identity.getBgroup();
    if (identity.getBgroup() == null || !expectedUser.equals(username)) {
      log.warn(
          "[kailash-security] username not the expected slot user, consid={}", consid(command));
      return false;
    }

    if (channelInfo.getBid() != null
        && channelInfo.getBgroup() != null
        && (!identity.getBid().equals(channelInfo.getBid())
            || !identity.getBgroup().equals(channelInfo.getBgroup()))) {
      log.warn(
          "[kailash-security] re-auth identity mismatch, consid={}, current.bgroup={}",
          channelInfo.getConsid(),
          channelInfo.getBgroup());
      return false;
    }
    return true;
  }

  private RouteConfProvider provider() {
    RouteConfProvider resolved = provider;
    if (resolved != null) {
      return resolved;
    }
    ProxyBeanFactory factory = beanFactory;
    if (factory == null) {
      logProviderMissOnce();
      return null;
    }
    try {
      resolved = factory.getBean(RouteConfProvider.class);
    } catch (Exception e) {
      logProviderMissOnce();
      return null;
    }
    provider = resolved;
    return resolved;
  }

  private void logProviderMissOnce() {
    if (!providerMissLogged) {
      providerMissLogged = true;
      log.warn(
          "[kailash-security] RouteConfProvider bean not resolvable, AUTH/HELLO AUTH fail closed"
              + " until it is registered");
    }
  }

  private ProxyPluginResponse reject(Command command, Reply reply, String reason) {
    if (log.isWarnEnabled()) {
      log.warn(
          "[kailash-security] {}, command={}, consid={}",
          reason,
          command.getName(),
          consid(command));
    }
    return new ProxyPluginResponse(false, reply);
  }

  private ProxyPluginResponse failClosed(Command command, String reason) {
    return reject(command, ErrorReply.NOT_SUPPORT, reason);
  }

  private static String consid(Command command) {
    if (command == null) {
      return null;
    }
    ChannelInfo channelInfo = command.getChannelInfo();
    return channelInfo == null ? null : channelInfo.getConsid();
  }

  private static String auditSummary(byte[] arg) {
    if (arg == null) {
      return "len=0,prefix=";
    }
    StringBuilder builder = new StringBuilder("len=").append(arg.length).append(",prefix=");
    int limit = Math.min(arg.length, AUDIT_PREFIX_LIMIT);
    for (int i = 0; i < limit; i++) {
      byte b = arg[i];
      builder.append(b >= 0x20 && b <= 0x7E ? (char) b : '.');
    }
    return builder.toString();
  }

  private static boolean isNumeric(String value) {
    if (value == null || value.isEmpty()) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      if (!Character.isDigit(value.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static boolean isNonNegativeInteger(String value) {
    return isNumeric(value);
  }
}
