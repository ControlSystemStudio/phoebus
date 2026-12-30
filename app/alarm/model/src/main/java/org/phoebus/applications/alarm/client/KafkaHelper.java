/*******************************************************************************
 * Copyright (c) 2018 Oak Ridge National Laboratory.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package org.phoebus.applications.alarm.client;

import static org.phoebus.applications.alarm.AlarmSystem.logger;

import java.io.FileInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Level;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.phoebus.applications.alarm.AlarmSystem;

/** Alarm client model
 *
 *  <p>Given an alarm configuration name like "Accelerator",
 *  subscribes to the "Accelerator" topic for configuration updates
 *  and the "AcceleratorState" topic for alarm state updates.
 *
 *  <p>Updates from either topic are merged into an in-memory model
 *  of the complete alarm information,
 *  updating listeners with all changes.
 *
 *  @author Kay Kasemir
 */
@SuppressWarnings("nls")
public class KafkaHelper
{
    /** Create a consumer for alarm-type topics
     *
     *  <p>De-serialize as strings.
     *
     *  @param kafka_servers Servers to read
     *  @param topics Topics to which to subscribe
     *  @param from_beginning Topics to read from the beginning
     *  @param properties_file File name to load additional settings for the kafka consumer
     *  @return {@link Consumer}
     */
    public static Consumer<String, String> connectConsumer(final String kafka_servers, final List<String> topics, final List<String> from_beginning, final String properties_file)
    {
        Properties kafka_props = loadPropsFromFile(properties_file);
        kafka_props.put("bootstrap.servers", kafka_servers);

        // Each alarm client must receive all updates,
        // cannot balance updates across a group
        // --> Do not use a group at all, see BroadcastConsumer
        kafka_props.remove("group.id");
        kafka_props.remove("group.instance.id");
        // Without a group, there is nowhere to commit offsets
        kafka_props.put("enable.auto.commit", "false");
        // Should the read position become invalid, for example because
        // the topic was re-created, read complete topics from the start again
        if (from_beginning.containsAll(topics))
            kafka_props.put("auto.offset.reset", "earliest");

        logger.fine("Reading " + topics + " from " + kafka_servers);

        return new BroadcastConsumer(kafka_props, topics, from_beginning);
    }

    /** Consumer that reads all partitions of its topics without using a consumer group
     *
     *  <p>Partitions are looked up and assigned in the first calls to <code>poll()</code>.
     *  Creating the consumer thus never blocks, and <code>poll()</code> keeps trying
     *  while Kafka cannot be reached or a topic does not exist, yet.
     *
     *  <p>Partitions that are added to a topic later are only read after a restart.
     *
     *  <p>Like {@link KafkaConsumer}, this class is not thread-safe.
     *  Only <code>wakeup()</code> may be called from another thread.
     */
    private static class BroadcastConsumer extends KafkaConsumer<String, String>
    {
        /** Timeout for looking up the partitions of one topic */
        private static final Duration LOOKUP_TIMEOUT = Duration.ofSeconds(2);

        private final List<String> topics, from_beginning;
        private boolean assigned = false;

        BroadcastConsumer(final Properties kafka_props, final List<String> topics, final List<String> from_beginning)
        {
            // Read key, value as string
            super(kafka_props, new StringDeserializer(), new StringDeserializer());
            this.topics = topics;
            this.from_beginning = from_beginning;
        }

        @Override
        public ConsumerRecords<String, String> poll(final Duration timeout)
        {
            if (! assigned)
            {
                assigned = assignPartitions();
                if (! assigned)
                {
                    // Avoid busy loop when topic does not exist
                    try
                    {
                        Thread.sleep(timeout.toMillis());
                    }
                    catch (InterruptedException ex)
                    {
                        Thread.currentThread().interrupt();
                    }
                    return ConsumerRecords.empty();
                }
            }
            return super.poll(timeout);
        }

