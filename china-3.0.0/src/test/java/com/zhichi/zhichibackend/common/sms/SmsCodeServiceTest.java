package com.zhichi.zhichibackend.common.sms;

import com.zhichi.zhichibackend.common.audit.SecurityEventLogger;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneHasher;
import com.zhichi.zhichibackend.config.AuthProperties;
import com.zhichi.zhichibackend.config.TestGuards;
import com.zhichi.zhichibackend.module.auth.store.InMemoryVerificationCodeStore;
import com.zhichi.zhichibackend.module.auth.store.VerificationCodeStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SmsCodeService} 单测（W5 Stage 1 / S1-1、S1-2、S1-5）。
 *
 * <p>单一环境配置体系（W8）：不再区分 dev/prod。验证码是否回显，
 * 只看通道是否真实送达——mock 未真实送达则回显，真实通道不回显。
 *
 * <p>覆盖"发码编排"里真正会出事的五类行为：
 * <ol>
 *   <li>随机码确实经通道下发，且 mock（未真实送达）可回显、真实通道不回显；</li>
 *   <li>发送失败必须抛 502/50201，<b>并作废刚写入的码</b>（否则用户既没收到码又卡在冷却期）；</li>
 *   <li>频控仍然生效（失败尝试也计入配额）；</li>
 *   <li>开发固定码路径<b>不触碰通道</b>；</li>
 *   <li>登录码与 step-up 码互不消费（场景隔离）。</li>
 * </ol>
 */
class SmsCodeServiceTest {

    private static final String PHONE = "13800000003";
    private static final String IP = "127.0.0.1";

    private AuthProperties properties;
    private InMemoryVerificationCodeStore codeStore;
    private PhoneHasher hasher;
    private RecordingSender sender;
    private SmsCodeService service;

    @BeforeEach
    void setUp() {
        properties = TestGuards.auth();
        properties.getSms().setInterval(Duration.ZERO);

        codeStore = new InMemoryVerificationCodeStore(properties);
        hasher = new PhoneHasher(TestGuards.guard(properties));
        sender = new RecordingSender();
        service = buildService(sender);
    }

    private SmsCodeService buildService(SmsSender smsSender) {
        return new SmsCodeService(
                codeStore,
                hasher,
                new SmsCodeGenerator(),
                new SmsRouter(smsSender),
                new SecurityEventLogger());
    }

    @Test
    @DisplayName("① 随机码经通道下发一次，mock（未真实送达）可回显 devCode")
    void randomCodeIsSentAndEchoableWhenNotReallyDelivered() {
        // 用"声明未真实送达"的通道（等同 Mock），才能走到回显分支
        RecordingMockSender recordingMock = new RecordingMockSender();
        SmsCodeService mockService = buildService(recordingMock);

        SmsCodeService.Issued issued = mockService.issue(SmsScene.LOGIN, PHONE, IP, null);

        assertTrue(issued.code().matches("\\d{6}"));
        assertTrue(issued.echoableForDev(), "mock（未真实送达）应允许回显");
        assertEquals(1, recordingMock.messages.size(), "必须且只能下发一次");
        assertEquals(issued.code(), recordingMock.messages.get(0).code(), "下发的码必须与落库的码一致");
        assertEquals(SmsScene.LOGIN, recordingMock.messages.get(0).scene());
        assertEquals(PHONE, recordingMock.messages.get(0).phone());
    }

    @Test
    @DisplayName("② 真实送达通道绝不回显 devCode")
    void realChannelNeverEchoesCode() {
        RecordingSender realSender = new RecordingSender();
        SmsCodeService realService = buildService(realSender);

        SmsCodeService.Issued issued = realService.issue(SmsScene.LOGIN, PHONE, IP, null);

        assertFalse(issued.echoableForDev(), "真实送达不得把验证码回显给调用方");
        assertEquals(1, realSender.messages.size(), "真实通道应收到一次下发");
        assertEquals(issued.code(), realSender.messages.get(0).code());
    }

