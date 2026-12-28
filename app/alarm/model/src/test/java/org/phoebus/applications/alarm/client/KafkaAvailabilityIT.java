package org.phoebus.applications.alarm.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Broker or topics are not available all the time
 *
 *  <p>Topics are used like in the alarm server:
 *  Configuration is read from the beginning, commands only from now on.
 */
@SuppressWarnings("nls")
@Timeout(value = 4, unit = TimeUnit.MINUTES)
public class KafkaAvailabilityIT
{
    private static final String CONFIG = "Accelerator", COMMAND = "AcceleratorCommand";

    private KafkaTestBroker broker;

    @BeforeEach
    void createBroker()
    {
        // Not started, yet
        broker = new KafkaTestBroker().withoutAutomaticTopics();
    }

    @AfterEach
    void stopBroker()
    {
        broker.stop();
    }

    @Test
    void brokerDownAtStartup() throws Exception
    {
        broker.start();
        broker.createTopic(CONFIG, 1);
        broker.createTopic(COMMAND, 1);
        send(CONFIG, "old", 100);
        send(COMMAND, "old", 100);
        broker.suspend();

        final long start = System.nanoTime();
        try (PollingThread reader = connect())
        {
            final long connect_ms = (System.nanoTime() - start) / 1000000;
            Thread.sleep(10000);
            System.out.println("RESULT broker down: connectConsumer() took " + connect_ms + " ms, then " +
                               reader.polls + " polls, longest " + reader.longest_poll_ms + " ms");
            assertNull(reader.error);
            assertTrue(connect_ms < 5000);
            assertTrue(reader.polls > 1);
            assertEquals(List.of(), reader.values);

            broker.resume();
            await("old configuration", reader, () -> reader.valuesFrom(CONFIG).size() >= 100);
            final int skipped = sendUntilReceived(reader);
            send(CONFIG, "new", 100);
            send(COMMAND, "new", 100);
            await("new messages", reader, () -> reader.values.containsAll(numbered("new", 100))  &&
                                                reader.valuesFrom(COMMAND).contains("new099")  &&
                                                reader.valuesFrom(CONFIG).contains("new099"));
            Thread.sleep(1000);
            report("broker down at startup", reader, skipped);
            assertEquals(join(numbered("old", 100), numbered("new", 100)), reader.valuesFrom(CONFIG));
            assertCommandsFromNowOn(reader, skipped);
        }
    }

    @Test
    void brokerRestartWhileRunning() throws Exception
    {
        broker.start();
        broker.createTopic(CONFIG, 1);
        broker.createTopic(COMMAND, 1);
        send(CONFIG, "old", 100);
        send(COMMAND, "old", 100);
        try (PollingThread reader = connect())
        {
            await("old configuration", reader, () -> reader.valuesFrom(CONFIG).size() >= 100);
            final int skipped = sendUntilReceived(reader);

            broker.suspend();
            final int polls = reader.polls;
            Thread.sleep(10000);
            assertNull(reader.error);
            assertTrue(reader.polls > polls);
            broker.resume();

            send(CONFIG, "new", 100);
            send(COMMAND, "new", 100);
            await("new messages", reader, () -> reader.valuesFrom(COMMAND).contains("new099")  &&
                                                reader.valuesFrom(CONFIG).contains("new099"));
            // Allow for unexpected duplicates to show up
            Thread.sleep(2000);
            report("broker restart", reader, skipped);
            // Neither lost nor repeated
            assertEquals(join(numbered("old", 100), numbered("new", 100)), reader.valuesFrom(CONFIG));
            assertCommandsFromNowOn(reader, skipped);
        }
    }

    @Test
    void topicsCreatedLater() throws Exception
    {
        broker.start();
        try (PollingThread reader = connect())
        {
            Thread.sleep(5000);
            assertNull(reader.error);
            assertEquals(List.of(), reader.values);

            broker.createTopic(CONFIG, 1);
            send(CONFIG, "old", 100);
            Thread.sleep(5000);
            assertNull(reader.error);
            System.out.println("RESULT only one of two topics exists: Received " + reader.values.size() + " messages");

            final long start = System.nanoTime();
            broker.createTopic(COMMAND, 1);
            await("old configuration", reader, () -> reader.valuesFrom(CONFIG).size() >= 100);
            System.out.println("RESULT second topic created: Received configuration after " + (System.nanoTime() - start) / 1000000 + " ms");
            final int skipped = sendUntilReceived(reader);
            send(CONFIG, "new", 100);
            send(COMMAND, "new", 100);
            await("new messages", reader, () -> reader.valuesFrom(COMMAND).contains("new099")  &&
                                                reader.valuesFrom(CONFIG).contains("new099"));
            Thread.sleep(1000);
            report("topics created later", reader, skipped);
            assertEquals(join(numbered("old", 100), numbered("new", 100)), reader.valuesFrom(CONFIG));
            assertCommandsFromNowOn(reader, skipped);
        }
    }

