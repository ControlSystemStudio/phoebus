/*******************************************************************************
 * Copyright (c) 2018-2023 Oak Ridge National Laboratory.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package org.phoebus.applications.alarm.ui.tree;

import static org.phoebus.applications.alarm.AlarmSystem.logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.stream.Collectors;

import javafx.beans.InvalidationListener;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.event.EventHandler;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyEvent;
import javafx.stage.Modality;
import javafx.scene.control.TextField;
import org.phoebus.applications.alarm.AlarmSystem;
import org.phoebus.applications.alarm.client.AlarmClient;
import org.phoebus.applications.alarm.client.AlarmClientLeaf;
import org.phoebus.applications.alarm.client.AlarmClientListener;
import org.phoebus.applications.alarm.client.AlarmClientNode;
import org.phoebus.applications.alarm.model.AlarmTreeItem;
import org.phoebus.applications.alarm.model.BasicState;
import org.phoebus.applications.alarm.ui.AlarmContextMenuHelper;
import org.phoebus.applications.alarm.ui.AlarmUI;
import org.phoebus.applications.alarm.ui.Messages;
import org.phoebus.applications.alarm.ui.config.AlarmTreeAlarmConfigPanel;
import org.phoebus.applications.alarm.ui.config.AlarmTreeNodeConfigPanel;
import org.phoebus.applications.alarm.ui.config.AlarmTreeConfigPanel;
import org.phoebus.framework.jobs.JobManager;
import org.phoebus.framework.selection.Selection;
import org.phoebus.framework.selection.SelectionService;
import org.phoebus.ui.application.ContextMenuService;
import org.phoebus.ui.application.SaveSnapshotAction;
import org.phoebus.ui.dialog.DialogHelper;
import org.phoebus.ui.dialog.ExceptionDetailsErrorDialog;
import org.phoebus.ui.docking.DockPane;
import org.phoebus.ui.javafx.ClearingTextField;
import org.phoebus.ui.javafx.ImageCache;
import org.phoebus.ui.javafx.PrintAction;
import org.phoebus.ui.javafx.Screenshot;
import org.phoebus.ui.javafx.ToolbarHelper;
import org.phoebus.ui.javafx.UpdateThrottle;
import org.phoebus.ui.selection.AppSelection;
import org.phoebus.ui.spi.ContextMenuEntry;
import org.phoebus.util.text.CompareNatural;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.CornerRadii;
import javafx.scene.paint.Color;

/** Tree-based UI for alarm configuration
 *
 *  <p>Implemented as {@link BorderPane}, but should be treated
 *  as generic JavaFX Node, only calling public methods
 *  defined on this class.
 *
 *  <p>The model (AlarmClient) and the AlarmTreeView are kept in
 *  sync by a lockstep between model and view updates. When the
 *  model is changed, it calls item[removed|added]. The AlarmClient
 *  then blocks until the method returns (i.e. until the UI has
 *  been updated) and then can move on to the next update. The
 *  exception to this is itemUpdated, which adds to a queue of
 *  items to be updated which is then regularly processed.
 *
 *  @author Kay Kasemir
 */
@SuppressWarnings("nls")
public class AlarmTreeView extends BorderPane implements AlarmClientListener
{
    private final Label no_server = AlarmUI.createNoServerLabel();
    private final TreeView<AlarmTreeItem<?>> tree_view = new TreeView<>();
    private final ScrollPane config_view = new ScrollPane();
    private final SplitPane split_pane = new SplitPane();
    private AlarmTreeConfigPanel config_panel = null;

    /** Unfortunate hack-on-top-of-a-hack - performUpdates has to rebuild tree cells which
     * clears the selection, so performUpdates saves the selection beforehand and then
     * manually re-selects every item. This causes the selection listener to fire many
     * times when the end result is actually the same. So when restoring the selection, we
     * set this flag to true to indicate that fired selection listeners should be ignored
     *
     * This is also used to prevent a recursive loop when the selection is being updated
     * from within a selection listener */
    private boolean updating_selected_items = false;

    /** Model with current alarm tree, sends updates */
    private final AlarmClient model;
    private final String itemName;