    @Test
    @DisplayName("③ 发送失败 → 502/50201，且作废已写入的验证码")
    void sendFailureVoidsCode() {
        SmsCodeService failing = buildService(new FailingSender());

        BizException e = assertThrows(BizException.class,
                () -> failing.issue(SmsScene.LOGIN, PHONE, IP, null));
        assertEquals(ErrorCode.SMS_SEND_FAILED, e.getErrorCode());
        assertEquals(502, e.getErrorCode().httpStatus());

        // 码已作废：用任意码校验都应落到"请先获取验证码"（40002），而不是"验证码错误"
        BizException verify = assertThrows(BizException.class,
                () -> codeStore.verify(VerificationCodeStore.SCENE_LOGIN, hasher.hash(PHONE), "123456"));
        assertEquals(ErrorCode.CODE_WRONG, verify.getErrorCode());
        assertTrue(verify.getMessage().contains("请先获取验证码"), verify.getMessage());
    }

    @Test
    @DisplayName("④ 频控：间隔内重复签发 → 429/40006（失败尝试同样计入配额）")
    void rateLimitStillApplies() {
        properties.getSms().setInterval(Duration.ofSeconds(60));
        // 频控参数在 store 构造期读取，改配置后必须重建 store，否则测的是旧值
        SmsCodeService limited = new SmsCodeService(
                new InMemoryVerificationCodeStore(properties),
                hasher,
                new SmsCodeGenerator(),
                new SmsRouter(sender),
                new SecurityEventLogger());

        limited.issue(SmsScene.LOGIN, PHONE, IP, null);

        BizException e = assertThrows(BizException.class,
                () -> limited.issue(SmsScene.LOGIN, PHONE, IP, null));
        assertEquals(ErrorCode.CODE_TOO_FREQUENT, e.getErrorCode());
        assertEquals(1, sender.messages.size(), "被频控拦下时不得再次调用通道");
    }

    @Test
    @DisplayName("⑤ 开发固定码路径：不触碰通道，且仍可回显")
    void devFixedCodeSkipsChannel() {
        SmsCodeService.Issued issued = service.issue(SmsScene.LOGIN, PHONE, IP, "123456");

        assertEquals("123456", issued.code());
        assertTrue(issued.echoableForDev());
        assertTrue(sender.messages.isEmpty(), "固定码模式下不得调用短信通道");
    }

    @Test
    @DisplayName("⑥ 场景隔离：登录码不能用于 step-up，反之亦然")
    void scenesAreIsolated() {
        service.issue(SmsScene.LOGIN, PHONE, IP, "123456");

        BizException e = assertThrows(BizException.class,
                () -> codeStore.verify(VerificationCodeStore.SCENE_ADMIN_STEP_UP, hasher.hash(PHONE), "123456"));
        assertEquals(ErrorCode.CODE_WRONG, e.getErrorCode());
    }

    @Test
    @DisplayName("⑦ 通道如实声明是否真实送达（mock 不得伪装成已接通）")
    void mockDoesNotClaimRealDelivery() {
        assertFalse(new SmsRouter(new MockSmsSender()).deliversRealSms(),
                "mock 必须如实声明未真实送达");
        assertEquals("mock", new SmsRouter(new MockSmsSender()).providerName());
        assertTrue(new SmsRouter(new RecordingSender()).deliversRealSms());
    }

    /** 记录下发内容（同时扮演"真实送达"的通道）。 */
    private static class RecordingSender implements SmsSender {
        final List<SmsMessage> messages = new ArrayList<>();

        @Override
        public String providerName() {
            return "recording";
        }

        @Override
        public boolean deliversRealSms() {
            return true;
        }

        @Override
        public void send(SmsMessage message) {
            messages.add(message);
        }
    }

    /** 记录下发内容，但如实声明"未真实送达"（等同 Mock 语义）。 */
    private static class RecordingMockSender implements SmsSender {
        final List<SmsMessage> messages = new ArrayList<>();

        @Override
        public String providerName() {
            return "recording-mock";
        }

        @Override
        public boolean deliversRealSms() {
            return false;
        }

        @Override
        public void send(SmsMessage message) {
            messages.add(message);
        }
    }

    /** 模拟服务商侧失败。 */
    private static class FailingSender implements SmsSender {
        @Override
        public String providerName() {
            return "failing";
        }

        @Override
        public boolean deliversRealSms() {
            return true;
        }

        @Override
        public void send(SmsMessage message) {
            throw new SmsSendException(providerName(), message.scene(), "network", null);
        }
    }
}
