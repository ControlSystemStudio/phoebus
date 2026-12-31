package org.phoebus.applications.alarm.ui.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.phoebus.applications.alarm.AlarmSystem;
import org.phoebus.applications.alarm.client.AlarmClient;
import org.phoebus.applications.alarm.client.AlarmClientLeaf;
import org.phoebus.applications.alarm.client.AlarmClientListener;
import org.phoebus.applications.alarm.client.AlarmClientNode;
import org.phoebus.applications.alarm.model.AlarmTreeItem;

import javafx.application.Platform;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;

/** Alarm tree views must handle changes of the model while the view starts up and later on */
@SuppressWarnings("nls")
class AlarmTreeStartupFXTest
{
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private int original_startup_ms;
    private ServerSocket not_kafka;
    private AlarmClient client;

    @BeforeAll
    static void startToolkit()
    {
        try
        {
            Platform.startup(() -> {});
        }
        catch (IllegalStateException ex)
        {
            // Already started by another test
        }
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void createClient() throws Exception
    {
        original_startup_ms = AlarmSystem.alarm_tree_startup_ms;
        AlarmSystem.alarm_tree_startup_ms = 500;
        // The views need a running client, but this test adds the items.
        // Occupy the port to assert that the client never reaches a real broker
        not_kafka = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        client = new AlarmClient("127.0.0.1:" + not_kafka.getLocalPort(), "Test", null);
    }

    @AfterEach
    void shutdown() throws Exception
    {
        client.shutdown();
        not_kafka.close();
        AlarmSystem.alarm_tree_startup_ms = original_startup_ms;
    }

    @Test
    void alarmTreeView() throws Exception
    {
        checkItemAddedDuringStartup(AlarmTreeView::new);
    }

    @Test
    void alarmTreeConfigView() throws Exception
    {
        checkItemAddedDuringStartup(AlarmTreeConfigView::new);
    }

    private <T extends BorderPane & AlarmClientListener> void checkItemAddedDuringStartup(final Function<AlarmClient, T> create) throws Exception
    {
        final T view = onUIThread(() -> create.apply(client));
        client.start();

        // The client adds an item to the model, then notifies listeners.
        // Here, the view represents the model in between those two steps.
        final AlarmClientLeaf early = addToModel("early");
        assertTimeoutPreemptively(TIMEOUT, () -> view.itemAdded(early));
        assertEquals(List.of("early"), getDisplayedItems(view));

        // Items that are added later still show up
        final AlarmClientLeaf late = addToModel("late");
        assertTimeoutPreemptively(TIMEOUT, () -> view.itemAdded(late));
        assertEquals(List.of("early", "late"), getDisplayedItems(view));

        // The view keeps track of the displayed item, and can thus remove it
        early.detachFromParent();
        assertTimeoutPreemptively(TIMEOUT, () -> view.itemRemoved(early));
        assertEquals(List.of("late"), getDisplayedItems(view));
    }

    @Test
    void alarmTreeViewItemRemovedDuringStartup() throws Exception
    {
        checkItemRemovedDuringStartup(AlarmTreeView::new);
    }

    @Test
    void alarmTreeConfigViewItemRemovedDuringStartup() throws Exception
    {
        checkItemRemovedDuringStartup(AlarmTreeConfigView::new);
    }

    /** Item is removed from the model before the view represents it, but the view is notified afterwards */
    private <T extends BorderPane & AlarmClientListener> void checkItemRemovedDuringStartup(final Function<AlarmClient, T> create) throws Exception
    {
        final AlarmClientLeaf removed = addToModel("removed");
        removed.detachFromParent();
        final T view = onUIThread(() -> create.apply(client));
        client.start();
        assertTimeoutPreemptively(TIMEOUT, () -> view.itemRemoved(removed));

        // View must still handle further changes
        final AlarmClientLeaf late = addToModel("late");
        assertTimeoutPreemptively(TIMEOUT, () -> view.itemAdded(late));
        assertEquals(List.of("late"), getDisplayedItems(view));
    }

    @Test
    void alarmTreeViewUpdatesOnUIThread() throws Exception
    {
        checkUpdatesOnUIThread(AlarmTreeView::new);
    }

    @Test
    void alarmTreeConfigViewUpdatesOnUIThread() throws Exception
    {
        checkUpdatesOnUIThread(AlarmTreeConfigView::new);
    }

    private <T extends BorderPane & AlarmClientListener> void checkUpdatesOnUIThread(final Function<AlarmClient, T> create) throws Exception
    {
        final AlarmClientLeaf pv = addToModel("pv");
        final T view = onUIThread(() -> create.apply(client));
        client.start();
        // Wait for view to start up
        assertTimeoutPreemptively(TIMEOUT, () -> view.itemAdded(pv));

        final CompletableFuture<Boolean> changed_on_ui_thread = new CompletableFuture<>();
        onUIThread(() ->
        {
            getTree(view).getRoot().addEventHandler(TreeItem.childrenModificationEvent(),
                                                    event -> changed_on_ui_thread.complete(Platform.isFxApplicationThread()));
            return null;
        });
        view.itemUpdated(pv);
        assertTrue(changed_on_ui_thread.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS));
    }

