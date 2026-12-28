package org.phoebus.applications.alarm.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.phoebus.applications.alarm.AlarmSystemConstants;
import org.phoebus.applications.alarm.client.AlarmClient;
import org.phoebus.applications.alarm.client.AlarmClientLeaf;
import org.phoebus.applications.alarm.client.AlarmClientListener;
import org.phoebus.applications.alarm.client.KafkaHelper;
import org.phoebus.applications.alarm.model.AlarmTreeItem;
import org.phoebus.applications.alarm.model.AlarmTreeLeaf;
import org.phoebus.applications.alarm.model.AlarmTreePath;
import org.phoebus.applications.alarm.model.SeverityLevel;
import org.phoebus.applications.alarm.model.json.JsonModelWriter;
import org.testcontainers.kafka.KafkaContainer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Alarm server, running as its own process, with two alarm clients */
@SuppressWarnings("nls")
@Timeout(value = 5, unit = TimeUnit.MINUTES)
public class AlarmServerIT
{
    private static final String ROOT = "Accelerator";
    private static final String RAMPS = "/Accelerator/Ramps", OTHER = "/Accelerator/Other";

    /** Value from 0 to 10, where the simulation has a minor alarm outside of 2..8 and a major one outside of 1..9 */
    private static final String LATCHING = "sim://ramp(0, 10, 1, 0.1)", FOLLOWING = "sim://ramp(0, 10, 1, 0.2)";
    private static final String OK = "sim://flipflop(0.5)", INVALID = "sim://nosuch",
                                DISABLED = "sim://ramp(0, 10, 1, 0.3)", REMOVED = "sim://ramp(0, 10, 1, 0.4)";

    /** Alarm client that remembers which severities it has seen for each PV */
    private static class TestClient implements AlarmClientListener, AutoCloseable
    {
        final AlarmClient client;
        final Map<String, Set<SeverityLevel>> seen = new ConcurrentHashMap<>();

        TestClient(final String servers)
        {
            client = new AlarmClient(servers, ROOT, null);
            client.addListener(this);
            client.start();
        }

        AlarmTreeItem<?> find(final String... path)
        {
            AlarmTreeItem<?> item = client.getRoot();
            for (int i = 0; i < path.length  &&  item != null; ++i)
                item = item.getChild(path[i]);
            return item;
        }

        SeverityLevel severity(final String... path)
        {
            final AlarmTreeItem<?> item = find(path);
            return item == null ? null : item.getState().severity;
        }

        boolean hasSeen(final String pv, final SeverityLevel... severities)
        {
            return seen.getOrDefault(pv, Set.of()).containsAll(List.of(severities));
        }

        @Override
        public void itemUpdated(final AlarmTreeItem<?> item)
        {
            seen.computeIfAbsent(item.getName(), n -> ConcurrentHashMap.newKeySet()).add(item.getState().severity);
        }

        @Override
        public void serverStateChanged(final boolean alive) {}
        @Override
        public void serverModeChanged(final boolean maintenance_mode) {}
        @Override
        public void serverDisableNotifyChanged(final boolean disable_notify) {}
        @Override
        public void itemAdded(final AlarmTreeItem<?> item) {}
        @Override
        public void itemRemoved(final AlarmTreeItem<?> item) {}

        @Override
        public void close()
        {
            client.shutdown();
        }
    }

