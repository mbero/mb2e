package io.github.mbero.mb2e.adapter.out.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mbero.mb2e.domain.model.VideoSnapshot;
import io.github.mbero.mb2e.domain.port.out.OutboxFailure;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSConsumer;
import jakarta.jms.JMSContext;
import jakarta.jms.Message;
import jakarta.jms.TextMessage;
import java.util.List;
import org.apache.activemq.artemis.core.config.impl.ConfigurationImpl;
import org.apache.activemq.artemis.core.server.embedded.EmbeddedActiveMQ;
import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ArtemisVideoOutboxTest {

    private static EmbeddedActiveMQ broker;

    @BeforeAll
    static void startBroker() throws Exception {
        broker = new EmbeddedActiveMQ().setConfiguration(new ConfigurationImpl().setPersistenceEnabled(false)
                .setSecurityEnabled(false).addAcceptorConfiguration("in-vm", "vm://7"));
        broker.start();
    }

    @AfterAll
    static void stopBroker() throws Exception {
        broker.stop();
    }

    @Test
    void aSnapshotBecomesOnePersistentJsonMessageWithItsVersionAndTraceId() throws Exception {
        VideoSnapshot snapshot = new VideoSnapshot(1, "t-1", "blog-ready", "video-ready",
                List.of(new VideoSnapshot.Candidate("ai/mcp.md", 2, "en", "", "", "Żółć and text.")),
                List.of(new VideoSnapshot.Rejection("p.md", "not on the site")));
        try (ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory("vm://7")) {
            new ArtemisVideoOutbox(factory, "test.snapshots").send(snapshot);
            try (JMSContext context = factory.createContext();
                    JMSConsumer consumer = context.createConsumer(context.createQueue("test.snapshots"))) {
                Message message = consumer.receive(5_000);
                assertThat(message).isInstanceOf(TextMessage.class);
                assertThat(message.getJMSDeliveryMode()).isEqualTo(DeliveryMode.PERSISTENT);
                assertThat(message.getIntProperty(ArtemisVideoOutbox.SCHEMA_VERSION)).isEqualTo(1);
                assertThat(message.getStringProperty(ArtemisVideoOutbox.TRACE_ID)).isEqualTo("t-1");
                JsonNode body = new ObjectMapper().readTree(((TextMessage) message).getText());
                assertThat(body.get("schemaVersion").asInt()).isEqualTo(1);
                assertThat(body.at("/candidates/0/note").asText()).isEqualTo("ai/mcp.md");
                assertThat(body.at("/candidates/0/revision").asInt()).isEqualTo(2);
                assertThat(body.at("/candidates/0/text").asText()).isEqualTo("Żółć and text.");
                assertThat(body.at("/rejected/0/reason").asText()).isEqualTo("not on the site");
                assertThat(body.at("/rejected/0").has("text")).isFalse();
                assertThat(consumer.receiveNoWait()).isNull();
            }
        }
    }

    @Test
    void anUnreachableBrokerIsAnOutboxFailureThatNamesTheQueueOnly() {
        try (ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory("tcp://127.0.0.1:1")) {
            factory.setInitialConnectAttempts(1);
            factory.setReconnectAttempts(0);
            factory.setCallTimeout(2_000);
            VideoSnapshot snapshot = new VideoSnapshot(1, "t", "b", "v", List.of(), List.of());
            assertThatThrownBy(() -> new ArtemisVideoOutbox(factory, "q").send(snapshot))
                    .isInstanceOf(OutboxFailure.class)
                    .hasMessageStartingWith("The video queue 'q' cannot be reached (")
                    .hasMessageNotContaining("127.0.0.1");
        }
    }
}