    /** Latch for initially pausing model listeners
     *
     *  Imagine a large alarm tree that changes.
     *  The alarm table can periodically display the current
     *  alarms, it does not need to display every change right away.
     *  The tree on the other hand must reflect every added or removed item,
     *  because updates cannot be applied once the tree structure gets out of sync.
     *  When the model is first started, there is a flurry of additions and removals,
     *  which arrive in the order in which the tree was generated, not necessarily
     *  in the order they're laid out in the hierarchy.
     *  These can be slow to render, especially if displaying via a remote desktop (ssh-X).
     *  The alarm tree view thus starts in stages:
     *  1) Wait for model to receive the bulk of initial additions and removals
     *  2) Add listeners to model changes, but block them via this latch
     *  3) Represent the initial model
     *  4) Release this latch to handle changes (blocked and those that arrive from now on)
     */
    private final CountDownLatch block_item_changes = new CountDownLatch(1);

    /** Map from alarm tree path to view's TreeItem */
    private final Map<String, TreeItem<AlarmTreeItem<?>>> path2view = new HashMap<>();

    /** Items to update, ordered by time of original update request
     *
     * SYNC on access
     */
    private final Set<String> item_paths_to_update = new LinkedHashSet<>();

    /** Throttle [5Hz] used for updates of existing items */
    private final UpdateThrottle throttle = new UpdateThrottle(200, TimeUnit.MILLISECONDS, this::performUpdates);

    private final SimpleBooleanProperty show_config_panel = new SimpleBooleanProperty();

    /** Cursor change doesn't work on Mac, so add indicator to toolbar */
    private final Label changing = new Label(Messages.loading);

    /** Is change indicator shown, and future been submitted to clear it? */
    private final AtomicReference<ScheduledFuture<?>> ongoing_change = new AtomicReference<>();

    /** Clear the change indicator */
    private final Runnable clear_change_indicator = () ->
        Platform.runLater(() ->
        {
            logger.log(Level.INFO, "Alarm tree changes end");
            ongoing_change.set(null);
            setCursor(null);
            final ObservableList<Node> items = getToolbar().getItems();
            items.remove(changing);
        });

    private Alert discard_changes_alert;

    private final TextField searchBox;

    // Javadoc for TreeItem shows example for overriding isLeaf() and getChildren()
    // to dynamically create TreeItem as TreeView requests information.
    //
    // The alarm tree, however, keeps changing, and needs to locate the TreeItem
    // for the changed AlarmTreeItem.
    // Added code for checking if a TreeItem has been created, yet,
    // can only make things slower,
    // and the overall performance should not degrade when user opens more and more
    // sections of the overall tree.
    // --> Create the complete TreeItems ASAP and then keep updating to get
    //     constant performance?

    /** @param model Model to represent. Must <u>not</u> be running, yet */
    public AlarmTreeView(final AlarmClient model) {
        this(model, null);
    }

    /**
     * @param model Model to represent. Must <u>not</u> be running, yet
     * @param itemName item name that may be expanded or given focus
     */
    public AlarmTreeView(final AlarmClient model, final String itemName)
    {
        if (model.isRunning())
            throw new IllegalStateException();

        changing.setTextFill(Color.WHITE);
        changing.setBackground(new Background(new BackgroundFill(Color.BLUE, CornerRadii.EMPTY, Insets.EMPTY)));

        this.model = model;
        this.itemName = itemName;

        tree_view.setShowRoot(false);
        tree_view.setCellFactory(view -> new AlarmTreeViewCell());
        tree_view.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        config_view.getStylesheets().add(AlarmUI.class.getResource("alarm_node_config_editor.css").toExternalForm());
        config_view.setFitToWidth(true);

        searchBox = new ClearingTextField();
        searchBox.setPromptText(Messages.searchByPv);
        searchBox.setPrefWidth(300);

        setTop(createToolbar(searchBox));
        setCenter(split_pane);
        split_pane.getItems().add(tree_view);

        final Runnable update_config_panel_visibility = () -> {
            if (show_config_panel.get() && tree_view.getSelectionModel().getSelectedItems().size() == 1) {
                if (!split_pane.getItems().contains(config_view)) {
                    split_pane.getItems().add(config_view);
                }
            } else {
                split_pane.getItems().remove(config_view);
            }
            tree_view.requestFocus();
        };
        update_config_panel_visibility.run();
        show_config_panel.addListener(_ -> update_config_panel_visibility.run());
        tree_view.getSelectionModel().getSelectedItems().addListener((InvalidationListener) _ -> {
            if (!updating_selected_items) {
                update_config_panel_visibility.run();
            }
        });

        createContextMenu();
        addSelectSupport();
        addDragSupport();
        addKeyboardSupport();

        if (AlarmSystem.alarm_tree_startup_ms <= 0)
        {
            // Original implementation:
            // Create initial (empty) representation,
            // register listener, then model gets started
            block_item_changes.countDown();
            tree_view.setRoot(createViewItem(model.getRoot()));
            model.addListener(AlarmTreeView.this);
        }
        else
            UpdateThrottle.TIMER.schedule(this::startup, AlarmSystem.alarm_tree_startup_ms, TimeUnit.MILLISECONDS);

        // Caller will start the model once we return from constructor
    }

