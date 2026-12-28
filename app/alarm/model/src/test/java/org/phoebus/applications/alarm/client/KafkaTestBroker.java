package org.phoebus.applications.alarm.client;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.Uuid;
import org.apache.kafka.common.serialization.StringSerializer;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

/** Single-node Kafka broker in a Docker container
 *
 *  <p>Clients under test use the plaintext listener, where they are <code>User:ANONYMOUS</code>.
 *  Everything else (test administration, controller, inter-broker) authenticates as the
 *  super user, so that ANONYMOUS needs no permissions beyond those granted by a test.
 *
 *  <p>Uses fixed ports on the loopback interface, chosen when the object is created,
 *  because the advertised address must be known up front and must survive a restart.
 *  Each broker has a random cluster ID which is verified after startup,
 *  so tests cannot end up talking to some other broker.
 */
@SuppressWarnings("nls")
class KafkaTestBroker extends GenericContainer<KafkaTestBroker>
{
    static final String IMAGE = "apache/kafka:4.3.2";

    private static final String HOST = "127.0.0.1";
    private static final int CLIENT = 9092, CONTROLLER = 9093, ADMIN = 9094, INTERNAL = 9095;

    private static final String CLIENT_JAAS =
        "org.apache.kafka.common.security.plain.PlainLoginModule required username=\"admin\" password=\"admin-secret\";";
    private static final String SERVER_JAAS =
        "org.apache.kafka.common.security.plain.PlainLoginModule required username=\"admin\" password=\"admin-secret\" user_admin=\"admin-secret\";";

    private final String cluster_id = Uuid.randomUuid().toString();
    private final int client_port, admin_port;

    KafkaTestBroker()
    {
        super(DockerImageName.parse(IMAGE));

        client_port = findFreePort();
        int other;
        do
            other = findFreePort();
        while (other == client_port);
        admin_port = other;
        setPortBindings(List.of(HOST + ":" + client_port + ":" + CLIENT,
                                HOST + ":" + admin_port + ":" + ADMIN));

        withEnv("CLUSTER_ID", cluster_id);
        withEnv("KAFKA_NODE_ID", "1");
        withEnv("KAFKA_PROCESS_ROLES", "broker,controller");
        withEnv("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:" + CONTROLLER);
        withEnv("KAFKA_LISTENERS", "CLIENT://:" + CLIENT + ",CONTROLLER://:" + CONTROLLER +
                                   ",ADMIN://:" + ADMIN + ",INTERNAL://:" + INTERNAL);
        withEnv("KAFKA_ADVERTISED_LISTENERS", "CLIENT://" + HOST + ":" + client_port +
                                              ",ADMIN://" + HOST + ":" + admin_port +
                                              ",INTERNAL://localhost:" + INTERNAL);
        withEnv("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP",
                "CLIENT:PLAINTEXT,CONTROLLER:SASL_PLAINTEXT,ADMIN:SASL_PLAINTEXT,INTERNAL:SASL_PLAINTEXT");
        withEnv("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER");
        withEnv("KAFKA_INTER_BROKER_LISTENER_NAME", "INTERNAL");
        withEnv("KAFKA_SASL_ENABLED_MECHANISMS", "PLAIN");
        withEnv("KAFKA_SASL_MECHANISM_INTER_BROKER_PROTOCOL", "PLAIN");
        withEnv("KAFKA_SASL_MECHANISM_CONTROLLER_PROTOCOL", "PLAIN");
        for (String listener : List.of("CONTROLLER", "ADMIN", "INTERNAL"))
            withEnv("KAFKA_LISTENER_NAME_" + listener + "_PLAIN_SASL_JAAS_CONFIG", SERVER_JAAS);
        withEnv("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1");
        withEnv("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1");
        withEnv("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1");
        withEnv("KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS", "0");

        withCopyToContainer(Transferable.of("security.protocol=SASL_PLAINTEXT\nsasl.mechanism=PLAIN\nsasl.jaas.config=" + CLIENT_JAAS + "\n"),
                            "/tmp/admin.properties");
        waitingFor(Wait.forLogMessage(".*Kafka Server started.*", 1).withStartupTimeout(Duration.ofMinutes(2)));
    }

