package org.phoebus.applications.alarm.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Each consumer must receive all messages */
@SuppressWarnings("nls")
@Timeout(value = 3, unit = TimeUnit.MINUTES)
public class KafkaBroadcastIT
{
    private static final int CONSUMERS = 3, PARTITIONS = 3, MESSAGES = 1000;
    private static final List<String> ALL = numbers(0, MESSAGES);

    private static KafkaTestBroker broker;

    @BeforeAll
    static void startBroker()
    {
        broker = new KafkaTestBroker();
        broker.start();
    }

    @AfterAll
    static void stopBroker()
    {
        if (broker != null)
            broker.stop();
    }

    @Test
    void eachConsumerReceivesAllMessages() throws Exception
    {
        final String topic = "Broadcast";
        broker.createTopic(topic, PARTITIONS);
        // Half of the messages exist before the consumers start, the others arrive while they run
        send(topic, 0, MESSAGES / 2);

        final List<PollingThread> readers = new ArrayList<>();
        try
        {
            for (int i = 0; i < CONSUMERS; ++i)
                readers.add(new PollingThread("patched" + i,
                    KafkaHelper.connectConsumer(broker.getClientServers(), List.of(topic), List.of(topic), null)));
            await("first half", readers, () -> readers.stream().allMatch(r -> r.values.size() >= MESSAGES / 2));
            send(topic, MESSAGES / 2, MESSAGES);
            await("all messages", readers, () -> readers.stream().allMatch(r -> r.values.size() >= MESSAGES));
            // Allow for unexpected duplicates to show up
            Thread.sleep(2000);
        }
        finally
        {
            close(readers);
        }

        report("connectConsumer()", readers);
        for (PollingThread reader : readers)
        {
            assertNull(reader.error);
            // Sorted list, not set: Each message exactly once
            assertEquals(ALL, sorted(reader.values));
        }
    }

    /** Negative control: Shows that the above test is able to detect consumers which share messages */
    @Test
    void consumersInSameGroupShareMessages() throws Exception
    {
        final String topic = "Shared";
        broker.createTopic(topic, PARTITIONS);

        final List<PollingThread> readers = new ArrayList<>();
        try
        {
            for (int i = 0; i < CONSUMERS; ++i)
            {
                final Properties props = new Properties();
                props.put("bootstrap.servers", broker.getClientServers());
                props.put("group.id", "SharedGroup");
                props.put("auto.offset.reset", "earliest");
                readers.add(new PollingThread("grouped" + i,
                    new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())
                    {
                        {
                            subscribe(List.of(topic));
                        }
                    }));
            }
            // Otherwise the first consumer could read everything before the others have joined
            await("one partition each", readers, () -> readers.stream().allMatch(r -> r.assignment.size() == 1));
            send(topic, 0, MESSAGES);
            await("all messages", readers, () -> readers.stream().mapToInt(r -> r.values.size()).sum() >= MESSAGES);
            Thread.sleep(2000);
        }
        finally
        {
            close(readers);
        }

        report("shared group.id", readers);
        final List<String> total = new ArrayList<>();
        for (PollingThread reader : readers)
        {
            assertNull(reader.error);
            assertTrue(reader.values.size() < MESSAGES, reader.getName() + " received everything");
            total.addAll(reader.values);
        }
        // All messages had been available, just not to each consumer
        assertEquals(ALL, sorted(total));
    }

    private static List<String> numbers(final int start, final int end)
    {
        return IntStream.range(start, end).mapToObj(i -> String.format("%04d", i)).collect(Collectors.toList());
    }

    private static List<String> sorted(final List<String> values)
    {
        return values.stream().sorted().collect(Collectors.toList());
    }

    private static void send(final String topic, final int start, final int end) throws Exception
    {
        try (Producer<String, String> producer = broker.createProducer())
        {
            for (String number : numbers(start, end))
                producer.send(new ProducerRecord<>(topic, Integer.parseInt(number) % PARTITIONS, number, number)).get();
        }
    }

    private static void await(final String what, final List<PollingThread> readers, final BooleanSupplier condition) throws Exception
    {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (! condition.getAsBoolean())
        {
            for (PollingThread reader : readers)
                if (reader.error != null)
                    throw new AssertionError(reader.getName() + " failed", reader.error);
            if (System.nanoTime() > end)
            {
                report("Timeout", readers);
                throw new AssertionError("Timeout waiting for " + what);
            }
            Thread.sleep(50);
        }
    }

    private static void close(final List<PollingThread> readers) throws Exception
    {
        for (PollingThread reader : readers)
            reader.close();
    }

    private static void report(final String what, final List<PollingThread> readers)
    {
        for (PollingThread reader : readers)
            System.out.println("RESULT " + what + ": " + reader.getName() + " received " + reader.values.size() +
                               " messages, " + reader.values.stream().distinct().count() + " distinct, from " + reader.assignment);
    }
}
