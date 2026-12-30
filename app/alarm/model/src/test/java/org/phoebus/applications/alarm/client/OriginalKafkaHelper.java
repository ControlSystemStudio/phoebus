package org.phoebus.applications.alarm.client;

import static org.phoebus.applications.alarm.AlarmSystem.logger;

import java.util.Collection;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.StringDeserializer;

/** <code>KafkaHelper.connectConsumer()</code> as it was before it stopped using a consumer group,
 *  copied verbatim from Phoebus 6.0.0 as a negative control
 */
@SuppressWarnings("nls")
class OriginalKafkaHelper
{
    public static Consumer<String, String> connectConsumer(final String kafka_servers, final List<String> topics, final List<String> from_beginning, final String properties_file)
    {
        Properties kafka_props = KafkaHelper.loadPropsFromFile(properties_file);
        kafka_props.put("bootstrap.servers", kafka_servers);

        // API requires for Consumer to be in a group.
        // Each alarm client must receive all updates,
        // cannot balance updates across a group
        // --> Use unique group for each client
        final String group_id = "Alarm-" + UUID.randomUUID();
        kafka_props.put("group.id", group_id);

        logger.fine(kafka_props.getProperty("group.id") + " subscribes to " + kafka_servers + " for " + topics);

        // Read key, value as string
        final Deserializer<String> deserializer = new StringDeserializer();
        final Consumer<String, String> consumer = new KafkaConsumer<>(kafka_props, deserializer, deserializer);

        // Rewind whenever assigned to partition
        final ConsumerRebalanceListener crl = new ConsumerRebalanceListener()
        {
            @Override
            public void onPartitionsAssigned(final Collection<TopicPartition> parts)
            {
                // For 'configuration', start reading all messages.
                // For 'commands', OK to just read commands from now on.
                for (TopicPartition part : parts)
                    if (from_beginning.contains(part.topic()))
                    {
                        consumer.seekToBeginning(List.of(part));
                        logger.info("Reading from start of " + part.topic());
                    }
                    else
                        logger.info("Reading updates for " + part.topic());
            }

            @Override
            public void onPartitionsRevoked(final Collection<TopicPartition> parts)
            {
                // Ignore
            }
        };
        consumer.subscribe(topics, crl);

        return consumer;
    }
}