    private void startup()
    {
        // Waited for model to receive the bulk of initial additions and removals...
        Platform.runLater(() ->
        {
            if (! model.isRunning())
            {
                logger.log(Level.WARNING, model.getRoot().getName() + " was disposed while waiting for alarm tree startup");
                return;
            }
            // Listen to model changes, but they're blocked,
            // so this blocks model changes from now on
            model.addListener(AlarmTreeView.this);

            // Represent model that should by now be fairly complete
            tree_view.setRoot(createViewItem(model.getRoot()));

            // expand tree item if is matches item name
            if (tree_view.getRoot() != null && itemName != null) {
                for (TreeItem treeItem : tree_view.getRoot().getChildren()) {
                    if (((AlarmTreeItem<?>) treeItem.getValue()).getName().equals(itemName)) {
                        expandAlarms(treeItem);
                        break;
                    }
                }
            }

            // Set change indicator so that it clears when there are no more changes
            indicateChange();
            showServerState(model.isServerAlive());

            // Un-block to handle changes from now on
            block_item_changes.countDown();
        });
    }

    private ToolBar createToolbar(TextField searchBox)
    {
        final ToggleButton show_config_panel_button = new ToggleButton("", ImageCache.getImageView(AlarmUI.class, "/icons/alarm_edit.png"));
        show_config_panel_button.setTooltip(new Tooltip(Messages.showHideConfigPanelTooltip));
        show_config_panel.bind(show_config_panel_button.selectedProperty());
        if (AlarmUI.mayConfigure(model)) {
            show_config_panel_button.setSelected(true);
        } else {
            show_config_panel_button.setDisable(true);
        }

        final Button collapse = new Button("",
                ImageCache.getImageView(AlarmUI.class, "/icons/collapse.png"));
        collapse.setTooltip(new Tooltip("Collapse alarm tree"));
        collapse.setOnAction(event ->
        {
            for (TreeItem<AlarmTreeItem<?>> sub : tree_view.getRoot().getChildren())
                sub.setExpanded(false);
        });

        final Button show_alarms = new Button("",
                ImageCache.getImageView(AlarmUI.class, "/icons/expand_alarms.png"));
        show_alarms.setTooltip(new Tooltip("Expand alarm tree to show active alarms"));
        show_alarms.setOnAction(event -> expandAlarms(tree_view.getRoot()));

        final Button show_disabled = new Button("",
                ImageCache.getImageView(AlarmUI.class, "/icons/expand_disabled.png"));
        show_disabled.setTooltip(new Tooltip("Expand alarm tree to show disabled PVs"));
        show_disabled.setOnAction(event -> expandDisabledPVs(tree_view.getRoot()));

        final Button searchButton = new Button(Messages.search);

        searchButton.setOnAction(event -> propagateVisibilityDownTree(tree_view.getRoot()));
        searchBox.setOnAction(event -> propagateVisibilityDownTree(tree_view.getRoot())); // act as if button pressed when enter pressed
        searchBox.textProperty().addListener(_ ->
        {
            // act as if button pressed when text box cleared
            if (searchBox.getText().isEmpty())
            {
                propagateVisibilityDownTree(tree_view.getRoot());
            }
        });

        return new ToolBar(searchBox, searchButton, no_server, changing, ToolbarHelper.createSpring(), show_config_panel_button, collapse, show_alarms, show_disabled);
    }

    ToolBar getToolbar()
    {
        return (ToolBar) getTop();
    }