        /** @return <code>true</code> if all partitions of all topics have been assigned */
        private boolean assignPartitions()
        {
            final List<TopicPartition> all = new ArrayList<>(), rewind = new ArrayList<>();
            for (String topic : topics)
            {
                final List<PartitionInfo> infos;
                try
                {
                    infos = partitionsFor(topic, LOOKUP_TIMEOUT);
                }
                catch (TimeoutException ex)
                {
                    logger.log(Level.FINE, "Timeout looking up partitions of " + topic, ex);
                    return false;
                }
                if (infos == null  ||  infos.isEmpty())
                {
                    logger.fine("No partitions found for " + topic);
                    return false;
                }
                for (PartitionInfo info : infos)
                {
                    final TopicPartition part = new TopicPartition(topic, info.partition());
                    all.add(part);
                    // For 'configuration', start reading all messages.
                    // For 'commands', OK to just read commands from now on.
                    if (from_beginning.contains(topic))
                        rewind.add(part);
                }
            }

            assign(all);
            // Beware that seekToBeginning(empty list) would rewind all partitions
            if (! rewind.isEmpty())
                seekToBeginning(rewind);
            logger.info("Reading " + all + ", from start: " + rewind);
            return true;
        }
    }

    /** Create producer for alarm information
     *  @param kafka_servers Kafka servers
     *  @param properties_file File name to load additional settings for the kafka producer
     *  @return {@link Producer}
     */
    public static Producer<String, String> connectProducer(final String kafka_servers, final String properties_file)
    {
        Properties kafka_props = loadPropsFromFile(properties_file);
        kafka_props.put("bootstrap.servers", kafka_servers);
        // Collect messages for 20ms until sending them out as a batch
        kafka_props.put("linger.ms", 20);
        kafka_props.put("max.block.ms", AlarmSystem.max_block_ms == 0 ? 10000 : AlarmSystem.max_block_ms);
        kafka_props.put("enable.idempotence", AlarmSystem.enable_idempotence);
        // Write String key, value
        final Serializer<String> serializer = new StringSerializer();

        return new KafkaProducer<>(kafka_props, serializer, serializer);
    }

    /**
     * Aggregate multiple topics into a single topic using KafkaStreams.
     * @param kafka_servers - Sever to connect to.
     * @param topics List of topics to aggregate.
     * @param aggregate_topic - Name of topic to aggregate to.
     * @param properties_file File name to load additional settings for the kafka stream
     * @return aggregate_stream - KafkaStreams
     * @author Evan Smith
     */
    public static KafkaStreams aggregateTopics(String kafka_servers, List<String> topics, String aggregate_topic, final String properties_file)
    {
        Properties kafka_props = loadPropsFromFile(properties_file);
        kafka_props.put(StreamsConfig.APPLICATION_ID_CONFIG, "Stream-To-Long-Term");
        kafka_props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, kafka_servers);
        kafka_props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.String().getClass());
        kafka_props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.String().getClass());

        final StreamsBuilder builder = new StreamsBuilder();

        // Aggregate the topics by mapping the topic key value pairs one to one into the aggregate topic.
        builder.<String, String>stream(topics).mapValues(pair -> pair).to(aggregate_topic);

        return new KafkaStreams(builder.build(), kafka_props);
    }


    /**
     * Load properties from the given file path. Path may be blank or null
     * resulting in a properties object without entries.
     * @param filePath Full path to properties file
     * @return properties - the properties loaded from file
     */
    static public Properties loadPropsFromFile(String filePath) {
        logger.fine("loading file from path: " + filePath);
        Properties properties = new Properties();
        if(filePath != null && !filePath.isBlank()){
            try(FileInputStream file = new FileInputStream(filePath)){
                properties.load(file);
            } catch(IOException e) {
                logger.log(Level.SEVERE, "failed to load kafka properties", e);
            }
        }
        return properties;
    }
}
