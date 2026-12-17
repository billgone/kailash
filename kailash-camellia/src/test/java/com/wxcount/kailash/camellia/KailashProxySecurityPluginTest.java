/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.camellia;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.netease.nim.camellia.redis.proxy.auth.ClientIdentity;
import com.netease.nim.camellia.redis.proxy.command.Command;
import com.netease.nim.camellia.redis.proxy.command.CommandTask;
import com.netease.nim.camellia.redis.proxy.command.DefaultQueueFactory;
import com.netease.nim.camellia.redis.proxy.conf.ServerConf;
import com.netease.nim.camellia.redis.proxy.netty.ChannelInfo;
import com.netease.nim.camellia.redis.proxy.netty.ChannelType;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyBeanFactory;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyPluginResponse;
import com.netease.nim.camellia.redis.proxy.plugin.ProxyRequest;
import com.netease.nim.camellia.redis.proxy.reply.ErrorReply;
import com.netease.nim.camellia.redis.proxy.reply.MultiBulkReply;
import com.netease.nim.camellia.redis.proxy.reply.Reply;
import com.netease.nim.camellia.redis.proxy.reply.StatusReply;
import com.netease.nim.camellia.redis.proxy.route.RouteConfProvider;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class KailashProxySecurityPluginTest {

  private static final long BID = 1L;

  private static final String SLOT_A = "slotid-a";
  private static final String SLOT_B = "slotid-b";
  private static final String USER_A = "slot-" + SLOT_A;
  private static final String USER_B = "slot-" + SLOT_B;
  private static final String PWD_A = "pwd-a";
  private static final String PWD_B = "pwd-b";

  private static Field queueFactoryField;
  private static Object previousQueueFactory;

  private final KailashProxySecurityPlugin plugin = new KailashProxySecurityPlugin();

  @BeforeAll
  static void initFixture() throws Exception {

    queueFactoryField = ServerConf.class.getDeclaredField("queueFactory");
    queueFactoryField.setAccessible(true);
    previousQueueFactory = queueFactoryField.get(null);
    queueFactoryField.set(null, new DefaultQueueFactory());
  }

  @AfterAll
  static void restoreFixture() throws Exception {
    queueFactoryField.set(null, previousQueueFactory);
  }

  private static final class StubRouteConfProvider extends RouteConfProvider {

    final Map<String, ClientIdentity> credentials = new HashMap<>();
    ClientIdentity alwaysPassIdentity;

    @Override
    public ClientIdentity auth(String userName, String password) {
      if (alwaysPassIdentity != null) {
        return alwaysPassIdentity;
      }
      return credentials.getOrDefault(userName + "|" + password, ClientIdentity.AUTH_FAIL);
    }

    @Override
    public boolean isPasswordRequired() {
      return true;
    }

    @Override
    public String getRouteConfig() {
      return null;
    }

    @Override
    public String getRouteConfig(long bid, String bgroup) {
      return null;
    }

    @Override
    public boolean isMultiTenantsSupport() {
      return true;
    }
  }

  private static final class StubBeanFactory implements ProxyBeanFactory {

    private final StubRouteConfProvider provider;

    StubBeanFactory(StubRouteConfProvider provider) {
      this.provider = provider;
    }

    @Override
    public <T> T getBean(Class<T> requiredType) {
      if (requiredType == RouteConfProvider.class) {
        return requiredType.cast(provider);
      }
      throw new IllegalStateException("no bean of type " + requiredType.getName());
    }
  }

  private static final class BrokenBeanFactory implements ProxyBeanFactory {

    @Override
    public <T> T getBean(Class<T> requiredType) {
      throw new IllegalStateException("spring context has no such bean");
    }
  }

  private StubRouteConfProvider standardProvider() {
    StubRouteConfProvider provider = new StubRouteConfProvider();
    provider.credentials.put(USER_A + "|" + PWD_A, new ClientIdentity(BID, SLOT_A, true));
    provider.credentials.put(USER_B + "|" + PWD_B, new ClientIdentity(BID, SLOT_B, true));
    return provider;
  }

  private KailashProxySecurityPlugin wiredPlugin(StubRouteConfProvider provider) {
    plugin.init(new StubBeanFactory(provider));
    return plugin;
  }

  private static byte[] bytes(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  private static Command cmd(String... args) {
    Command command = new Command(args(args));
    command.setChannelInfo(channelInfo());
    return command;
  }

  private static byte[][] args(String... args) {
    byte[][] objects = new byte[args.length][];
    for (int i = 0; i < args.length; i++) {
      objects[i] = bytes(args[i]);
    }
    return objects;
  }

  private static ChannelInfo channelInfo() {
    ChannelInboundHandlerAdapter handler = new ChannelInboundHandlerAdapter();
    EmbeddedChannel embedded = new EmbeddedChannel(handler);
    ChannelHandlerContext ctx = embedded.pipeline().context(handler);
    return ChannelInfo.init(ctx, ChannelType.tcp);
  }

  private static ChannelInfo authedChannel() {
    ChannelInfo channelInfo = channelInfo();
    channelInfo.setChannelStats(ChannelInfo.ChannelStats.AUTH_OK);
    channelInfo.setBid(BID);
    channelInfo.setBgroup(SLOT_A);
    return channelInfo;
  }

  private ProxyPluginResponse execute(Command command) {
    return plugin.executeRequest(new ProxyRequest(0, command, null));
  }

  private static Reply replyCompleted(Command command, Reply reply, boolean fromPlugin) {
    CommandTask task =
        new CommandTask(command.getChannelInfo().getCommandTaskQueue(), command, List.of());
    task.replyCompleted(reply, fromPlugin);
    return task.getReply();
  }

  @Test
  void unmanagedCommands_passThroughWithSharedSuccessAndByteIdenticalObjects() {
    wiredPlugin(standardProvider());
    String[][] cases = {
      {"SET", "k1", "v1"},
      {"GET", "k1"},
      {"PING"},
      {"MULTI"},
      {"EXEC"},
      {"DISCARD"},
      {"FLUSHDB"},
      {"DBSIZE"},
      {"RANDOMKEY"},
      {"EVAL", "return 1", "0"},
    };
    for (String[] args : cases) {
      Command command = cmd(args);
      byte[][] objectsBefore = command.getObjects();
      byte[][] itemsBefore = new byte[objectsBefore.length][];
      System.arraycopy(objectsBefore, 0, itemsBefore, 0, objectsBefore.length);

      ProxyPluginResponse response = execute(command);

      assertThat(response).as("command %s", args[0]).isSameAs(ProxyPluginResponse.SUCCESS);

      assertThat(command.getObjects()).isSameAs(objectsBefore);
      for (int i = 0; i < objectsBefore.length; i++) {
        assertThat(command.getObjects()[i]).as("arg %d of %s", i, args[0]).isSameAs(itemsBefore[i]);
      }
    }
  }

  @Test
  void unknownCommandName_passesThrough() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("XUNKNOWNCMD", "a"))).isSameAs(ProxyPluginResponse.SUCCESS);
  }

  @Test
  void nullCommand_passesThrough() {
    wiredPlugin(standardProvider());
    assertThat(execute(null)).isSameAs(ProxyPluginResponse.SUCCESS);
  }

  @Test
  void authTwoArg_rejectedWithUsernameAndPasswordHint() {
    wiredPlugin(standardProvider());
    ProxyPluginResponse response = execute(cmd("AUTH", PWD_A));

    assertThat(response.isPass()).isFalse();
    assertThat(response.getReply()).isInstanceOf(ErrorReply.class);
    String message = ((ErrorReply) response.getReply()).getError();
    assertThat(message).contains("username").contains("password");
  }

  @Test
  void authThreeArg_validCredentials_pass() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("AUTH", USER_A, PWD_A))).isSameAs(ProxyPluginResponse.SUCCESS);
  }

  @Test
  void authThreeArg_wrongPassword_rejectedWithInvalidPassword() {
    wiredPlugin(standardProvider());
    ProxyPluginResponse response = execute(cmd("AUTH", USER_A, "wrong-pwd"));

    assertThat(response.isPass()).isFalse();
    assertThat(((ErrorReply) response.getReply()).getError())
        .isEqualTo(ErrorReply.INVALID_PASSWORD.getError());
  }

  @Test
  void authThreeArg_unknownUser_rejected() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("AUTH", "nobody", PWD_A)).isPass()).isFalse();
  }

  @Test
  void authThreeArg_usernameNotSlotForm_rejectedEvenIfReverseLookupPasses() {

    StubRouteConfProvider provider = standardProvider();
    provider.alwaysPassIdentity = new ClientIdentity(BID, SLOT_A, true);
    wiredPlugin(provider);

    assertThat(execute(cmd("AUTH", "weird-user", "whatever")).isPass()).isFalse();
  }

  @Test
  void authRepeat_sameIdentity_allowed() {
    wiredPlugin(standardProvider());
    Command command = cmd("AUTH", USER_A, PWD_A);
    command.setChannelInfo(authedChannel());
    assertThat(execute(command)).isSameAs(ProxyPluginResponse.SUCCESS);
  }

  @Test
  void authRepeat_differentSlot_rejected() {
    wiredPlugin(standardProvider());

    Command command = cmd("AUTH", USER_B, PWD_B);
    command.setChannelInfo(authedChannel());
    ProxyPluginResponse response = execute(command);
    assertThat(response.isPass()).isFalse();
    assertThat(((ErrorReply) response.getReply()).getError())
        .isEqualTo(ErrorReply.INVALID_PASSWORD.getError());
  }

  @Test
  void authWrongArgCount_rejected() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("AUTH")).isPass()).isFalse();
    assertThat(execute(cmd("AUTH", USER_A, PWD_A, "extra")).isPass()).isFalse();
  }

  @Test
  void authNonUtf8Bytes_rejectedWithoutException() {
    wiredPlugin(standardProvider());

    byte[] badUser = {(byte) 0xff, (byte) 0xfe, (byte) 0x80};
    byte[] badPwd = {(byte) 0xc3, (byte) 0x28};
    Command command = new Command(new byte[][] {bytes("AUTH"), badUser, badPwd});
    command.setChannelInfo(channelInfo());

    assertThatCode(() -> execute(command)).doesNotThrowAnyException();
    assertThat(execute(command).isPass()).isFalse();
  }

  @Test
  void authProviderUnavailable_failClosed() {

    Command command = cmd("AUTH", USER_A, PWD_A);
    assertThat(execute(command).isPass()).isFalse();

    plugin.init(new BrokenBeanFactory());
    assertThat(execute(command).isPass()).isFalse();
  }

  @Test
  void selectUnauthenticated_noAuth() {
    wiredPlugin(standardProvider());
    ProxyPluginResponse response = execute(cmd("SELECT", "2"));

    assertThat(response.isPass()).isFalse();
    assertThat(((ErrorReply) response.getReply()).getError())
        .isEqualTo(ErrorReply.NO_AUTH.getError());
  }

  @Test
  void selectUnauthenticated_insideTransaction_stillNoAuth() {
    wiredPlugin(standardProvider());
    ChannelInfo channelInfo = channelInfo();
    channelInfo.setInTransaction(true);
    Command command = cmd("SELECT", "2");
    command.setChannelInfo(channelInfo);

    ProxyPluginResponse response = execute(command);
    assertThat(response.isPass()).isFalse();
    assertThat(((ErrorReply) response.getReply()).getError())
        .isEqualTo(ErrorReply.NO_AUTH.getError());

    assertThat(channelInfo.getTransactionRecordSize()).isZero();
  }

  @Test
  void selectOutsideTransaction_localOkAndDbUnchanged() {
    wiredPlugin(standardProvider());
    ChannelInfo channelInfo = authedChannel();
    channelInfo.setDb(5);
    Command command = cmd("SELECT", "2");
    command.setChannelInfo(channelInfo);

    ProxyPluginResponse response = execute(command);

    assertThat(response.isPass()).isFalse();
    assertThat(response.getReply()).isInstanceOf(StatusReply.class);
    assertThat(((StatusReply) response.getReply()).getStatus()).isEqualTo("OK");
    assertThat(channelInfo.getDb()).isEqualTo(5);
    assertThat(channelInfo.isInTransaction()).isFalse();
    assertThat(channelInfo.getTransactionRecordSize()).isZero();
  }

  @Test
  void selectInsideTransaction_queuedWithVirtualRecord() {
    wiredPlugin(standardProvider());
    ChannelInfo channelInfo = authedChannel();
    channelInfo.setInTransaction(true);
    Command command = cmd("SELECT", "2");
    command.setChannelInfo(channelInfo);

    ProxyPluginResponse response = execute(command);
    assertThat(response.isPass()).isFalse();
    assertThat(response.getReply()).isInstanceOf(StatusReply.class);
    assertThat(((StatusReply) response.getReply()).getStatus()).isEqualTo("QUEUED");

    assertThat(channelInfo.getTransactionRecordSize()).isEqualTo(1);
    assertThat(channelInfo.getTransactionRecordSnapshot().get(0).isVirtual()).isTrue();
  }

  @Test
  void selectInsideTransaction_pluginReplyPathFeedsExecSynthesis() {

    wiredPlugin(standardProvider());
    ChannelInfo channelInfo = authedChannel();
    channelInfo.setInTransaction(true);

    Command select = cmd("SELECT", "2");
    select.setChannelInfo(channelInfo);
    ProxyPluginResponse response = execute(select);
    assertThat(((StatusReply) response.getReply()).getStatus()).isEqualTo("QUEUED");

    Reply clientSeen = replyCompleted(select, response.getReply(), true);
    assertThat(((StatusReply) clientSeen).getStatus()).isEqualTo("QUEUED");
    assertThat(channelInfo.getTransactionRecordSize()).isEqualTo(1);
    assertThat(channelInfo.getTransactionRecordSnapshot().get(0).isVirtual()).isTrue();

    Command set = cmd("SET", "k", "v");
    set.setChannelInfo(channelInfo);
    replyCompleted(set, new StatusReply("QUEUED"), false);
    assertThat(channelInfo.getTransactionRecordSize()).isEqualTo(2);

    Command exec = cmd("EXEC");
    exec.setChannelInfo(channelInfo);
    Reply execClientReply =
        replyCompleted(exec, new MultiBulkReply(new Reply[] {StatusReply.OK}), false);
    assertThat(execClientReply).isInstanceOf(MultiBulkReply.class);
    Reply[] items = ((MultiBulkReply) execClientReply).getReplies();
    assertThat(items).hasSize(2);
    assertThat(((StatusReply) items[0]).getStatus()).isEqualTo("OK");
    assertThat(((StatusReply) items[1]).getStatus()).isEqualTo("OK");

    assertThat(channelInfo.getTransactionRecordSize()).isZero();
  }

  @Test
  void selectWrongArgCount_rejected() {
    wiredPlugin(standardProvider());
    Command noArg = cmd("SELECT");
    noArg.setChannelInfo(authedChannel());
    Command twoArgs = cmd("SELECT", "1", "2");
    twoArgs.setChannelInfo(authedChannel());

    assertThat(execute(noArg).isPass()).isFalse();
    assertThat(execute(twoArgs).isPass()).isFalse();
  }

  @Test
  void selectNonNumericDbIndex_rejectedOutsideTransaction() {
    wiredPlugin(standardProvider());
    Command notANumber = cmd("SELECT", "not-a-number");
    notANumber.setChannelInfo(authedChannel());
    Command negative = cmd("SELECT", "-1");
    negative.setChannelInfo(authedChannel());

    ProxyPluginResponse notANumberResp = execute(notANumber);
    assertThat(notANumberResp.isPass()).isFalse();
    assertThat(((ErrorReply) notANumberResp.getReply()).getError())
        .isEqualTo(ErrorReply.NOT_SUPPORT.getError());
    assertThat(execute(negative).isPass()).isFalse();
  }

  @Test
  void selectNonNumericDbIndex_rejectedInsideTransaction_noVirtualRecord() {
    wiredPlugin(standardProvider());
    ChannelInfo channelInfo = authedChannel();
    channelInfo.setInTransaction(true);
    Command command = cmd("SELECT", "1.5");
    command.setChannelInfo(channelInfo);

    ProxyPluginResponse response = execute(command);

    assertThat(response.isPass()).isFalse();
    assertThat(((ErrorReply) response.getReply()).getError())
        .isEqualTo(ErrorReply.NOT_SUPPORT.getError());
    assertThat(channelInfo.getTransactionRecordSize()).isZero();
  }

  @Test
  void clientGetname_passesThrough() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("CLIENT", "GETNAME"))).isSameAs(ProxyPluginResponse.SUCCESS);
  }

  @Test
  void clientGetname_extraArgs_rejected() {
    wiredPlugin(standardProvider());
    Command extra = cmd("CLIENT", "GETNAME", "unexpected");
    extra.setChannelInfo(authedChannel());

    ProxyPluginResponse response = execute(extra);
    assertThat(response.isPass()).isFalse();
    assertThat(((ErrorReply) response.getReply()).getError())
        .isEqualTo(ErrorReply.NOT_SUPPORT.getError());
  }

  @Test
  void clientSetinfo_localOk() {
    wiredPlugin(standardProvider());
    ProxyPluginResponse response = execute(cmd("CLIENT", "SETINFO", "lib-name", "Redisson"));
    assertThat(response.isPass()).isFalse();
    assertThat(response.getReply()).isInstanceOf(StatusReply.class);
    assertThat(((StatusReply) response.getReply()).getStatus()).isEqualTo("OK");
  }

  @Test
  void clientSetinfo_wrongArity_syntaxError() {

    wiredPlugin(standardProvider());
    ProxyPluginResponse noArgs = execute(cmd("CLIENT", "SETINFO"));
    assertThat(noArgs.isPass()).isFalse();
    assertThat(((ErrorReply) noArgs.getReply()).getError())
        .isEqualTo(ErrorReply.SYNTAX_ERROR.getError());

    ProxyPluginResponse onlyAttr = execute(cmd("CLIENT", "SETINFO", "lib-name"));
    assertThat(onlyAttr.isPass()).isFalse();
    assertThat(((ErrorReply) onlyAttr.getReply()).getError())
        .isEqualTo(ErrorReply.SYNTAX_ERROR.getError());

    ProxyPluginResponse extraArg =
        execute(cmd("CLIENT", "SETINFO", "lib-name", "Redisson", "extra"));
    assertThat(extraArg.isPass()).isFalse();
    assertThat(((ErrorReply) extraArg.getReply()).getError())
        .isEqualTo(ErrorReply.SYNTAX_ERROR.getError());
  }

  @Test
  void clientSetname_rejected() {
    wiredPlugin(standardProvider());
    ProxyPluginResponse response = execute(cmd("CLIENT", "SETNAME", "evil-name"));
    assertThat(response.isPass()).isFalse();
    assertThat(response.getReply()).isInstanceOf(ErrorReply.class);
  }

  @Test
  void clientKillListInfoId_rejected() {
    wiredPlugin(standardProvider());
    for (String[] args :
        new String[][] {
          {"CLIENT", "KILL", "ADDR", "127.0.0.1:1234"},
          {"CLIENT", "LIST"},
          {"CLIENT", "INFO"},
          {"CLIENT", "ID"}
        }) {
      assertThat(execute(cmd(args)).isPass()).as("CLIENT %s", args[1]).isFalse();
    }
  }

  @Test
  void clientUnknownSubcommand_failClosed() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("CLIENT", "FOOBAR")).isPass()).isFalse();
    assertThat(execute(cmd("CLIENT")).isPass()).isFalse();
  }

  @Test
  void clientSubcommandCaseInsensitive() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("CLIENT", "getname"))).isSameAs(ProxyPluginResponse.SUCCESS);
    assertThat(execute(cmd("CLIENT", "setinfo", "lib-ver", "3.32.0")).isPass()).isFalse();
    assertThat(execute(cmd("CLIENT", "SetName", "evil")).isPass()).isFalse();
  }

  @Test
  void auditWarn_neverContainsRawArgOrNewline() {

    wiredPlugin(standardProvider());
    Logger pluginLogger = (Logger) LoggerFactory.getLogger(KailashProxySecurityPlugin.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    pluginLogger.addAppender(appender);

    byte[] injected = bytes("evil\n2026-11-19 WARN [kailash-security] FORGED-CLIENT-LINE");
    byte[] injectedHello = bytes("x\n2026-11-19 WARN [kailash-security] FORGED-HELLO-LINE");
    try {
      Command client = new Command(new byte[][] {bytes("CLIENT"), injected});
      assertThat(execute(client).isPass()).isFalse();

      Command hello = new Command(new byte[][] {bytes("HELLO"), bytes("3"), injectedHello});
      assertThat(execute(hello).isPass()).isFalse();
    } finally {
      pluginLogger.detachAppender(appender);
    }

    List<ILoggingEvent> warns =
        appender.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(2);

    assertWarnIsSafeSummary(warns.get(0), "client subcommand rejected, arg=", injected);
    assertWarnIsSafeSummary(warns.get(1), "hello unknown option, arg=", injectedHello);
  }

  private static void assertWarnIsSafeSummary(
      ILoggingEvent event, String expectedReason, byte[] rawArg) {
    String text = event.getFormattedMessage();
    assertThat(text).contains(expectedReason);

    assertThat(text).doesNotContain("\n");

    assertThat(text).doesNotContain("FORGED");
    assertThat(text).doesNotContain(String.valueOf((char) 0x0a));

    assertThat(text).contains("len=" + rawArg.length);

    int prefixStart = text.indexOf("prefix=");
    assertThat(prefixStart).isGreaterThan(0);

    int summaryEnd = text.indexOf(", command=", prefixStart);
    assertThat(summaryEnd).isGreaterThan(prefixStart);
    String prefix = text.substring(prefixStart + "prefix=".length(), summaryEnd);
    assertThat(prefix).hasSizeLessThanOrEqualTo(16);
    for (char c : prefix.toCharArray()) {
      assertThat((int) c).isBetween(0x20, 0x7E);
    }
  }

  @Test
  void helloPlainAndProtover_pass() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("HELLO"))).isSameAs(ProxyPluginResponse.SUCCESS);
    assertThat(execute(cmd("HELLO", "2"))).isSameAs(ProxyPluginResponse.SUCCESS);
    assertThat(execute(cmd("HELLO", "3"))).isSameAs(ProxyPluginResponse.SUCCESS);
  }

  @Test
  void helloAuth_validCredentials_pass() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("HELLO", "AUTH", USER_A, PWD_A))).isSameAs(ProxyPluginResponse.SUCCESS);
    assertThat(execute(cmd("HELLO", "3", "AUTH", USER_A, PWD_A)))
        .isSameAs(ProxyPluginResponse.SUCCESS);
    assertThat(execute(cmd("HELLO", "auth", USER_A, PWD_A))).isSameAs(ProxyPluginResponse.SUCCESS);
  }

  @Test
  void helloAuth_wrongPassword_rejectedWithWrongPass() {
    wiredPlugin(standardProvider());
    ProxyPluginResponse response = execute(cmd("HELLO", "3", "AUTH", USER_A, "nope"));
    assertThat(response.isPass()).isFalse();
    assertThat(((ErrorReply) response.getReply()).getError())
        .isEqualTo(ErrorReply.WRONG_PASS.getError());
  }

  @Test
  void helloAuth_repeatDifferentSlot_rejected() {
    wiredPlugin(standardProvider());
    Command command = cmd("HELLO", "3", "AUTH", USER_B, PWD_B);
    command.setChannelInfo(authedChannel());
    assertThat(execute(command).isPass()).isFalse();
  }

  @Test
  void helloSetname_rejected() {
    wiredPlugin(standardProvider());
    assertThat(execute(cmd("HELLO", "3", "SETNAME", "evil")).isPass()).isFalse();
    assertThat(execute(cmd("HELLO", "SETNAME", "evil")).isPass()).isFalse();
  }

  @Test
  void helloMalformedAuthOption_failClosed() {
    wiredPlugin(standardProvider());

    assertThat(execute(cmd("HELLO", "3", "AUTH")).isPass()).isFalse();
    assertThat(execute(cmd("HELLO", "3", "AUTH", "only-user")).isPass()).isFalse();
  }

  @Test
  void helloUnknownToken_failClosed() {
    wiredPlugin(standardProvider());

    assertThat(execute(cmd("HELLO", "FOO")).isPass()).isFalse();
    assertThat(execute(cmd("HELLO", "3", "FOO")).isPass()).isFalse();
    assertThat(execute(cmd("HELLO", "3", "AUTH", USER_A, PWD_A, "TRAILING")).isPass()).isFalse();
  }

  @Test
  void info_rejected() {
    wiredPlugin(standardProvider());
    ProxyPluginResponse response = execute(cmd("INFO"));
    assertThat(response.isPass()).isFalse();
    assertThat(response.getReply()).isInstanceOf(ErrorReply.class);
    assertThat(execute(cmd("INFO", "server")).isPass()).isFalse();
  }

  @Test
  void neverThrows_onMalformedForms() {
    wiredPlugin(standardProvider());

    for (byte[][] objects :
        new byte[][][] {
          args("SELECT", "1"), args("CLIENT", "GETNAME"), args("HELLO"), args("INFO"),
        }) {
      Command command = new Command(objects);
      assertThatCode(() -> execute(command)).doesNotThrowAnyException();
    }
    assertThat(execute(new Command(args("SELECT", "1"))).isPass()).isFalse();
    assertThat(execute(new Command(args("CLIENT", "GETNAME"))))
        .isSameAs(ProxyPluginResponse.SUCCESS);
    assertThat(execute(new Command(args("HELLO")))).isSameAs(ProxyPluginResponse.SUCCESS);
    assertThat(execute(new Command(args("INFO"))).isPass()).isFalse();

    assertThat(execute(new Command(args("AUTH", USER_A, PWD_A))))
        .isSameAs(ProxyPluginResponse.SUCCESS);

    assertThat(execute(cmd("AUTH")).isPass()).isFalse();
  }

  @Test
  void managedCommandMatching_isCaseInsensitive() {

    wiredPlugin(standardProvider());
    assertThat(execute(cmd("info")).isPass()).isFalse();
    assertThat(execute(cmd("Select", "2")).isPass()).isFalse();
  }
}