    /** Recursively updates the tree so that it only shows the items matching the search.
     *
     * This is done bottom-up, by recursing down to the leaf nodes initially to determine
     * whether they should be visible, and then returning up the tree to determine whether
     * each component should be visible or not, and showing/hiding it accordingly.
     */
    private boolean propagateVisibilityDownTree(final TreeItem<AlarmTreeItem<?>> item)
    {
        for (final AlarmTreeItem<?> child : item.getValue().getChildren())
        {
            final TreeItem<AlarmTreeItem<?>> childItem = path2view.get(child.getPathName());

            final boolean shouldDisplay = propagateVisibilityDownTree(childItem);

            if (shouldDisplay)
            {
                final boolean doesNotHaveChildAlready = item.getChildren().stream()
                        .noneMatch(viewChild -> viewChild.getValue().getPathName().equals(child.getPathName()));
                if (doesNotHaveChildAlready)
                    // should display and does not have child, so add child
                    addChildToParent(item, childItem);
            }
            else
                item.getChildren().removeIf(
                        alarmTreeItemTreeItem -> alarmTreeItemTreeItem.getValue() == child
                );
        }

        return shouldDisplay(item);
    }

    /** Ensures that an item is shown if it matches the search term, and not shown if it does not.
     *
     * This is done by determining whether the current node should be visible, and then propagating
     * up the tree to ensure all the parent nodes are also only visible if they match the search term.
     * This does not consider child nodes; it's intended to be called when a single node is added or
     * updated to minimise state updates.
     */
    private void propagateVisibilityUpTree(final TreeItem<AlarmTreeItem<?>> item)
    {
        final AlarmTreeItem<?> modelParent = item.getValue().getParent();
        if (modelParent == null)
        {
            // root
            return;
        }

        final TreeItem<AlarmTreeItem<?>> currentParent = item.getParent();
        final TreeItem<AlarmTreeItem<?>> actualParent = path2view.get(modelParent.getPathName());

        final boolean shouldDisplay = shouldDisplay(item);
        if (shouldDisplay && currentParent == null)
        {
            // should display but does not have a parent (so will not be displayed)
            addChildToParent(actualParent, item);
            propagateVisibilityUpTree(actualParent);
        }
        else if (!shouldDisplay && currentParent != null)
        {
            // should not display but has a parent (so will be displayed)
            actualParent.getChildren().remove(item);
            propagateVisibilityUpTree(actualParent);
        }
    }

    private boolean shouldDisplay(final TreeItem<AlarmTreeItem<?>> item)
    {
        return (searchBox.getText().isEmpty() || !item.getChildren().isEmpty())
                || item.getValue() instanceof AlarmClientLeaf && item.getValue().getName().toLowerCase().contains(searchBox.getText().toLowerCase());
    }

    /**
     * Adds a child TreeItem to a parent TreeItem, ensuring the order is preserved
     *
     * @param view_parent
     * @param view_item
     */
    private static void addChildToParent(TreeItem<AlarmTreeItem<?>> view_parent, TreeItem<AlarmTreeItem<?>> view_item)
    {
        // Keep sorted by inserting at appropriate index
        final List<TreeItem<AlarmTreeItem<?>>> items = view_parent.getChildren();
        final int index = Collections.binarySearch(items, view_item,
                (a, b) -> CompareNatural.compareTo(a.getValue().getName(),
                        b.getValue().getName()));
        if (index < 0)
            items.add(-index - 1, view_item);
        else
            items.add(index, view_item);
    }

    private void expandAlarms(final TreeItem<AlarmTreeItem<?>> node)
    {
        if (node.isLeaf())
            return;

        // Always expand the root, which itself is not visible,
        // but this will show all the top-level elements.
        // In addition, expand those items which are in active alarm.
        final boolean expand = node.getValue().getState().severity.isActive() ||
                               node == tree_view.getRoot();
        node.setExpanded(expand);
        for (TreeItem<AlarmTreeItem<?>> sub : node.getChildren())
            expandAlarms(sub);
    }

    /** @param node Subtree node where to expand disabled PVs
     *  @return Does subtree contain disabled PVs?
     */
    private boolean expandDisabledPVs(final TreeItem<AlarmTreeItem<?>> node)
    {
        if (node != null  &&  (node.getValue() instanceof AlarmClientLeaf))
        {
            AlarmClientLeaf pv = (AlarmClientLeaf) node.getValue();
            if (! pv.isEnabled())
                return true;
        }

        // Always expand the root, which itself is not visible,
        // but this will show all the top-level elements.
        // In addition, expand those items which contain disabled PV.
        boolean expand = node == tree_view.getRoot();
        for (TreeItem<AlarmTreeItem<?>> sub : node.getChildren())
            if (expandDisabledPVs(sub))
                expand = true;
        node.setExpanded(expand);
        return expand;
    }