    @Test
    void clientsHaveIdenticalAlarmTrees() throws Exception
    {
        final File log = new File("target/AlarmServerIT-server.log").getAbsoluteFile();
        // Topics must be created by the alarm server, not by a client that looks for them
        try (KafkaContainer broker = new KafkaContainer("apache/kafka:4.3.2").withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false"))
        {
            broker.start();
            final String servers = broker.getBootstrapServers();

            // First client is already running when the server creates the topics
            try (TestClient first = new TestClient(servers))
            {
                final Process server = startServer(servers, log);
                try
                {
                    await("alarm server", server, first.client::isServerAlive);
                    configure(first.client);
                    await("alarms", server, () -> first.severity("Ramps", LATCHING) == SeverityLevel.MAJOR  &&
                                                  first.severity("Other", INVALID) == SeverityLevel.UNDEFINED  &&
                                                  first.find("Other", REMOVED) != null  &&
                                                  first.hasSeen(FOLLOWING, SeverityLevel.OK, SeverityLevel.MINOR, SeverityLevel.MAJOR));

                    // Second client needs to catch up
                    try (TestClient second = new TestClient(servers))
                    {
                        // .. and then receives the same updates
                        await("alarms in second client", server, () -> second.severity("Ramps", LATCHING) == SeverityLevel.MAJOR);
                        second.seen.clear();
                        await("updates in second client", server, () -> second.hasSeen(FOLLOWING, SeverityLevel.OK, SeverityLevel.MINOR, SeverityLevel.MAJOR));

                        // Command from one client, reaches the server via the topic that's not read from the beginning
                        first.client.acknowledge(first.find("Other", INVALID), true);
                        second.client.removeComponent(second.find("Other", REMOVED));
                        for (TestClient client : List.of(first, second))
                            await("acknowledge and removal", server, () -> client.severity("Other", INVALID) == SeverityLevel.UNDEFINED_ACK  &&
                                                                           client.find("Other", REMOVED) == null);

                        // PVs keep changing, so stop the server before comparing
                        try (Producer<String, String> producer = KafkaHelper.connectProducer(servers, null))
                        {
                            producer.send(new ProducerRecord<>(ROOT + AlarmSystemConstants.COMMAND_TOPIC_SUFFIX,
                                                               AlarmSystemConstants.COMMAND_PREFIX + "/" + ROOT,
                                                               new String(JsonModelWriter.commandToBytes("shutdown")))).get();
                        }
                        assertTrue(server.waitFor(30, TimeUnit.SECONDS), "Alarm server does not shut down");
                        assertEquals(0, server.exitValue());

                        // The topic has one partition, so clients which get this have received everything else
                        second.client.addComponent("/" + ROOT, "End");
                        for (TestClient client : List.of(first, second))
                            await("end marker", null, () -> client.find("End") != null);

                        final List<String> tree = dump(first.client.getRoot());
                        System.out.println("RESULT first client:\n" + String.join("\n", tree));
                        System.out.println("RESULT second client is identical: " + tree.equals(dump(second.client.getRoot())));
                        assertEquals(tree, dump(second.client.getRoot()));

                        // Not just identical, but also complete and correct
                        checkContent(first);
                        checkStates(first, servers);
                    }
                }
                catch (Throwable ex)
                {
                    System.out.println("Alarm server log:\n" + Files.readString(log.toPath()));
                    throw ex;
                }
                finally
                {
                    server.destroyForcibly().waitFor();
                }
            }
        }
    }

    /** Needs a separate process because the alarm server calls System.exit() */
    private static Process startServer(final String servers, final File log) throws Exception
    {
        final ProcessBuilder builder = new ProcessBuilder(
            System.getProperty("java.home") + "/bin/java", "-Djava.awt.headless=true",
            "-cp", System.getProperty("java.class.path"),
            AlarmServerMain.class.getName(),
            "-server", servers, "-config", ROOT, "-noshell", "-connect_secs", "3", "-stable_secs", "1");
        // Only uses simulated PVs. Do not search for others on the network
        builder.environment().put("EPICS_CA_AUTO_ADDR_LIST", "NO");
        builder.environment().put("EPICS_PVA_AUTO_ADDR_LIST", "NO");
        return builder.redirectErrorStream(true).redirectOutput(log).start();
    }

    private static void configure(final AlarmClient client) throws Exception
    {
        client.addComponent("/" + ROOT, "Ramps");
        client.addComponent("/" + ROOT, "Other");
        addPV(client, RAMPS, LATCHING, true, true);
        addPV(client, RAMPS, FOLLOWING, false, true);
        addPV(client, OTHER, OK, true, true);
        addPV(client, OTHER, INVALID, true, true);
        addPV(client, OTHER, DISABLED, true, false);
        addPV(client, OTHER, REMOVED, true, true);
    }

    private static void addPV(final AlarmClient client, final String parent, final String name, final boolean latch, final boolean enable) throws Exception
    {
        final AlarmClientLeaf pv = new AlarmClientLeaf(null, name);
        pv.setDescription("Test of " + name);
        pv.setLatching(latch);
        pv.setEnabled(enable);
        client.sendItemConfigurationUpdate(AlarmTreePath.makePath(parent, name), pv);
    }

    private static void checkContent(final TestClient client)
    {
        assertEquals(3, client.client.getRoot().getChildren().size());
        assertEquals(2, client.find("Ramps").getChildren().size());
        // Without the one that has been removed
        assertEquals(3, client.find("Other").getChildren().size());
        assertEquals(SeverityLevel.MAJOR, client.severity("Ramps", LATCHING));
        assertEquals(SeverityLevel.MAJOR, client.severity("Ramps"));
        assertEquals(SeverityLevel.OK, client.severity("Other", OK));
        assertEquals(SeverityLevel.UNDEFINED_ACK, client.severity("Other", INVALID));
        assertEquals(false, ((AlarmTreeLeaf) client.find("Other", DISABLED)).isEnabled());
    }

    /** Compare with the last state of each PV that's in the topic, read without using the code under test */
    private static void checkStates(final TestClient client, final String servers) throws Exception
    {
        final Map<String, String> last = new HashMap<>();
        final TopicPartition partition = new TopicPartition(ROOT, 0);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of("bootstrap.servers", servers), new StringDeserializer(), new StringDeserializer()))
        {
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            final long end = consumer.endOffsets(List.of(partition)).get(partition);
            while (consumer.position(partition) < end)
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(100)))
                    last.put(record.key(), record.value());
        }

        int count = 0;
        for (String[] path : List.of(new String[] { "Ramps", LATCHING }, new String[] { "Ramps", FOLLOWING }, new String[] { "Other", INVALID }))
        {
            final AlarmTreeItem<?> item = client.find(path);
            final String text = last.get(AlarmSystemConstants.STATE_PREFIX + item.getPathName());
            assertNotNull(text, item.getPathName());
            final JsonNode json = new ObjectMapper().readTree(text);
            assertEquals(json.get("severity").asString(), item.getState().severity.name());
            ++count;
        }
        System.out.println("RESULT " + count + " PV states match the last ones in the topic");
    }

    /** @return Path, type, configuration and state of all items */
    private static List<String> dump(final AlarmTreeItem<?> root) throws Exception
    {
        final List<String> result = new ArrayList<>();
        result.add(root.getPathName() + " " + root.getClass().getSimpleName() + " " +
                   new String(JsonModelWriter.toJsonBytes(root)) + " " + root.getState());
        final List<AlarmTreeItem<?>> children = new ArrayList<>(root.getChildren());
        children.sort(Comparator.comparing(AlarmTreeItem::getName));
        for (AlarmTreeItem<?> child : children)
            result.addAll(dump(child));
        return result;
    }

    private static void await(final String what, final Process server, final BooleanSupplier condition) throws Exception
    {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (! condition.getAsBoolean())
        {
            if (server != null  &&  ! server.isAlive())
                throw new AssertionError("Alarm server quit while waiting for " + what);
            if (System.nanoTime() > end)
                throw new AssertionError("Timeout waiting for " + what);
            Thread.sleep(50);
        }
    }
}
