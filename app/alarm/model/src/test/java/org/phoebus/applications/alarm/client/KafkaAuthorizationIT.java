package org.phoebus.applications.alarm.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ListTopicsOptions;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.acl.AccessControlEntry;
import org.apache.kafka.common.acl.AclBinding;
import org.apache.kafka.common.acl.AclBindingFilter;
import org.apache.kafka.common.acl.AclOperation;
import org.apache.kafka.common.acl.AclPermissionType;
import org.apache.kafka.common.errors.GroupAuthorizationException;
import org.apache.kafka.common.errors.TopicAuthorizationException;
import org.apache.kafka.common.resource.PatternType;
import org.apache.kafka.common.resource.ResourcePattern;
import org.apache.kafka.common.resource.ResourceType;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Reading must only require the permission to read the topic, but none for consumer groups
 *
 *  <p>Uses a new broker for each test, because tests check that no groups exist.
 */
@SuppressWarnings("nls")
@Timeout(value = 3, unit = TimeUnit.MINUTES)
public class KafkaAuthorizationIT
{
    private static final String TOPIC = "Accelerator";
    private static final String OFFSETS_TOPIC = "__consumer_offsets";

    private KafkaTestBroker broker;

    @BeforeEach
    void startBroker() throws Exception
    {
        broker = new KafkaTestBroker().withAuthorizer();
        broker.start();
        broker.createTopic(TOPIC, 1);
        send("before");
    }

    @AfterEach
    void stopBroker()
    {
        if (broker != null)
            broker.stop();
    }

    @Test
    void topicReadIsSufficientAndNoGroupIsCreated() throws Exception
    {
        allowTopicRead();
        try (Consumer<String, String> consumer = KafkaHelper.connectConsumer(broker.getClientServers(), List.of(TOPIC), List.of(TOPIC), null))
        {
            assertEquals(List.of("before"), read(consumer, 1));
            send("after");
            assertEquals(List.of("after"), read(consumer, 1));

            // Check while the consumer is still active
            assertNoGroups();
        }
        assertNoGroups();
    }

    @Test
    void originalCodeFailsWithGroupAuthorizationException() throws Exception
    {
        allowTopicRead();
        try (Consumer<String, String> consumer = OriginalKafkaHelper.connectConsumer(broker.getClientServers(), List.of(TOPIC), List.of(TOPIC), null))
        {
            final GroupAuthorizationException ex = assertThrows(GroupAuthorizationException.class, () -> read(consumer, 1));
            System.out.println("RESULT original code: " + ex);
            assertTrue(ex.groupId().startsWith("Alarm-"));
        }
    }

    /** Control: Without the ACL, access is denied, i.e. the authorizer is really active for the client's listener */
    @Test
    void withoutTopicReadAccessIsDenied() throws Exception
    {
        try (Consumer<String, String> consumer = KafkaHelper.connectConsumer(broker.getClientServers(), List.of(TOPIC), List.of(TOPIC), null))
        {
            final TopicAuthorizationException ex = assertThrows(TopicAuthorizationException.class, () -> read(consumer, 1));
            System.out.println("RESULT without ACL: " + ex);
        }
    }

    /** Control: The checks used by {@link #assertNoGroups()} do detect a group */
    @Test
    void groupsAreDetected() throws Exception
    {
        final Properties props = broker.getAdminProperties();
        props.put("group.id", "ControlGroup");
        props.put("auto.offset.reset", "earliest");
        try (Consumer<String, String> consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer());
             Admin admin = broker.createAdmin())
        {
            consumer.subscribe(List.of(TOPIC));
            assertEquals(List.of("before"), read(consumer, 1));

            assertTrue(admin.listConsumerGroups().all().get().stream().anyMatch(g -> g.groupId().equals("ControlGroup")));
            final String groups = broker.listGroupsInContainer();
            System.out.println("RESULT kafka-groups.sh with a group:\n" + groups);
            assertTrue(groups.contains("ControlGroup"));
            assertTrue(allTopics(admin).contains(OFFSETS_TOPIC));
        }
    }

    private void allowTopicRead() throws Exception
    {
        final AclBinding acl = new AclBinding(new ResourcePattern(ResourceType.TOPIC, TOPIC, PatternType.LITERAL),
                                              new AccessControlEntry("User:ANONYMOUS", "*", AclOperation.READ, AclPermissionType.ALLOW));
        try (Admin admin = broker.createAdmin())
        {
            admin.createAcls(List.of(acl)).all().get();
            // This must be the only one
            assertEquals(List.of(acl), List.copyOf(admin.describeAcls(AclBindingFilter.ANY).values().get()));
        }
    }

    private void assertNoGroups() throws Exception
    {
        try (Admin admin = broker.createAdmin())
        {
            assertEquals(List.of(), List.copyOf(admin.listConsumerGroups().all().get()));
            final String groups = broker.listGroupsInContainer();
            System.out.println("RESULT kafka-groups.sh with patched consumer: '" + groups.strip() + "'");
            assertFalse(groups.contains("Alarm"), groups);
            // The broker creates this topic when a client first asks for a group coordinator
            final Set<String> topics = allTopics(admin);
            System.out.println("RESULT topics with patched consumer: " + topics);
            assertFalse(topics.contains(OFFSETS_TOPIC));
        }
    }

    private static Set<String> allTopics(final Admin admin) throws Exception
    {
        return admin.listTopics(new ListTopicsOptions().listInternal(true)).names().get();
    }

    private void send(final String value) throws Exception
    {
        try (Producer<String, String> producer = broker.createProducer())
        {
            producer.send(new ProducerRecord<>(TOPIC, "key", value)).get();
        }
    }

    private static List<String> read(final Consumer<String, String> consumer, final int count)
    {
        final List<String> values = new ArrayList<>();
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (values.size() < count  &&  System.nanoTime() < end)
            for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(100)))
                values.add(record.value());
        return values;
    }
}
