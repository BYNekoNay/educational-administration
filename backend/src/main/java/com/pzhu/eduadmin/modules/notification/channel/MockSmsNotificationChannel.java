package com.pzhu.eduadmin.modules.notification.channel;

import com.pzhu.eduadmin.observability.BusinessMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 模拟短信通道。
 *
 * <p>未接入真实短信网关时作为兜底通道：站内通知持久化成功会同步"模拟外发"一条短信
 * （仅打印 [模拟-短信] 日志 + 记录指标），并在日志中明确标注「未配置真实凭据」。
 * 后续接入真实网关时替换本实现即可，不影响主链路。任何投递异常都在本类内吞掉。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MockSmsNotificationChannel implements NotificationChannel {

    public static final String CHANNEL_TYPE = "SMS";

    private final BusinessMetrics businessMetrics;

    @Override
    public boolean supports(String channelType) {
        return CHANNEL_TYPE.equals(channelType);
    }

    @Override
    public void deliver(OutboundEnvelope envelope) {
        try {
            String receiver = envelope.getPhone() != null && !envelope.getPhone().isBlank()
                    ? maskReceiver(envelope.getPhone())
                    : ("userId=" + envelope.getUserId());
            log.info("[模拟-短信][未配置真实凭据] to={}, type={}, title={}, content={}, dedupeKey={}",
                    receiver, envelope.getType(), envelope.getTitle(), envelope.getContent(), envelope.getDedupeKey());
            businessMetrics.recordNotificationExternalDelivered(CHANNEL_TYPE);
        } catch (Exception e) {
            log.warn("[模拟-短信] 派发失败，已忽略（不影响主流程）: {}", e.getMessage());
        }
    }

    /** 手机号仅保留前 3 后 4，避免模拟通道日志泄露完整收件号码。 */
    private static String maskReceiver(String receiver) {
        String trimmed = receiver.trim();
        if (trimmed.length() <= 7) {
            return "***";
        }
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
    }
}
