package io.github.mbero.mb2e.infrastructure.config;

import io.github.mbero.mb2e.adapter.in.log.StepLog;
import io.github.mbero.mb2e.adapter.in.web.VideoQueue;
import io.github.mbero.mb2e.adapter.out.messaging.ArtemisVideoOutbox;
import io.github.mbero.mb2e.domain.port.in.VideoHandoffUseCase;
import io.github.mbero.mb2e.domain.port.in.VideoUseCase;
import io.github.mbero.mb2e.domain.port.out.VaultReader;
import io.github.mbero.mb2e.domain.port.out.VideoOutbox;
import io.github.mbero.mb2e.domain.service.VideoHandoffService;
import java.time.Duration;
import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Beans of the hand-over to the video engine; they exist only in the server mode with a broker address. Without
 * them the deployments run as before and no message leaves the service.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("'${mb2e.mode:cli}' == 'server' and ${mb2e.server.video.enabled:false}")
public class VideoConfig {

    /** A broker that does not answer fails the hand-over after this long; the deployment is never held. */
    private static final long CALL_TIMEOUT_MILLIS = 10_000;
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(5);

    @Bean(destroyMethod = "close")
    ActiveMQConnectionFactory videoConnectionFactory(ServerProperties properties) {
        ServerProperties.Video video = properties.video();
        ActiveMQConnectionFactory factory = video.brokerUser() == null
                ? new ActiveMQConnectionFactory(video.brokerUrl())
                : new ActiveMQConnectionFactory(video.brokerUrl(), video.brokerUser(), video.brokerPassword().value());
        factory.setCallTimeout(CALL_TIMEOUT_MILLIS);
        factory.setConnectionTTL(CALL_TIMEOUT_MILLIS * 3);
        factory.setInitialConnectAttempts(1);
        factory.setReconnectAttempts(0);
        return factory;
    }

    @Bean
    VideoOutbox videoOutbox(ActiveMQConnectionFactory videoConnectionFactory, ServerProperties properties) {
        return new ArtemisVideoOutbox(videoConnectionFactory, properties.video().queue());
    }

    @Bean
    VideoHandoffUseCase videoHandoffUseCase(VideoUseCase selection, VaultReader vault, VideoOutbox outbox) {
        return new VideoHandoffService(selection, vault, outbox);
    }

    @Bean(destroyMethod = "close")
    VideoQueue videoQueue(VideoHandoffUseCase handoff, StepLog log) {
        return new VideoQueue(handoff, log, SHUTDOWN_WAIT);
    }
}