    private TreeItem<AlarmTreeItem<?>> createViewItem(final AlarmTreeItem<?> model_item)
    {
        // Create view item for model item itself
        final TreeItem<AlarmTreeItem<?>> view_item = new TreeItem<>(model_item);
        final TreeItem<AlarmTreeItem<?>> previous = path2view.put(model_item.getPathName(), view_item);
        if (previous != null)
            throw new IllegalStateException("Found existing view item for " + model_item.getPathName());

        // Create view items for model item's children
        for (final AlarmTreeItem<?> model_child : model_item.getChildren())
            view_item.getChildren().add(createViewItem(model_child));

        return view_item;
    }

    /** Called when an item is added/removed to tell user
     *  that there are changes to the tree structure,
     *  may not make sense to interact with the tree right now.
     *
     *  <p>Resets on its own after 1 second without changes.
     */
    private void indicateChange()
    {
        final ScheduledFuture<?> previous = ongoing_change.getAndSet(UpdateThrottle.TIMER.schedule(clear_change_indicator, 1, TimeUnit.SECONDS));
        if (previous == null)
        {
            logger.log(Level.INFO, "Alarm tree changes start");
            setCursor(Cursor.WAIT);
            final ObservableList<Node> items = getToolbar().getItems();
            if (! items.contains(changing))
                items.add(3, changing);
        }
        else
            previous.cancel(false);
    }

    /** @param alive Have we seen server messages? */
    private void showServerState(final boolean alive)
    {
        final ObservableList<Node> items = getToolbar().getItems();
        items.remove(no_server);
        if (! alive)
            // Place left of spring, collapse, expand_alarms,
            // i.e. right of potential AlarmConfigSelector
            items.add(items.size()-3, no_server);
    }

    // AlarmClientModelListener
    @Override
    public void serverStateChanged(final boolean alive)
    {
        Platform.runLater(() -> showServerState(alive));
    }

    // AlarmClientModelListener
    @Override
    public void serverModeChanged(final boolean maintenance_mode)
    {
        // NOP
    }

    // AlarmClientModelListener
    @Override
    public void serverDisableNotifyChanged(final boolean disable_notify)
    {
        // NOP
    }

    /** Block until changes to items should be shown */
    private void blockItemChanges()
    {
        try
        {
            block_item_changes.await();
        }
        catch (InterruptedException ex)
        {
            logger.log(Level.WARNING, "Blocker for item changes got interrupted", ex);
        }
    }

    // AlarmClientModelListener
    @Override
    public void itemAdded(final AlarmTreeItem<?> item)
    {
        blockItemChanges();

        final CountDownLatch done = new CountDownLatch(1);

        Platform.runLater(() ->
        {
            indicateChange();

            // Parent must already exist
            final AlarmTreeItem<BasicState> model_parent = item.getParent();
            final TreeItem<AlarmTreeItem<?>> view_parent = path2view.get(model_parent.getPathName());

            if (view_parent == null) {
                dumpTree(tree_view.getRoot());
                throw new IllegalStateException("Missing parent view item for " + item.getPathName());
            }
            final TreeItem<AlarmTreeItem<?>> view_item = createViewItem(item);

            propagateVisibilityUpTree(view_item);
            done.countDown();
        });

        // Waiting on the UI thread throttles the model's updates
        // to a rate that the UI can handle.
        // The result is a slower startup when loading the model,
        // but keeping the UI responsive
        try
        {
            done.await();
        }
        catch (final InterruptedException ex)
        {
            logger.log(Level.WARNING, "Alarm tree update error for added item " + item.getPathName(), ex);
        }
    }

    // AlarmClientModelListener
    @Override
    public void itemRemoved(final AlarmTreeItem<?> item)
    {
        blockItemChanges();

        final CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() ->
        {
            indicateChange();

            // Remove item and all sub-items from model2ui
            final TreeItem<AlarmTreeItem<?>> view_item = removeViewItems(item);
            if (view_item == null)
                throw new IllegalStateException("No view item for " + item.getPathName());

            // Close panel if this item is being edited
            if (config_panel != null && config_panel.getPathName().equals(item.getPathName())) {
                if (config_panel.isConfigChanged()) {
                    // Only show alert if the user has made changes
                    final Alert alert = new Alert(Alert.AlertType.ERROR, "", ButtonType.OK);
                    DialogHelper.positionDialog(alert, tree_view, 0, 0);
                    alert.setHeaderText(Messages.itemDeletedOnServer);
                    alert.initModality(Modality.WINDOW_MODAL);
                    alert.show();
                }

                config_panel = null;
                config_view.setContent(null);
                tree_view.getSelectionModel().clearSelection();
            }

            indicateChange();

            // Can only locate the parent view item on UI thread,
            // because item might just have been created by itemAdded() event
            // and won't be on the screen until UI thread runs.
            final TreeItem<AlarmTreeItem<?>> view_parent = view_item.getParent();
            if (view_parent != null)
            {
                view_parent.getChildren().remove(view_item);
                propagateVisibilityUpTree(view_parent);
            }
            done.countDown();
        });