    /** Find port that is free on this host
     *
     *  <p>Docker may run in a virtual machine, where the port needs to be free as well,
     *  but that cannot be checked from here. So avoid the ranges from which macOS (49152 and up)
     *  and Linux (32768 and up) pick ports for outgoing connections.
     */
    private static int findFreePort()
    {
        for (int i = 0; i < 100; ++i)
        {
            final int port = ThreadLocalRandom.current().nextInt(20000, 32000);
            try (ServerSocket socket = new ServerSocket(port, 1, InetAddress.getByName(HOST)))
            {
                return port;
            }
            catch (IOException ex)
            {
                // In use, try another one
            }
        }
        throw new IllegalStateException("Cannot find free port");
    }

    /** Enable the authorizer: Whatever is not allowed by an ACL is denied, except for the super user */
    KafkaTestBroker withAuthorizer()
    {
        withEnv("KAFKA_AUTHORIZER_CLASS_NAME", "org.apache.kafka.metadata.authorizer.StandardAuthorizer");
        withEnv("KAFKA_SUPER_USERS", "User:admin");
        return this;
    }

    /** Topics only exist when created by a test. By default, looking for a topic creates it */
    KafkaTestBroker withoutAutomaticTopics()
    {
        return withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");
    }

    @Override
    public void start()
    {
        super.start();
        try
        {
            awaitOwnCluster();
        }
        catch (Exception ex)
        {
            stop();
            throw new IllegalStateException("Test broker is not usable", ex);
        }
    }

    /** Wait until broker responds, and check that it's really this one */
    private void awaitOwnCluster() throws Exception
    {
        try (Admin admin = createAdmin())
        {
            final String actual = admin.describeCluster().clusterId().get(60, TimeUnit.SECONDS);
            if (! cluster_id.equals(actual))
                throw new IllegalStateException("Port " + admin_port + " belongs to foreign Kafka cluster " + actual);
        }
    }

    /** Stop the broker but keep the container with its data, see {@link #resume()} */
    void suspend()
    {
        getDockerClient().stopContainerCmd(getContainerId()).withTimeout(30).exec();
    }

    /** Start the broker again after {@link #suspend()}, with the same data and ports */
    void resume() throws Exception
    {
        getDockerClient().startContainerCmd(getContainerId()).exec();
        awaitOwnCluster();
    }

    /** @return Address for the clients under test, which are not authenticated */
    String getClientServers()
    {
        return HOST + ":" + client_port;
    }

    /** @return Settings for connecting as super user */
    Properties getAdminProperties()
    {
        final Properties props = new Properties();
        props.put("bootstrap.servers", HOST + ":" + admin_port);
        props.put("security.protocol", "SASL_PLAINTEXT");
        props.put("sasl.mechanism", "PLAIN");
        props.put("sasl.jaas.config", CLIENT_JAAS);
        return props;
    }

    Admin createAdmin()
    {
        return Admin.create(getAdminProperties());
    }

    Producer<String, String> createProducer()
    {
        final Properties props = getAdminProperties();
        props.put("acks", "all");
        return new KafkaProducer<>(props, new StringSerializer(), new StringSerializer());
    }

    void createTopic(final String topic, final int partitions) throws Exception
    {
        try (Admin admin = createAdmin())
        {
            admin.createTopics(Set.of(new NewTopic(topic, partitions, (short) 1)
                                          .configs(Map.of("cleanup.policy", "delete"))))
                 .all().get(30, TimeUnit.SECONDS);
        }
    }

    /** @return Output of the broker's own tool that lists groups of all types */
    String listGroupsInContainer() throws Exception
    {
        final ExecResult result = execInContainer("/opt/kafka/bin/kafka-groups.sh", "--bootstrap-server", "localhost:" + INTERNAL,
                                                  "--command-config", "/tmp/admin.properties", "--list");
        if (result.getExitCode() != 0)
            throw new IllegalStateException("kafka-groups.sh failed: " + result);
        return result.getStdout();
    }
}
