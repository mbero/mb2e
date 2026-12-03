package io.github.mbero.mb2e.adapter.out.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mbero.mb2e.domain.model.VideoSnapshot;
import io.github.mbero.mb2e.domain.port.out.OutboxFailure;
import io.github.mbero.mb2e.domain.port.out.VideoOutbox;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSContext;
import jakarta.jms.JMSRuntimeException;
import jakarta.jms.TextMessage;

/**
 * Sends each snapshot as one persistent JSON text message to a queue of an ActiveMQ Artemis broker, with the
 * schema version as a message property. A connection lives only for one send.
 */
public class ArtemisVideoOutbox implements VideoOutbox {

    /** The message property that carries {@link VideoSnapshot#schemaVersion()}. */
    public static final String SCHEMA_VERSION = "schemaVersion";
    /** The message property that carries the trace id of the deployment. */
    public static final String TRACE_ID = "traceId";

    private final ConnectionFactory connections;
    private final String queue;
    private final ObjectMapper json = new ObjectMapper();

    public ArtemisVideoOutbox(ConnectionFactory connections, String queue) {
        this.connections = connections;
        this.queue = queue;
    }

    @Override
    public void send(VideoSnapshot snapshot) {
        String body;
        try {
            body = json.writeValueAsString(snapshot);
        } catch (JsonProcessingException failure) {
            throw new OutboxFailure("The video snapshot cannot be written as JSON", failure);
        }
        try (JMSContext context = connections.createContext(JMSContext.AUTO_ACKNOWLEDGE)) {
            TextMessage message = context.createTextMessage(body);
            message.setIntProperty(SCHEMA_VERSION, snapshot.schemaVersion());
            message.setStringProperty(TRACE_ID, snapshot.traceId());
            context.createProducer().setDeliveryMode(DeliveryMode.PERSISTENT).send(context.createQueue(queue), message);
        } catch (JMSRuntimeException | jakarta.jms.JMSException failure) {
            throw new OutboxFailure("The video queue '" + queue + "' cannot be reached ("
                    + failure.getClass().getSimpleName() + ")", failure);
        }
    }
}
