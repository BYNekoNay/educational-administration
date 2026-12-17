package com.pzhu.eduadmin.modules.notification.channel;

import com.pzhu.eduadmin.observability.BusinessMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 模拟微信通道。
 *
 * <p>与短信通道对称的可插拔实现：系统参数 {@code notification.outbound_channel=WECHAT}
 * 时由本通道兜底投递。未配置真实微信凭据时仅打印 [模拟-微信] 日志并明确标注，
 * 后续接入企业微信/公众号网关时替换本实现即可。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MockWechatNotificationChannel implements NotificationChannel {

    public static final String CHANNEL_TYPE = "WECHAT";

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
            log.info("[模拟-微信][未配置真实凭据] to={}, type={}, title={}, content={}, dedupeKey={}",
                    receiver, envelope.getType(), envelope.getTitle(), envelope.getContent(), envelope.getDedupeKey());
            businessMetrics.recordNotificationExternalDelivered(CHANNEL_TYPE);
        } catch (Exception e) {
            log.warn("[模拟-微信] 派发失败，已忽略（不影响主流程）: {}", e.getMessage());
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
