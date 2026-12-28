package org.phoebus.applications.alarm.client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;

/** Polls a consumer the way the alarm clients do, in a thread, until closed */
@SuppressWarnings("nls")
class PollingThread extends Thread implements AutoCloseable
{
    private final Consumer<String, String> consumer;
    private volatile boolean running = true;

    /** Values in the order in which they were received, including duplicates */
    final List<String> values = new CopyOnWriteArrayList<>();
    /** Topic for each of the values */
    private final List<String> topics = new CopyOnWriteArrayList<>();
    volatile int polls = 0;
    volatile long longest_poll_ms = 0;
    volatile Set<TopicPartition> assignment = Set.of();
    volatile Throwable error = null;

    PollingThread(final String name, final Consumer<String, String> consumer)
    {
        super(name);
        this.consumer = consumer;
        setDaemon(true);
        start();
    }

    @Override
    public void run()
    {
        try (consumer)
        {
            while (running)
            {
                final long start = System.nanoTime();
                final ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(100));
                longest_poll_ms = Math.max(longest_poll_ms, (System.nanoTime() - start) / 1000000);
                ++polls;
                for (ConsumerRecord<String, String> record : records)
                {
                    topics.add(record.topic());
                    values.add(record.value());
                }
                assignment = Set.copyOf(consumer.assignment());
            }
        }
        catch (Throwable ex)
        {
            error = ex;
        }
    }

    /** @return Values received from one topic, in order */
    List<String> valuesFrom(final String topic)
    {
        final List<String> result = new ArrayList<>();
        // Values are added after their topic
        for (int i = 0; i < values.size(); ++i)
            if (topics.get(i).equals(topic))
                result.add(values.get(i));
        return result;
    }

    @Override
    public void close() throws InterruptedException
    {
        running = false;
        join(20000);
        if (isAlive())
            throw new IllegalStateException(getName() + " does not stop");
    }
}