    /** Alarm client must be able to shut down while it is still looking for the topic */
    @Test
    void alarmClientStopsWhileBrokerIsDown() throws Exception
    {
        final AlarmClient client = new AlarmClient(broker.getClientServers(), CONFIG, null);
        client.start();
        Thread.sleep(3000);
        assertTrue(client.isRunning());
        final long start = System.nanoTime();
        client.shutdown();
        System.out.println("RESULT shutdown while broker is down took " + (System.nanoTime() - start) / 1000000 + " ms");
        assertFalse(client.isRunning());
    }

    private PollingThread connect()
    {
        return new PollingThread("reader", KafkaHelper.connectConsumer(broker.getClientServers(), List.of(CONFIG, COMMAND), List.of(CONFIG), null));
    }

    /** Send commands until the reader receives them: 'From now on' starts when the consumer has found the end of the topic
     *  @return Number of the first command that was received
     */
    private int sendUntilReceived(final PollingThread reader) throws Exception
    {
        try (Producer<String, String> producer = broker.createProducer())
        {
            for (int i = 0; i < 300; ++i)
            {
                producer.send(new ProducerRecord<>(COMMAND, "key", String.format("probe%03d", i))).get();
                Thread.sleep(100);
                if (! reader.valuesFrom(COMMAND).isEmpty())
                {
                    final int last = i;
                    await("last probe", reader, () -> reader.values.contains(String.format("probe%03d", last)));
                    final String first = reader.valuesFrom(COMMAND).get(0);
                    assertTrue(first.startsWith("probe"), "Received command from the past: " + first);
                    return Integer.parseInt(first.substring(5));
                }
            }
        }
        throw new AssertionError("Commands are not received, error: " + reader.error);
    }

    /** No old commands, and from the first one on nothing lost, repeated or out of order */
    private static void assertCommandsFromNowOn(final PollingThread reader, final int skipped)
    {
        final List<String> commands = reader.valuesFrom(COMMAND);
        final int probes = commands.size() - 100;
        assertTrue(probes > 0);
        assertEquals(join(numbered("probe", skipped + probes).subList(skipped, skipped + probes), numbered("new", 100)), commands);
    }

    private static List<String> numbered(final String prefix, final int count)
    {
        return IntStream.range(0, count).mapToObj(i -> String.format("%s%03d", prefix, i)).collect(Collectors.toList());
    }

    private static List<String> join(final List<String> a, final List<String> b)
    {
        final List<String> result = new ArrayList<>(a);
        result.addAll(b);
        return result;
    }

    private void send(final String topic, final String prefix, final int count) throws Exception
    {
        try (Producer<String, String> producer = broker.createProducer())
        {
            for (String value : numbered(prefix, count))
                producer.send(new ProducerRecord<>(topic, "key", value)).get();
        }
    }

    private static void await(final String what, final PollingThread reader, final BooleanSupplier condition) throws Exception
    {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (! condition.getAsBoolean())
        {
            if (reader.error != null)
                throw new AssertionError("Consumer failed", reader.error);
            if (System.nanoTime() > end)
                throw new AssertionError("Timeout waiting for " + what + ", got " + reader.valuesFrom(CONFIG) + ", " + reader.valuesFrom(COMMAND));
            Thread.sleep(50);
        }
    }

    private static void report(final String what, final PollingThread reader, final int skipped)
    {
        final List<String> config = reader.valuesFrom(CONFIG), command = reader.valuesFrom(COMMAND);
        System.out.println("RESULT " + what + ": " + config.size() + " configuration messages, " + config.get(0) + " .. " + config.get(config.size()-1) +
                           "; " + command.size() + " commands, " + command.get(0) + " .. " + command.get(command.size()-1) +
                           " (" + skipped + " sent before the consumer was ready); longest poll " + reader.longest_poll_ms + " ms");
    }
}