        // Waiting on the UI thread throttles the model's updates
        // to a rate that the UI can handle.
        // The result is a slower startup when loading the model,
        // but keeping the UI responsive
        try
        {
            done.await();
        }
        catch (final InterruptedException ex)
        {
            logger.log(Level.WARNING, "Alarm tree update error for removed item " + item.getPathName(), ex);
        }
    }

    /** @param item Item for which the TreeItem should be removed from path2view. Recurses to all child entries.
     *  @return TreeItem for 'item'
     */
    private TreeItem<AlarmTreeItem<?>> removeViewItems(final AlarmTreeItem<?> item)
    {
        final TreeItem<AlarmTreeItem<?>> view_item = path2view.remove(item.getPathName());

        for (final AlarmTreeItem<?> child : item.getChildren())
            removeViewItems(child);

        return view_item;
    }

    // AlarmClientModelListener
    @Override
    public void itemUpdated(final AlarmTreeItem<?> item)
    {
        blockItemChanges();

        // UI update of existing item, i.e.
        //  Platform.runLater(() -> TreeHelper.triggerTreeItemRefresh(view_item));
        // is throttled.
        // If several items update, they're all redrawn in one Platform call,
        // and rapid updates of the same item are merged into just one final update
        // We push the path instead of the view item in case the view item is removed
        // between now and the update being handled.
        synchronized (item_paths_to_update)
        {
            item_paths_to_update.add(item.getPathName());
        }
        throttle.trigger();
    }

    /** Called by throttle to perform accumulated updates */
    private void performUpdates()
    {

        // Drain items to update in one go; we will process it later on the main thread
        final String[] view_item_paths;
        synchronized (item_paths_to_update)
        {
            view_item_paths = item_paths_to_update.toArray(new String[item_paths_to_update.size()]);
            item_paths_to_update.clear();
        }

        Platform.runLater(() -> {
            // Remember selection
            final ObservableList<TreeItem<AlarmTreeItem<?>>> updatedSelectedItems =
                    FXCollections.observableArrayList(tree_view.getSelectionModel().getSelectedItems());

            // How to update alarm tree cells when data changed?
            // `setValue()` with a truly new value (not 'equal') should suffice,
            // but there are two problems:
            // Since we're currently using the alarm tree model item as a value,
            // the value as seen by the TreeView remains the same.
            // We could use a model item wrapper class as the cell value
            // and replace it (while still holding the same model item!)
            // for the TreeView to see a different wrapper value, but
            // as shown in org.phoebus.applications.alarm.TreeItemUpdateDemo,
            // replacing a tree cell value fails to trigger refreshes
            // for certain hidden items.
            // Only replacing the TreeItem gives reliable refreshes.
            updating_selected_items = true; // run here because modifying the tree cells can modify the selection...
            for (final String view_item_path : view_item_paths) {
                final TreeItem<AlarmTreeItem<?>> view_item = path2view.get(view_item_path);
                if (view_item == null) {
                    // Possible if the item has been removed since it was added to the update queue
                    continue;
                }

                // Top-level item has no parent, and is not visible, so we keep it
                if (view_item.getParent() != null) {
                    // Locate item in tree parent
                    final TreeItem<AlarmTreeItem<?>> parent = view_item.getParent();
                    final int index = parent.getChildren().indexOf(view_item);

                    // Create new TreeItem for that value
                    final AlarmTreeItem<?> value = view_item.getValue();
                    final TreeItem<AlarmTreeItem<?>> update = new TreeItem<>(value);
                    if (updatedSelectedItems.contains(view_item)) {
                        updatedSelectedItems.remove(view_item);
                        updatedSelectedItems.add(update);
                    }
                    // Move child links to new item
                    final ArrayList<TreeItem<AlarmTreeItem<?>>> children = new ArrayList<>(view_item.getChildren());
                    view_item.getChildren().clear();
                    update.getChildren().addAll(children);
                    update.setExpanded(view_item.isExpanded());

                    path2view.put(value.getPathName(), update);
                    parent.getChildren().set(index, update);
                }
            }

            // Restore selection
            tree_view.getSelectionModel().clearSelection();
            updatedSelectedItems.forEach(item -> tree_view.getSelectionModel().select(item));
            updating_selected_items = false;

            // Handle config panel UI changes if config_panel refers to an item whose config has just been updated
            if (config_panel != null && Arrays.asList(view_item_paths).contains(config_panel.getPathName())) {
                final TreeItem<AlarmTreeItem<?>> config_panel_view_item = path2view.get(config_panel.getPathName());
                if (!AlarmTreeItem.configsEqual(config_panel_view_item.getValue(), config_panel.getInitialConfig())) {
                    if (!config_panel.isConfigChanged())
                        // Config has not been edited on our end; just update the UI
                        refreshConfigPanel();
                    else if (AlarmTreeItem.configsEqual(config_panel_view_item.getValue(), config_panel.getNewConfig()))
                        // Config has been edited but is the same as the updated config; just update the UI
                        refreshConfigPanel();
                    else if (discard_changes_alert == null) {
                        // Config has been edited and there is now a conflict; prompt the user
                        final Alert alert = new Alert(Alert.AlertType.WARNING, "", ButtonType.NO, ButtonType.YES);
                        DialogHelper.positionDialog(alert, config_panel, -100, -50);
                        alert.setHeaderText(Messages.configChangedOnServer);
                        alert.initModality(Modality.WINDOW_MODAL);
                        alert.resultProperty().addListener((_, _, button) -> {
                            if (button == ButtonType.YES)
                                refreshConfigPanel();
                            discard_changes_alert = null;
                        });
                        alert.show();
                        discard_changes_alert = alert;
                    }
                }
            }
        });
    }

    /** Context menu, details depend on selected items */
    private void createContextMenu()
    {
        final ContextMenu menu = new ContextMenu();

        tree_view.setOnContextMenuRequested(event ->
        {
            final ObservableList<MenuItem> menu_items = menu.getItems();
            menu_items.clear();

            final List<AlarmTreeItem<?>> selection = tree_view.getSelectionModel().getSelectedItems().stream().map(TreeItem::getValue).collect(Collectors.toList());

            // Add guidance etc.
            new AlarmContextMenuHelper().addSupportedEntries(tree_view, model, menu, selection);
            if (menu_items.size() > 0)
                menu_items.add(new SeparatorMenuItem());

            if (AlarmUI.mayConfigure(model))
            {
                if (selection.size() <= 0)
                    // Add first item to empty config
                    menu_items.add(new AddComponentAction(tree_view, model, model.getRoot()));
                else if (selection.size() == 1)
                {
                    final AlarmTreeItem<?> item = selection.get(0);

                    if (item instanceof AlarmClientNode)
                        menu_items.add(new AddComponentAction(tree_view, model, item));

                    menu_items.add(new RenameTreeItemAction(tree_view, model, item));

                    if (item instanceof AlarmClientLeaf)
                        menu_items.add(new DuplicatePVAction(tree_view, model, (AlarmClientLeaf) item));

                    menu_items.add(new MoveTreeItemAction(tree_view, model, item));
                }
                if (selection.size() >= 1)
                {
                    menu_items.add(new EnableComponentAction(tree_view, model, selection));
                    menu_items.add(new DisableAction(tree_view, model, selection));
                    menu_items.add(new RemoveComponentAction(tree_view, model, selection, this));

                }
            }

            menu_items.add(new SeparatorMenuItem());
            menu_items.add(new PrintAction(tree_view));
            menu_items.add(new SaveSnapshotAction(DockPane.getActiveDockPane()));

            // Add context menu actions based on the selection (i.e. email, logbook, etc...)
            final Selection originalSelection = SelectionService.getInstance().getSelection();
            final List<AppSelection> newSelection = Arrays.asList(AppSelection.of(tree_view, "Alarm Screenshot", "See alarm tree screenshot", () -> Screenshot.imageFromNode(tree_view)));
            SelectionService.getInstance().setSelection("AlarmTree", newSelection);
            List<ContextMenuEntry> supported = ContextMenuService.getInstance().listSupportedContextMenuEntries();
            supported.stream().forEach(action -> {
                MenuItem menuItem = new MenuItem(action.getName(), new ImageView(action.getIcon()));
                menuItem.setOnAction((e) -> {
                    try
                    {
                        SelectionService.getInstance().setSelection("AlarmTree", newSelection);
                        action.call(tree_view, SelectionService.getInstance().getSelection());
                    } catch (Exception ex)
                    {
                        logger.log(Level.WARNING, "Failed to execute " + action.getName() + " from AlarmTree.", ex);
                    }
                });
                menu_items.add(menuItem);
            });
            SelectionService.getInstance().setSelection("AlarmTree", originalSelection);

            menu.show(tree_view.getScene().getWindow(), event.getScreenX(), event.getScreenY());
        });
    }

    private void addSelectSupport()
    {
        tree_view.getSelectionModel().selectedItemProperty().addListener((_, oldSelection, _) ->
        {
            if (updating_selected_items) // see comment on updating_selected_items
                return;

            if (config_panel != null && config_panel.isConfigChanged())
            {
                if (discard_changes_alert == null) {
                    final Alert alert = new Alert(Alert.AlertType.WARNING, "", ButtonType.NO, ButtonType.YES);
                    DialogHelper.positionDialog(alert, config_panel, -100, -50);
                    alert.setHeaderText(Messages.discardChangesPrompt);
                    alert.initModality(Modality.WINDOW_MODAL);
                    alert.resultProperty().addListener((_, _, button) ->
                    {
                        discard_changes_alert = null;
                        if (button == ButtonType.YES)
                            refreshConfigPanel();
                        else {
                            // Selection has changed, since the user clicked 'no' we need to preserve the previous selection
                            updating_selected_items = true;
                            tree_view.getSelectionModel().clearSelection();
                            tree_view.getSelectionModel().select(oldSelection);
                            updating_selected_items = false;
                        }
                    });
                    alert.show();
                    discard_changes_alert = alert;
                }
            }
            else
            {
                refreshConfigPanel();
            }
        });
    }

    /** Creates and displays a config panel for the selected item */
    private void refreshConfigPanel()
    {
        final ObservableList<TreeItem<AlarmTreeItem<?>>> items = tree_view.getSelectionModel().getSelectedItems();
        if (items.size() != 1) {
            config_panel = null;
            config_view.setContent(null);
        } else {
            final AlarmTreeItem<?> selected = items.getFirst().getValue();

            if (selected instanceof final AlarmClientNode node) {
                config_panel = new AlarmTreeNodeConfigPanel(node);
            } else if (selected instanceof final AlarmClientLeaf leaf) {
                config_panel = new AlarmTreeAlarmConfigPanel(leaf);
            }

            if (config_panel != null) {
                config_panel.discardButton.setOnAction(_ -> refreshConfigPanel());
                config_panel.saveButton.setOnAction(_ -> config_panel.saveChanges(model));
            }

            config_view.setContent(config_panel);
        }
    }

    /** For leaf nodes, drag PV name */
    private void addDragSupport()
    {
        tree_view.setOnDragDetected(event ->
        {
            final ObservableList<TreeItem<AlarmTreeItem<?>>> items = tree_view.getSelectionModel().getSelectedItems();
            if (items.size() != 1)
                return;
            final AlarmTreeItem<?> item = items.get(0).getValue();
            if (! (item instanceof AlarmClientLeaf))
                return;
            final Dragboard db = tree_view.startDragAndDrop(TransferMode.COPY);
            final ClipboardContent content = new ClipboardContent();
            content.putString(item.getName());
            db.setContent(content);
            event.consume();
        });
    }

    private void addKeyboardSupport() {
        EventHandler<? super KeyEvent> handler = event -> {
            switch (event.getCode()) {
                case S -> {
                    if (event.isControlDown() && config_panel != null) {
                        config_panel.saveChanges(model);
                        event.consume();
                    }
                }
                case null, default -> {}
            }
        };
        tree_view.setOnKeyPressed(handler);
        config_view.setOnKeyPressed(handler);
    }

    public void closePanel() {
        if (config_panel != null) {
            config_view.setContent(null);
            config_panel = null;
        }
    }

    private static void dumpTree(final TreeItem<AlarmTreeItem<?>> item)
    {
    	final ObservableList<TreeItem<AlarmTreeItem<?>>> children = item.getChildren();
    	System.out.printf("item: %s , has %d children.\n", item.getValue().getName(), children.size());
    	for (final TreeItem<AlarmTreeItem<?>> child : children)
    	{
    		System.out.println(child.getValue().getName());
    		dumpTree(child);
    	}
    }
}