    @Test
    void alarmTreeViewAddsItemWhileParentIsUpdated() throws Exception
    {
        checkItemAddedWhileParentIsUpdated(AlarmTreeView::new);
    }

    @Test
    void alarmTreeConfigViewAddsItemWhileParentIsUpdated() throws Exception
    {
        checkItemAddedWhileParentIsUpdated(AlarmTreeConfigView::new);
    }

    /** An update replaces the view item of the parent, new items must not be added to the old one */
    private <T extends BorderPane & AlarmClientListener> void checkItemAddedWhileParentIsUpdated(final Function<AlarmClient, T> create) throws Exception
    {
        final AlarmClientNode group = new AlarmClientNode(client.getRoot().getPathName(), "group");
        group.addToParent(client.getRoot());
        final T view = onUIThread(() -> create.apply(client));
        client.start();
        // Wait for view to start up
        assertTimeoutPreemptively(TIMEOUT, () -> view.itemAdded(group));

        // While the UI thread is busy, first update the group and then add a PV to it
        final CountDownLatch busy = new CountDownLatch(1);
        Platform.runLater(() ->
        {
            try
            {
                busy.await();
            }
            catch (InterruptedException ex)
            {
                Thread.currentThread().interrupt();
            }
        });
        view.itemUpdated(group);
        // Allow for the throttle to pass the update on to the UI thread
        Thread.sleep(1000);
        final AlarmClientLeaf pv = new AlarmClientLeaf(group.getPathName(), "pv");
        pv.addToParent(group);
        final Thread add = new Thread(() -> view.itemAdded(pv));
        add.setDaemon(true);
        add.start();
        Thread.sleep(500);
        busy.countDown();
        add.join(TIMEOUT.toMillis());
        assertFalse(add.isAlive());

        assertEquals(List.of("pv"), onUIThread(() -> getNames(getTree(view).getRoot().getChildren().get(0))));
    }

    private AlarmClientLeaf addToModel(final String name)
    {
        final AlarmClientLeaf pv = new AlarmClientLeaf(client.getRoot().getPathName(), name);
        pv.addToParent(client.getRoot());
        return pv;
    }

    @SuppressWarnings("unchecked")
    private static TreeView<AlarmTreeItem<?>> getTree(final BorderPane view)
    {
        return (TreeView<AlarmTreeItem<?>>) view.getCenter();
    }

    private static List<String> getNames(final TreeItem<AlarmTreeItem<?>> parent)
    {
        return parent.getChildren()
                     .stream()
                     .map(item -> item.getValue().getName())
                     .collect(Collectors.toList());
    }

    private static List<String> getDisplayedItems(final BorderPane view) throws Exception
    {
        return onUIThread(() -> getNames(getTree(view).getRoot()));
    }

    private static <T> T onUIThread(final Callable<T> code) throws Exception
    {
        final CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() ->
        {
            try
            {
                result.complete(code.call());
            }
            catch (Throwable ex)
            {
                result.completeExceptionally(ex);
            }
        });
        return result.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }
}
